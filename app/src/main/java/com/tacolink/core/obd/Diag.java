package com.tacolink.core.obd;

import java.util.ArrayList;
import java.util.List;

/** Parsing helpers for trouble codes (modes 03/07/0A), readiness (PID 01) and on-board test results (mode 06). */
public final class Diag {
    private Diag() {}

    /** Decode "43 nn AB CD AB CD..." (CAN format, first byte after the SID is the count). */
    public static List<String> parseDtcs(byte[] payload) {
        List<String> out = new ArrayList<String>();
        if (payload == null || payload.length < 2) return out;
        int start = 2; // CAN: SID, count, then pairs
        for (int i = start; i + 1 < payload.length; i += 2) {
            int a = payload[i] & 0xFF, b = payload[i + 1] & 0xFF;
            if (a == 0 && b == 0) continue;
            out.add(dtcString(a, b));
        }
        return out;
    }

    public static String dtcString(int a, int b) {
        char[] sys = {'P', 'C', 'B', 'U'};
        char letter = sys[(a & 0xC0) >> 6];
        int d1 = (a & 0x30) >> 4;
        return String.format("%c%d%X%02X", letter, d1, a & 0x0F, b);
    }

    /** One emissions monitor's state from PID 01. */
    public static final class Monitor {
        public final String name;
        public final boolean supported;
        public final boolean complete;
        Monitor(String name, boolean supported, boolean complete) { this.name = name; this.supported = supported; this.complete = complete; }
    }

    public static final class Readiness {
        public boolean mil;
        public int dtcCount;
        public final List<Monitor> monitors = new ArrayList<Monitor>();
        public int incompleteCount() {
            int n = 0;
            for (Monitor m : monitors) if (m.supported && !m.complete) n++;
            return n;
        }
    }

    /** PID 01 data bytes A,B,C,D (spark ignition engine). */
    public static Readiness parseReadiness(int[] d) {
        Readiness r = new Readiness();
        r.mil = (d[0] & 0x80) != 0;
        r.dtcCount = d[0] & 0x7F;
        // Continuous monitors: B bits 0-2 supported, 4-6 incomplete
        String[] cont = {"Misfire", "Fuel system", "Components"};
        for (int i = 0; i < 3; i++) {
            r.monitors.add(new Monitor(cont[i], (d[1] & (1 << i)) != 0, (d[1] & (1 << (i + 4))) == 0));
        }
        String[] nc = {"Catalyst", "Heated catalyst", "EVAP system", "Secondary air", "A/C refrigerant", "O2 / AF sensors", "O2 sensor heaters", "EGR / VVT"};
        for (int i = 0; i < 8; i++) {
            r.monitors.add(new Monitor(nc[i], (d[2] & (1 << i)) != 0, (d[3] & (1 << i)) == 0));
        }
        return r;
    }

    /** One mode 06 test result. */
    public static final class TestResult {
        public final int mid, tid, uasid;
        public final double value, min, max;
        public final String unit;
        TestResult(int mid, int tid, int uasid, double value, double min, double max, String unit) {
            this.mid = mid; this.tid = tid; this.uasid = uasid; this.value = value; this.min = min; this.max = max; this.unit = unit;
        }
        public boolean passed() { return value >= min - 1e-9 && value <= max + 1e-9; }
        /**
         * How close the result is to failing, 0 = right at a limit, 1 = in the middle/far away.
         * Only one-sided limits are common (min = 0 or max = 65535 scaled), so we measure distance to the
         * binding limit relative to that limit.
         */
        public double margin() {
            boolean signed = uasid >= 0x80;
            double lo = Mode06Units.scale(uasid, signed ? 0x8000 : 0);
            double hi = Mode06Units.scale(uasid, signed ? 0x7FFF : 0xFFFF);
            double eps = 1e-6 * Math.max(1, Math.abs(hi));
            boolean minBinding = min > lo + eps;
            boolean maxBinding = max < hi - eps;
            double m = 1;
            if (maxBinding) m = Math.min(m, (max - value) / Math.max(Math.abs(max), 1e-9));
            if (minBinding) m = Math.min(m, (value - min) / Math.max(Math.abs(min), 1e-9));
            return Math.max(-1, Math.min(1, m));
        }
        public String name() { return Mode06Units.midName(mid) + (tid >= 0x80 ? " (mfr test " + String.format("%02X", tid) + ")" : " test " + String.format("%02X", tid)); }
    }

    /** Parse a CAN mode 06 response: 46 then repeated [MID TID UASID V V MIN MIN MAX MAX]. */
    public static List<TestResult> parseMode06(byte[] payload) {
        List<TestResult> out = new ArrayList<TestResult>();
        if (payload == null || payload.length < 10 || (payload[0] & 0xFF) != 0x46) return out;
        for (int i = 1; i + 9 <= payload.length; i += 9) {
            int mid = payload[i] & 0xFF;
            int tid = payload[i + 1] & 0xFF;
            int u = payload[i + 2] & 0xFF;
            int v = ((payload[i + 3] & 0xFF) << 8) | (payload[i + 4] & 0xFF);
            int mn = ((payload[i + 5] & 0xFF) << 8) | (payload[i + 6] & 0xFF);
            int mx = ((payload[i + 7] & 0xFF) << 8) | (payload[i + 8] & 0xFF);
            out.add(new TestResult(mid, tid, u, Mode06Units.scale(u, v), Mode06Units.scale(u, mn), Mode06Units.scale(u, mx), Mode06Units.unit(u)));
        }
        return out;
    }
}
