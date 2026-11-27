package com.tacolink.core.vehicle;

/**
 * Works out the current gear, whether the transfer case is in 4LO, and torque-converter slip from engine rpm
 * and true road speed. The 4LO decision only changes after the truck has stopped (Toyota requires a stop in
 * N to shift H4/L4), using only samples that match one range unambiguously.
 */
public class GearEstimator {
    private final TruckProfile p;
    private boolean low = false;
    private int lowVotes = 0, highVotes = 0;
    private boolean stoppedSinceDecision = true;

    public int gear = 0;
    public double slipRpm = Double.NaN;

    public GearEstimator(TruckProfile p) { this.p = p; }

    public boolean isLowRange() { return low; }

    public void update(double rpm, double trueKmh) {
        if (Double.isNaN(rpm) || Double.isNaN(trueKmh)) return;
        if (trueKmh < 2) {
            stoppedSinceDecision = true;
            lowVotes = 0;
            highVotes = 0;
            gear = 0;
            slipRpm = Double.NaN;
            return;
        }
        if (trueKmh < 8 || rpm < 400) { gear = 0; slipRpm = Double.NaN; return; }

        int bestHigh = bestGear(rpm, trueKmh, 1.0);
        int bestLow = bestGear(rpm, trueKmh, p.lowRange);
        double eHigh = err(rpm, trueKmh, bestHigh, 1.0);
        double eLow = err(rpm, trueKmh, bestLow, p.lowRange);

        if (stoppedSinceDecision) {
            // A sample is a vote only when one range fits well (<4%) and the other clearly doesn't (>8%).
            if (eHigh < 0.04 && eLow > 0.08) highVotes++;
            if (eLow < 0.04 && eHigh > 0.08) lowVotes++;
            if (trueKmh > 80) highVotes += 3; // 4LO tops out around 46 mph in 4th
            if (lowVotes >= 5 && lowVotes > highVotes * 2) { low = true; stoppedSinceDecision = false; }
            else if (highVotes >= 5 && highVotes > lowVotes * 2) { low = false; stoppedSinceDecision = false; }
        }
        double range = low ? p.lowRange : 1.0;
        int g = low ? bestLow : bestHigh;
        double e = err(rpm, trueKmh, g, range);
        if (e > 0.25) { gear = 0; slipRpm = Double.NaN; return; }
        gear = g;
        double lockedRpm = trueKmh * p.rpmPerKmh(p.gearRatios[g - 1] * range * p.axleRatio);
        slipRpm = rpm - lockedRpm;
    }

    /** Gear whose locked rpm is closest to (but allowing converter slip above) the measured rpm. */
    private int bestGear(double rpm, double kmh, double range) {
        int best = 1;
        double bestE = Double.MAX_VALUE;
        for (int g = 1; g <= p.gearRatios.length; g++) {
            double e = err(rpm, kmh, g, range);
            if (e < bestE) { bestE = e; best = g; }
        }
        return best;
    }

    private double err(double rpm, double kmh, int g, double range) {
        double locked = kmh * p.rpmPerKmh(p.gearRatios[g - 1] * range * p.axleRatio);
        double r = rpm / locked;
        // Converter slip makes rpm read high; treat up to 10% high as a smaller error than being low.
        return r >= 1 ? (r - 1) * 0.5 : (1 - r);
    }
}
