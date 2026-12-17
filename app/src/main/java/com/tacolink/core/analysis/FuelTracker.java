package com.tacolink.core.analysis;

import com.tacolink.core.vehicle.LiveData;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.Units;

/**
 * Fuel economy from the MAF sensor: fuel flow = airflow / (stoichiometric ratio × commanded lambda).
 * Raw MAF-based numbers are typically within 5-10%; each logged fill-up teaches a correction factor
 * (actual gallons ÷ estimated gallons) so the numbers converge on what the pump says.
 * Distances use the tire-corrected speed.
 */
public class FuelTracker {
    /** E10 gasoline. */
    public static final double STOICH = 14.08;
    /** grams per US gallon of E10 gasoline (~0.745 kg/L). */
    public static final double GRAMS_PER_GAL = 2820;

    public double calibration = 1.0;
    public double pricePerGal = Double.NaN;

    // Trip (since engine start or manual reset)
    public double tripMiles, tripGal, tripSecs, tripIdleGal;
    // Since last fill-up
    public double tankMiles, tankGal;

    // ---- Fuel level ----
    /** 2nd-gen Tacoma tank: 21.1 US gal. */
    public static final double TANK_GAL = 21.1;
    public static final double LITERS_PER_GAL = 3.78541;
    /** True when the engine computer answers standard PID 2F (the 2009 Tacoma doesn't). */
    public volatile boolean pidLevelSupported = false;
    /** A full fill-up has been logged, so the count-down from a full tank can be trusted. */
    public boolean fullKnown = false;
    /** Gallons added by partial (not-to-full) fill-ups since the last full one. */
    public double partialGal = 0;
    /** MPG of the last measured tank, used for range right after a fill-up. */
    public double lastTankMpg = Double.NaN;
    /** Where the shown level comes from: "gauge", "obd", "count" or "" (none). */
    public volatile String levelSource = "";
    /** Smoothed level from the gauge cluster, %; NaN until read. */
    public volatile double clusterPct = Double.NaN;
    private long lastClusterMs;
    private final double[] clusterWin = new double[24];   // ~2 minutes at one reading per 5 s
    private int clusterN, clusterI;
    /** Cluster units: liters per count. The community data says 1 L; some Toyotas use 0.5 L. */
    private double clusterScale = 1.0;

    /**
     * Raw fuel reading from the gauge cluster (Toyota request 21 29 on module 7C0): liters left.
     * Uses the median of the last couple of minutes so sloshing on hills and trails doesn't make it jump.
     */
    public void addClusterReading(int raw, long now) {
        if (raw <= 0 || raw >= 0xFF) return;
        if (raw * clusterScale > TANK_GAL * LITERS_PER_GAL * 1.08) clusterScale = 0.5; // can't be liters: half-liter units
        double pct = Math.min(100, raw * clusterScale / (TANK_GAL * LITERS_PER_GAL) * 100);
        // A jump of more than 15 points that holds means a fill-up: start the window over.
        if (clusterN >= 3 && pct - clusterPct > 15) { clusterN = 0; clusterI = 0; }
        clusterWin[clusterI] = pct;
        clusterI = (clusterI + 1) % clusterWin.length;
        clusterN = Math.min(clusterN + 1, clusterWin.length);
        double[] s = new double[clusterN];
        System.arraycopy(clusterWin, 0, s, 0, clusterN);
        java.util.Arrays.sort(s);
        clusterPct = s[clusterN / 2];
        lastClusterMs = now;
    }

    /** Count-down estimate: full tank minus the fuel measured since the last full fill-up. */
    public double countdownPct() {
        if (!fullKnown) return Double.NaN;
        double left = TANK_GAL - tankGal + partialGal;
        return Math.max(0, Math.min(100, left / TANK_GAL * 100));
    }

    /** MPG used for the range: this tank once there's enough of it, else the last tank, else this trip, else typical. */
    public double rangeMpg() {
        if (tankGal > 1.0) return tankMpg();
        if (!Double.isNaN(lastTankMpg)) return lastTankMpg;
        double t = tripMpg();
        if (!Double.isNaN(t) && tripMiles > 5) return t;
        return 16.0;   // typical for a lifted 4.0 V6 on 33s
    }
    private double instMpg = Double.NaN, fuelRateGph = Double.NaN;
    private final HealthMonitor.Ewma instSmooth = new HealthMonitor.Ewma(4);

