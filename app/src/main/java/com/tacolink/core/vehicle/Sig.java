package com.tacolink.core.vehicle;

/**
 * Names of every live signal the app tracks. Values are stored in metric/SI units internally
 * (°C, km/h, kPa, g/s, V, %) and converted for display by {@link Units}.
 */
public final class Sig {
    private Sig() {}

    // Standard OBD-II (mode 01)
    public static final String LOAD = "load";              // calculated engine load %
    public static final String ECT = "ect";                // coolant °C
    public static final String STFT1 = "stft1";            // short term fuel trim bank 1 %
    public static final String LTFT1 = "ltft1";
    public static final String STFT2 = "stft2";
    public static final String LTFT2 = "ltft2";
    public static final String MAP = "map";                // kPa
    public static final String RPM = "rpm";
    public static final String SPEED_OBD = "speed_obd";    // km/h as reported by the ECU (stock tire size)
    public static final String TIMING = "timing";          // ignition advance °
    public static final String IAT = "iat";                // intake air °C
    public static final String MAF = "maf";                // g/s
    public static final String THROTTLE = "throttle";      // %
    public static final String O2_B1S2 = "o2_b1s2";        // downstream O2 V
    public static final String O2_B2S2 = "o2_b2s2";
    public static final String AF_B1S1 = "af_b1s1";        // upstream air/fuel sensor lambda
    public static final String AF_B2S1 = "af_b2s1";
    public static final String RUNTIME = "runtime";        // s since start
    public static final String FUEL_LEVEL = "fuel_level";  // %
    public static final String BARO = "baro";              // kPa
    public static final String CAT_B1S1 = "cat_b1";        // catalyst temp °C
    public static final String CAT_B2S1 = "cat_b2";
    public static final String VOLTAGE = "voltage";        // control module voltage V
    public static final String ABS_LOAD = "abs_load";      // %
    public static final String LAMBDA_CMD = "lambda_cmd";  // commanded equivalence ratio
    public static final String AMBIENT = "ambient";        // °C
    public static final String PEDAL = "pedal";            // accelerator pedal %
    public static final String DIST_SINCE_CLEAR = "dist_clear"; // km
    public static final String MIL = "mil";                // 1 = check engine light on
    public static final String DTC_COUNT = "dtc_count";

    // Toyota enhanced
    public static final String ATF_PAN = "atf_pan";        // °C transmission fluid temp 1 (pan)
    public static final String ATF_CONV = "atf_conv";      // °C transmission fluid temp 2 (torque converter outlet)

    // Derived
    public static final String SPEED = "speed";            // km/h corrected for actual tire size
    public static final String GEAR = "gear";              // estimated gear 1..5, 0 = unknown/neutral
    public static final String RANGE_LOW = "range_low";    // 1 if 4LO detected
    public static final String MPG_INST = "mpg_inst";
    public static final String MPG_TRIP = "mpg_trip";
    public static final String FUEL_RATE = "fuel_rate";    // gal/h
    public static final String ODOMETER = "odometer";      // miles (tracked by the app)
    public static final String TRIP_MILES = "trip_miles";
    public static final String RANGE_MILES = "range_miles";
    public static final String TCC_SLIP = "tcc_slip";      // rpm above locked-converter rpm

    // From the phone/head unit or the add-on sensor hub
    public static final String GPS_SPEED = "gps_speed";    // km/h
    public static final String ALTITUDE = "altitude";      // m
    public static final String GRADE = "grade";            // % (+ uphill)
    public static final String PITCH = "pitch";            // degrees, nose up +
    public static final String ROLL = "roll";              // degrees, passenger side down +
    public static final String VIBRATION = "vibration";    // g RMS
    public static final String OIL_PRESS = "oil_press";    // kPa
}
