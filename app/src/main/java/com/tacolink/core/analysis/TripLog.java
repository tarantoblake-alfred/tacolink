package com.tacolink.core.analysis;

import com.tacolink.core.vehicle.LiveData;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.Units;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Drive log: one record per drive (engine start to engine off), with a short spoken summary at the end.
 * A drive ends when the engine reads stopped for 3 seconds, or when data stops coming for 15 seconds.
 */
public class TripLog {
    public static final class Trip {
        public long startMs, endMs;
        public double startOdo, miles, gallons, sec, idleSec;
        public double maxMph, maxEctC = Double.NaN, maxAtfC = Double.NaN, outsideF = Double.NaN;
        public int hardStops;
        public final List<String> issues = new ArrayList<String>();

        public double mpg() { return gallons > 0.05 ? miles / gallons : Double.NaN; }
        public double minutes() { return sec / 60.0; }

        /** One line per trip, fields separated by '|', issues by ';'. */
        public String serialize() {
            StringBuilder iss = new StringBuilder();
            for (String s : issues) { if (iss.length() > 0) iss.append(';'); iss.append(s.replace('|', '/').replace(';', ',')); }
            return String.format(Locale.US, "%d|%d|%.1f|%.3f|%.4f|%.0f|%.0f|%.1f|%s|%s|%s|%d|%s",
                    startMs, endMs, startOdo, miles, gallons, sec, idleSec, maxMph,
                    num(maxEctC), num(maxAtfC), num(outsideF), hardStops, iss.toString());
        }

        public static Trip parse(String line) {
            String[] p = line.split("\\|", -1);
            if (p.length < 13) return null;
            try {
                Trip t = new Trip();
                t.startMs = Long.parseLong(p[0]); t.endMs = Long.parseLong(p[1]);
                t.startOdo = Double.parseDouble(p[2]); t.miles = Double.parseDouble(p[3]); t.gallons = Double.parseDouble(p[4]);
                t.sec = Double.parseDouble(p[5]); t.idleSec = Double.parseDouble(p[6]); t.maxMph = Double.parseDouble(p[7]);
                t.maxEctC = Double.parseDouble(p[8]); t.maxAtfC = Double.parseDouble(p[9]); t.outsideF = Double.parseDouble(p[10]);
                t.hardStops = Integer.parseInt(p[11]);
                if (p[12].length() > 0) for (String s : p[12].split(";")) t.issues.add(s);
                return t;
            } catch (NumberFormatException e) { return null; }
        }

        private static String num(double v) { return Double.isNaN(v) ? "NaN" : String.format(Locale.US, "%.1f", v); }
    }

    private Trip cur;
    private long lastRunningMs;

    public Trip current() { return cur; }

    /**
     * Feed every cycle. Returns the finished trip when a drive ends (even very short ones; the caller decides what
     * to keep), otherwise null.
     * @param running engine running (rpm > 400); rpmKnown whether rpm was read recently at all
     */
    public synchronized Trip update(LiveData d, long now, double dt, boolean running, boolean rpmKnown, double odometer) {
        if (cur == null) {
            if (!running) return null;
            cur = new Trip();
            cur.startMs = now; cur.startOdo = odometer;
            lastRunningMs = now;
        }
        if (running && now - lastRunningMs > 60000) {
            // Data stopped for over a minute (unit was off or disconnected): close the old drive, start a new one.
            Trip old = finish(lastRunningMs);
            cur = new Trip();
            cur.startMs = now; cur.startOdo = odometer;
            lastRunningMs = now;
            return old;
        }
        if (running) {
            lastRunningMs = now;
            double kmh = d.get(Sig.SPEED, now, 3000);
            double mph = Double.isNaN(kmh) ? 0 : Units.kmhToMph(kmh);
            if (dt > 0 && dt < 5) {
                cur.sec += dt;
                cur.miles += mph * dt / 3600.0;
                double gph = d.get(Sig.FUEL_RATE, now, 3000);
                if (!Double.isNaN(gph)) cur.gallons += gph * dt / 3600.0;
                if (mph < 1) cur.idleSec += dt;
            }
            cur.maxMph = Math.max(cur.maxMph, mph);
            cur.maxEctC = max(cur.maxEctC, d.get(Sig.ECT, now, 5000));
            cur.maxAtfC = max(cur.maxAtfC, d.get(Sig.ATF_PAN, now, 10000));
            return null;
        }
        long gap = now - lastRunningMs;
        if ((rpmKnown && gap >= 3000) || gap >= 15000) return finish(lastRunningMs);
        return null;
    }

    /** Ends the current drive now (disconnect). */
    public synchronized Trip finish(long endMs) {
        Trip t = cur;
        cur = null;
        if (t != null) t.endMs = endMs;
        return t;
    }

    public synchronized void noteIssue(String title) {
        if (cur != null && !cur.issues.contains(title)) cur.issues.add(title);
    }

    public synchronized void noteHardStops(int n) { if (cur != null) cur.hardStops = n; }
    public synchronized void noteOutside(double f) { if (cur != null) cur.outsideF = f; }

    /** The sentence spoken at the end of a drive. dueService may be null. */
    public static String summary(Trip t, String dueService) {
        StringBuilder sb = new StringBuilder();
        long mi = Math.round(t.miles), min = Math.round(t.minutes());
        sb.append("That drive was ").append(t.miles < 9.5 ? String.format(Locale.US, "%.1f", t.miles) : String.valueOf(mi))
          .append(mi == 1 ? " mile" : " miles").append(" in ").append(min).append(min == 1 ? " minute" : " minutes");
        double mpg = t.mpg();
        if (!Double.isNaN(mpg) && t.miles >= 2) sb.append(String.format(Locale.US, ", at %.1f miles per gallon", mpg));
        sb.append(". ");
        if (t.issues.isEmpty()) sb.append("No issues.");
        else if (t.issues.size() == 1) sb.append("One thing came up: ").append(t.issues.get(0)).append(".");
        else sb.append(t.issues.size()).append(" things came up. They're on the Health page.");
        if (dueService != null) sb.append(" Also, ").append(dueService).append(" is due.");
        return sb.toString();
    }

    private static double max(double a, double b) {
        if (Double.isNaN(b)) return a;
        return Double.isNaN(a) ? b : Math.max(a, b);
    }
}
