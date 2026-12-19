package com.tacolink.core.analysis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Brake and wheel-bearing watch, from the ABS module (7B0). Requests per the OBDb community scans of 2nd-gen Tacomas:
 *   21 03 -> four wheel speeds (FR, FL, RR, RL), one byte each
 *   21 1F -> bit 0 brake pedal (stop light switch), bit 1 parking brake
 *   21 1D -> bit 1 brake fluid reservoir warning switch
 * For 2009 these are marked unverified, so nothing here trusts a reading until it has behaved sensibly:
 * wheel speeds must track the speedometer, the pedal must be on during hard stops, and the switches must have
 * been seen both ways before a change is believed.
 *
 * What it watches:
 *  - a wheel whose speed signal is unsteady or drops out (worn wheel bearing, ABS sensor, tone ring, wiring)
 *  - a wheel turning faster/slower than it normally does (low tire, mismatched tire)
 *  - ABS kicking in on gentle stops (mud on a sensor, damaged tone ring)
 *  - brake fluid low, parking brake left on while driving
 *  - hard stops (counted for the drive log)
 */
public class BrakeWheelWatch {
    public static final String[] WHEEL = {"front right", "front left", "rear right", "rear left"};

    // ---- wheel-speed verification (raw counts vs speedometer) ----
    private double kSum, kSq;
    private int kN;
    public volatile boolean wheelsVerified = false;
    public volatile boolean wheelsRejected = false;

    // ---- learned per-wheel offsets (persisted): how much faster/slower each wheel normally turns vs the average ----
    public final double[] base = new double[4];
    public double baseSamples = 0;
    private static final double LEARN_SAMPLES = 1800;    // ~30 minutes of steady driving

    // ---- this drive ----
    private final double[] relSum = new double[4];
    private final double[] relEma = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    private final double[] jitter = new double[4];
    private final int[] dropouts = new int[4];
    private final boolean[] wasZero = new boolean[4];
    private int steadyN;
    private int gentleAbs, absEvents;
    private long lastAbsMs;
    public int hardStops;
    private boolean inHardStop;

    // ---- brake pedal / parking brake / fluid ----
    private int pedalAgree, pedalChecks;
    public volatile boolean pedalTrusted = false;
    public volatile boolean pedal = false;
    private boolean parkSeenOffMoving;
    private long parkOnSinceMs = -1;
    private long fluidFirstSeenMs = -1, fluidSeenOffMs = -1, fluidLowSinceMs = -1;

    private final List<Finding> raised = new ArrayList<Finding>();
    private final List<String> resolved = new ArrayList<String>();

    /** Findings raised / ids cleared since the last call; the engine passes them to the health monitor. */
    public synchronized List<Finding> takeRaised() { List<Finding> l = new ArrayList<Finding>(raised); raised.clear(); return l; }
    public synchronized List<String> takeResolved() { List<String> l = new ArrayList<String>(resolved); resolved.clear(); return l; }

    /** Start of a drive: per-drive counters reset. */
    public synchronized void newDrive() {
        Arrays.fill(relSum, 0); Arrays.fill(relEma, Double.NaN); Arrays.fill(jitter, 0); Arrays.fill(dropouts, 0); Arrays.fill(wasZero, false);
        steadyN = 0; gentleAbs = 0; absEvents = 0; hardStops = 0; inHardStop = false;
    }

    /**
     * Speedometer-based motion, every cycle (works even without the ABS data): counts hard stops.
     * @param accel m/s², negative when slowing
     */
    public synchronized void onMotion(double kmh, double accel, long now) {
        if (Double.isNaN(accel)) return;
        boolean hard = accel < -3.5 && kmh > 8;            // about 0.36 g
        if (hard && !inHardStop) hardStops++;
        inHardStop = hard || (inHardStop && accel < -1.5);
        // Pedal validation: a hard stop means the pedal is pressed.
        if (accel < -2.5 && kmh > 10) {
            pedalChecks++;
            if (pedal) pedalAgree++;
            if (pedalChecks >= 3) pedalTrusted = pedalAgree >= 0.8 * pedalChecks;
        }
    }

