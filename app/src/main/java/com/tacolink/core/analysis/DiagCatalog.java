package com.tacolink.core.analysis;

import com.tacolink.core.obd.Pids;
import com.tacolink.core.vehicle.LiveData;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.Units;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Diagnostics mode: every reading the engine computer offers, shown in US units next to what's normal for a
 * 2009 Tacoma 4.0L (1GR-FE), with anything unusual flagged. Ranges depend on conditions (warm idle vs cruise),
 * so a reading is only judged when the engine is in the state its range applies to.
 */
public final class DiagCatalog {
    private DiagCatalog() {}

    public enum Flag { OK, ODD, BAD, INFO }

    /** Engine state used to decide which ranges apply. */
    public static final class Context {
        public boolean running, warm, idle, cruise;
        public static Context from(LiveData d, long now) {
            Context c = new Context();
            double rpm = d.get(Sig.RPM, now, 5000), ect = d.get(Sig.ECT, now, 15000), spd = d.get(Sig.SPEED, now, 5000);
            c.running = !Double.isNaN(rpm) && rpm > 400;
            c.warm = !Double.isNaN(ect) && ect >= 80;
            c.idle = c.running && c.warm && !Double.isNaN(spd) && spd < 2 && rpm < 1100;
            c.cruise = c.running && c.warm && !Double.isNaN(spd) && spd > 60;
            return c;
        }
    }

    public static final class Row {
        public int pid;
        public String name, value, normal, note = "";
        public Flag flag = Flag.INFO;
    }

    private interface Judge { void judge(double v, Context c, Row r); }

    private static final class Def {
        final String name; final String unit; final int decimals; final Judge judge; final String normal;
        Def(String name, String unit, int decimals, String normal, Judge judge) {
            this.name = name; this.unit = unit; this.decimals = decimals; this.normal = normal; this.judge = judge;
        }
    }

    private static final Map<Integer, Def> DEFS = new LinkedHashMap<Integer, Def>();

    /** Judge helper: OK inside [lo,hi], ODD within the margin, BAD beyond. */
    private static Judge range(final double lo, final double hi, final double margin, final String when) {
        return new Judge() {
            public void judge(double v, Context c, Row r) {
                if (!applies(when, c)) { r.flag = Flag.INFO; r.note = "judged " + whenText(when); return; }
                if (v >= lo && v <= hi) r.flag = Flag.OK;
                else if (v >= lo - margin && v <= hi + margin) { r.flag = Flag.ODD; r.note = v < lo ? "a little low" : "a little high"; }
                else { r.flag = Flag.BAD; r.note = v < lo ? "low" : "high"; }
            }
        };
    }

    private static boolean applies(String when, Context c) {
        if ("any".equals(when)) return true;
        if ("running".equals(when)) return c.running;
        if ("warm".equals(when)) return c.running && c.warm;
        if ("idle".equals(when)) return c.idle;
        if ("cruise".equals(when)) return c.cruise;
        if ("off".equals(when)) return !c.running;
        return true;
    }

    private static String whenText(String when) {
        if ("idle".equals(when)) return "at warm idle";
        if ("cruise".equals(when)) return "at warm cruise";
        if ("warm".equals(when)) return "once warmed up";
        if ("running".equals(when)) return "with the engine running";
        return "";
    }

    private static final Judge INFO = new Judge() { public void judge(double v, Context c, Row r) { r.flag = Flag.INFO; } };

    private static void def(int pid, String name, String unit, int dec, String normal, Judge j) {
        DEFS.put(pid, new Def(name, unit, dec, normal, j));
    }

