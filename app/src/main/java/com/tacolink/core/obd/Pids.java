package com.tacolink.core.obd;

import com.tacolink.core.vehicle.Sig;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Standard SAE J1979 mode 01 parameters used by the app, with their byte lengths and formulas. */
public final class Pids {
    private Pids() {}

    public interface Decoder { double decode(int[] d); }

    public static final class Pid {
        public final int id;
        public final String sig;
        public final int len;
        public final Decoder dec;
        Pid(int id, String sig, int len, Decoder dec) { this.id = id; this.sig = sig; this.len = len; this.dec = dec; }
    }

    public static final Map<Integer, Pid> ALL = new LinkedHashMap<Integer, Pid>();
    /** Data byte lengths of every mode 01 PID (needed to split multi-PID responses). */
    private static final int[] LEN = new int[0x100];

    private static void add(int id, String sig, int len, Decoder d) {
        ALL.put(id, new Pid(id, sig, len, d));
    }

    static {
        add(0x04, Sig.LOAD, 1, new Decoder() { public double decode(int[] d) { return d[0] * 100.0 / 255; } });
        add(0x05, Sig.ECT, 1, new Decoder() { public double decode(int[] d) { return d[0] - 40; } });
        add(0x06, Sig.STFT1, 1, new Decoder() { public double decode(int[] d) { return (d[0] - 128) * 100.0 / 128; } });
        add(0x07, Sig.LTFT1, 1, new Decoder() { public double decode(int[] d) { return (d[0] - 128) * 100.0 / 128; } });
        add(0x08, Sig.STFT2, 1, new Decoder() { public double decode(int[] d) { return (d[0] - 128) * 100.0 / 128; } });
        add(0x09, Sig.LTFT2, 1, new Decoder() { public double decode(int[] d) { return (d[0] - 128) * 100.0 / 128; } });
        add(0x0B, Sig.MAP, 1, new Decoder() { public double decode(int[] d) { return d[0]; } });
        add(0x0C, Sig.RPM, 2, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) / 4.0; } });
        add(0x0D, Sig.SPEED_OBD, 1, new Decoder() { public double decode(int[] d) { return d[0]; } });
        add(0x0E, Sig.TIMING, 1, new Decoder() { public double decode(int[] d) { return d[0] / 2.0 - 64; } });
        add(0x0F, Sig.IAT, 1, new Decoder() { public double decode(int[] d) { return d[0] - 40; } });
        add(0x10, Sig.MAF, 2, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) / 100.0; } });
        add(0x11, Sig.THROTTLE, 1, new Decoder() { public double decode(int[] d) { return d[0] * 100.0 / 255; } });
        // Downstream (post-cat) O2 sensors. Location depends on PID 13; on the 1GR-FE: 0x15 = B1S2, 0x19 = B2S2.
        add(0x15, Sig.O2_B1S2, 2, new Decoder() { public double decode(int[] d) { return d[0] / 200.0; } });
        add(0x19, Sig.O2_B2S2, 2, new Decoder() { public double decode(int[] d) { return d[0] / 200.0; } });
        add(0x1F, Sig.RUNTIME, 2, new Decoder() { public double decode(int[] d) { return d[0] * 256 + d[1]; } });
        add(0x2F, Sig.FUEL_LEVEL, 1, new Decoder() { public double decode(int[] d) { return d[0] * 100.0 / 255; } });
        add(0x31, Sig.DIST_SINCE_CLEAR, 2, new Decoder() { public double decode(int[] d) { return d[0] * 256 + d[1]; } });
        add(0x33, Sig.BARO, 1, new Decoder() { public double decode(int[] d) { return d[0]; } });
        // Wide-range air/fuel sensors (upstream): equivalence ratio + current.
        add(0x34, Sig.AF_B1S1, 4, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) * 2.0 / 65536; } });
        add(0x38, Sig.AF_B2S1, 4, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) * 2.0 / 65536; } });
        add(0x3C, Sig.CAT_B1S1, 2, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) / 10.0 - 40; } });
        add(0x3D, Sig.CAT_B2S1, 2, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) / 10.0 - 40; } });
        add(0x42, Sig.VOLTAGE, 2, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) / 1000.0; } });
        add(0x43, Sig.ABS_LOAD, 2, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) * 100.0 / 255; } });
        add(0x44, Sig.LAMBDA_CMD, 2, new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) * 2.0 / 65536; } });
        add(0x46, Sig.AMBIENT, 1, new Decoder() { public double decode(int[] d) { return d[0] - 40; } });
        add(0x49, Sig.PEDAL, 1, new Decoder() { public double decode(int[] d) { return d[0] * 100.0 / 255; } });

        // Extra readings, polled only while the Diagnostics page is open
        Decoder rawA = new Decoder() { public double decode(int[] d) { return d[0]; } };
        Decoder pctA = new Decoder() { public double decode(int[] d) { return d[0] * 100.0 / 255; } };
        Decoder wordAB = new Decoder() { public double decode(int[] d) { return d[0] * 256 + d[1]; } };
        Decoder o2v = new Decoder() { public double decode(int[] d) { return d[0] / 200.0; } };
        Decoder catT = new Decoder() { public double decode(int[] d) { return (d[0] * 256 + d[1]) / 10.0 - 40; } };
        add(0x03, "pid_03", 2, rawA);                                   // fuel system status
        add(0x0A, "pid_0A", 1, new Decoder() { public double decode(int[] d) { return d[0] * 3; } });
        add(0x12, "pid_12", 1, rawA);
        add(0x13, "pid_13", 1, rawA);
        add(0x14, "pid_14", 2, o2v); add(0x16, "pid_16", 2, o2v); add(0x17, "pid_17", 2, o2v);
        add(0x18, "pid_18", 2, o2v); add(0x1A, "pid_1A", 2, o2v); add(0x1B, "pid_1B", 2, o2v);
        add(0x1C, "pid_1C", 1, rawA);
        add(0x21, "pid_21", 2, wordAB);
        add(0x2C, "pid_2C", 1, pctA);
        add(0x2D, "pid_2D", 1, new Decoder() { public double decode(int[] d) { return (d[0] - 128) * 100.0 / 128; } });
        add(0x2E, "pid_2E", 1, pctA);
        add(0x30, "pid_30", 1, rawA);
        add(0x32, "pid_32", 2, new Decoder() { public double decode(int[] d) { int v = d[0] * 256 + d[1]; if (v >= 0x8000) v -= 0x10000; return v / 4.0; } });
        add(0x3E, "pid_3E", 2, catT); add(0x3F, "pid_3F", 2, catT);
        add(0x45, "pid_45", 1, pctA); add(0x47, "pid_47", 1, pctA); add(0x48, "pid_48", 1, pctA);
        add(0x4A, "pid_4A", 1, pctA); add(0x4B, "pid_4B", 1, pctA); add(0x4C, "pid_4C", 1, pctA);
        add(0x4D, "pid_4D", 2, wordAB); add(0x4E, "pid_4E", 2, wordAB);
        add(0x51, "pid_51", 1, rawA);

        // Byte lengths for all PIDs that may appear in responses (SAE J1979).
        int[][] lens = {
            {0x00,4},{0x01,4},{0x02,2},{0x03,2},{0x04,1},{0x05,1},{0x06,1},{0x07,1},{0x08,1},{0x09,1},{0x0A,1},{0x0B,1},
            {0x0C,2},{0x0D,1},{0x0E,1},{0x0F,1},{0x10,2},{0x11,1},{0x12,1},{0x13,1},{0x14,2},{0x15,2},{0x16,2},{0x17,2},
            {0x18,2},{0x19,2},{0x1A,2},{0x1B,2},{0x1C,1},{0x1D,1},{0x1E,1},{0x1F,2},{0x20,4},{0x21,2},{0x22,2},{0x23,2},
            {0x24,4},{0x25,4},{0x26,4},{0x27,4},{0x28,4},{0x29,4},{0x2A,4},{0x2B,4},{0x2C,1},{0x2D,1},{0x2E,1},{0x2F,1},
            {0x30,1},{0x31,2},{0x32,2},{0x33,1},{0x34,4},{0x35,4},{0x36,4},{0x37,4},{0x38,4},{0x39,4},{0x3A,4},{0x3B,4},
            {0x3C,2},{0x3D,2},{0x3E,2},{0x3F,2},{0x40,4},{0x41,4},{0x42,2},{0x43,2},{0x44,2},{0x45,1},{0x46,1},{0x47,1},
            {0x48,1},{0x49,1},{0x4A,1},{0x4B,1},{0x4C,1},{0x4D,2},{0x4E,2},{0x4F,4},{0x50,4},{0x51,1},{0x52,1},{0x60,4},
            {0x80,4},{0xA0,4},{0xC0,4}
        };
        for (int[] l : lens) LEN[l[0]] = l[1];
    }

    public static int length(int pid) { return LEN[pid & 0xFF]; }

    /**
     * Split a mode 01 response payload ("41 pid data pid data ...") into PID → data bytes.
     * Returns an empty map if the payload cannot be parsed unambiguously.
     */
    public static Map<Integer, int[]> splitMode01(byte[] payload) {
        Map<Integer, int[]> out = new LinkedHashMap<Integer, int[]>();
        if (payload == null || payload.length < 2 || (payload[0] & 0xFF) != 0x41) return out;
        int i = 1;
        while (i < payload.length) {
            int pid = payload[i] & 0xFF;
            int len = LEN[pid];
            if (len == 0 || i + 1 + len > payload.length) break;
            int[] d = new int[len];
            for (int k = 0; k < len; k++) d[k] = payload[i + 1 + k] & 0xFF;
            out.put(pid, d);
            i += 1 + len;
        }
        return out;
    }

    /** Decode the supported-PID bitmaps (PIDs 00, 20, 40...) into a list of supported PIDs. */
    public static List<Integer> supportedFromBitmap(int basePid, int[] d) {
        List<Integer> out = new ArrayList<Integer>();
        for (int byteIdx = 0; byteIdx < 4; byteIdx++) {
            for (int bit = 0; bit < 8; bit++) {
                if ((d[byteIdx] & (0x80 >> bit)) != 0) out.add(basePid + byteIdx * 8 + bit + 1);
            }
        }
        return out;
    }
}
