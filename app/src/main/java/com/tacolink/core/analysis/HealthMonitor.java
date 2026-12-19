package com.tacolink.core.analysis;

import com.tacolink.core.obd.Diag;
import com.tacolink.core.obd.Mode06Units;
import com.tacolink.core.vehicle.LiveData;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.Units;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Watches live data, trouble codes and on-board test results and turns them into {@link Finding}s.
 * Most rules look at averages under comparable conditions (warm idle, steady cruise) so that normal
 * transients don't trigger alerts, and compare against both fixed limits and this truck's own learned baseline.
 */
public class HealthMonitor {
    private final Baseline baseline;
    private final Map<String, Finding> active = new LinkedHashMap<String, Finding>();
    private final List<Finding> newlyRaised = new ArrayList<Finding>();

    // Context state
    private long lastMs = 0;
    private long runningSinceMs = 0;
    private long cruiseSinceMs = 0, idleSinceMs = 0, highRpmSinceMs = 0;
    private double lastSpeed = Double.NaN;
    private long lastSpeedMs = 0;
    private final Ewma idleTrim1 = new Ewma(30), idleTrim2 = new Ewma(30), cruiseTrim1 = new Ewma(45), cruiseTrim2 = new Ewma(45);
    private final Ewma idleLtft1 = new Ewma(60), idleLtft2 = new Ewma(60);
    private double idleSecs = 0, cruiseSecs = 0;
    private final Ewma idleRpm = new Ewma(20), idleRpmVar = new Ewma(20);
    private final Ewma runVolt = new Ewma(20);
    private final Ewma cruiseEct = new Ewma(120);
    private double cruiseEctSecs = 0;
    private final Ewma o2b1 = new Ewma(60), o2b2 = new Ewma(60);
    private double o2Secs = 0;
    private int crossB1 = 0, crossB2 = 0;
    private double prevO2b1 = Double.NaN, prevO2b2 = Double.NaN;
    // Warm-up tracking
    private long warmupStartMs = 0;
    private double warmupDriveSecs = 0, warmupTotalSecs = 0;
    private boolean warmupTracking = false;
    public double lastWarmupMinutes = Double.NaN;

    public List<Diag.TestResult> lastMode06 = new ArrayList<Diag.TestResult>();

    /** Speed warning settings (set by the engine from the truck profile). */
    public volatile double speedLimitMph = 99;
    public volatile int tireRatingMph = 99;
    public volatile boolean speedWarnOn = true;
    private long overSinceMs = 0;

    public HealthMonitor(Baseline baseline) {
        this.baseline = baseline;
    }

    public Baseline baseline() { return baseline; }

    /**
     * Warnings the driver has cleared: id -> severity at the time. A cleared warning that keeps coming back
     * at the same or a lower severity is "suppressed": kept off the Dash and never spoken, only listed on the
     * Health page as "cleared before, still present". If it gets worse than when it was cleared, it alerts again.
     */
    private final Map<String, Integer> cleared = new LinkedHashMap<String, Integer>();
    /** Bumped whenever the cleared list changes, so the engine knows to save it. */
    public volatile int clearedVersion = 0;

    private boolean suppressed(Finding f) {
        Integer s = cleared.get(f.id);
        return s != null && f.severity.ordinal() <= s;
    }

    /** Findings from other watchers (brake and wheel watch) go through the same list, clearing and voice rules. */
    public synchronized void report(Finding f, long now) { raise(f, now); }
    public synchronized void resolve(String id) { clear(id); }

    /** Driver taps "Clear" on a warning. */
    public synchronized void dismiss(String id) {
        Finding f = active.get(id);
        int sev = f != null ? f.severity.ordinal() : Finding.Severity.WARNING.ordinal();
        Integer old = cleared.get(id);
        cleared.put(id, old == null ? sev : Math.max(old, sev));
        active.remove(id);
        clearedVersion++;
    }

    /** Driver wants alerts for this warning again. */
    public synchronized void restore(String id) {
        if (cleared.remove(id) != null) clearedVersion++;
    }

    public synchronized boolean isCleared(String id) { return cleared.containsKey(id); }

    /** Cleared warnings that are still being detected, most severe first. */
    public synchronized List<Finding> clearedStillPresent() {
        List<Finding> l = new ArrayList<Finding>();
        for (Finding f : all()) if (suppressed(f)) l.add(f);
        return l;
    }

