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
    private double instMpg = Double.NaN, fuelRateGph = Double.NaN;
    private final HealthMonitor.Ewma instSmooth = new HealthMonitor.Ewma(4);

    public void update(LiveData d, long now, double dtSec) {
        double maf = d.get(Sig.MAF, now, 3000);
        double kmh = d.get(Sig.SPEED, now, 3000);
        if (Double.isNaN(maf)) { fuelRateGph = Double.NaN; instMpg = Double.NaN; return; }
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
        double lvl = d.get(Sig.FUEL_LEVEL, now, 120000);
        double avg = tankMpg();
        if (!Double.isNaN(lvl) && !Double.isNaN(avg)) d.put(Sig.RANGE_MILES, lvl / 100.0 * 21.1 * avg, now);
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
        }
        if (full) { tankMiles = 0; tankGal = 0; }
        return mpg;
    }
}
