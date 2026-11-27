package com.tacolink.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the background connection when the head unit powers up (and when an adapter is plugged in). */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        TacoApp app = TacoApp.get(context);
        if (!app.prefs.setupDone()) return;
        if (app.prefs.autoStart()) {
            try {
                ObdService.start(context);
            } catch (RuntimeException e) {
                // Some head units restrict background starts; the app connects when opened instead.
            }
        }
        String a = intent == null ? "" : String.valueOf(intent.getAction());
        if (!a.endsWith("MY_PACKAGE_REPLACED")) AutoOpen.open(context);
    }
}