    public void update(LiveData d, long now, double dtSec) {
        double maf = d.get(Sig.MAF, now, 3000);
        double kmh = d.get(Sig.SPEED, now, 3000);
        if (Double.isNaN(maf)) { fuelRateGph = Double.NaN; instMpg = Double.NaN; updateLevel(d, now); return; }
        double lambda = d.get(Sig.LAMBDA_CMD, now, 10000);
        if (Double.isNaN(lambda) || lambda < 0.6 || lambda > 1.6) lambda = 1.0;
        // Deceleration fuel cut: closed throttle at speed → near-zero fuel; the ECU reports lambda > 1.
        double gps = maf / (STOICH * lambda) / GRAMS_PER_GAL * calibration; // gallons per second
        fuelRateGph = gps * 3600;
        double mph = Double.isNaN(kmh) ? 0 : Units.kmhToMph(kmh);
        double miles = mph * dtSec / 3600.0;
        double gal = gps * dtSec;
        tripMiles += miles; tripGal += gal; tripSecs += dtSec;
        tankMiles += miles; tankGal += gal;
        if (mph < 1) tripIdleGal += gal;
        if (mph > 3 && fuelRateGph > 0.01) {
            instSmooth.add(Math.min(99, mph / fuelRateGph), dtSec);
            instMpg = instSmooth.value;
        } else {
            instMpg = Double.NaN;
        }
        d.put(Sig.FUEL_RATE, fuelRateGph, now);
        if (!Double.isNaN(instMpg)) d.put(Sig.MPG_INST, instMpg, now);
        double t = tripMpg();
        if (!Double.isNaN(t)) d.put(Sig.MPG_TRIP, t, now);
        d.put(Sig.TRIP_MILES, tripMiles, now);
        updateLevel(d, now);
    }

    private void updateLevel(LiveData d, long now) {
        // Fuel level: standard PID 2F if the truck has it, else the gauge cluster, else the count-down.
        double lvl = pidLevelSupported ? d.get(Sig.FUEL_LEVEL, now, 120000) : Double.NaN;
        String src = Double.isNaN(lvl) ? "" : "obd";
        if (Double.isNaN(lvl) && !Double.isNaN(clusterPct) && now - lastClusterMs < 60000) { lvl = clusterPct; src = "gauge"; }
        if (Double.isNaN(lvl)) { lvl = countdownPct(); src = Double.isNaN(lvl) ? "" : "count"; }
        levelSource = src;
        if (!Double.isNaN(lvl)) {
            if (!pidLevelSupported) d.put(Sig.FUEL_LEVEL, lvl, now);
            d.put(Sig.RANGE_MILES, lvl / 100.0 * TANK_GAL * rangeMpg(), now);
        }
    }

    public double tripMpg() { return tripGal > 0.05 ? tripMiles / tripGal : Double.NaN; }
    public double tankMpg() { return tankGal > 0.3 ? tankMiles / tankGal : Double.NaN; }
    public double instantMpg() { return instMpg; }
    public double tripCost() { return Double.isNaN(pricePerGal) ? Double.NaN : tripGal * pricePerGal; }

    public void resetTrip() { tripMiles = 0; tripGal = 0; tripSecs = 0; tripIdleGal = 0; }

    /**
     * Record a fill-up. If the tank was filled to full, the gallons pumped equal the fuel used since the last
     * fill, which recalibrates the estimate.
     * @return the measured mpg for the tank, or NaN if it can't be computed.
     */
    public double fillUp(double gallons, double price, boolean full) {
        if (!Double.isNaN(price) && price > 0) pricePerGal = price;
        double mpg = Double.NaN;
        if (full && gallons > 2 && tankGal > 1) {
            double raw = tankGal / calibration;              // what the uncorrected estimate would have been
            double newCal = gallons / raw;
            if (newCal > 0.7 && newCal < 1.4) calibration = calibration * 0.5 + newCal * 0.5; // blend, ignore outliers
            mpg = tankMiles / gallons;
            if (mpg > 5 && mpg < 40) lastTankMpg = mpg;
        }
        if (full) { tankMiles = 0; tankGal = 0; partialGal = 0; fullKnown = true; }
        else if (gallons > 0) partialGal += gallons;
        return mpg;
    }
}
