package com.tacolink.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.SystemClock;

/** Brings TacoLink to the front when the head unit boots or wakes from sleep. */
final class AutoOpen {
    private static long lastOpen;
    private static BroadcastReceiver wakeReceiver;

    private AutoOpen() { }

    /** Android only lets an app open itself from the background with "Display over other apps" allowed. */
    static boolean canOpenFromBackground(Context c) {
        if (Build.VERSION.SDK_INT < 23) return true;
        try { return android.provider.Settings.canDrawOverlays(c); } catch (RuntimeException e) { return false; }
    }

    static void open(Context c) {
        TacoApp app = TacoApp.get(c);
        if (!app.prefs.openOnWake() || !app.prefs.setupDone()) return;
        long now = SystemClock.elapsedRealtime();
        if (lastOpen != 0 && now - lastOpen < 10000) return;
        if (!canOpenFromBackground(c) && !SettingsPage.isDefaultHome(c)) return;
        lastOpen = now;
        try {
            Intent i = new Intent(c, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            c.startActivity(i);
        } catch (RuntimeException e) {
            // Blocked by the head unit; it still opens when Home is pressed if TacoLink is the home screen.
        }
    }

    /** Listens for the screen coming back on. Registered by the background service so it works while TacoLink is hidden. */
    static synchronized void listen(Context c) {
        if (wakeReceiver != null) return;
        wakeReceiver = new BroadcastReceiver() {
            public void onReceive(Context ctx, Intent intent) { open(ctx); }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        try {
            if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(wakeReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            else c.registerReceiver(wakeReceiver, f);
        } catch (RuntimeException e) { wakeReceiver = null; }
    }

    static synchronized void stopListening(Context c) {
        if (wakeReceiver == null) return;
        try { c.unregisterReceiver(wakeReceiver); } catch (RuntimeException e) { }
        wakeReceiver = null;
    }
}
