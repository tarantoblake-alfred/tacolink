package com.tacolink.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/**
 * Spoken alerts through Android's offline text-to-speech. Requests "transient, may duck" audio focus so music
 * lowers while an alert plays (whether CarPlay audio ducks depends on the head unit's CarPlay app).
 */
public class Speaker implements TextToSpeech.OnInitListener {
    private final TextToSpeech tts;
    private final AudioManager am;
    private AudioFocusRequest focus;
    private volatile boolean ready = false;
    private int pending = 0;

    public Speaker(Context c) {
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        tts = new TextToSpeech(c.getApplicationContext(), this);
    }

    @Override
    public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) return;
        tts.setLanguage(Locale.US);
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