    /** Raw wheel bytes from 21 03, with the speedometer (km/h, ECU's own figure) and acceleration. */
    public synchronized void onWheels(int[] raw, double obdKmh, double accel, long now) {
        if (raw == null || raw.length < 4 || Double.isNaN(obdKmh) || wheelsRejected) return;
        double mean = (raw[0] + raw[1] + raw[2] + raw[3]) / 4.0;

        // 1. Verify the bytes really are wheel speeds: their average must follow the speedometer at a steady ratio.
        if (!wheelsVerified && obdKmh > 30 && mean > 0) {
            double k = mean / obdKmh;
            kSum += k; kSq += k * k; kN++;
            if (kN >= 30) {
                double avg = kSum / kN, sd = Math.sqrt(Math.max(0, kSq / kN - avg * avg));
                if (avg > 0.3 && avg < 3 && sd / avg < 0.08) wheelsVerified = true;
                else if (kN >= 150) wheelsRejected = true;
            }
        }
        if (!wheelsVerified) return;

        // 2. Dropouts: one wheel reads zero while the truck is clearly moving.
        if (obdKmh > 25) {
            for (int i = 0; i < 4; i++) {
                boolean zero = raw[i] == 0 && mean > 6;
                if (zero && !wasZero[i]) dropouts[i]++;
                wasZero[i] = zero;
            }
            for (int i = 0; i < 4; i++) {
                if (dropouts[i] >= 3) raiseUnsteady(i, true, now);
            }
        }

        // 3. ABS activity: while slowing, one wheel far slower than the rest means it was starting to lock.
        if (!Double.isNaN(accel) && accel < -1.2 && obdKmh > 15 && mean > 0) {
            for (int i = 0; i < 4; i++) {
                if (raw[i] > 0 && raw[i] < mean * 0.82 && now - lastAbsMs > 3000) {
                    lastAbsMs = now; absEvents++;
                    if (accel > -3.0) gentleAbs++;
                }
            }
            if (gentleAbs >= 3) {
                Finding f = new Finding("abs_gentle", Finding.Severity.WATCH, "ABS kicking in on gentle stops")
                        .detail("A wheel slowed much faster than the others " + gentleAbs + " times during light braking this drive. "
                                + "That's usually something fooling the wheel speed sensor rather than real wheel lock.")
                        .cause("Mud, ice or debris on a wheel speed sensor or tone ring (common after trails or water)",
                                "Damaged or loose ABS sensor or wiring", "Worn wheel bearing letting the hub move",
                                "Very worn or mismatched tires")
                        .step("Rinse the wheel speed sensors and the hubs behind each wheel",
                                "Check the sensor wires along the knuckles and frame for damage or rubbing",
                                "If it keeps happening on clean, dry roads, have the wheel bearings and sensors checked")
                        .drive(Finding.Drive.GENTLE).parts("ABS wheel speed sensor").say("The anti-lock brakes are kicking in on gentle stops. A wheel sensor may be dirty or damaged.");
                raised.add(f);
                gentleAbs = Integer.MIN_VALUE / 2;   // once per drive
            }
        }

        // 4. Steady driving only: compare each wheel with the average.
        if (obdKmh < 40 || mean <= 0 || Double.isNaN(accel) || Math.abs(accel) > 0.5 || pedal) return;
        steadyN++;
        double[] rel = new double[4];
        for (int i = 0; i < 4; i++) rel[i] = raw[i] / mean - 1;
        for (int i = 0; i < 4; i++) {
            relSum[i] += rel[i];
            if (Double.isNaN(relEma[i])) relEma[i] = rel[i];
            double dev = Math.abs(rel[i] - relEma[i]);
            relEma[i] += (rel[i] - relEma[i]) * 0.05;
            jitter[i] += (dev - jitter[i]) * 0.02;
        }
        // Learn what's normal for this truck (tire wear and sizes differ slightly).
        if (baseSamples < LEARN_SAMPLES) {
            double w = 1.0 / (baseSamples + 1);
            for (int i = 0; i < 4; i++) base[i] += (rel[i] - base[i]) * w;
            baseSamples++;
        }
        if (steadyN < 120) return;

        // Unsteady signal on one wheel compared with the other three.
        for (int i = 0; i < 4; i++) {
            double[] others = new double[3];
            int k = 0;
            for (int j = 0; j < 4; j++) if (j != i) others[k++] = jitter[j];
            Arrays.sort(others);
            if (jitter[i] > Math.max(0.02, others[1] * 2.5)) raiseUnsteady(i, false, now);
        }

        // Offset from this wheel's normal (needs the learned baseline and 5 minutes of steady driving).
        if (baseSamples >= LEARN_SAMPLES && steadyN >= 300) {
            for (int i = 0; i < 4; i++) {
                double change = relSum[i] / steadyN - base[i];
                String id = "wheel_offset_" + i;
                if (Math.abs(change) > 0.015) {
                    String pct = String.format(Locale.US, "%.1f%%", Math.abs(change) * 100);
                    boolean faster = change > 0;
                    Finding f = new Finding(id, Finding.Severity.WATCH,
                            cap(WHEEL[i]) + " tire turning " + (faster ? "faster" : "slower") + " than normal")
                            .detail("The " + WHEEL[i] + " wheel is turning " + pct + " " + (faster ? "faster" : "slower")
                                    + " than it normally does compared with the others. "
                                    + (faster ? "A tire that's low on air is smaller, so it spins faster." : "That tire is acting bigger than usual."))
                            .cause(faster ? "Low tire pressure (most likely)" : "Other tires low, or this one over-inflated",
                                    "A different size or much less worn tire on that corner (e.g. the spare)")
                            .step("Check all four tire pressures cold", "Look the " + WHEEL[i] + " tire over for a nail or damage")
                            .drive(Finding.Drive.GENTLE).say("The " + WHEEL[i] + " tire is turning " + (faster ? "faster" : "slower")
                                    + " than normal. Please check its pressure.");
                    raised.add(f);
                } else if (steadyN >= 600) {
                    resolved.add(id);
                }
            }
        }
    }