    static {
        def(0x03, "Fuel system status", "", 0, "Closed loop when warm", new Judge() {
            public void judge(double v, Context c, Row r) {
                int s = (int) v;
                r.value = s == 1 ? "Open loop (cold)" : s == 2 ? "Closed loop" : s == 4 ? "Open loop (load/decel)" : s == 8 ? "Open loop (fault)" : s == 16 ? "Closed loop (fault)" : "Code " + s;
                if (s == 8 || s == 16) { r.flag = Flag.BAD; r.note = "fault in the fuel feedback system"; }
                else if (c.idle && s != 2) { r.flag = Flag.ODD; r.note = "should be closed loop at warm idle"; }
                else r.flag = Flag.OK;
            }
        });
        def(0x04, "Engine load", "%", 0, "15-35% at warm idle", range(15, 35, 8, "idle"));
        def(0x05, "Coolant temperature", "°F", 0, "190-215°F warm", new Judge() {
            public void judge(double v, Context c, Row r) {
                double f = Units.cToF(v);
                r.value = Math.round(f) + " °F";
                if (f >= 230) { r.flag = Flag.BAD; r.note = "overheating"; }
                else if (f >= 221) { r.flag = Flag.ODD; r.note = "running hot"; }
                else if (c.running && c.warm && f < 185) { r.flag = Flag.ODD; r.note = "cool for a warm engine (thermostat?)"; }
                else r.flag = c.warm ? Flag.OK : Flag.INFO;
            }
        });
        Judge trim = range(-10, 10, 10, "warm");
        def(0x06, "Short-term fuel trim, bank 1", "%", 1, "±10% warm", trim);
        def(0x07, "Long-term fuel trim, bank 1", "%", 1, "±10% warm", trim);
        def(0x08, "Short-term fuel trim, bank 2", "%", 1, "±10% warm", trim);
        def(0x09, "Long-term fuel trim, bank 2", "%", 1, "±10% warm", trim);
        def(0x0A, "Fuel pressure", "kPa", 0, "", INFO);
        def(0x0B, "Intake manifold pressure", "inHg", 1, "7.5-12 inHg at warm idle", new Judge() {
            public void judge(double v, Context c, Row r) {
                double in = v * 0.2953;
                r.value = String.format(Locale.US, "%.1f inHg", in);
                range(7.5, 12, 2.5, "idle").judge(in, c, r);
            }
        });
        def(0x0C, "Engine speed", "rpm", 0, "600-800 rpm at warm idle", range(600, 800, 100, "idle"));
        def(0x0D, "Vehicle speed (ECU, stock tires)", "mph", 0, "Reads ~7% low with your tires", new Judge() {
            public void judge(double v, Context c, Row r) { r.value = Math.round(Units.kmhToMph(v)) + " mph"; r.flag = Flag.INFO; }
        });
        def(0x0E, "Ignition timing advance", "°", 1, "5-20° at warm idle", range(5, 20, 5, "idle"));
        def(0x0F, "Intake air temperature", "°F", 0, "Near outside temp", new Judge() {
            public void judge(double v, Context c, Row r) { r.value = Math.round(Units.cToF(v)) + " °F"; r.flag = Units.cToF(v) > 160 ? Flag.ODD : Flag.INFO; if (r.flag == Flag.ODD) r.note = "very hot intake air"; }
        });
        def(0x10, "Airflow (MAF)", "g/s", 1, "2.5-5.5 g/s at warm idle", range(2.5, 5.5, 1.5, "idle"));
        def(0x11, "Throttle position", "%", 0, "10-20% at idle (electronic throttle)", range(8, 22, 5, "idle"));
        def(0x12, "Secondary air status", "", 0, "", INFO);
        def(0x13, "O2 sensors present", "", 0, "", new Judge() {
            public void judge(double v, Context c, Row r) { r.value = Integer.bitCount((int) v) + " sensors"; r.flag = Flag.INFO; }
        });
        Judge o2up = range(0.1, 0.9, 0.05, "warm");
        def(0x14, "O2 voltage, bank 1 sensor 1", "V", 2, "Switching 0.1-0.9 V", o2up);
        def(0x15, "O2 voltage, bank 1 sensor 2 (after cat)", "V", 2, "Steady 0.5-0.8 V at cruise", range(0.45, 0.85, 0.15, "cruise"));
        def(0x16, "O2 voltage, bank 1 sensor 3", "V", 2, "", INFO);
        def(0x17, "O2 voltage, bank 1 sensor 4", "V", 2, "", INFO);
        def(0x18, "O2 voltage, bank 2 sensor 1", "V", 2, "Switching 0.1-0.9 V", o2up);
        def(0x19, "O2 voltage, bank 2 sensor 2 (after cat)", "V", 2, "Steady 0.5-0.8 V at cruise", range(0.45, 0.85, 0.15, "cruise"));
        def(0x1A, "O2 voltage, bank 2 sensor 3", "V", 2, "", INFO);
        def(0x1B, "O2 voltage, bank 2 sensor 4", "V", 2, "", INFO);
        def(0x1C, "OBD standard", "", 0, "", new Judge() {
            public void judge(double v, Context c, Row r) { int s = (int) v; r.value = s == 1 ? "OBD-II (CARB)" : s == 2 ? "OBD (EPA)" : s == 3 ? "OBD + OBD-II" : "Code " + s; r.flag = Flag.INFO; }
        });
        def(0x1F, "Time since engine start", "", 0, "", new Judge() {
            public void judge(double v, Context c, Row r) { r.value = (int) (v / 60) + " min " + (int) (v % 60) + " s"; r.flag = Flag.INFO; }
        });
        def(0x21, "Distance with check engine light on", "mi", 0, "0", new Judge() {
            public void judge(double v, Context c, Row r) { r.value = Math.round(v / 1.609344) + " mi"; r.flag = v > 0 ? Flag.ODD : Flag.OK; if (v > 0) r.note = "the light has been on"; }
        });
        def(0x2C, "Commanded EGR", "%", 0, "", INFO);
        def(0x2D, "EGR error", "%", 0, "", INFO);
        def(0x2E, "Commanded EVAP purge", "%", 0, "", INFO);
        def(0x2F, "Fuel level", "%", 0, "", INFO);
        def(0x30, "Warm-ups since codes cleared", "", 0, "", INFO);
        def(0x31, "Distance since codes cleared", "mi", 0, "", new Judge() {
            public void judge(double v, Context c, Row r) { r.value = Math.round(v / 1.609344) + " mi"; r.flag = Flag.INFO; }
        });
        def(0x32, "EVAP system vapor pressure", "Pa", 0, "", INFO);
        def(0x33, "Barometric pressure", "inHg", 1, "21-31 inHg (lower at altitude)", new Judge() {
            public void judge(double v, Context c, Row r) { double in = v * 0.2953; r.value = String.format(Locale.US, "%.1f inHg", in); range(21, 31, 1.5, "any").judge(in, c, r); }
        });
        def(0x34, "Air/fuel ratio, bank 1 (lambda)", "λ", 3, "0.97-1.03 at warm cruise", range(0.97, 1.03, 0.03, "cruise"));
        def(0x38, "Air/fuel ratio, bank 2 (lambda)", "λ", 3, "0.97-1.03 at warm cruise", range(0.97, 1.03, 0.03, "cruise"));
        Judge cat = new Judge() {
            public void judge(double v, Context c, Row r) {
                double f = Units.cToF(v); r.value = Math.round(f) + " °F";
                if (v > 900) { r.flag = Flag.BAD; r.note = "overheating (misfire or rich?)"; }
                else if (v > 850) { r.flag = Flag.ODD; r.note = "hot"; }
                else r.flag = c.warm ? Flag.OK : Flag.INFO;
            }
        };
        def(0x3C, "Catalyst temperature, bank 1", "°F", 0, "Below 1,560°F", cat);
        def(0x3D, "Catalyst temperature, bank 2", "°F", 0, "Below 1,560°F", cat);
        def(0x3E, "Catalyst temperature, bank 1 sensor 2", "°F", 0, "Below 1,560°F", cat);
        def(0x3F, "Catalyst temperature, bank 2 sensor 2", "°F", 0, "Below 1,560°F", cat);
        def(0x42, "Computer voltage", "V", 1, "13.2-14.8 V running", new Judge() {
            public void judge(double v, Context c, Row r) {
                r.value = String.format(Locale.US, "%.1f V", v);
                if (c.running) range(13.2, 14.8, 0.3, "running").judge(v, c, r);
                else { r.flag = v < 12.2 ? Flag.ODD : Flag.OK; if (v < 12.2) r.note = "battery low"; }
            }
        });
        def(0x43, "Absolute load", "%", 0, "", INFO);
        def(0x44, "Commanded air/fuel ratio (lambda)", "λ", 3, "1.000 at cruise", INFO);
        def(0x45, "Relative throttle position", "%", 0, "", INFO);
        def(0x46, "Outside air temperature", "°F", 0, "", new Judge() {
            public void judge(double v, Context c, Row r) { r.value = Math.round(Units.cToF(v)) + " °F"; r.flag = Flag.INFO; }
        });
        def(0x47, "Throttle position B", "%", 0, "", INFO);
        def(0x48, "Throttle position C", "%", 0, "", INFO);
        def(0x49, "Accelerator pedal D", "%", 0, "", INFO);
        def(0x4A, "Accelerator pedal E", "%", 0, "", INFO);
        def(0x4B, "Accelerator pedal F", "%", 0, "", INFO);
        def(0x4C, "Commanded throttle", "%", 0, "", INFO);
        def(0x4D, "Time with check engine light on", "min", 0, "0", new Judge() {
            public void judge(double v, Context c, Row r) { r.flag = v > 0 ? Flag.ODD : Flag.OK; if (v > 0) r.note = "the light has been on"; }
        });
        def(0x4E, "Time since codes cleared", "min", 0, "", INFO);
        def(0x51, "Fuel type", "", 0, "", new Judge() {
            public void judge(double v, Context c, Row r) { r.value = (int) v == 1 ? "Gasoline" : "Code " + (int) v; r.flag = Flag.INFO; }
        });
    }

