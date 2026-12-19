package com.tacolink.core.analysis;

/**
 * Cold-start advice. The 2009 Tacoma doesn't report outside temperature, but after the truck has sat a while the
 * intake air and the coolant both settle to the outside temperature, so a "cold soak" start tells us how cold it is.
 * If the engine is still warm from an earlier drive, nothing is said.
 */
public class ColdStart {
    private long startMs = -1;
    private boolean evaluated;
    private boolean watchWarmUp;
    /** Outside temperature (°F) worked out at the last cold start, or NaN. */
    public volatile double lastOutsideF = Double.NaN;

    public synchronized void onEngineStart(long now) {
        startMs = now; evaluated = false; watchWarmUp = false;
    }

    /**
     * Called every cycle after a start. Returns something to say, or null.
     * @param iatC intake air °C, ectC coolant °C (NaN if not read yet)
     */
    public synchronized String update(double iatC, double ectC, long now) {
        if (startMs < 0) return null;
        if (!evaluated) {
            if (Double.isNaN(iatC) || Double.isNaN(ectC)) {
                if (now - startMs > 30000) evaluated = true;   // never got the readings; give up quietly
                return null;
            }
            evaluated = true;
            if (Math.abs(ectC - iatC) > 8) return null;         // engine still warm from before: not a cold start
            double f = iatC * 9 / 5 + 32;
            lastOutsideF = f;
            return advice(f);
        }
        if (watchWarmUp && !Double.isNaN(ectC) && ectC >= 71) {   // 160 °F
            watchWarmUp = false;
            return "The engine is warmed up. Normal driving is fine now.";
        }
        return null;
    }

    String advice(double f) {
        long t = Math.round(f);
        if (f <= 10) {
            watchWarmUp = true;
            return "It's " + t + " degrees out. Let it idle about a minute, then drive gently, under 3,000 R P M, "
                    + "until it warms up. I'll tell you when it's ready.";
        }
        if (f <= 32) {
            watchWarmUp = true;
            return "It's " + t + " degrees out. Give it 30 seconds, then take it easy until the engine warms up. "
                    + "I'll let you know when it's ready.";
        }
        if (f <= 45) return "It's " + t + " degrees out. Fine to drive off, just keep it gentle for the first few minutes.";
        return null;
    }
}
