package com.tacolink.core.analysis;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Learns what "normal" looks like for this truck: running mean and variance for named quantities measured under
 * comparable conditions (e.g. "LTFT bank 1 at warm idle"). Early samples count fully; later ones are blended
 * with a slow exponential average so the baseline follows gradual change (seasons, new parts) but a sudden
 * drift stands out.
 */
public class Baseline {
    public static final class Stat {
        public long n;
        public double mean, var;
        public double sd() { return Math.sqrt(Math.max(var, 0)); }
    }

    private final Map<String, Stat> stats = new HashMap<String, Stat>();
    /** Minimum number of samples before a baseline is trusted. */
    public static final int MIN_SAMPLES = 1200;   // ~20 minutes of samples at 1 Hz under that condition
    private static final double MIN_ALPHA = 0.0005; // later samples blend in over ~30 minutes

    public synchronized void add(String key, double x) {
        if (Double.isNaN(x)) return;
        Stat s = stats.get(key);
        if (s == null) { s = new Stat(); stats.put(key, s); }
        s.n++;
        double a = Math.max(1.0 / s.n, MIN_ALPHA);
        double d = x - s.mean;
        s.mean += a * d;
        s.var = (1 - a) * (s.var + a * d * d);
    }

    public synchronized Stat get(String key) { return stats.get(key); }

    public synchronized boolean ready(String key) {
        Stat s = stats.get(key);
        return s != null && s.n >= MIN_SAMPLES;
    }

    /** Standard deviations away from normal; NaN if not learned yet. */
    public synchronized double z(String key, double x) {
        Stat s = stats.get(key);
        if (s == null || s.n < MIN_SAMPLES) return Double.NaN;
        return (x - s.mean) / Math.max(s.sd(), 1e-6);
    }

    public synchronized String serialize() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Stat> e : stats.entrySet()) {
            Stat s = e.getValue();
            sb.append(e.getKey()).append('=').append(s.n).append(',')
              .append(String.format(Locale.US, "%.6g", s.mean)).append(',')
              .append(String.format(Locale.US, "%.6g", s.var)).append(';');
        }
        return sb.toString();
    }

    public synchronized void load(String text) {
        stats.clear();
        if (text == null) return;
        for (String part : text.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String[] v = part.substring(eq + 1).split(",");
            if (v.length != 3) continue;
            try {
                Stat s = new Stat();
                s.n = Long.parseLong(v[0]);
                s.mean = Double.parseDouble(v[1]);
                s.var = Double.parseDouble(v[2]);
                stats.put(part.substring(0, eq), s);
            } catch (NumberFormatException ignored) { }
        }
    }

    public synchronized Map<String, Stat> all() { return new HashMap<String, Stat>(stats); }
}
