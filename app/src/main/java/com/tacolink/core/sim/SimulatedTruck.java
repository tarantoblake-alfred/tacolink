package com.tacolink.core.sim;

import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.obd.Transport;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A pretend 2009 Tacoma behind a pretend ELM327 adapter. Used for Demo mode (so the app can be tried before the
 * adapter arrives) and for automated tests. It answers the same commands a real truck would, with realistic
 * values that evolve over time, and can inject faults (a vacuum leak, a lazy thermostat, a weak coil...).
 */
public class SimulatedTruck implements Transport {
    private static final Charset ASCII = Charset.forName("US-ASCII");

    public static class Faults {
        public boolean vacuumLeakBank1 = false;   // lean at idle on bank 1
        public boolean thermostatStuckOpen = false;
        public boolean weakCoilCyl3 = false;      // misfire counts climbing on cylinder 3
        public boolean lowCharging = false;
        public boolean towingHeat = false;        // ATF climbs like towing up a grade
        public boolean pendingP0171 = false;
        public boolean agingCatBank2 = false;     // catalyst test passing with little margin
        public double outsideC = 24;              // outside temperature (cold start when below ~7 °C)
        public double engineOffAt = -1;           // seconds after start when the engine is switched off (-1 = never)
        public boolean bearingFrontLeft = false;  // front-left wheel speed signal unsteady with dropouts
        public boolean brakeFluidLow = false;     // reservoir switch goes low after 5 minutes
        public volatile boolean headlights = false; // the light switch (the engine computer sees it as an electrical load)
    }

    private final TruckEngine.Clock clock;
    public final Faults faults;
    private final StringBuilder out = new StringBuilder();
    private final long startMs;
    private String header = "7DF";
    private boolean headers = true, spaces = true;
    private boolean closed = false;
    private boolean codesCleared = false;
    /** Driving script length in seconds (loops). */
    private static final int LOOP = 1800;

    public SimulatedTruck(TruckEngine.Clock clock, Faults faults) {
        this.clock = clock;
        this.faults = faults == null ? new Faults() : faults;
        this.startMs = clock.now();
    }

    public String name() { return "Demo truck (simulated)"; }

    public synchronized void write(byte[] data) throws IOException {
        if (closed) throw new IOException("closed");
        String cmd = new String(data, ASCII).trim().toUpperCase(Locale.US).replace(" ", "");
        String resp = handle(cmd);
        out.append(resp).append("\r\r>");
    }

    public synchronized int read(byte[] buf, int timeoutMs) throws IOException {
        if (closed) return -1;
        if (out.length() == 0) return 0;
        byte[] b = out.toString().getBytes(ASCII);
        int n = Math.min(buf.length, b.length);
        System.arraycopy(b, 0, buf, 0, n);
        out.delete(0, n);
        return n;
    }

    public synchronized void close() { closed = true; }

    // ---- simulated physics -------------------------------------------------------------------------------

    private double t() { return (clock.now() - startMs) / 1000.0; }

    /** Speed profile (km/h, as the ECU reports for stock tires): idle, town, highway, idle, repeat. */
    boolean engineOff() { return faults.engineOffAt >= 0 && t() >= faults.engineOffAt; }

    double speed() {
        if (engineOff()) return 0;
        double s = t() % LOOP;
        if (s < 150) return 0;                                   // warm-up idle
        if (s < 400) return 40 + 15 * Math.sin(s / 20.0);        // town
        if (s < 430) return 40 + (s - 400) * 2;                  // on-ramp
        if (s < 1500) return 100 + 3 * Math.sin(s / 37.0);      // highway
        if (s < 1530) return Math.max(0, 100 - (s - 1500) * 3.4);
        return 0;                                                // idle at a stop
    }

    double rpm() {
        if (engineOff()) return 0;
        double v = speed();
        double base = 680 + (faults.weakCoilCyl3 ? 25 * Math.sin(t() * 3.1) : 3 * Math.sin(t()));
        if (v < 1) return base;
        double ratio;
        if (v < 25) ratio = 3.52; else if (v < 45) ratio = 2.042; else if (v < 65) ratio = 1.4; else if (v < 90) ratio = 1.0; else ratio = 0.716;
        // stock tire 30.6": rpm per km/h = 1000/(pi*0.777)/60*ratio*3.73
        double r = v * 1000 / (Math.PI * 0.7775) / 60 * ratio * 3.73;
        return Math.max(base, r * 1.02);
    }

