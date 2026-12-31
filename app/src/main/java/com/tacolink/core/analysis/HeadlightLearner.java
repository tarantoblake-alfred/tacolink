package com.tacolink.core.analysis;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Decides which head-unit value follows the headlights, from readings taken with the lights off, still off, on,
 * and off again. Plain Java so it can be tested off the truck. (The readings themselves come from the app.)
 */
public final class HeadlightLearner {
    private HeadlightLearner() { }

    /** True when number x is much nearer to a than to b (screen fades don't always land on the exact same level). */
    public static boolean closer(String x, String a, String b) {
        try {
            double vx = Double.parseDouble(x), va = Double.parseDouble(a), vb = Double.parseDouble(b);
            return Math.abs(vx - va) * 4 < Math.abs(vb - va);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** A few lines for the result screen: how much could be read, and what followed the lights. */
    public static String summary(Map<String, String> snap, List<Candidate> found, Set<String> notifyOnly) {
        int sys = 0, glob = 0, sec = 0, prop = 0, file = 0;
        boolean sysBlocked = false, propBlocked = false;
        for (String k : snap.keySet()) {
            if (k.equals("sys:(unreadable)")) sysBlocked = true;
            else if (k.equals("prop:(unreadable)")) propBlocked = true;
            else if (k.startsWith("sys:")) sys++;
            else if (k.startsWith("glob:")) glob++;
            else if (k.startsWith("sec:")) sec++;
            else if (k.startsWith("prop:")) prop++;
            else if (k.startsWith("file:")) file++;
        }
        StringBuilder sb = new StringBuilder("Checked: ")
                .append(sys + glob + sec).append(" settings").append(sysBlocked ? " (some blocked)" : "")
                .append(", ").append(prop).append(" system values").append(propBlocked ? " (blocked)" : "")
                .append(", ").append(file).append(" backlight readings")
                .append(snap.containsKey("disp:brightness") ? ", display brightness" : "").append(".");
        if (!found.isEmpty()) {
            sb.append("\nFollowed the lights:");
            for (int i = 0; i < found.size() && i < 4; i++) sb.append("\n• ").append(found.get(i));
        }
        if (!notifyOnly.isEmpty()) sb.append("\nAnnounced a change: ").append(notifyOnly);
        return sb.toString();
    }

    /** One value that followed the headlights. */
    public static final class Candidate {
        public final String key, off, on;
        public Candidate(String key, String off, String on) { this.key = key; this.off = off; this.on = on; }
        int rank() {
            if (key.startsWith("prop:")) return key.matches("(?i).*(ill|light|lamp|night|dim|head|backlight|lcd).*") ? 0 : 3;
            if (key.startsWith("sys:") || key.startsWith("glob:") || key.startsWith("sec:"))
                return key.matches("(?i).*(ill|light|lamp|night|dim|head).*") && !key.contains("brightness") ? 0 : 2;
            if (key.startsWith("file:")) return 1;
            return 2;   // brightness / night mode
        }
        public String toString() { return key + ":  " + shorten(off) + "  →  " + shorten(on); }
    }

    private static String shorten(String s) { return s == null ? "(none)" : s.length() > 30 ? s.substring(0, 30) + "…" : s; }

    /**
     * Values that changed when the lights went on (off1 → on) and came back when they went off again (on → off2),
     * leaving out anything that also changed while nothing was touched (noise1 vs off1).
     */
    /** As below, then keeps only values that showed "on" again when the lights went back on. */
    public static List<Candidate> compare(Map<String, String> noise, Map<String, String> off1, Map<String, String> on, Map<String, String> off2, Map<String, String> on2) {
        List<Candidate> out = new ArrayList<Candidate>();
        for (Candidate c : compare(noise, off1, on, off2)) {
            String v = on2.get(c.key);
            if (v != null && (v.equals(c.on) || closer(v, c.on, c.off))) out.add(c);
        }
        return out;
    }

    public static List<Candidate> compare(Map<String, String> noise, Map<String, String> off1, Map<String, String> on, Map<String, String> off2) {
        List<Candidate> out = new ArrayList<Candidate>();
        for (Map.Entry<String, String> e : on.entrySet()) {
            String k = e.getKey(), vOn = e.getValue();
            String v1 = off1.get(k), v2 = off2.get(k), vn = noise.get(k);
            if (v1 == null || v2 == null || vOn == null) continue;
            if (vn != null && !vn.equals(v1)) continue;           // changes by itself
            if (vOn.equals(v1)) continue;                          // didn't follow the lights on
            if (!v2.equals(v1) && !closer(v2, v1, vOn)) continue;  // didn't come back when the lights went off
            if (k.contains("(unreadable)")) continue;
            out.add(new Candidate(k, v1, vOn));
        }
        Collections.sort(out, new Comparator<Candidate>() {
            public int compare(Candidate a, Candidate b) { return a.rank() - b.rank(); }
        });
        return out;
    }
    /** Whether a reading means the lights are on, given the learned off and on readings. */
    public static boolean matchesOn(String v, String off, String on, boolean previous) {
        if (v.equals(on)) return true;
        if (v.equals(off)) return false;
        try {   // numbers: whichever learned level it's closer to
            double x = Double.parseDouble(v), a = Double.parseDouble(off), b = Double.parseDouble(on);
            return Math.abs(x - b) < Math.abs(x - a);
        } catch (NumberFormatException e) {
            return previous;
        }
    }

    /** Between sunset and sunrise at the given place (NOAA approximation), with ~10 minutes' margin. */
    public static boolean dark(Calendar cal, double latDeg, double lonDeg) {
        int doy = cal.get(Calendar.DAY_OF_YEAR);
        double g = 2 * Math.PI / 365.0 * (doy - 1);
        double eq = 229.18 * (0.000075 + 0.001868 * Math.cos(g) - 0.032077 * Math.sin(g) - 0.014615 * Math.cos(2 * g) - 0.040849 * Math.sin(2 * g));
        double decl = 0.006918 - 0.399912 * Math.cos(g) + 0.070257 * Math.sin(g) - 0.006758 * Math.cos(2 * g)
                + 0.000907 * Math.sin(2 * g) - 0.002697 * Math.cos(3 * g) + 0.00148 * Math.sin(3 * g);
        double lat = Math.toRadians(latDeg);
        double ha = Math.toDegrees(Math.acos(Math.cos(Math.toRadians(90.833)) / (Math.cos(lat) * Math.cos(decl)) - Math.tan(lat) * Math.tan(decl)));
        double offMin = cal.getTimeZone().getOffset(cal.getTimeInMillis()) / 60000.0;
        double rise = 720 - 4 * (lonDeg + ha) - eq + offMin, set = 720 - 4 * (lonDeg - ha) - eq + offMin;
        double now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        return now < rise + 10 || now > set - 10;
    }
}
