package com.tacolink.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.tacolink.core.analysis.HeadlightLearner;
import com.tacolink.core.analysis.TruckLightLearner;
import com.tacolink.core.engine.TruckEngine;

import java.util.List;
import java.util.Set;

/**
 * Works out whether the headlights are on.
 *
 * Modes (set by "Teach headlights" in Settings):
 *  - "key":    follow one value the scan found flipping with the headlights (a system property, a setting,
 *              the backlight driver, the brightness setting or night mode).
 *  - "notify": a vendor setting that can't be read but announces each change: every change flips the state.
 *  - "truck":  the truck's own lights bit, read over OBD (best: works whatever the head unit does).
 *  - "sun":    no signal found: lights on from sunset to sunrise (New Jersey).
 *  - "":       not taught yet: a big drop in Android's brightness setting, or night mode, counts as lights on.
 */
final class HeadlightWatch {
    // Northern New Jersey, for the sunset fallback.
    private static final double LAT = 40.95, LON = -74.10;

    private final Context ctx;
    private final SharedPreferences sp;
    private int maxSeen;
    private volatile long lastRead;
    private volatile boolean last;
    private volatile boolean notifyState;
    private ContentObserver notifyObs;

    HeadlightWatch(Context c) {
        ctx = c.getApplicationContext();
        sp = c.getSharedPreferences("tacolink", Context.MODE_PRIVATE);
        maxSeen = sp.getInt("hl_max", -1);
        migrate();
        listenIfNeeded();
    }

    /** Earlier builds stored "bright"/"night" modes; turn them into the general form. */
    private void migrate() {
        String m = sp.getString("hl_mode", "");
        if (m.equals("bright")) sp.edit().putString("hl_mode", "key").putString("hl_key", "brightness")
                .putString("hl_off_v", String.valueOf(sp.getInt("hl_off", -1))).putString("hl_on_v", String.valueOf(sp.getInt("hl_on", -1))).apply();
        else if (m.equals("night")) sp.edit().putString("hl_mode", "key").putString("hl_key", "night").putString("hl_off_v", "0").putString("hl_on_v", "1").apply();
    }