    double ect() {
        double warmMax = faults.thermostatStuckOpen ? (speed() > 60 ? 70 : 78) : 90;
        double start = Math.min(18, faults.outsideC);
        double c = start + (warmMax - start) * (1 - Math.exp(-t() / (faults.thermostatStuckOpen ? 900 : 320)));
        if (faults.towingHeat && t() > 900) c = Math.min(108, c + (t() - 900) / 40);
        return c;
    }

    double atf() {
        double a = 18 + 62 * (1 - Math.exp(-t() / 700));
        if (faults.towingHeat && t() > 600) a = Math.min(125, a + (t() - 600) / 12);
        return a;
    }

    boolean idling() { return speed() < 1; }

    /** Speed dt seconds ago (for the brake pedal). */
    private double prevSpeed(double dt) {
        long save = 0;
        double s = (t() - dt);
        if (s < 0 || engineOff()) return speed();
        double tt = s % LOOP;
        if (tt < 150) return 0;
        if (tt < 400) return 40 + 15 * Math.sin(tt / 20.0);
        if (tt < 430) return 40 + (tt - 400) * 2;
        if (tt < 1500) return 100 + 3 * Math.sin(tt / 37.0);
        if (tt < 1530) return Math.max(0, 100 - (tt - 1500) * 3.4);
        return 0;
    }

    double ltft(int bank) {
        double v = bank == 1 ? 2.3 : 1.6;
        if (faults.vacuumLeakBank1 && bank == 1) v += idling() ? 14 : 5;
        return v;
    }

    double stft(int bank) { return 1.5 * Math.sin(t() * (bank == 1 ? 1.7 : 2.3)); }

    /** Airflow from a speed-density estimate: 4.0 L, half the displacement per revolution, ~1.2 g/L air. */
    double maf() {
        return Math.max(3.4, 0.04 * rpm() * load() / 100.0);
    }

    double load() {
        if (idling()) return 17;
        double v = speed();
        return Math.min(95, 28 + v * 0.25 + (faults.towingHeat ? 25 : 0));
    }

    double voltage() {
        if (faults.lowCharging) return 12.7;
        return 14.1 + 0.05 * Math.sin(t() / 30);
    }

    // ---- protocol ----------------------------------------------------------------------------------------

    private String handle(String cmd) {
        if (cmd.startsWith("AT")) return at(cmd.substring(2));
        if (cmd.startsWith("ST")) return "?";
        if (!cmd.matches("[0-9A-F]+") || cmd.length() % 2 != 0) return "?";
        int mode = Integer.parseInt(cmd.substring(0, 2), 16);
        int hdr = Integer.parseInt(header, 16);
        int ecu = hdr == 0x7DF ? 0x7E8 : hdr + 8;
        boolean engineAddressed = hdr == 0x7DF || hdr == 0x7E0;
        switch (mode) {
            case 0x01: return engineAddressed ? frames(ecu, mode01(cmd.substring(2))) : "NO DATA";
            case 0x02: return engineAddressed ? frames(ecu, mode02(cmd.substring(2))) : "NO DATA";
            case 0x03: return engineAddressed ? frames(ecu, dtcPayload(0x43, codesCleared ? new String[0] : current())) : "NO DATA";
            case 0x04: codesCleared = true; return engineAddressed ? frames(ecu, new int[]{0x44}) : "NO DATA";
            case 0x06: return engineAddressed ? frames(ecu, mode06(Integer.parseInt(cmd.substring(2, 4), 16))) : "NO DATA";
            case 0x07: return engineAddressed ? frames(ecu, dtcPayload(0x47, pending())) : "NO DATA";
            case 0x0A: return engineAddressed ? frames(ecu, dtcPayload(0x4A, new String[0])) : "NO DATA";
            case 0x21: return mode21(hdr, ecu, Integer.parseInt(cmd.substring(2, 4), 16));
            default: return "NO DATA";
        }
    }

