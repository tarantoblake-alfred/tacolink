package com.tacolink.core.analysis;

import com.tacolink.core.obd.ObdClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds the truck's own "lights on" bit. Toyota modules report switch states as bits inside their mode 21 data
 * blocks, but which block and bit carries the headlight / tail-light signal isn't published for this truck. So:
 * read every block the truck answers with the lights off, on, and off again, and keep the bit that follows the
 * lights and nothing else.
 */
public final class TruckLightLearner {
    private TruckLightLearner() { }

    /**
     * Modules to try: engine, transmission, ABS, gauge cluster, A/C and airbag. Only request addresses (never another
     * module's reply address), and only mode 21, which reads data and changes nothing.
     */
    public static final int[] MODULES = {0x7E0, 0x7E1, 0x7B0, 0x7C0, 0x7C4, 0x780};

    /** Where the lights show up: one module, one data block, one byte, and which bits mean on. */
    public static final class Signal {
        public final int header, lid, index, mask, onBits, offBits;

        public Signal(int header, int lid, int index, int mask, int onBits, int offBits) {
            this.header = header; this.lid = lid; this.index = index; this.mask = mask; this.onBits = onBits; this.offBits = offBits;
        }

        /** True / false when the reply shows on / off; null when it shows neither. */
        public Boolean evaluate(byte[] payload) {
            if (payload == null || payload.length <= index || (payload[0] & 0xFF) != 0x61 || (payload.length > 1 && (payload[1] & 0xFF) != lid)) return null;
            int v = payload[index] & mask;
            if (v == onBits) return Boolean.TRUE;
            if (v == offBits) return Boolean.FALSE;
            return null;
        }

        public String request() { return String.format(Locale.US, "21%02X", lid); }

        public String encode() { return String.format(Locale.US, "%X,%X,%d,%X,%X,%X", header, lid, index, mask, onBits, offBits); }

        public static Signal decode(String s) {
            try {
                String[] p = s.split(",");
                return new Signal(Integer.parseInt(p[0], 16), Integer.parseInt(p[1], 16), Integer.parseInt(p[2]),
                        Integer.parseInt(p[3], 16), Integer.parseInt(p[4], 16), Integer.parseInt(p[5], 16));
            } catch (RuntimeException e) {
                return null;
            }
        }

        int rank() {
            int bits = Integer.bitCount(mask);
            int r = bits == 1 ? (mask == 1 ? 1 : 0) : 2;   // a lone switch bit is best; bit 0 may be a number's last digit
            return r;
        }

        public String describe() {
            return module(header) + " block " + String.format(Locale.US, "21 %02X", lid) + ", byte " + index
                    + (Integer.bitCount(mask) == 1 ? ", bit " + Integer.numberOfTrailingZeros(mask) : String.format(Locale.US, ", bits %02X", mask));
        }

        @Override public String toString() { return describe(); }
    }

    public static String module(int h) {
        switch (h) {
            case 0x7E0: return "engine computer";
            case 0x7E1: return "transmission computer";
            case 0x7B0: return "ABS module";
            case 0x7C0: return "gauge cluster";
            case 0x7C4: return "A/C module";
            default: return String.format(Locale.US, "module %03X", h);
        }
    }

    public interface Progress { boolean onProgress(int done, int total); }

    /** Every (module, block) the truck answers. Slow (up to a couple of minutes): ask once, then reuse. */
    public static List<int[]> discover(ObdClient obd, Progress progress) throws IOException {
        List<int[]> out = new ArrayList<int[]>();
        List<Integer> present = new ArrayList<Integer>();
        int done = 0;
        for (int h : MODULES) {
            Map<Integer, byte[]> r = obd.request(h, "2101", 500);
            if (!r.isEmpty()) present.add(h);
            if (progress != null && !progress.onProgress(++done, MODULES.length + 1)) return out;
        }
        int total = present.size() * 255;
        done = 0;
        for (int h : present) {
            for (int lid = 0x01; lid <= 0xFF; lid++) {
                if (progress != null && !progress.onProgress(done++, total)) return out;
                byte[] p = positive(obd.request(h, String.format(Locale.US, "21%02X", lid), 400), lid);
                if (p != null && p.length > 2) out.add(new int[]{h, lid});
            }
        }
        return out;
    }

    /** One reading of every block found by {@link #discover}. Keys are header*256 + block. */
    public static Map<Integer, byte[]> read(ObdClient obd, List<int[]> targets, Progress progress) throws IOException {
        Map<Integer, byte[]> m = new LinkedHashMap<Integer, byte[]>();
        int done = 0;
        for (int[] t : targets) {
            if (progress != null && !progress.onProgress(done++, targets.size())) break;
            byte[] p = positive(obd.request(t[0], String.format(Locale.US, "21%02X", t[1]), 400), t[1]);
            if (p != null) m.put(t[0] * 256 + t[1], p);
        }
        return m;
    }

    /** The positive answer to a mode 21 request for this block, from whichever module replied. */
    public static byte[] positive(Map<Integer, byte[]> replies, int lid) {
        for (byte[] p : replies.values()) {
            if (p.length > 1 && (p[0] & 0xFF) == 0x61 && (p[1] & 0xFF) == lid) return p;
        }
        return null;
    }

    /**
     * Bits that held steady in every reading with the lights off, held steady in every reading with them on, and
     * differ between the two. Readings come from switching the lights off, on, off and on again, so a value that
     * merely drifts can't line up by chance. Best first.
     */
    public static List<Signal> compare(List<Map<Integer, byte[]>> off, List<Map<Integer, byte[]>> on) {
        List<Signal> out = new ArrayList<Signal>();
        if (off.isEmpty() || on.isEmpty()) return out;
        for (Integer key : on.get(0).keySet()) {
            List<byte[]> offs = new ArrayList<byte[]>(), ons = new ArrayList<byte[]>();
            for (Map<Integer, byte[]> m : off) { byte[] b = m.get(key); if (b != null) offs.add(b); }
            for (Map<Integer, byte[]> m : on) { byte[] b = m.get(key); if (b != null) ons.add(b); }
            if (offs.size() != off.size() || ons.size() != on.size()) continue;
            int len = Integer.MAX_VALUE;
            for (byte[] b : offs) len = Math.min(len, b.length);
            for (byte[] b : ons) len = Math.min(len, b.length);
            for (int i = 2; i < len; i++) {
                int a = offs.get(0)[i] & 0xFF, b = ons.get(0)[i] & 0xFF;
                if (a == b) continue;
                boolean steady = true;
                for (byte[] x : offs) if ((x[i] & 0xFF) != a) { steady = false; break; }
                for (byte[] x : ons) if ((x[i] & 0xFF) != b) { steady = false; break; }
                if (!steady) continue;
                int mask = a ^ b;
                if (Integer.bitCount(mask) > 2) continue;   // a switch flips a bit or two; numbers that wander flip more
                out.add(new Signal(key / 256, key % 256, i, mask, b & mask, a & mask));
            }
        }
        Collections.sort(out, new Comparator<Signal>() {
            public int compare(Signal x, Signal y) { return x.rank() - y.rank(); }
        });
        return out;
    }
}