    private void listenIfNeeded() {
        if (notifyObs != null) { try { ctx.getContentResolver().unregisterContentObserver(notifyObs); } catch (Exception e) { } notifyObs = null; }
        if (!"notify".equals(sp.getString("hl_mode", ""))) return;
        String key = sp.getString("hl_key", "");
        Uri table = key.startsWith("glob:") ? HeadlightScan.GLOBAL : key.startsWith("sec:") ? HeadlightScan.SECURE : HeadlightScan.SYSTEM;
        String name = key.substring(key.indexOf(':') + 1);
        notifyObs = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override public void onChange(boolean self) { notifyState = !notifyState; }
        };
        try { ctx.getContentResolver().registerContentObserver(Uri.withAppendedPath(table, name), false, notifyObs); } catch (Exception e) { }
    }

    private final java.util.concurrent.ExecutorService bg = java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile boolean reading;
    private volatile String lastValue = "";

    /** Current state; cheap to call often from the screen. Re-reads in the background at most once a second. */
    boolean on(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastRead >= 1000 && !reading) {
            lastRead = now;
            reading = true;
            try {
                bg.execute(new Runnable() { public void run() { try { last = compute(); } finally { reading = false; } } });
            } catch (RuntimeException e) { reading = false; }
        }
        return last;
    }

    private boolean compute() {
        String mode = sp.getString("hl_mode", "");
        if (mode.equals("key")) {
            String v = HeadlightScan.read(ctx, sp.getString("hl_key", ""));
            lastValue = v == null ? "unreadable" : v;
            return v == null ? last : HeadlightLearner.matchesOn(v, sp.getString("hl_off_v", ""), sp.getString("hl_on_v", ""), last);
        }
        if (mode.equals("truck")) {
            TruckEngine e = TacoApp.get(ctx).engine();
            if (e == null || !e.isConnected()) { lastValue = "truck not connected"; return false; }
            Boolean b = e.truckLights;
            lastValue = b == null ? "waiting for the truck" : b ? "ON" : "off";
            return b == null ? last : b;
        }
        if (mode.equals("notify")) return notifyState;
        if (mode.equals("sun")) return dark();
        int b = -1;
        try { b = Integer.parseInt(HeadlightScan.read(ctx, "brightness")); } catch (Exception e) { }
        if (b > maxSeen) { maxSeen = b; sp.edit().putInt("hl_max", b).apply(); }
        return b >= 0 && maxSeen > 0 && b <= maxSeen * 0.6 && maxSeen - b >= 20;
    }

    /** One line for Settings: what TacoLink currently follows and sees. */
    String readout(Context c) {
        boolean on = on(c);
        String mode = sp.getString("hl_mode", "");
        String how;
        if (mode.equals("truck")) {
            TruckLightLearner.Signal sig = truckSignal();
            how = "following the truck's " + (sig == null ? "signal" : sig.describe()) + " (now " + lastValue + ")";
        } else if (mode.equals("key")) {
            String k = sp.getString("hl_key", "");
            how = "following " + nice(k) + " (now " + lastValue + "; lights on = " + sp.getString("hl_on_v", "") + ")";
        } else if (mode.equals("notify")) {
            how = "following changes to " + nice(sp.getString("hl_key", ""));
        } else if (mode.equals("sun")) {
            how = "sunset to sunrise (New Jersey), since the head unit's dimming couldn't be read";
        } else {
            how = "not taught yet: tap Teach headlights";
        }
        return "Headlights: " + (on ? "ON" : "off") + " · " + how;
    }

    private static String nice(String k) {
        if (k.equals("brightness")) return "the screen brightness setting";
        if (k.equals("night") || k.equals("nightmode")) return "night mode";
        if (k.startsWith("prop:")) return "system value " + k.substring(5);
        if (k.startsWith("sys:") || k.startsWith("glob:") || k.startsWith("sec:")) return "setting " + k.substring(k.indexOf(':') + 1);
        if (k.startsWith("file:")) return "the backlight (" + k.substring(5) + ")";
        return k;
    }

    /** Saves what the scan learned. Returns a message for the driver. */
    String learn(List<HeadlightLearner.Candidate> found, Set<String> notifyOnly, String report) {
        SharedPreferences.Editor e = sp.edit().putString("hl_report", report);
        String msg;
        if (!found.isEmpty()) {
            clearTruck();
            HeadlightLearner.Candidate c = found.get(0);
            e.putString("hl_mode", "key").putString("hl_key", c.key).putString("hl_off_v", c.off).putString("hl_on_v", c.on);
            msg = "Got it. TacoLink will follow " + nice(c.key) + " (" + c.off + " with the lights off, " + c.on + " with them on).";
        } else if (!notifyOnly.isEmpty()) {
            clearTruck();
            String k = notifyOnly.iterator().next();
            e.putString("hl_mode", "notify").putString("hl_key", k);
            notifyState = false;
            msg = "Got it. The head unit announces each headlight change through " + nice(k)
                    + ", which TacoLink can't read directly, so it counts the changes. If the truck picture ever gets out of step, run Teach headlights again with the lights off at the end.";
        } else {
            msg = null;
        }
        e.commit();
        lastRead = 0;
        listenIfNeeded();
        return msg;
    }

    /** The truck's own lights bit, when Teach headlights found one. */
    TruckLightLearner.Signal truckSignal() {
        return "truck".equals(sp.getString("hl_mode", "")) ? TruckLightLearner.Signal.decode(sp.getString("hl_truck", "")) : null;
    }

    String learnTruck(TruckLightLearner.Signal sig, String report) {
        sp.edit().putString("hl_mode", "truck").putString("hl_truck", sig.encode()).putString("hl_report", report).commit();
        TruckEngine e = TacoApp.get(ctx).engine();
        if (e != null) e.lightSignal = sig;
        lastRead = 0;
        listenIfNeeded();
        return "Got it. Your truck reports its lights itself (" + sig.describe() + "), so TacoLink will follow that.";
    }

    /** Blocks of truck data found on an earlier run (saves a minute or two next time). */
    java.util.List<int[]> obdTargets() {
        java.util.List<int[]> out = new java.util.ArrayList<int[]>();
        for (String t : sp.getString("hl_obd_targets", "").split(",")) {
            String[] p = t.split(":");
            if (p.length == 2) try { out.add(new int[]{Integer.parseInt(p[0], 16), Integer.parseInt(p[1], 16)}); } catch (NumberFormatException e) { }
        }
        return out;
    }

    void saveObdTargets(java.util.List<int[]> targets) {
        StringBuilder sb = new StringBuilder();
        for (int[] t : targets) { if (sb.length() > 0) sb.append(','); sb.append(Integer.toHexString(t[0])).append(':').append(Integer.toHexString(t[1])); }
        sp.edit().putString("hl_obd_targets", sb.toString()).apply();
    }

    private void clearTruck() {
        TruckEngine e = TacoApp.get(ctx).engine();
        if (e != null) e.lightSignal = null;
    }

    void useSun() { sp.edit().putString("hl_mode", "sun").commit(); clearTruck(); lastRead = 0; listenIfNeeded(); }

    String report() { return sp.getString("hl_report", ""); }

    /** Between sunset and sunrise where you drive (northern New Jersey). */
    static boolean dark() { return HeadlightLearner.dark(java.util.Calendar.getInstance(), LAT, LON); }
}