    private String at(String c) {
        if (c.equals("Z")) return "ELM327 v1.5";
        if (c.equals("I")) return "ELM327 v1.5";
        if (c.equals("RV")) return String.format(Locale.US, "%.1fV", rpm() > 0 ? voltage() : 12.5);
        if (c.equals("DP")) return "ISO 15765-4 (CAN 11/500)";
        if (c.startsWith("SH")) { header = c.substring(2); return "OK"; }
        if (c.equals("H1")) { headers = true; return "OK"; }
        if (c.equals("H0")) { headers = false; return "OK"; }
        if (c.equals("S0")) { spaces = false; return "OK"; }
        if (c.equals("S1")) { spaces = true; return "OK"; }
        return "OK";
    }

    private static final int[] SUPPORTED = {0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x15, 0x19,
            0x1C, 0x1F, 0x20, 0x21, 0x2E, 0x2F, 0x31, 0x33, 0x34, 0x38, 0x3C, 0x3D, 0x40, 0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x49, 0x4A,
            0x4C, 0x4D, 0x4E};

    private int[] bitmap(int base) {
        int[] d = new int[4];
        for (int pid : SUPPORTED) {
            if (pid == 0x2F && !hasPid2F) continue;
            if (pid > base && pid <= base + 0x20) {
                int idx = pid - base - 1;
                d[idx / 8] |= 0x80 >> (idx % 8);
            }
        }
        return d;
    }

    private int[] mode01(String pids) {
        List<Integer> out = new ArrayList<Integer>();
        out.add(0x41);
        for (int i = 0; i + 2 <= pids.length(); i += 2) {
            int pid = Integer.parseInt(pids.substring(i, i + 2), 16);
            int[] d = pidData(pid);
            if (d == null) continue;
            out.add(pid);
            for (int x : d) out.add(x);
        }
        if (out.size() == 1) return null;
        return toArray(out);
    }

    private int[] pidData(int pid) {
        switch (pid) {
            case 0x00: case 0x20: case 0x40: case 0x60: return pid == 0x60 ? null : bitmap(pid);
            case 0x01: {
                boolean mil = current().length > 0 && !codesCleared;
                return new int[]{(mil ? 0x80 : 0) | (codesCleared ? 0 : current().length), 0x07, 0x65, codesCleared ? 0x65 : 0x00};
            }
            case 0x04: return b1(load() * 255 / 100);
            case 0x05: return b1(ect() + 40);
            case 0x06: return b1(stft(1) * 128 / 100 + 128);
            case 0x07: return b1(ltft(1) * 128 / 100 + 128);
            case 0x08: return b1(stft(2) * 128 / 100 + 128);
            case 0x09: return b1(ltft(2) * 128 / 100 + 128);
            case 0x0C: return b2(rpm() * 4);
            case 0x0D: return b1(speed());
            case 0x0E: return b1((12 + 8 * Math.sin(t() / 5)) * 2 + 128);
            case 0x0F: return b1(Math.round(faults.outsideC) + 40);
            case 0x10: return b2(maf() * 100);
            case 0x11: return b1((idling() ? 14 : 20 + load() / 3) * 255 / 100);
            case 0x15: return new int[]{(int) ((0.68 + 0.04 * Math.sin(t() / 7)) * 200), 0xFF};
            case 0x19: return new int[]{(int) ((0.66 + 0.04 * Math.sin(t() / 9)) * 200), 0xFF};
            case 0x1F: return b2(t());
            case 0x2F: return hasPid2F ? b1(fuelPct() * 255 / 100) : null;
            case 0x31: return b2(codesCleared ? 0 : 3120);
            case 0x33: return b1(99);
            case 0x34: case 0x38: { int l = (int) ((1.0 + 0.01 * Math.sin(t())) * 32768); return new int[]{l >> 8, l & 0xFF, 0x80, 0x00}; }
            case 0x3C: case 0x3D: return b2(((idling() ? 420 : 610) + 40) * 10);
            case 0x42: return b2(voltage() * 1000);
            case 0x43: return b2(load() * 255 / 100 * 0.9);
            case 0x44: { int l = (int) (1.0 * 32768); return new int[]{l >> 8, l & 0xFF}; }
            case 0x46: return b1(12 + 40);
            case 0x49: return b1((idling() ? 15 : 25) * 255 / 100);
            default:
                for (int s : SUPPORTED) if (s == pid) return zeros(pid);
                return null;
        }
    }

