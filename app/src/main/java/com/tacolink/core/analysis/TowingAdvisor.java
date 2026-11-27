package com.tacolink.core.analysis;

import com.tacolink.core.vehicle.LiveData;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.TruckProfile;
import com.tacolink.core.vehicle.Units;

import java.util.Locale;

/**
 * Towing mode: watches transmission and coolant temperature, engine load, grade and gear behavior and suggests
 * what to do. Built around the Owner's Manual towing guidance (p. 205-217): don't tow in D (use 4 or lower so
 * the transmission doesn't hunt), turn off the A/C if coolant climbs on grades, keep tongue weight 9-11%.
 */
public class TowingAdvisor {
    public static final class Advice {
        public final String text;
        public final String spoken;
        public final int level; // 0 info, 1 caution, 2 warning
        Advice(String text, String spoken, int level) { this.text = text; this.spoken = spoken; this.level = level; }
    }

    private final TruckProfile profile;
    private int lastGear = 0;
    private int shiftsInWindow = 0;
    private long windowStartMs = 0;
    private double prevAtf = Double.NaN;
    private long prevAtfMs = 0;
    public double atfRisePerMin = Double.NaN;
    private long highLoadSinceMs = 0;
    private Advice current;
    private String lastSpokenKey = "";
    private long lastSpokenMs = 0;

    public TowingAdvisor(TruckProfile p) { this.profile = p; }

    public Advice current() { return current; }

    /** @return advice that should be spoken now (new or important), or null. */
    public Advice update(LiveData d, long now) {
        double atf = d.get(Sig.ATF_PAN, now, 10000);
        double ect = d.get(Sig.ECT, now, 10000);
        double load = d.get(Sig.LOAD, now, 5000);
        double speed = d.get(Sig.SPEED, now, 5000);
        double grade = d.get(Sig.GRADE, now, 10000);
        int gear = (int) nz(d.get(Sig.GEAR, now, 5000));
        double slip = d.get(Sig.TCC_SLIP, now, 5000);

        // Gear hunting: count gear changes in a 60 s window at road speed
        if (windowStartMs == 0 || now - windowStartMs > 60000) { windowStartMs = now; shiftsInWindow = 0; }
        if (gear > 0 && lastGear > 0 && gear != lastGear && !Double.isNaN(speed) && speed > 50) shiftsInWindow++;
        if (gear > 0) lastGear = gear;

        if (!Double.isNaN(atf)) {
            if (!Double.isNaN(prevAtf) && now - prevAtfMs >= 30000) {
                atfRisePerMin = (atf - prevAtf) / ((now - prevAtfMs) / 60000.0);
                prevAtf = atf; prevAtfMs = now;
            } else if (Double.isNaN(prevAtf)) { prevAtf = atf; prevAtfMs = now; }
        }
        boolean highLoad = !Double.isNaN(load) && load > 75;
        highLoadSinceMs = highLoad ? (highLoadSinceMs == 0 ? now : highLoadSinceMs) : 0;

        Advice a = null;
        if (!Double.isNaN(atf) && atf >= 116) {
            a = new Advice("ATF " + Units.tempF(atf) + ": pull over and idle in Park a few minutes to cool it.",
                    "Transmission is at " + Math.round(Units.cToF(atf)) + " degrees. Pull over and let it cool in park.", 2);
        } else if (!Double.isNaN(ect) && ect >= 105) {
            a = new Advice("Coolant " + Units.tempF(ect) + ": turn off the A/C, ease off, use a lower gear.",
                    "Coolant is climbing. Turn off the A C and ease off.", 2);
        } else if (!Double.isNaN(atf) && atf >= 104 && !Double.isNaN(atfRisePerMin) && atfRisePerMin > 0.5) {
            a = new Advice(String.format(Locale.US, "ATF %s and rising %.0f°F/min: shift to 3 or slow down so the converter locks.",
                    Units.tempF(atf), atfRisePerMin * 1.8),
                    "Transmission temperature is " + Math.round(Units.cToF(atf)) + " and climbing. Consider a lower gear.", 1);
        } else if (shiftsInWindow >= 4) {
            a = new Advice("Transmission is hunting between gears: select 4 (or 3 on steep grades) to hold a gear.",
                    "The transmission is hunting. Shift to 4 to hold the gear.", 1);
        } else if (gear == 5 && highLoadSinceMs != 0 && now - highLoadSinceMs > 8000) {
            a = new Advice("Heavy load in 5th: select 4. Toyota says not to tow in D.",
                    "Heavy load in fifth. Shift to 4.", 1);
        } else if (!Double.isNaN(grade) && grade < -4 && !Double.isNaN(speed) && speed > 30) {
            a = new Advice(String.format(Locale.US, "Downhill %.0f%%: use 3 or 2 for engine braking instead of riding the brakes.", -grade),
                    "Long downhill. Use 3 or 2 for engine braking.", 0);
        } else if (!Double.isNaN(slip) && slip > 300 && gear >= 4 && !Double.isNaN(load) && load > 60) {
            a = new Advice("Torque converter slipping " + Math.round(slip) + " rpm under load: that heats the fluid; a lower gear helps it lock.", null, 0);
        }
        current = a;
        if (a != null && a.spoken != null) {
            String key = a.text.substring(0, Math.min(12, a.text.length()));
            long gap = a.level >= 2 ? 120000 : 300000;
            if (!key.equals(lastSpokenKey) || now - lastSpokenMs > gap) {
                lastSpokenKey = key; lastSpokenMs = now;
                return a;
            }
        }
        return null;
    }

    /** Trailer check from the Owner's Manual: capacity and the 9-11% tongue weight rule (p. 207, 213). */
    public String checkTrailer(double trailerLb, double tongueLb) {
        StringBuilder sb = new StringBuilder();
        double cap = profile.towPackage ? 6500 : 3500;
        if (trailerLb > cap) sb.append(String.format(Locale.US, "Over the %,.0f lb towing capacity. ", cap));
        else sb.append(String.format(Locale.US, "Within the %,.0f lb towing capacity (%.0f%%). ", cap, trailerLb / cap * 100));
        if (trailerLb > 1000) sb.append("Over 1,000 lb: trailer brakes are required (p. 213). ");
        if (tongueLb > 0 && trailerLb > 0) {
            double pct = tongueLb / trailerLb * 100;
            sb.append(String.format(Locale.US, "Tongue weight %.0f%% ", pct));
            if (pct < 9) sb.append("is light: risk of sway; load more weight forward. ");
            else if (pct > 11) sb.append("is heavy: shift weight back. ");
            else sb.append("is in Toyota's 9-11% range. ");
        }
        double corr = profile.speedCorrection();
        if (corr > 1.04) sb.append(String.format(Locale.US, "Note: your taller tires make the effective gearing about %.0f%% taller, which adds heat to the transmission when towing.", (corr - 1) * 100));
        return sb.toString().trim();
    }

    private static double nz(double v) { return Double.isNaN(v) ? 0 : v; }
}
