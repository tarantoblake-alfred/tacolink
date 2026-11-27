package com.tacolink.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Spoken alerts through Android's offline text-to-speech. Prefers a British male voice, spoken a little slower and
 * lower, like a calm butler. Requests "transient, may duck" audio focus so music lowers while an alert plays.
 */
public class Speaker implements TextToSpeech.OnInitListener {
    /** Google's offline British voices that sound male, best first. */
    private static final String[] PREFERRED = {"en-gb-x-rjs", "en-gb-x-gbd", "en-gb-x-gbb"};

    private final TextToSpeech tts;
    private final AudioManager am;
    private final Prefs prefs;
    private AudioFocusRequest focus;
    private volatile boolean ready = false;
    private int pending = 0;
    public volatile String voiceName = "";

    public Speaker(Context c, Prefs prefs) {
        this.prefs = prefs;
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        tts = new TextToSpeech(c.getApplicationContext(), this);
    }

    @Override
    public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) return;
        tts.setLanguage(Locale.UK);
        tts.setPitch(0.88f);
        tts.setSpeechRate(0.92f);
        AudioAttributes aa = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        tts.setAudioAttributes(aa);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(aa).build();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { done(); }
            @Override public void onError(String id) { done(); }
        });
        ready = true;
        useVoice(prefs.voiceName());
    }

    /** Offline English voices installed on the head unit, British first. */
    public List<String> englishVoices() {
        List<String> out = new ArrayList<String>();
        if (!ready) return out;
        try {
            for (Voice v : tts.getVoices()) {
                if (v.isNetworkConnectionRequired()) continue;
                if (!"en".equals(v.getLocale().getLanguage())) continue;
                out.add(v.getName());
            }
        } catch (RuntimeException ignored) { }
        Collections.sort(out, new Comparator<String>() {
            public int compare(String a, String b) { return rank(a) != rank(b) ? rank(a) - rank(b) : a.compareTo(b); }
        });
        return out;
    }

    private static int rank(String name) {
        for (int i = 0; i < PREFERRED.length; i++) if (name.startsWith(PREFERRED[i])) return i;
        return name.contains("gb") || name.contains("GB") ? 10 : 20;
    }

    /** Use a voice by name, or pick the best British voice if the name is empty or not installed. */
    public synchronized void useVoice(String name) {
        if (!ready) return;
        try {
            Voice chosen = null;
            for (Voice v : tts.getVoices()) if (v.getName().equals(name)) chosen = v;
            if (chosen == null) {
                List<String> names = englishVoices();
                if (!names.isEmpty()) for (Voice v : tts.getVoices()) if (v.getName().equals(names.get(0))) chosen = v;
            }
            if (chosen != null) { tts.setVoice(chosen); voiceName = chosen.getName(); }
        } catch (RuntimeException ignored) { }
    }

    private synchronized void done() {
        pending = Math.max(0, pending - 1);
        if (pending == 0 && am != null && focus != null) am.abandonAudioFocusRequest(focus);
    }

    public boolean isReady() { return ready; }

    /** priority 2 interrupts anything being said. */
    public synchronized void say(String text, int priority) {
        if (!ready || text == null || text.length() == 0) return;
        if (am != null && focus != null) am.requestAudioFocus(focus);
        pending++;
        tts.speak(text, priority >= 2 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, new Bundle(), "tl" + System.nanoTime());
    }
}
