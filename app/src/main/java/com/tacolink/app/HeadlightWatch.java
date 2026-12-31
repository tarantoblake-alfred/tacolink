package com.tacolink.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.provider.Settings;

/**
 * Works out whether the headlights are on from how the head unit reacts to its illumination (ILL) wire:
 * it either lowers the screen brightness setting or switches Android to night mode.
 *
 * - Night mode only counts once it has been seen both on and off (some units are always in dark mode).
 * - Brightness: after "Teach headlights" in Settings, the two learned levels are used exactly. Before that,
 *   a big drop below the brightest level seen (to 60% or less) counts as lights on.
 */
final class HeadlightWatch {
    private final SharedPreferences sp;
    private int maxSeen;
    private boolean nightSeenOff, nightSeenOn;

    HeadlightWatch(Context c) {
        sp = c.getSharedPreferences("tacolink", Context.MODE_PRIVATE);
        maxSeen = sp.getInt("hl_max", -1);
        nightSeenOff = sp.getBoolean("hl_night_off", false);
        nightSeenOn = sp.getBoolean("hl_night_on", false);
    }

    static int brightness(Context c) {
        try { return Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1); }
        catch (RuntimeException e) { return -1; }
    }

    static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Current guess; call often (the Dash refresh does). */
    boolean on(Context c) {
        boolean night = night(c);
        if (night && !nightSeenOn) { nightSeenOn = true; sp.edit().putBoolean("hl_night_on", true).apply(); }
        if (!night && !nightSeenOff) { nightSeenOff = true; sp.edit().putBoolean("hl_night_off", true).apply(); }
        int b = brightness(c);
        if (b > maxSeen) { maxSeen = b; sp.edit().putInt("hl_max", b).apply(); }

        String mode = sp.getString("hl_mode", "");
        if ("night".equals(mode)) return night;
        if ("bright".equals(mode)) {
            int off = sp.getInt("hl_off", -1), lit = sp.getInt("hl_on", -1);
            return b >= 0 && Math.abs(b - lit) < Math.abs(b - off);
        }
        if (night && nightSeenOff) return true;
        return b >= 0 && maxSeen > 0 && b <= maxSeen * 0.6 && maxSeen - b >= 20;
    }

    /** One line for Settings: what TacoLink currently sees. */
    String readout(Context c) {
        boolean on = on(c);
        int b = brightness(c);
        String mode = sp.getString("hl_mode", "");
        return "Headlights: " + (on ? "ON" : "off") + "   (screen brightness " + (b < 0 ? "unknown" : b + "/255")
                + ", night mode " + (night(c) ? "on" : "off") + ")"
                + ("bright".equals(mode) ? "  · taught: follows the brightness" : "night".equals(mode) ? "  · taught: follows night mode" : "");
    }

    /** Snapshot taken with the lights off, then on. Returns a message for the driver. */
    String teach(int bOff, boolean nOff, int bOn, boolean nOn) {
        SharedPreferences.Editor e = sp.edit();
        String msg;
        if (bOff >= 0 && bOn >= 0 && Math.abs(bOff - bOn) >= 5) {
            e.putString("hl_mode", "bright").putInt("hl_off", bOff).putInt("hl_on", bOn);
            msg = "Got it. The screen brightness goes from " + bOff + " to " + bOn + " with the headlights on, so the truck picture will follow that.";
        } else if (nOff != nOn) {
            e.putString("hl_mode", "night");
            msg = "Got it. Your head unit switches to night mode with the headlights on, so the truck picture will follow that.";
        } else {
            e.putString("hl_mode", "");
            msg = "TacoLink couldn't see any change when the headlights came on. Your head unit may dim the screen in a way apps can't read. "
                    + "Check that its dimming setting (often \"Illumination\" or \"Dim with headlights\") is on, then try again.";
        }
        e.apply();
        return msg;
    }
}
