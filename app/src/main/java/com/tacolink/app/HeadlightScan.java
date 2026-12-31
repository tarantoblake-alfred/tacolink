package com.tacolink.app;

import android.app.UiModeManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds how this head unit reports its illumination (ILL) wire. Head units dim the screen in different ways:
 * Android's brightness setting, night mode, a vendor system property, a vendor setting, or the backlight driver.
 * A snapshot reads everything an app can see; comparing snapshots taken with the lights off, on, and off again
 * shows which value follows the headlights.
 *
 * Keys in a snapshot: "brightness", "brightness_float", "night", "nightmode", "sys:NAME", "glob:NAME", "sec:NAME",
 * "prop:NAME", "file:PATH".
 */
final class HeadlightScan {
    static final Uri SYSTEM = Uri.parse("content://settings/system");
    static final Uri GLOBAL = Uri.parse("content://settings/global");
    static final Uri SECURE = Uri.parse("content://settings/secure");

    /** Everything readable right now. Slow-ish (runs getprop): call off the main thread. */
    static Map<String, String> snapshot(Context c) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        ContentResolver cr = c.getContentResolver();
        try { m.put("brightness", String.valueOf(Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, -1))); } catch (Exception e) { }
        try { m.put("brightness_float", String.valueOf(Settings.System.getFloat(cr, "screen_brightness_float", -1f))); } catch (Exception e) { }
        try {
            int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            m.put("night", ui == Configuration.UI_MODE_NIGHT_YES ? "1" : "0");
        } catch (Exception e) { }
        try {
            UiModeManager um = (UiModeManager) c.getSystemService(Context.UI_MODE_SERVICE);
            if (um != null) m.put("nightmode", String.valueOf(um.getNightMode()));
        } catch (Exception e) { }
        String db = displayBrightness(c);
        if (db != null) m.put("disp:brightness", db);
        table(cr, SYSTEM, "sys:", m);
        table(cr, GLOBAL, "glob:", m);
        table(cr, SECURE, "sec:", m);
        props(m);
        files(m);
        return m;
    }

    private static void table(ContentResolver cr, Uri uri, String prefix, Map<String, String> m) {
        Cursor cur = null;
        try {
            cur = cr.query(uri, new String[]{"name", "value"}, null, null, null);
            if (cur == null) return;
            while (cur.moveToNext()) {
                String k = cur.getString(0), v = cur.getString(1);
                if (k != null) m.put(prefix + k, v == null ? "" : v);
            }
        } catch (Exception e) {
            m.put(prefix + "(unreadable)", e.getClass().getSimpleName());
        } finally {
            if (cur != null) try { cur.close(); } catch (Exception e) { }
        }
    }

    private static void props(Map<String, String> m) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"getprop"});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) {
                int a = line.indexOf("]: [");
                if (line.startsWith("[") && a > 1 && line.endsWith("]")) m.put("prop:" + line.substring(1, a), line.substring(a + 4, line.length() - 1));
            }
        } catch (Exception e) {
            m.put("prop:(unreadable)", e.getClass().getSimpleName());
        } finally {
            if (p != null) p.destroy();
        }
    }

    /** Backlight driver values, where the system lets apps read them. */
    private static void files(Map<String, String> m) {
        List<File> dirs = new ArrayList<File>();
        File bl = new File("/sys/class/backlight");
        File[] a = bl.listFiles();
        if (a != null) Collections.addAll(dirs, a);
        File leds = new File("/sys/class/leds");   // every LED: button backlights often show up here
        File[] b = leds.listFiles();
        if (b != null) Collections.addAll(dirs, b);
        for (File d : dirs) for (String name : new String[]{"brightness", "actual_brightness", "bl_power"}) {
            File f = new File(d, name);
            String v = readFile(f);
            if (v != null) m.put("file:" + f.getPath(), v);
        }
        File[] gpios = new File("/sys/class/gpio").listFiles();   // pins the system has opened up, if readable
        if (gpios != null) for (File g : gpios) {
            if (!g.getName().startsWith("gpio") || g.getName().startsWith("gpiochip")) continue;
            String v = readFile(new File(g, "value"));
            if (v != null) m.put("file:" + g.getPath() + "/value", v);
        }
    }

    static String readFile(File f) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] buf = new byte[64];
            int n = in.read(buf);
            return n > 0 ? new String(buf, 0, n).trim() : "";
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Exception e) { }
        }
    }

    /** Reads one key's current value (for following the learned signal); null if it can't be read. */
    static String read(Context c, String key) {
        ContentResolver cr = c.getContentResolver();
        try {
            if (key.equals("brightness")) return String.valueOf(Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, -1));
            if (key.equals("brightness_float")) return String.valueOf(Settings.System.getFloat(cr, "screen_brightness_float", -1f));
            if (key.equals("night")) {
                int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
                return ui == Configuration.UI_MODE_NIGHT_YES ? "1" : "0";
            }
            if (key.equals("nightmode")) {
                UiModeManager um = (UiModeManager) c.getSystemService(Context.UI_MODE_SERVICE);
                return um == null ? null : String.valueOf(um.getNightMode());
            }
            if (key.startsWith("sys:")) return one(cr, SYSTEM, key.substring(4));
            if (key.startsWith("glob:")) return one(cr, GLOBAL, key.substring(5));
            if (key.startsWith("sec:")) return one(cr, SECURE, key.substring(4));
            if (key.equals("disp:brightness")) return displayBrightness(c);
            if (key.startsWith("prop:")) return prop(key.substring(5));
            if (key.startsWith("file:")) return readFile(new File(key.substring(5)));
        } catch (Exception e) { }
        return null;
    }

    /**
     * One setting's value. Reads the whole table and picks the row: from Android 12 on, asking for a hidden or
     * vendor setting by name is refused for apps, but the table as a whole can still be read.
     */
    private static String one(ContentResolver cr, Uri table, String name) {
        Cursor cur = null;
        try {
            cur = cr.query(table, new String[]{"name", "value"}, null, null, null);
            if (cur == null) return null;
            while (cur.moveToNext()) {
                if (name.equals(cur.getString(0))) { String v = cur.getString(1); return v == null ? "" : v; }
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (cur != null) try { cur.close(); } catch (Exception e) { }
        }
        return null;
    }

    /** The screen's actual brightness from the display system, where the head unit allows it (hidden Android call). */
    static String displayBrightness(Context c) {
        try {
            Object dm = c.getSystemService(Context.DISPLAY_SERVICE);
            Method m = dm.getClass().getMethod("getBrightness", int.class);
            Object v = m.invoke(dm, 0);
            return v == null ? null : String.valueOf(Math.round(((Float) v) * 1000f) / 1000f);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method propGet;

    static String prop(String name) {
        try {
            if (propGet == null) propGet = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
            return (String) propGet.invoke(null, name);
        } catch (Throwable t) {
            Process p = null;
            try {
                p = Runtime.getRuntime().exec(new String[]{"getprop", name});
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String v = r.readLine();
                return v == null ? "" : v.trim();
            } catch (Exception e) {
                return null;
            } finally {
                if (p != null) p.destroy();
            }
        }
    }

    // ---- change notifications, for vendor settings that can't be read directly ----

    /** Records which settings announce a change while it's listening. */
    static final class Watcher {
        private final ContentResolver cr;
        final Set<String> changed = Collections.synchronizedSet(new LinkedHashSet<String>());
        private final List<ContentObserver> obs = new ArrayList<ContentObserver>();

        Watcher(Context c) { cr = c.getContentResolver(); }

        void start() {
            Handler h = new Handler(Looper.getMainLooper());
            for (final Uri u : new Uri[]{SYSTEM, GLOBAL, SECURE}) {
                ContentObserver o = new ContentObserver(h) {
                    @Override public void onChange(boolean self, Uri uri) {
                        if (uri == null) return;
                        String seg = uri.getLastPathSegment(), tbl = uri.getPathSegments().size() > 0 ? uri.getPathSegments().get(0) : "";
                        if (seg != null && !seg.equals(tbl)) changed.add((tbl.equals("global") ? "glob:" : tbl.equals("secure") ? "sec:" : "sys:") + seg);
                    }
                };
                try { cr.registerContentObserver(u, true, o); obs.add(o); } catch (Exception e) { }
            }
        }

        void stop() {
            for (ContentObserver o : obs) try { cr.unregisterContentObserver(o); } catch (Exception e) { }
            obs.clear();
        }
    }

}
