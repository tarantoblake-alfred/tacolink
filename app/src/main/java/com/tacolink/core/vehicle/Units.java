package com.tacolink.core.vehicle;

import java.util.Locale;

/** Unit conversions and display formatting (the app shows US units). */
public final class Units {
    private Units() {}

    public static final double KM_PER_MILE = 1.609344;

    public static double cToF(double c) { return c * 9 / 5 + 32; }
    public static double fToC(double f) { return (f - 32) * 5 / 9; }
    public static double kmhToMph(double k) { return k / KM_PER_MILE; }
    public static double mphToKmh(double m) { return m * KM_PER_MILE; }
    public static double kpaToPsi(double k) { return k * 0.1450377; }
    public static double mToFt(double m) { return m * 3.28084; }

    public static String f(double v, int decimals) {
        if (Double.isNaN(v)) return "--";
        return String.format(Locale.US, "%." + decimals + "f", v);
    }

    public static String tempF(double c) { return Double.isNaN(c) ? "--" : Math.round(cToF(c)) + "°F"; }
    public static String mph(double kmh) { return Double.isNaN(kmh) ? "--" : Math.round(kmhToMph(kmh)) + " mph"; }
    public static String pct(double p) { return Double.isNaN(p) ? "--" : (p >= 0 ? "+" : "") + f(p, 1) + "%"; }
    public static String volts(double v) { return Double.isNaN(v) ? "--" : f(v, 1) + " V"; }
    public static String miles(double mi) { return Double.isNaN(mi) ? "--" : String.format(Locale.US, "%,d mi", Math.round(mi)); }
}
