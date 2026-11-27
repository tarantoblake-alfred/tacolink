package com.tacolink.core.obd;

import java.util.HashMap;
import java.util.Map;

/** SAE J1979 mode 06 "unit and scaling identifiers" and monitor (MID) names. */
public final class Mode06Units {
    private Mode06Units() {}

    private static final Map<Integer, double[]> SCALE = new HashMap<Integer, double[]>(); // {factor, offset, signed}
    private static final Map<Integer, String> UNIT = new HashMap<Integer, String>();

    private static void u(int id, double factor, double offset, boolean signed, String unit) {
        SCALE.put(id, new double[]{factor, offset, signed ? 1 : 0});
        UNIT.put(id, unit);
    }

    static {
        u(0x01, 1, 0, false, ""); u(0x02, 0.1, 0, false, ""); u(0x03, 0.01, 0, false, ""); u(0x04, 0.001, 0, false, "");
        u(0x05, 0.0000305, 0, false, ""); u(0x06, 0.000305, 0, false, ""); u(0x07, 0.25, 0, false, "rpm");
        u(0x08, 0.01, 0, false, "km/h"); u(0x09, 1, 0, false, "km/h"); u(0x0A, 0.122, 0, false, "mV");
        u(0x0B, 0.001, 0, false, "V"); u(0x0C, 0.01, 0, false, "V"); u(0x0D, 0.00390625, 0, false, "mA");
        u(0x0E, 0.001, 0, false, "A"); u(0x0F, 0.01, 0, false, "A"); u(0x10, 1, 0, false, "ms");
        u(0x11, 100, 0, false, "ms"); u(0x12, 1, 0, false, "s"); u(0x13, 1, 0, false, "mΩ"); u(0x14, 1, 0, false, "Ω");
        u(0x15, 1, 0, false, "kΩ"); u(0x16, 0.1, -40, false, "°C"); u(0x17, 0.01, 0, false, "kPa");
        u(0x18, 0.0117, 0, false, "kPa"); u(0x19, 0.079, 0, false, "kPa"); u(0x1A, 1, 0, false, "kPa");
        u(0x1B, 10, 0, false, "kPa"); u(0x1C, 0.01, 0, false, "°"); u(0x1D, 0.5, 0, false, "°");
        u(0x1E, 0.0000305, 0, false, "λ"); u(0x1F, 0.05, 0, false, "A/F"); u(0x20, 0.0039062, 0, false, "ratio");
        u(0x21, 1, 0, false, "mHz"); u(0x22, 1, 0, false, "Hz"); u(0x23, 1, 0, false, "kHz"); u(0x24, 1, 0, false, "counts");
        u(0x25, 1, 0, false, "km"); u(0x26, 0.1, 0, false, "mV/ms"); u(0x27, 0.01, 0, false, "g/s"); u(0x28, 1, 0, false, "g/s");
        u(0x29, 0.25, 0, false, "Pa/s"); u(0x2A, 0.001, 0, false, "kg/h"); u(0x2B, 1, 0, false, "switches");
        u(0x2C, 0.01, 0, false, "g/cyl"); u(0x2D, 0.01, 0, false, "mg/stroke"); u(0x2E, 1, 0, false, "");
        u(0x2F, 0.01, 0, false, "%"); u(0x30, 0.001526, 0, false, "%"); u(0x31, 0.001, 0, false, "L");
        u(0x32, 0.0000305, 0, false, "in"); u(0x33, 0.00024414, 0, false, "ratio"); u(0x34, 1, 0, false, "min");
        u(0x35, 10, 0, false, "ms"); u(0x36, 0.01, 0, false, "g"); u(0x37, 0.1, 0, false, "g"); u(0x38, 1, 0, false, "g");
        u(0x39, 0.01, -327.68, false, "%");
        u(0x81, 1, 0, true, ""); u(0x82, 0.1, 0, true, ""); u(0x83, 0.01, 0, true, ""); u(0x84, 0.001, 0, true, "");
        u(0x85, 0.0000305, 0, true, ""); u(0x86, 0.000305, 0, true, ""); u(0x8A, 0.122, 0, true, "mV");
        u(0x8B, 0.001, 0, true, "V"); u(0x8C, 0.01, 0, true, "V"); u(0x8D, 0.00390625, 0, true, "mA");
        u(0x8E, 0.001, 0, true, "A"); u(0x90, 1, 0, true, "ms"); u(0x96, 0.1, 0, true, "°C");
        u(0x99, 0.1, 0, true, "kPa"); u(0x9C, 0.01, 0, true, "°"); u(0x9D, 0.5, 0, true, "°");
        u(0xA8, 1, 0, true, "g/s"); u(0xA9, 0.25, 0, true, "Pa/s"); u(0xAD, 0.01, 0, true, "mg/stroke");
        u(0xAE, 0.1, 0, true, "mg/stroke"); u(0xAF, 0.01, 0, true, "%"); u(0xB0, 0.003052, 0, true, "%");
        u(0xB1, 2, 0, true, "mV/s"); u(0xFC, 0.01, 0, true, "kPa"); u(0xFD, 0.001, 0, true, "kPa"); u(0xFE, 0.25, 0, true, "Pa");
    }

    public static double scale(int uasid, int raw) {
        double[] s = SCALE.get(uasid);
        if (s == null) return raw;
        int v = raw;
        if (s[2] > 0 && v >= 0x8000) v -= 0x10000;
        return v * s[0] + s[1];
    }

    public static String unit(int uasid) {
        String u = UNIT.get(uasid);
        return u == null ? "" : u;
    }

    public static String midName(int mid) {
        switch (mid) {
            case 0x01: return "O2/AF sensor bank 1 sensor 1";
            case 0x02: return "O2 sensor bank 1 sensor 2";
            case 0x05: return "O2/AF sensor bank 2 sensor 1";
            case 0x06: return "O2 sensor bank 2 sensor 2";
            case 0x21: return "Catalyst bank 1";
            case 0x22: return "Catalyst bank 2";
            case 0x31: return "EGR";
            case 0x35: return "VVT bank 1";
            case 0x36: return "VVT bank 2";
            case 0x39: return "EVAP (0.150\")";
            case 0x3A: return "EVAP (0.090\")";
            case 0x3B: return "EVAP (0.040\")";
            case 0x3C: return "EVAP (0.020\")";
            case 0x3D: return "Purge flow";
            case 0x41: return "O2/AF heater bank 1 sensor 1";
            case 0x42: return "O2 heater bank 1 sensor 2";
            case 0x45: return "O2/AF heater bank 2 sensor 1";
            case 0x46: return "O2 heater bank 2 sensor 2";
            case 0x71: return "Secondary air";
            case 0x81: return "Fuel system bank 1";
            case 0x82: return "Fuel system bank 2";
            case 0xA1: return "Misfire (all cylinders)";
            default:
                if (mid >= 0xA2 && mid <= 0xAD) return "Misfire cylinder " + (mid - 0xA1);
                return String.format("Monitor %02X", mid);
        }
    }

    /** Misfire monitors: TID 0x0B = average misfires over last 10 drive cycles, 0x0C = last/current cycle. */
    public static boolean isMisfireCylinder(int mid) { return mid >= 0xA2 && mid <= 0xAD; }
}