    private int[] zeros(int pid) {
        int n = com.tacolink.core.obd.Pids.length(pid);
        if (n == 0) return null;
        return new int[n];
    }

    private int[] mode02(String req) {
        if (req.length() < 4) return null;
        int pid = Integer.parseInt(req.substring(0, 2), 16);
        if (current().length == 0) return null;
        int[] d = pidData(pid);
        if (d == null) return null;
        int[] out = new int[3 + d.length];
        out[0] = 0x42; out[1] = pid; out[2] = 0;
        System.arraycopy(d, 0, out, 3, d.length);
        return out;
    }

    private String[] current() { return new String[0]; }

    private String[] pending() {
        if (faults.pendingP0171 && t() > 600 && !codesCleared) return new String[]{"P0171"};
        return new String[0];
    }

    private int[] dtcPayload(int sid, String[] codes) {
        int[] out = new int[2 + codes.length * 2];
        out[0] = sid;
        out[1] = codes.length;
        for (int i = 0; i < codes.length; i++) {
            String c = codes[i];
            int sys = "PCBU".indexOf(c.charAt(0));
            int a = (sys << 6) | (Integer.parseInt(c.substring(1, 2)) << 4) | Integer.parseInt(c.substring(2, 3), 16);
            out[2 + i * 2] = a;
            out[3 + i * 2] = Integer.parseInt(c.substring(3, 5), 16);
        }
        return out;
    }

    private int[] mode06(int mid) {
        if (mid % 0x20 == 0) {
            int[] mids = {0x01, 0x02, 0x05, 0x06, 0x21, 0x22, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5, 0xA6, 0xA7};
            int[] d = new int[4];
            for (int m : mids) if (m > mid && m <= mid + 0x20) { int idx = m - mid - 1; d[idx / 8] |= 0x80 >> (idx % 8); }
            if (mid < 0xA0) { int idx = 0x1F; d[idx / 8] |= 0x80 >> (idx % 8); } // more ranges follow
            return new int[]{0x46, mid, d[0], d[1], d[2], d[3]};
        }
        List<Integer> out = new ArrayList<Integer>();
        out.add(0x46);
        if (mid >= 0xA2 && mid <= 0xA7) {
            int cyl = mid - 0xA1;
            int avg = (faults.weakCoilCyl3 && cyl == 3) ? 18 : (cyl % 2);
            rec(out, mid, 0x0B, 0x24, avg, 0, 0xFFFF);
            rec(out, mid, 0x0C, 0x24, avg, 0, 0xFFFF);
        } else if (mid == 0x21 || mid == 0x22) {
            rec(out, mid, 0x80, 0x01, (mid == 0x22 && faults.agingCatBank2) ? 170 : 110, 0, 185);
            rec(out, mid, 0x82, 0x01, 40, 0, 300);
        } else if (mid == 0x01 || mid == 0x05 || mid == 0x02 || mid == 0x06) {
            rec(out, mid, 0x81, 0x0B, 900, 400, 0xFFFF);
        } else if (mid == 0xA1) {
            rec(out, mid, 0x0B, 0x24, 0, 0, 0xFFFF);
        } else {
            return null;
        }
        return toArray(out);
    }

    private static void rec(List<Integer> out, int mid, int tid, int u, int v, int mn, int mx) {
        out.add(mid); out.add(tid); out.add(u);
        out.add(v >> 8); out.add(v & 0xFF); out.add(mn >> 8); out.add(mn & 0xFF); out.add(mx >> 8); out.add(mx & 0xFF);
    }

    /** Like the real 2009 Tacoma, the demo truck has no standard fuel-level PID unless this is set (tests use it). */
    public boolean hasPid2F = false;

    private double fuelPct() { return Math.max(5, 62 - t() / 120); }

