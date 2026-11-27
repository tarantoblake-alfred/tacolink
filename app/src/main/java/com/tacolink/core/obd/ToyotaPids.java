package com.tacolink.core.obd;

import com.tacolink.core.vehicle.Sig;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Toyota-specific ("enhanced") data that standard OBD-II doesn't provide.
 *
 * The transmission temperatures for 2006-2009 2nd-gen Tacomas come from the community (Tacoma World, Torque
 * Pro custom PIDs): request 21 D9 on the engine ECU, bytes E-F = pan temp, G-H = torque converter outlet temp,
 * scaling raw/256 - 40 °C (the forum formula ((E*256+F)*7/100-400)/10 is the same thing in °F).
 * They are not from Toyota documentation, so every value is sanity-checked and the app labels them
 * "unverified" until they have been seen tracking sensibly on the truck.
 */
public final class ToyotaPids {
    private ToyotaPids() {}

    public static final class Enhanced {
        public final String sig;
        public final int header;
        public final String request;   // e.g. "21D9"
        public final int byteIndex;    // index of the first data byte after the 2-byte echo (A = 0)
        public final double minValid, maxValid;
        public final String source;
        Enhanced(String sig, int header, String request, int byteIndex, double minValid, double maxValid, String source) {
            this.sig = sig; this.header = header; this.request = request; this.byteIndex = byteIndex;
            this.minValid = minValid; this.maxValid = maxValid; this.source = source;
        }
        /** Decode from a positive response payload ("61 D9 A B C ..."). */
        public double decode(byte[] payload) {
            int i = 2 + byteIndex;
            if (payload == null || payload.length < i + 2) return Double.NaN;
            int raw = ((payload[i] & 0xFF) << 8) | (payload[i + 1] & 0xFF);
            double v = raw / 256.0 - 40;
            return (v < minValid || v > maxValid) ? Double.NaN : v;
        }
    }

    public static final List<Enhanced> GEN2_2006_2009 = new ArrayList<Enhanced>();
    static {
        GEN2_2006_2009.add(new Enhanced(Sig.ATF_PAN, ObdClient.ENGINE, "21D9", 4, -40, 180, "Tacoma World (gen2 2006-09), unverified"));
        GEN2_2006_2009.add(new Enhanced(Sig.ATF_CONV, ObdClient.ENGINE, "21D9", 6, -40, 180, "Tacoma World (gen2 2006-09), unverified"));
    }
    /** 2010-2015 trucks use 21 82 instead; kept as a fallback if 21 D9 gives nothing. */
    public static final List<Enhanced> GEN2_2010_2015 = new ArrayList<Enhanced>();
    static {
        GEN2_2010_2015.add(new Enhanced(Sig.ATF_PAN, ObdClient.ENGINE, "2182", 0, -40, 180, "Tacoma World (gen2 2010-15), unverified"));
        GEN2_2010_2015.add(new Enhanced(Sig.ATF_CONV, ObdClient.ENGINE, "2182", 2, -40, 180, "Tacoma World (gen2 2010-15), unverified"));
    }

    /**
     * Data capture used to verify and discover enhanced data: asks each Toyota module for every mode 21 local
     * identifier and records the raw answers. The output (plain text) can be shared for analysis.
     */
    public static String capture(ObdClient obd, int[] headers, ProgressListener progress) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# TacoLink enhanced data capture\n");
        int total = headers.length * 255, done = 0;
        for (int h : headers) {
            sb.append(String.format("## module %03X\n", h));
            for (int id = 0x01; id <= 0xFF; id++) {
                done++;
                if (progress != null && !progress.onProgress(done, total)) return sb.toString();
                String req = String.format("21%02X", id);
                Map<Integer, byte[]> r = obd.request(h, req, 400);
                for (Map.Entry<Integer, byte[]> e : r.entrySet()) {
                    byte[] p = e.getValue();
                    if (p.length > 0 && (p[0] & 0xFF) == 0x61) {
                        sb.append(String.format("%s %03X %s\n", req, e.getKey(), ObdClient.bytesToHex(p)));
                    }
                }
            }
        }
        return sb.toString();
    }

    public interface ProgressListener {
        /** @return false to cancel */
        boolean onProgress(int done, int total);
    }
}