    public synchronized String saveCleared() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : cleared.entrySet()) b.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        return b.toString();
    }

    public synchronized void loadCleared(String s) {
        cleared.clear();
        if (s == null) return;
        for (String line : s.split("\n")) {
            int t = line.lastIndexOf('\t');
            if (t <= 0) continue;
            try { cleared.put(line.substring(0, t), Integer.parseInt(line.substring(t + 1).trim())); } catch (NumberFormatException e) { }
        }
    }

    /** Active findings that should alert (cleared ones left out), most severe first. */
    public synchronized List<Finding> active() {
        List<Finding> l = new ArrayList<Finding>();
        for (Finding f : all()) if (!suppressed(f)) l.add(f);
        return l;
    }

    /** Every active finding, including cleared ones, most severe first. */
    public synchronized List<Finding> all() {
        List<Finding> l = new ArrayList<Finding>(active.values());
        Collections.sort(l, new Comparator<Finding>() {
            public int compare(Finding a, Finding b) {
                int c = b.severity.ordinal() - a.severity.ordinal();
                return c != 0 ? c : Long.compare(b.lastSeenMs, a.lastSeenMs);
            }
        });
        return l;
    }

    /** Findings raised (or escalated) since the last call; used for spoken alerts. */
    public synchronized List<Finding> takeNewlyRaised() {
        List<Finding> l = new ArrayList<Finding>();
        for (Finding f : newlyRaised) if (!suppressed(f)) l.add(f);
        newlyRaised.clear();
        return l;
    }

    private void raise(Finding f, long now) {
        Finding old = active.get(f.id);
        if (old == null || f.severity.ordinal() > old.severity.ordinal()) {
            f.firstSeenMs = old == null ? now : old.firstSeenMs;
            newlyRaised.add(f);
        } else {
            f.firstSeenMs = old.firstSeenMs;
        }
        f.lastSeenMs = now;
        active.put(f.id, f);
    }

    private void clear(String id) { active.remove(id); }

    /** Feed the latest live data, about once per second. */
    public synchronized void update(LiveData d, long now) {
        double dt = lastMs == 0 ? 1 : Math.min(5, (now - lastMs) / 1000.0);
        lastMs = now;
        long fresh = 5000;
        double rpm = d.get(Sig.RPM, now, fresh);
        double speed = d.get(Sig.SPEED, now, fresh);
        double ect = d.get(Sig.ECT, now, 15000);
        double load = d.get(Sig.LOAD, now, fresh);
        double throttle = d.get(Sig.THROTTLE, now, fresh);

        checkSpeed(speed, now);
        boolean running = !Double.isNaN(rpm) && rpm > 400;
        if (!running) {
            runningSinceMs = 0; cruiseSinceMs = 0; idleSinceMs = 0;
            warmupTracking = false;
            return;
        }
        if (runningSinceMs == 0) {
            runningSinceMs = now;
            if (!Double.isNaN(ect) && ect < 40) {
                warmupTracking = true; warmupStartMs = now; warmupDriveSecs = 0; warmupTotalSecs = 0;
            }
        }
        double runSecs = (now - runningSinceMs) / 1000.0;
        boolean warm = !Double.isNaN(ect) && ect >= 80;

        // Steadiness: speed change over the last few seconds
        boolean steady = false;
        if (!Double.isNaN(speed)) {
            if (!Double.isNaN(lastSpeed) && now - lastSpeedMs >= 3000) {
                steady = Math.abs(speed - lastSpeed) < 4;
                lastSpeed = speed; lastSpeedMs = now;
            } else if (Double.isNaN(lastSpeed)) {
                lastSpeed = speed; lastSpeedMs = now;
            } else {
                steady = Math.abs(speed - lastSpeed) < 4;
            }
        }
        boolean idle = warm && runSecs > 180 && !Double.isNaN(speed) && speed < 2 && rpm < 1100;
        boolean cruise = warm && runSecs > 300 && !Double.isNaN(speed) && speed >= 55 && speed <= 125 && steady
                && (Double.isNaN(load) || load < 70);
        idleSinceMs = idle ? (idleSinceMs == 0 ? now : idleSinceMs) : 0;
        cruiseSinceMs = cruise ? (cruiseSinceMs == 0 ? now : cruiseSinceMs) : 0;

        checkCoolant(d, ect, now);
        checkWarmup(ect, speed, dt, now, d);
        checkTrims(d, idle, cruise, dt, now);
        checkIdle(rpm, idle, dt, now);
        checkCharging(d, rpm, dt, now);
        checkTransmission(d, now);
        checkCatalyst(d, cruise, dt, now);
        checkAirflow(d, rpm, throttle, now);
        checkThermostatAtCruise(ect, cruise, runSecs, dt, now);
        checkFuel(d, now);
        checkMil(d, now);
    }

    // ---- Rules ---------------------------------------------------------------------------------------------

    private void checkCoolant(LiveData d, double ect, long now) {
        if (Double.isNaN(ect)) return;
        if (ect >= 112) {
            raise(new Finding("overheat", Finding.Severity.CRITICAL, "Engine overheating")
                    .detail("Coolant is " + Units.tempF(ect) + ". Normal is about 190-205°F.")
                    .drive(Finding.Drive.STOP)
                    .cause("Low coolant (leak at hoses, radiator, water pump)", "Cooling fan or fan clutch not working",
                            "Radiator blocked by mud or debris (check after trail runs)", "Heavy load on a hot day (towing up a grade)", "Thermostat stuck closed")
                    .step("Turn off the A/C and pull over somewhere safe", "If you see steam, stop the engine and wait before opening the hood",
                            "If no steam, leave the engine running, open the hood and check the cooling fan is turning",
                            "If the fan is turning, wait until the temperature falls, then stop the engine; if not, stop the engine now",
                            "When cool, check the coolant level and look for leaks; never open the radiator cap hot")
                    .manual("Owner's Manual p. 456-458 (If your vehicle overheats)")
                    .parts("Toyota Super Long Life Coolant")
                    .say("Warning. The engine is overheating at " + Math.round(Units.cToF(ect)) + " degrees. Turn off the A C and pull over safely."), now);
            clear("hot");
        } else if (ect >= 106) {
            raise(new Finding("hot", Finding.Severity.WARNING, "Engine running hot")
                    .detail("Coolant is " + Units.tempF(ect) + ", above the normal 190-205°F range.")
                    .drive(Finding.Drive.GENTLE)
                    .cause("Heavy load (towing, low-range crawling in heat)", "Mud or debris in the radiator", "Low coolant", "Cooling fan clutch")
                    .step("Turn off the A/C", "Ease off and use a lower gear on grades", "Check the radiator for mud and the coolant level when cool")
                    .manual("Owner's Manual p. 216 (towing in hot weather) and p. 456")
                    .say("Coolant is running hot at " + Math.round(Units.cToF(ect)) + " degrees. Turn off the A C and ease off."), now);
        } else if (ect < 102) {
            clear("overheat");
            clear("hot");
        }
    }

    private void checkWarmup(double ect, double speed, double dt, long now, LiveData d) {
        if (!warmupTracking || Double.isNaN(ect)) return;
        warmupTotalSecs += dt;
        if (!Double.isNaN(speed) && speed > 30) warmupDriveSecs += dt;
        if (ect >= 70) {
            warmupTracking = false;
            lastWarmupMinutes = warmupTotalSecs / 60.0;
            double ambient = d.get(Sig.AMBIENT);
            boolean mostlyDriving = warmupDriveSecs > warmupTotalSecs * 0.5;
            if (mostlyDriving) baseline.add("warmup_min", lastWarmupMinutes);
            if (mostlyDriving && lastWarmupMinutes > 15 && (Double.isNaN(ambient) || ambient > -10)) {
                raise(thermostatFinding(String.format(Locale.US,
                        "It took %.0f minutes of mostly driving to reach 158°F. A healthy 1GR-FE usually takes 5-10.", lastWarmupMinutes)), now);
            }
        } else if (warmupTotalSecs > 1800) {
            warmupTracking = false;
        }
    }

    private void checkThermostatAtCruise(double ect, boolean cruise, double runSecs, double dt, long now) {
        if (!cruise || runSecs < 1200 || Double.isNaN(ect)) return;
        cruiseEct.add(ect, dt);
        cruiseEctSecs += dt;
        baseline.add("ect_cruise", ect);
        if (cruiseEctSecs > 300 && cruiseEct.value < 78) {
            raise(thermostatFinding("Coolant averages " + Units.tempF(cruiseEct.value)
                    + " at highway speed after 20+ minutes. A healthy engine sits around 190-205°F."), now);
        }
    }

    private Finding thermostatFinding(String detail) {
        return new Finding("thermostat", Finding.Severity.WATCH, "Thermostat may be sticking open")
                .detail(detail + " This usually sets code P0128 eventually.")
                .drive(Finding.Drive.OK)
                .cause("Thermostat stuck partly open (very common on these trucks)", "Low coolant", "Coolant temperature sensor reading low")
                .step("Check coolant level when the engine is cold", "Notice whether the heater is weaker than usual",
                        "Replace the thermostat and gasket; refill with Toyota Super Long Life Coolant and bleed the air out")
                .manual("Coolant spec: Owner's Manual p. 470")
                .parts("thermostat 1GR-FE")
                .say("The engine is warming up slowly. The thermostat may be sticking open.");
    }

    private void checkTrims(LiveData d, boolean idle, boolean cruise, double dt, long now) {
        double s1 = d.get(Sig.STFT1, now, 5000), l1 = d.get(Sig.LTFT1, now, 10000);
        double s2 = d.get(Sig.STFT2, now, 5000), l2 = d.get(Sig.LTFT2, now, 10000);
        if (Double.isNaN(l1) && Double.isNaN(l2)) return;
        double t1 = nz(s1) + nz(l1), t2 = nz(s2) + nz(l2);
        if (idle) {
            idleTrim1.add(t1, dt); idleTrim2.add(t2, dt); idleSecs += dt;
            idleLtft1.add(nz(l1), dt); idleLtft2.add(nz(l2), dt);
            baseline.add("ltft1_idle", nz(l1)); baseline.add("ltft2_idle", nz(l2));
        }
        if (cruise) {
            cruiseTrim1.add(t1, dt); cruiseTrim2.add(t2, dt); cruiseSecs += dt;
            baseline.add("ltft1_cruise", nz(l1)); baseline.add("ltft2_cruise", nz(l2));
        }
        boolean haveIdle = idleSecs > 60, haveCruise = cruiseSecs > 90;
        if (!haveIdle && !haveCruise) return;
        double i1 = haveIdle ? idleTrim1.value : Double.NaN, i2 = haveIdle ? idleTrim2.value : Double.NaN;
        double c1 = haveCruise ? cruiseTrim1.value : Double.NaN, c2 = haveCruise ? cruiseTrim2.value : Double.NaN;
        double worst = maxAbs(i1, i2, c1, c2);
        if (worst < 12) {
            clear("trim");
        } else {
            boolean lean = signedWorst(i1, i2, c1, c2) > 0;
            Finding f = new Finding("trim", worst >= 20 ? Finding.Severity.WARNING : Finding.Severity.WATCH,
                    lean ? "Engine running lean (adding extra fuel)" : "Engine running rich (pulling fuel)");
            StringBuilder det = new StringBuilder("Total fuel trim: ");
            if (haveIdle) det.append("idle B1 ").append(Units.pct(i1)).append(", B2 ").append(Units.pct(i2)).append("; ");
            if (haveCruise) det.append("cruise B1 ").append(Units.pct(c1)).append(", B2 ").append(Units.pct(c2)).append("; ");
            det.append("normal is within ±10%. The check engine light usually comes on around ±25-35%.");
            f.detail(det.toString()).drive(Finding.Drive.GENTLE);
            boolean bothBanks = sameSide(i1, i2) || sameSide(c1, c2);
            boolean idleWorse = haveIdle && haveCruise && Math.abs(avg(i1, i2)) > Math.abs(avg(c1, c2)) + 6;
            boolean cruiseWorse = haveIdle && haveCruise && Math.abs(avg(c1, c2)) > Math.abs(avg(i1, i2)) + 6;
            if (lean) {
                if (!bothBanks) {
                    String bank = Math.max(nzAbs(i1), nzAbs(c1)) > Math.max(nzAbs(i2), nzAbs(c2)) ? "1 (cylinders 1-3-5)" : "2 (cylinders 2-4-6)";
                    f.cause("Air leak on bank " + bank + " only: intake manifold gasket or a vacuum line on that side",
                            "A weak or clogged injector on that bank", "That bank's upstream air/fuel sensor reading wrong");
                } else if (idleWorse) {
                    f.cause("Vacuum leak after the MAF sensor (lean mostly at idle is the classic sign): PCV hose, intake boot, snorkel and airbox joints, brake booster hose",
                            "Leaking intake manifold gasket", "Dirty MAF sensor");
                } else if (cruiseWorse) {
                    f.cause("Fuel delivery: weak fuel pump or clogged fuel filter (lean mostly under load)", "Dirty MAF sensor under-reading airflow",
                            "Air leak after the MAF");
                } else {
                    f.cause("Dirty MAF sensor under-reading airflow", "Air leak after the MAF (snorkel joints, intake boot)", "Low fuel pressure");
                }
                f.step("Check every clamp from the snorkel head to the throttle body", "Listen for hissing at idle around the intake and PCV hose",
                        "Clean the MAF sensor with MAF cleaner", "If it persists, have a smoke test and a fuel pressure test done");
                f.parts("MAF sensor cleaner");
            } else {
                f.cause("MAF sensor over-reading (oil from an oiled air filter is a common cause)", "Leaking injector",
                        "Restricted air filter", "Faulty upstream air/fuel sensor");
                f.step("Check the air filter: if it's an oiled type, make sure it isn't over-oiled", "Clean the MAF sensor", "Check for a fuel smell from the exhaust");
                f.parts("MAF sensor cleaner");
            }
            f.say("Fuel trims are " + (lean ? "lean" : "rich") + " at " + Math.round(worst) + " percent. Not a check engine light yet, but worth a look.");
            raise(f, now);
        }
        // Drift from this truck's normal (only once the baseline is learned)
        if (haveIdle && baseline.ready("ltft1_idle") && baseline.ready("ltft2_idle")) {
            double z1 = baseline.z("ltft1_idle", idleLtft1.value), z2 = baseline.z("ltft2_idle", idleLtft2.value);
            double dz = Math.max(Math.abs(z1), Math.abs(z2));
            Baseline.Stat b1 = baseline.get("ltft1_idle"), b2 = baseline.get("ltft2_idle");
            double delta = Math.max(Math.abs(idleLtft1.value - b1.mean), Math.abs(idleLtft2.value - b2.mean));
            if (dz > 4 && delta > 5 && !active.containsKey("trim")) {
                raise(new Finding("trim_drift", Finding.Severity.WATCH, "Idle fuel trim has drifted from normal")
                        .detail(String.format(Locale.US, "Long-term trim at idle is B1 %s, B2 %s; this truck is normally B1 %s, B2 %s.",
                                Units.pct(idleLtft1.value), Units.pct(idleLtft2.value), Units.pct(b1.mean), Units.pct(b2.mean)))
                        .cause("New small vacuum leak", "MAF sensor getting dirty", "Recent intake work not sealed")
                        .step("Check intake joints and hoses", "Clean the MAF if it's been a while"), now);
            } else if (dz < 2.5) {
                clear("trim_drift");
            }
        }
    }

    private void checkIdle(double rpm, boolean idle, double dt, long now) {
        if (!idle) return;
        double prevMean = idleRpm.value;
        idleRpm.add(rpm, dt);
        double dev = Double.isNaN(prevMean) ? 0 : rpm - prevMean;
        idleRpmVar.add(dev * dev, dt);
        if (idleSinceMs == 0 || now - idleSinceMs < 30000) return;
        baseline.add("rpm_idle", idleRpm.value);
        double sd = Math.sqrt(idleRpmVar.value);
        if (sd > 45) {
            raise(new Finding("rough_idle", Finding.Severity.WATCH, "Idle is unsteady")
                    .detail(String.format(Locale.US, "Warm idle rpm is wandering ±%.0f rpm around %.0f. A healthy idle holds within about ±20.", sd, idleRpm.value))
                    .cause("A weak spark plug or coil starting to misfire", "Small vacuum leak", "Dirty throttle body", "Worn engine mounts make it feel worse")
                    .step("Check the per-cylinder misfire counts on the Health page", "Clean the throttle body", "Check when plugs were last changed (every 30,000 mi)")
                    .parts("spark plugs K20HR-U11"), now);
        } else if (sd < 30) {
            clear("rough_idle");
        }
    }

    private long runAbove900SinceMs = 0;

    private void checkCharging(LiveData d, double rpm, double dt, long now) {
        double v = d.get(Sig.VOLTAGE, now, 5000);
        if (Double.isNaN(v)) return;
        if (rpm > 900) {
            if (runAbove900SinceMs == 0) runAbove900SinceMs = now;
        } else {
            runAbove900SinceMs = 0;
        }
        if (runAbove900SinceMs == 0 || now - runAbove900SinceMs < 30000) return;
        runVolt.add(v, dt);
        baseline.add("volt_run", v);
        if (runVolt.value < 13.0) {
            raise(new Finding("charging_low", Finding.Severity.WARNING, "Charging voltage is low")
                    .detail("System voltage averages " + Units.volts(runVolt.value) + " with the engine running. Normal is 13.2-14.8 V.")
                    .drive(Finding.Drive.GENTLE)
                    .cause("Alternator starting to fail", "Loose or slipping drive belt", "Corroded battery terminals or ground straps",
                            "Accessory load (light bars, winch, fridge) more than the alternator can supply at low rpm")
                    .step("Turn off extra lights and accessories and see if voltage recovers", "Check the drive belt and the new idler pulleys",
                            "Clean and tighten battery terminals and the engine/frame grounds", "Have the alternator output tested")
                    .parts("alternator 2009 Tacoma 4.0")
                    .say("Charging voltage is low at " + Units.f(runVolt.value, 1) + " volts. The alternator may not be keeping up."), now);
        } else if (runVolt.value > 15.0) {
            raise(new Finding("charging_high", Finding.Severity.WARNING, "Charging voltage is too high")
                    .detail("System voltage averages " + Units.volts(runVolt.value) + ". Above 15 V can damage the battery and electronics.")
                    .drive(Finding.Drive.GENTLE)
                    .cause("Alternator voltage regulator failing", "Poor sense wire connection")
                    .step("Have the charging system tested soon").parts("alternator 2009 Tacoma 4.0")
                    .say("Charging voltage is too high. Have the alternator checked."), now);
        } else if (runVolt.value > 13.3 && runVolt.value < 14.9) {
            clear("charging_low");
            clear("charging_high");
        }
    }

    /** Voltage measured at key-on before cranking (resting battery). */
    public synchronized void onKeyOnVoltage(double v, long now) {
        if (Double.isNaN(v)) return;
        baseline.add("volt_keyon", v);
        if (v < 12.2) {
            raise(new Finding("battery", v < 11.9 ? Finding.Severity.WARNING : Finding.Severity.WATCH, "Battery is low before starting")
                    .detail("Battery read " + Units.volts(v) + " at key-on. Fully charged is 12.6-12.8 V (Owner's Manual p. 471).")
                    .cause("Battery aging (most last 4-6 years)", "Something draining it while parked (aftermarket lights, head unit, accessories)", "Short trips not recharging it")
                    .step("Have the battery load-tested", "Check for parasitic drain from added accessories", "Clean the terminals")
                    .parts("Group 24F battery").manual("Owner's Manual p. 471"), now);
        } else if (v >= 12.4) {
            clear("battery");
        }
    }

    private void checkTransmission(LiveData d, long now) {
        double pan = d.get(Sig.ATF_PAN, now, 10000);
        double conv = d.get(Sig.ATF_CONV, now, 10000);
        if (Double.isNaN(pan) && Double.isNaN(conv)) return;
        double t = Double.isNaN(pan) ? conv - 8 : pan; // converter outlet normally runs hotter than the pan
        if (t >= 121) {
            raise(new Finding("atf_hot", Finding.Severity.CRITICAL, "Transmission fluid is very hot")
                    .detail("ATF is " + Units.tempF(t) + ". Above about 250°F the fluid breaks down quickly and clutches can glaze.")
                    .drive(Finding.Drive.STOP)
                    .cause("Torque converter unlocked under heavy load (towing, low gears, crawling)", "Low fluid level", "Blocked or undersized ATF cooler")
                    .step("Pull over safely and let the engine idle in Park for a few minutes so the cooler can work", "Reduce load: lighter throttle, lower speed",
                            "When towing, use 4 or 3 so the converter can lock up instead of hunting", "Consider an auxiliary ATF cooler for towing or wheeling")
                    .manual("ATF WS spec: Owner's Manual p. 472")
                    .say("Transmission fluid is very hot. Pull over and let it idle in park to cool."), now);
            clear("atf_warm");
        } else if (t >= 110) {
            raise(new Finding("atf_warm", Finding.Severity.WARNING, "Transmission fluid is getting hot")
                    .detail("ATF is " + Units.tempF(t) + ". Ideal is below 200°F; sustained use above 230°F shortens fluid life a lot.")
                    .drive(Finding.Drive.GENTLE)
                    .cause("Heavy load or towing", "Converter not locking up (gear hunting)", "Hot weather, slow trail driving")
                    .step("Shift to 4 or 3 to stop gear hunting", "Ease off the throttle", "Plan an ATF change sooner if this happens often")
                    .say("Transmission temperature is " + Math.round(Units.cToF(t)) + " degrees and climbing. Consider a lower gear."), now);
        } else if (t < 104) {
            clear("atf_hot");
            clear("atf_warm");
        }
    }

    private void checkCatalyst(LiveData d, boolean cruise, double dt, long now) {
        double cat1 = d.get(Sig.CAT_B1S1, now, 30000), cat2 = d.get(Sig.CAT_B2S1, now, 30000);
        double cat = Math.max(nzMin(cat1), nzMin(cat2));
        if (cat > 900) {
            raise(new Finding("cat_hot", Finding.Severity.WARNING, "Catalytic converter temperature is very high")
                    .detail("Catalyst reads about " + Math.round(Units.cToF(cat)) + "°F. Overheating usually means unburned fuel is reaching it.")
                    .drive(Finding.Drive.GENTLE)
                    .cause("Misfire", "Running rich", "Extended heavy load")
                    .step("Reduce load", "Check misfire counts and fuel trims")
                    .say("Catalytic converter is overheating. Ease off."), now);
        } else if (cat > 0 && cat < 850) {
            clear("cat_hot");
        }
        // Downstream O2 behaviour at steady cruise: a healthy converter keeps it steady (and fairly high);
        // when it starts copying the upstream switching, oxygen storage is going.
        if (!cruise) return;
        double v1 = d.get(Sig.O2_B1S2, now, 5000), v2 = d.get(Sig.O2_B2S2, now, 5000);
        if (Double.isNaN(v1) && Double.isNaN(v2)) return;
        o2Secs += dt;
        if (!Double.isNaN(v1)) { o2b1.add(v1, dt); if (!Double.isNaN(prevO2b1) && (prevO2b1 - 0.45) * (v1 - 0.45) < 0) crossB1++; prevO2b1 = v1; }
        if (!Double.isNaN(v2)) { o2b2.add(v2, dt); if (!Double.isNaN(prevO2b2) && (prevO2b2 - 0.45) * (v2 - 0.45) < 0) crossB2++; prevO2b2 = v2; }
        if (o2Secs < 180) return;
        double perMin1 = crossB1 / (o2Secs / 60), perMin2 = crossB2 / (o2Secs / 60);
        String bank = null;
        if (perMin1 > 15) bank = "1";
        if (perMin2 > 15) bank = bank == null ? "2" : "1 and 2";
        if (bank != null) {
            raise(new Finding("cat_wear", Finding.Severity.WATCH, "Catalytic converter may be losing efficiency")
                    .detail(String.format(Locale.US, "At steady cruise the downstream O2 sensor on bank %s is switching about %.0f times a minute. "
                            + "A healthy converter keeps it steady. This often comes before code P0420/P0430.", bank, Math.max(perMin1, perMin2)))
                    .cause("Converter aging", "Exhaust leak ahead of the downstream sensor", "A past misfire or rich condition damaging it")
                    .step("Check the catalyst margin in On-board tests (Health page)", "Fix any misfire or fuel trim issue first", "Check for exhaust leaks"), now);
        } else if (o2Secs > 600) {
            clear("cat_wear");
        }
        if (o2Secs > 600) { o2Secs = 0; crossB1 = 0; crossB2 = 0; }
    }

    private int wotLowCount = 0;
    private long lastWotMs = 0;

    private void checkAirflow(LiveData d, double rpm, double throttle, long now) {
        if (Double.isNaN(throttle) || throttle < 85 || rpm < 4000 || rpm > 4800) return;
        double maf = d.get(Sig.MAF, now, 2000);
        if (Double.isNaN(maf)) return;
        double baro = d.get(Sig.BARO), iat = d.get(Sig.IAT);
        // Normalise to standard air so altitude and temperature don't look like a dirty filter.
        double norm = maf / (rpm / 1000.0);
        if (!Double.isNaN(baro) && baro > 50) norm *= 101.3 / baro;
        if (!Double.isNaN(iat)) norm *= (iat + 273.15) / 298.15;
        if (now - lastWotMs < 60000) return; // one sample per pull
        lastWotMs = now;
        Baseline.Stat s = baseline.get("wot_airflow");
        if (s != null && s.n >= 10) {
            if (norm < s.mean * 0.9) wotLowCount++; else wotLowCount = 0;
            if (wotLowCount >= 2) {
                raise(new Finding("air_filter", Finding.Severity.WATCH, "Full-throttle airflow is down; air filter may be restricted")
                        .detail(String.format(Locale.US, "At full throttle the engine is breathing %.0f%% less air than its usual for the same rpm (corrected for altitude and air temperature).",
                                (1 - norm / s.mean) * 100))
                        .cause("Dusty air filter (common after trail runs, even with the snorkel)", "Snorkel head or intake tube blocked or crushed", "MAF sensor getting dirty")
                        .step("Inspect and replace the air filter", "Check the snorkel head and intake tube", "Clean the MAF sensor")
                        .parts("engine air filter 2009 Tacoma 4.0"), now);
            }
        }
        if (wotLowCount == 0) {
            baseline.add("wot_airflow", norm);
            clear("air_filter");
        }
    }

    private void checkFuel(LiveData d, long now) {
        double lvl = d.get(Sig.FUEL_LEVEL, now, 120000);
        if (Double.isNaN(lvl)) return;
        if (lvl < 10) {
            double range = d.get(Sig.RANGE_MILES);
            raise(new Finding("low_fuel", Finding.Severity.INFO, "Low fuel")
                    .detail("Tank about " + Math.round(lvl) + "% full" + (Double.isNaN(range) ? "." : ", roughly " + Math.round(range) + " miles left."))
                    .say("Fuel is low. About " + (Double.isNaN(range) ? "" : Math.round(range) + " miles left.")), now);
        } else if (lvl > 15) {
            clear("low_fuel");
        }
    }

    private void checkSpeed(double kmh, long now) {
        if (!speedWarnOn || Double.isNaN(kmh)) { clear("speed"); overSinceMs = 0; return; }
        double mph = Units.kmhToMph(kmh);
        if (mph > speedLimitMph) {
            if (overSinceMs == 0) overSinceMs = now;
            if (now - overSinceMs >= 3000 && !active.containsKey("speed")) {
                boolean rating = speedLimitMph >= tireRatingMph;
                raise(new Finding("speed", Finding.Severity.WARNING, rating ? "Over the tires' speed rating" : "Over your speed limit")
                        .detail(String.format(Locale.US, "True speed %.0f mph (the dash reads lower with the bigger tires). %s",
                                mph, rating ? "Your Toyo Open Country C/Ts are Q-rated: 99 mph maximum." : "You set a warning at " + Math.round(speedLimitMph) + " mph in Settings."))
                        .drive(Finding.Drive.GENTLE)
                        .step("Ease off until you're back under " + Math.round(speedLimitMph) + " mph")
                        .say(rating ? "Sir, slow down. The tires are not rated for this speed."
                                : "Sir, you are over your " + Math.round(speedLimitMph) + " mile per hour limit."), now);
            }
        } else {
            overSinceMs = 0;
            if (mph < speedLimitMph - 3) clear("speed");
        }
    }

    private void checkMil(LiveData d, long now) {
        double mil = d.get(Sig.MIL, now, 120000);
        if (Double.isNaN(mil)) return;
        boolean anyDtc = false;
        for (String k : active.keySet()) if (k.startsWith("dtc:")) anyDtc = true;
        if (mil > 0.5 && !anyDtc) {
            raise(new Finding("mil", Finding.Severity.WARNING, "Check engine light is on")
                    .detail("The engine computer has turned on the check engine light. Reading the codes now.")
                    .drive(Finding.Drive.GENTLE)
                    .step("Open the Health page to see the code and what to do"), now);
        } else {
            clear("mil");
        }
    }

    // ---- Codes and on-board tests ----------------------------------------------------------------------

    public synchronized void onCodes(List<String> current, List<String> pending, List<String> permanent, long now) {
        List<String> ids = new ArrayList<String>(active.keySet());
        for (String id : ids) {
            if (id.startsWith("dtc:") && !current.contains(id.substring(4))) clear(id);
            if (id.startsWith("pend:") && !pending.contains(id.substring(5))) clear(id);
            if (id.startsWith("perm:") && !permanent.contains(id.substring(5))) clear(id);
        }
        for (String c : current) raise(Advisor.forCode(c, "dtc:", false), now);
        for (String c : pending) {
            if (current.contains(c)) continue;
            raise(Advisor.forCode(c, "pend:", true), now);
        }
        for (String c : permanent) {
            if (current.contains(c) || pending.contains(c)) continue;
            Finding f = new Finding("perm:" + c, Finding.Severity.INFO, c + " stored as a permanent code")
                    .detail("Permanent codes clear themselves after the truck re-runs the self-test and passes. Clearing codes can't erase them.");
            f.code = c;
            raise(f, now);
        }
        if (!current.isEmpty()) clear("mil");
    }

    public synchronized void onMode06(List<Diag.TestResult> results, long now) {
        lastMode06 = results;
        // Misfire counts per cylinder (TID 0B = average of the last 10 drive cycles)
        Map<Integer, Double> cyl = new LinkedHashMap<Integer, Double>();
        for (Diag.TestResult r : results) {
            if (Mode06Units.isMisfireCylinder(r.mid) && r.tid == 0x0B) cyl.put(r.mid - 0xA1, r.value);
        }
        if (cyl.size() >= 4) {
            double[] vals = new double[cyl.size()];
            int i = 0;
            for (double v : cyl.values()) vals[i++] = v;
            Arrays.sort(vals);
            double median = vals[vals.length / 2];
            int worstCyl = -1;
            double worst = 0;
            for (Map.Entry<Integer, Double> e : cyl.entrySet()) {
                baseline.add("misfire_c" + e.getKey(), e.getValue());
                if (e.getValue() > worst) { worst = e.getValue(); worstCyl = e.getKey(); }
            }
            if (worst >= 5 && worst > median * 3 + 2) {
                raise(new Finding("misfire_cyl", Finding.Severity.WATCH, "Cylinder " + worstCyl + " is starting to misfire")
                        .detail(String.format(Locale.US, "The engine's own misfire counter shows cylinder %d averaging %.0f misfires per drive cycle; the others are around %.0f. "
                                + "No check engine light yet.", worstCyl, worst, median))
                        .cause("Spark plug wearing out (due every 30,000 mi on this engine)", "Ignition coil starting to fail", "Injector")
                        .step("Swap cylinder " + worstCyl + "'s coil with a neighbor and see if the misfire moves", "Replace the plugs if they're due")
                        .parts("ignition coil 2009 Tacoma 4.0"), now);
            } else {
                clear("misfire_cyl");
            }
        }
        boolean close = false;
        StringBuilder closeNames = new StringBuilder();
        for (Diag.TestResult r : results) {
            if (Mode06Units.isMisfireCylinder(r.mid) || r.mid == 0xA1) continue;
            if (!r.passed()) {
                raise(new Finding("m06:" + r.mid + ":" + r.tid, Finding.Severity.WARNING, "On-board test failing: " + Mode06Units.midName(r.mid))
                        .detail(String.format(Locale.US, "Result %.3f %s is outside the limits %.3f to %.3f. A code may set soon.", r.value, r.unit, r.min, r.max))
                        .drive(Finding.Drive.GENTLE), now);
            } else {
                clear("m06:" + r.mid + ":" + r.tid);
                double m = r.margin();
                if ((r.mid == 0x21 || r.mid == 0x22) && m < 0.15) {
                    close = true;
                    if (closeNames.length() > 0) closeNames.append(", ");
                    closeNames.append(Mode06Units.midName(r.mid));
                }
            }
        }
        if (close) {
            raise(new Finding("cat_margin", Finding.Severity.WATCH, "Catalyst test is close to its limit")
                    .detail(closeNames + " passed, but with little margin. A P0420/P0430 code may follow.")
                    .cause("Converter aging", "Exhaust leak", "Downstream O2 sensor")
                    .step("Fix any misfire or trim issue first", "Recheck after a few drives"), now);
        } else {
            clear("cat_margin");
        }
    }

    public synchronized void onTankEconomy(double mpg, double normalMpg, long now) {
        if (Double.isNaN(mpg) || Double.isNaN(normalMpg) || normalMpg <= 0) return;
        if (mpg < normalMpg * 0.85) {
            raise(new Finding("mpg_drop", Finding.Severity.WATCH, "Fuel economy has dropped")
                    .detail(String.format(Locale.US, "Last tank: %.1f mpg vs your usual %.1f mpg.", mpg, normalMpg))
                    .cause("More 4WD, low-range or trail use than usual (check before worrying)", "Low tire pressure", "Dragging brake",
                            "Thermostat sticking open", "Upstream air/fuel sensor aging", "Restricted air filter")
                    .step("Check tire pressures cold", "Feel each wheel hub after a drive for one that's much hotter (dragging brake)", "Look at other findings on this page"), now);
        } else {
            clear("mpg_drop");
        }
    }

    // ---- helpers -----------------------------------------------------------------------------------------

    /** Time-based exponential moving average. */
    static final class Ewma {
        final double tau;
        double value = Double.NaN;
        Ewma(double tauSeconds) { this.tau = tauSeconds; }
        void add(double x, double dt) {
            if (Double.isNaN(x)) return;
            if (Double.isNaN(value)) { value = x; return; }
            double a = 1 - Math.exp(-dt / tau);
            value += a * (x - value);
        }
    }

    private static double nz(double v) { return Double.isNaN(v) ? 0 : v; }
    private static double nzAbs(double v) { return Double.isNaN(v) ? 0 : Math.abs(v); }
    private static double nzMin(double v) { return Double.isNaN(v) ? -999 : v; }
    private static double avg(double a, double b) { return (nz(a) + nz(b)) / 2; }
    private static double maxAbs(double... v) { double m = 0; for (double x : v) if (!Double.isNaN(x)) m = Math.max(m, Math.abs(x)); return m; }
    private static double signedWorst(double... v) {
        double best = 0;
        for (double x : v) if (!Double.isNaN(x) && Math.abs(x) > Math.abs(best)) best = x;
        return best;
    }
    private static boolean sameSide(double a, double b) {
        if (Double.isNaN(a) || Double.isNaN(b)) return false;
        return (a >= 8 && b >= 8) || (a <= -8 && b <= -8);
    }
}