    private String mode21(int hdr, int ecu, int id) {
        if (hdr == 0x7E0 && id == 0xD9) {
            int pan = (int) ((atf() + 40) * 256), conv = (int) ((atf() + 6 + 40) * 256);
            return frames(ecu, new int[]{0x61, 0xD9, 0x00, 0x12, 0x34, 0x56, pan >> 8, pan & 0xFF, conv >> 8, conv & 0xFF, 0x00, 0x00});
        }
        if (hdr == 0x7E0 && id == 0xC1) {
            // Status block: a changing analog value, a fixed bit (A/C off), and bit 2 = electrical load (lights).
            int volts = (int) Math.round((14.1 + Math.sin(t() / 3.0) * 0.08) * 10);
            int status = 0x41 | (faults.headlights ? 0x04 : 0x00);
            return frames(ecu, new int[]{0x61, 0xC1, (int) (rpm() / 64) & 0xFF, volts, status, 0x10});
        }
        if (hdr == 0x7C0 && id == 0x29) {
            // Gauge cluster fuel level in liters, with a little slosh.
            int liters = (int) Math.round(fuelPct() / 100.0 * 79.9 + Math.sin(t() / 7.0) * 1.5);
            return frames(ecu, new int[]{0x61, 0x29, Math.max(1, Math.min(254, liters)), 0x00});
        }
        if (hdr == 0x7B0 && id == 0x03) {
            // Wheel speeds FR, FL, RR, RL in 1.28 km/h counts (OBDb scaling), small tire-to-tire differences.
            double v = speed() / 1.28;
            int fr = (int) Math.round(v * 1.004), rr = (int) Math.round(v * 0.998), rl = (int) Math.round(v * 1.001);
            double flv = v;
            if (faults.bearingFrontLeft && v > 5) {
                flv = v * (1 + 0.09 * Math.sin(t() * 2.7) * Math.sin(t() * 0.9));
                if (((int) t()) % 97 == 0) flv = 0;   // occasional dropout
            }
            int fl = (int) Math.round(flv);
            return frames(ecu, new int[]{0x61, 0x03, fr, fl, rr, rl, 0, 0});
        }
        if (hdr == 0x7B0 && id == 0x1F) {
            boolean slowing = speed() > 1 && speed() < prevSpeed(1.0) - 0.8;
            return frames(ecu, new int[]{0x61, 0x1F, slowing ? 0x80 : 0x00});
        }
        if (hdr == 0x7B0 && id == 0x1D) {
            boolean low = faults.brakeFluidLow && t() > 300;
            return frames(ecu, new int[]{0x61, 0x1D, low ? 0x40 : 0x00});
        }
        return frames(ecu, new int[]{0x7F, 0x21, 0x12});
    }

    /** Format a payload as CAN frames the way an ELM327 prints them (with headers, spaces per setting). */
    private String frames(int ecu, int[] payload) {
        if (payload == null) return "NO DATA";
        List<String> lines = new ArrayList<String>();
        String h = String.format("%03X", ecu);
        if (payload.length <= 7) {
            int[] f = new int[8];
            f[0] = payload.length;
            System.arraycopy(payload, 0, f, 1, payload.length);
            lines.add(line(h, f));
        } else {
            int[] f = new int[8];
            f[0] = 0x10 | ((payload.length >> 8) & 0x0F);
            f[1] = payload.length & 0xFF;
            System.arraycopy(payload, 0, f, 2, 6);
            lines.add(line(h, f));
            int idx = 6, seq = 1;
            while (idx < payload.length) {
                int[] c = new int[8];
                c[0] = 0x20 | (seq & 0x0F);
                int n = Math.min(7, payload.length - idx);
                System.arraycopy(payload, idx, c, 1, n);
                lines.add(line(h, c));
                idx += n; seq++;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines) { if (sb.length() > 0) sb.append('\r'); sb.append(l); }
        return sb.toString();
    }

    private String line(String h, int[] f) {
        StringBuilder sb = new StringBuilder();
        if (headers) sb.append(h).append(spaces ? " " : "");
        for (int i = 0; i < f.length; i++) {
            sb.append(String.format("%02X", f[i] & 0xFF));
            if (spaces && i < f.length - 1) sb.append(' ');
        }
        return sb.toString();
    }

    private static int[] b1(double v) { return new int[]{clamp((int) Math.round(v), 0, 255)}; }
    private static int[] b2(double v) { int x = clamp((int) Math.round(v), 0, 65535); return new int[]{x >> 8, x & 0xFF}; }
    private static int clamp(int v, int a, int b) { return Math.max(a, Math.min(b, v)); }
    private static int[] toArray(List<Integer> l) { int[] a = new int[l.size()]; for (int i = 0; i < a.length; i++) a[i] = l.get(i); return a; }
}
