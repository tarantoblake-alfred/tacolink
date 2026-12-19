package com.tacolink.core.vehicle;

import java.util.HashMap;
import java.util.Map;

/** Thread-safe latest value + timestamp for every signal. */
public class LiveData {
    private final Map<String, Double> values = new HashMap<String, Double>();
    private final Map<String, Long> times = new HashMap<String, Long>();

    public synchronized void put(String sig, double v, long timeMs) {
        if (Double.isNaN(v)) return;
        values.put(sig, v);
        times.put(sig, timeMs);
    }

    /** Latest value, or NaN if never seen or older than maxAgeMs. */
    public synchronized double get(String sig, long nowMs, long maxAgeMs) {
        Double v = values.get(sig);
        if (v == null) return Double.NaN;
        Long t = times.get(sig);
        if (t == null || nowMs - t > maxAgeMs) return Double.NaN;
        return v;
    }

    /** Latest value regardless of age, or NaN. */
    public synchronized double get(String sig) {
        Double v = values.get(sig);
        return v == null ? Double.NaN : v;
    }

    public synchronized boolean has(String sig) { return values.containsKey(sig); }

    /** When this signal was last updated (ms), or -1. */
    public synchronized long time(String sig) { Long t = times.get(sig); return t == null ? -1 : t; }

    public synchronized Map<String, Double> snapshot() { return new HashMap<String, Double>(values); }

    public synchronized void clear() { values.clear(); times.clear(); }
}