    private void raiseUnsteady(int i, boolean dropout, long now) {
        Finding f = new Finding("wheel_unsteady_" + i, dropout ? Finding.Severity.WARNING : Finding.Severity.WATCH,
                cap(WHEEL[i]) + " wheel speed signal " + (dropout ? "dropping out" : "unsteady"))
                .detail(dropout
                        ? "The " + WHEEL[i] + " wheel speed reading dropped to zero " + dropouts[i] + " times while driving. The ABS and stability control rely on it."
                        : "The " + WHEEL[i] + " wheel speed reading is jumping around much more than the other three at steady speed.")
                .cause("Worn wheel bearing (play lets the sensor gap change; often hums or growls with speed)",
                        "Dirty, damaged or loose ABS wheel speed sensor", "Cracked or packed-with-mud tone ring",
                        "Damaged sensor wiring (common near suspension on lifted trucks)")
                .step("Jack that wheel up and check for play by rocking the tire top-to-bottom",
                        "Listen for a hum or growl that changes when you swerve gently",
                        "Clean the sensor and check its wiring along the knuckle and frame")
                .drive(dropout ? Finding.Drive.LIMIT : Finding.Drive.GENTLE)
                .parts(i < 2 ? "front wheel hub bearing / ABS sensor" : "rear axle bearing / ABS sensor")
                .say("The " + WHEEL[i] + " wheel speed signal is " + (dropout ? "dropping out" : "unsteady")
                        + ". It could be a wheel bearing or the A B S sensor.");
        raised.add(f);
    }