    /** Signal key a PID is stored under. */
    public static String key(int pid) {
        Pids.Pid p = Pids.ALL.get(pid);
        return p != null ? p.sig : String.format("pid_%02X", pid);
    }

    /** Build the rows for every supported PID that has a value, flagged ones first. */
    public static List<Row> rows(List<Integer> supported, LiveData d, long now) {
        Context c = Context.from(d, now);
        List<Row> out = new ArrayList<Row>();
        for (int pid : supported) {
            if (pid % 0x20 == 0 || pid == 0x01 || pid == 0x41) continue;      // capability bitmaps and monitor status
            double v = d.get(key(pid), now, 20000);
            Row r = new Row();
            r.pid = pid;
            Def def = DEFS.get(pid);
            if (def == null) {
                r.name = String.format("PID %02X", pid);
                r.value = Double.isNaN(v) ? "--" : String.format("raw %d", (long) v);
                r.normal = "";
                out.add(r);
                continue;
            }
            r.name = def.name;
            r.normal = def.normal;
            if (Double.isNaN(v)) { r.value = "--"; out.add(r); continue; }
            r.value = String.format(Locale.US, "%." + def.decimals + "f", v) + (def.unit.length() > 0 ? " " + def.unit : "");
            def.judge.judge(v, c, r);
            out.add(r);
        }
        Collections.sort(out, new Comparator<Row>() {
            public int compare(Row a, Row b) {
                int ra = rank(a.flag), rb = rank(b.flag);
                return ra != rb ? ra - rb : a.pid - b.pid;
            }
        });
        return out;
    }

    private static int rank(Flag f) { return f == Flag.BAD ? 0 : f == Flag.ODD ? 1 : f == Flag.OK ? 2 : 3; }

    /** A plain-text snapshot of every reading, for saving or sharing. */
    public static String snapshot(List<Row> rows) {
        StringBuilder sb = new StringBuilder("reading,value,normal,status,note\n");
        for (Row r : rows) {
            sb.append('"').append(r.name).append("\",\"").append(r.value).append("\",\"").append(r.normal).append("\",")
              .append(r.flag).append(",\"").append(r.note).append("\"\n");
        }
        return sb.toString();
    }
}
