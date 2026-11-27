package com.tacolink.core.vehicle;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everything the app knows about this specific truck: a 2009 Tacoma 4.0L V6 (1GR-FE) 4WD, A750F 5-speed
 * automatic, 3.73 axles, with specifications from the 2009 Owner's Manual (section 6-1) and the owner's mods.
 */
public class TruckProfile {
    public String name = "2009 Tacoma 4.0L V6 4WD";
    public String stockTire = "P265/70R16";
    public String actualTire = "LT285/75R16";
    public double axleRatio = 3.73;
    public boolean automatic = true;
    /** A750F ratios 1st..5th. */
    public double[] gearRatios = {3.520, 2.042, 1.400, 1.000, 0.716};
    /** Transfer case low range ratio (2nd gen 4WD). */
    public double lowRange = 2.566;
    public double fuelTankGal = 21.1;
    public double towingCapacityLb = 6500;   // with towing package; 3500 without (Owner's Manual p. 465)
    public boolean towPackage = true;
    /** Toyo Open Country C/T LT285/75R16 116/113Q: Q = 99 mph. */
    public int tireSpeedRatingMph = 99;
    /** Speak a warning above this true speed (defaults to the tire rating; can be set lower). */
    public int speedWarnMph = 99;
    public boolean speedWarnOn = true;

    // Service conditions (Toyota "special operating conditions")
    public boolean dirtRoads = true;
    public boolean towing = false;
    public boolean saltRoads = true;

    /** Tire outside diameter in inches from a size like "LT285/75R16" or "P265/70R16"; NaN if not understood. */
    public static double tireDiameterIn(String size) {
        if (size == null) return Double.NaN;
        Matcher m = Pattern.compile("(\\d{3})\\s*/\\s*(\\d{2})\\s*[A-Z]*\\s*R?\\s*(\\d{2})", Pattern.CASE_INSENSITIVE).matcher(size);
        if (m.find()) {
            double width = Double.parseDouble(m.group(1));
            double aspect = Double.parseDouble(m.group(2));
            double rim = Double.parseDouble(m.group(3));
            return rim + 2 * width * aspect / 100 / 25.4;
        }
        // Flotation sizes like "33x12.50R15"
        Matcher f = Pattern.compile("(\\d{2}(?:\\.\\d+)?)\\s*[xX]").matcher(size);
        if (f.find()) return Double.parseDouble(f.group(1));
        return Double.NaN;
    }

    /** Multiply the ECU's speed (calibrated for stock tires) by this to get true speed. */
    public double speedCorrection() {
        double a = tireDiameterIn(actualTire), s = tireDiameterIn(stockTire);
        if (Double.isNaN(a) || Double.isNaN(s) || s <= 0) return 1.0;
        return a / s;
    }

    public double actualTireDiameterM() {
        double d = tireDiameterIn(actualTire);
        return (Double.isNaN(d) ? 30.6 : d) * 0.0254;
    }

    /** Engine rpm per km/h of true road speed with a given overall ratio (gear * transfer * axle). */
    public double rpmPerKmh(double overallRatio) {
        double wheelRevPerKm = 1000.0 / (Math.PI * actualTireDiameterM());
        return wheelRevPerKm * overallRatio / 60.0;
    }
}