    /** 21 1F: brake pedal and parking brake bits. */
    public synchronized void onBrakeSwitches(boolean pedalOn, boolean parkOn, double kmh, long now) {
        pedal = pedalOn;
        if (Double.isNaN(kmh)) return;
        if (!parkOn && kmh > 10) parkSeenOffMoving = true;
        if (parkOn && kmh > 20 && parkSeenOffMoving) {
            if (parkOnSinceMs < 0) parkOnSinceMs = now;
            if (now - parkOnSinceMs > 8000) {
                raised.add(new Finding("parking_brake", Finding.Severity.WARNING, "Parking brake on while driving")
                        .detail("The ABS module reports the parking brake applied at " + Math.round(kmh * 0.621) + " mph.")
                        .cause("Parking brake lever/pedal not fully released", "Parking brake switch stuck or misadjusted")
                        .step("Release the parking brake fully", "If it's already released, have the switch and rear brake adjustment checked")
                        .drive(Finding.Drive.STOP).say("The parking brake appears to be on."));
                parkOnSinceMs = Long.MAX_VALUE / 2;   // once until it goes off again
            }
        } else if (!parkOn) {
            if (parkOnSinceMs >= 0) resolved.add("parking_brake");
            parkOnSinceMs = -1;
        }
    }

    /** 21 1D: brake fluid reservoir warning switch. */
    public synchronized void onReservoir(boolean low, long now) {
        if (fluidFirstSeenMs < 0) fluidFirstSeenMs = now;
        if (!low) {
            if (fluidSeenOffMs < 0) fluidSeenOffMs = now;
            if (fluidLowSinceMs >= 0) resolved.add("brake_fluid");
            fluidLowSinceMs = -1;
            return;
        }
        if (fluidLowSinceMs < 0) fluidLowSinceMs = now;
        boolean wasOkBefore = fluidSeenOffMs >= 0 && fluidLowSinceMs - fluidSeenOffMs > 120000;
        boolean lowAllAlong = fluidSeenOffMs < 0 && now - fluidFirstSeenMs > 300000;
        if ((wasOkBefore && now - fluidLowSinceMs > 30000) || lowAllAlong) {
            raised.add(new Finding("brake_fluid", wasOkBefore ? Finding.Severity.WARNING : Finding.Severity.WATCH, "Brake fluid low")
                    .detail("The brake fluid reservoir switch reports a low level" + (wasOkBefore ? "." : " (it has read low since connecting, so confirm by looking)."))
                    .cause("Worn brake pads (the level drops as pads wear)", "A leak at a caliper, wheel cylinder, line or the master cylinder")
                    .step("Check the reservoir level against MIN/MAX with the truck level", "Look inside each wheel and along the lines for wet spots",
                            "If the pads are worn, replace them rather than just topping up")
                    .drive(Finding.Drive.LIMIT).manual("Owner's Manual: Brake fluid").parts("DOT 3 brake fluid")
                    .say("The brake fluid looks low. Please check it before driving far."));
            fluidLowSinceMs = Long.MAX_VALUE / 4;
        }
    }

    // ---- persistence of the learned wheel offsets ----
    public synchronized String save() {
        return String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f,%.0f,%d", base[0], base[1], base[2], base[3], baseSamples, wheelsVerified ? 1 : 0);
    }

    public synchronized void load(String s) {
        if (s == null || s.length() == 0) return;
        String[] p = s.split(",");
        if (p.length < 6) return;
        try {
            for (int i = 0; i < 4; i++) base[i] = Double.parseDouble(p[i]);
            baseSamples = Double.parseDouble(p[4]);
            wheelsVerified = "1".equals(p[5].trim());
        } catch (NumberFormatException e) { }
    }

    private static String cap(String s) { return Character.toUpperCase(s.charAt(0)) + s.substring(1); }
}
