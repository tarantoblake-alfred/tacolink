package com.tacolink.test;

import com.tacolink.core.analysis.DashStatus;
import com.tacolink.core.analysis.DtcKnowledge;
import com.tacolink.core.analysis.Finding;
import com.tacolink.core.engine.MemoryStore;
import com.tacolink.core.engine.QueryEngine;
import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.obd.Diag;
import com.tacolink.core.obd.ObdClient;
import com.tacolink.core.obd.Pids;
import com.tacolink.core.obd.ToyotaPids;
import com.tacolink.core.obd.Transport;
import com.tacolink.core.service.MaintenancePlanner;
import com.tacolink.core.service.ServiceRecord;
import com.tacolink.core.sim.SimulatedTruck;
import com.tacolink.core.vehicle.GearEstimator;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.TruckProfile;
import com.tacolink.core.vehicle.Units;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Plain-Java test runner for the core (no JUnit available in this workspace). */
public class CoreSelfTest {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok, String info) {
        if (ok) passed++; else failed++;
        System.out.println((ok ? "  PASS " : "  FAIL ") + name + (info == null ? "" : "  [" + info + "]"));
    }

    static boolean near(double a, double b, double tol) { return Math.abs(a - b) <= tol; }

    public static void main(String[] args) throws Exception {
        System.out.println("== Protocol parsing");
        ObdClient c = new ObdClient(null);
        Map<Integer, byte[]> r = c.parse(Arrays.asList("7E8064100BE3FA81300"));
        check("single frame no spaces", r.containsKey(0x7E8) && ObdClient.bytesToHex(r.get(0x7E8)).equals("4100BE3FA813"), ObdClient.bytesToHex(r.get(0x7E8)));
        r = c.parse(Arrays.asList("7E8 10 0D 41 0C 1A F8 0D 32", "7E8 21 05 7B 04 3F 11 23 00"));
        byte[] p = r.get(0x7E8);
        check("multi frame with spaces", p != null && p.length == 13, p == null ? "null" : ObdClient.bytesToHex(p));
        Map<Integer, int[]> m = Pids.splitMode01(p);
        check("split multi-PID response", m.size() == 5 && m.containsKey(0x0C) && m.containsKey(0x11), m.keySet().toString());
        check("rpm decode", near(Pids.ALL.get(0x0C).dec.decode(m.get(0x0C)), 1726, 0.1), "" + Pids.ALL.get(0x0C).dec.decode(m.get(0x0C)));
        r = c.parse(Arrays.asList("NO DATA"));
        check("NO DATA handled", r.isEmpty() && c.noDataCount == 1, null);
        r = c.parse(Arrays.asList("7E8064100BE3FA813", "7E9064100980000013"));
        check("two ECUs answer", r.size() == 2, r.keySet().toString());

        System.out.println("== Codes, readiness, mode 06");
        List<String> dtcs = Diag.parseDtcs(new byte[]{0x43, 0x03, 0x01, 0x71, 0x03, 0x02, (byte) 0xC1, 0x00});
        check("DTC decode", dtcs.equals(Arrays.asList("P0171", "P0302", "U0100")), dtcs.toString());
        Diag.Readiness rd = Diag.parseReadiness(new int[]{0x81, 0x07, 0x65, 0x21});
        check("readiness MIL + count", rd.mil && rd.dtcCount == 1, null);
        check("readiness incomplete", rd.incompleteCount() == 2, "" + rd.incompleteCount());
        byte[] m06 = {0x46, (byte) 0xA4, 0x0B, 0x24, 0x00, 0x12, 0x00, 0x00, (byte) 0xFF, (byte) 0xFF,
                0x21, (byte) 0x80, 0x01, 0x00, (byte) 0xF0, 0x00, 0x00, 0x01, 0x2C};
        List<Diag.TestResult> tr = Diag.parseMode06(m06);
        check("mode 06 parse", tr.size() == 2 && tr.get(0).value == 18 && tr.get(1).passed(), null);
        check("mode 06 margin near limit", tr.get(1).margin() < 0.25, "" + tr.get(1).margin());
        check("DTC knowledge size", DtcKnowledge.size() > 90, "" + DtcKnowledge.size());
        check("generic DTC fallback", DtcKnowledge.lookup("P1349").title.contains("Toyota-specific"), DtcKnowledge.lookup("P1349").title);

        System.out.println("== Dash colours");
        check("coolant 210F green", DashStatus.coolant(Units.fToC(210)) == DashStatus.Level.OK, null);
        check("coolant 221F yellow", DashStatus.coolant(Units.fToC(221)) == DashStatus.Level.CAUTION, null);
        check("coolant 230F red", DashStatus.coolant(Units.fToC(230)) == DashStatus.Level.DANGER, null);
        check("ATF 200F green", DashStatus.atf(Units.fToC(200)) == DashStatus.Level.OK, null);
        check("ATF 215F yellow", DashStatus.atf(Units.fToC(215)) == DashStatus.Level.CAUTION, null);
        check("ATF 231F red", DashStatus.atf(Units.fToC(231)) == DashStatus.Level.DANGER, null);
        check("14.1V running green", DashStatus.voltage(14.1, true) == DashStatus.Level.OK, null);
        check("13.2V running yellow", DashStatus.voltage(13.2, true) == DashStatus.Level.CAUTION, null);
        check("12.7V running red", DashStatus.voltage(12.7, true) == DashStatus.Level.DANGER, null);
        check("15.2V running red", DashStatus.voltage(15.2, true) == DashStatus.Level.DANGER, null);
        check("12.6V engine off green", DashStatus.voltage(12.6, false) == DashStatus.Level.OK, null);
        java.util.List<Finding> fl = new ArrayList<Finding>();
        check("health: nothing = green", DashStatus.health(fl).level == DashStatus.Level.OK && DashStatus.health(fl).headline.equals("All clear"), null);
        fl.add(new Finding("low_fuel", Finding.Severity.INFO, "Low fuel"));
        check("health: low fuel ignored", DashStatus.health(fl).level == DashStatus.Level.OK, null);
        fl.add(new Finding("thermostat", Finding.Severity.WATCH, "Thermostat may be sticking open"));
        DashStatus.Health h1 = DashStatus.health(fl);
        check("health: one minor = yellow", h1.level == DashStatus.Level.CAUTION && h1.headline.startsWith("Thermostat"), h1.headline);
        fl.add(new Finding("mis", Finding.Severity.WATCH, "Cylinder 3 is starting to misfire"));
        DashStatus.Health h2 = DashStatus.health(fl);
        check("health: two minor = red", h2.level == DashStatus.Level.DANGER && h2.headline.equals("2 issues"), h2.headline);
        fl.clear(); fl.add(new Finding("chg", Finding.Severity.WARNING, "Charging voltage is low"));
        check("health: one serious = red", DashStatus.health(fl).level == DashStatus.Level.DANGER, null);

        System.out.println("== Truck profile");
        double d285 = TruckProfile.tireDiameterIn("LT285/75R16"), d265 = TruckProfile.tireDiameterIn("P265/70R16");
        check("285/75R16 diameter", near(d285, 32.83, 0.02), Units.f(d285, 2));
        check("265/70R16 diameter", near(d265, 30.61, 0.02), Units.f(d265, 2));
        TruckProfile prof = new TruckProfile();
        check("speed correction ~7.3%", near(prof.speedCorrection(), 1.0726, 0.002), Units.f(prof.speedCorrection(), 4));
        check("33x12.50R15 parse", near(TruckProfile.tireDiameterIn("33x12.50R15"), 33, 0.01), null);
        ToyotaPids.Enhanced pan = ToyotaPids.GEN2_2006_2009.get(0);
        byte[] atfResp = {0x61, (byte) 0xD9, 0, 0, 0, 0, 0x78, 0x00, 0x7E, 0x00};
        check("ATF decode (raw/256-40)", near(pan.decode(atfResp), 80, 0.01), "" + pan.decode(atfResp));

        GearEstimator ge = new GearEstimator(prof);
        double kmh = 100;
        double rpm5 = kmh * prof.rpmPerKmh(0.716 * 3.73);
        for (int i = 0; i < 10; i++) ge.update(rpm5, kmh);
        check("5th gear at 100 km/h", ge.gear == 5 && !ge.isLowRange(), "gear " + ge.gear + " rpm " + Math.round(rpm5));
        ge.update(0, 0);
        double rpmL2 = 20 * prof.rpmPerKmh(2.042 * 2.566 * 3.73);
        for (int i = 0; i < 10; i++) ge.update(rpmL2, 20);
        check("4LO detected in 2nd", ge.isLowRange() && ge.gear == 2, "gear " + ge.gear + " low " + ge.isLowRange());

        System.out.println("== Maintenance planner");
        long today = 20783; // 2026-11-26
        java.util.List<com.tacolink.core.service.MaintenanceItem> items = com.tacolink.core.service.TacomaSchedule.items();
        check("46 items in the list", items.size() == 46, "" + items.size());
        List<ServiceRecord> hist = ServiceRecord.seed(today, 168000);
        List<MaintenancePlanner.Due> plan = MaintenancePlanner.plan(items, hist, 168000, today, 1 | 4);
        check("oil GOOD right after service", find(plan, "oil").status == MaintenancePlanner.Status.GOOD, find(plan, "oil").summary);
        check("oil filter seeded too", find(plan, "oil_filter").status == MaintenancePlanner.Status.GOOD, null);
        check("plugs not logged", find(plan, "plugs").status == MaintenancePlanner.Status.NOT_LOGGED, null);
        check("ATF 30k/3yr with dirt roads", find(plan, "atf").item.interval(1)[0] == 30000, null);
        check("ATF 60k/6yr otherwise", find(plan, "atf").item.interval(0)[0] == 60000, null);
        plan = MaintenancePlanner.plan(items, hist, 172100, today + 60, 1);
        check("oil OK (yellow) at 4,100 mi", find(plan, "oil").status == MaintenancePlanner.Status.OK, find(plan, "oil").summary);
        check("due items sorted to the top", plan.get(0).status != MaintenancePlanner.Status.GOOD && plan.get(0).status != MaintenancePlanner.Status.NOT_LOGGED, plan.get(0).item.id);
        plan = MaintenancePlanner.plan(items, hist, 173100, today + 90, 1);
        check("oil SERVICE (red) past 5,000 mi", find(plan, "oil").status == MaintenancePlanner.Status.SERVICE, find(plan, "oil").summary);
        plan = MaintenancePlanner.plan(items, hist, 169000, today + 190, 1);
        check("oil SERVICE after 6 months", find(plan, "oil").status == MaintenancePlanner.Status.SERVICE, find(plan, "oil").summary);
        List<ServiceRecord> hx = new ArrayList<ServiceRecord>(hist);
        hx.add(new ServiceRecord(today + 190, 169000, "oil", "oil"));
        plan = MaintenancePlanner.plan(items, hx, 169000, today + 190, 1);
        check("back to GOOD once logged", find(plan, "oil").status == MaintenancePlanner.Status.GOOD, null);
        hx.add(new ServiceRecord(today, 168000, "washer", "washer"));
        check("washer OK at 6 days", find(MaintenancePlanner.plan(items, hx, 168000, today + 6, 1), "washer").status == MaintenancePlanner.Status.OK, null);
        check("washer SERVICE at 7 days", find(MaintenancePlanner.plan(items, hx, 168000, today + 7, 1), "washer").status == MaintenancePlanner.Status.SERVICE, null);
        ServiceRecord past = MaintenancePlanner.pastRecord("plugs", Double.NaN, today - 365, 168000, today);
        check("past by date estimates mileage", past != null && near(past.odometer, 168000 - 365 * 33, 1), past == null ? "" : "" + past.odometer);
        past = MaintenancePlanner.pastRecord("plugs", 150000, Long.MIN_VALUE, 168000, today);
        check("past by mileage estimates date", past != null && past.epochDay == today - Math.round(18000 / 33.0), null);
        check("past needs date or mileage", MaintenancePlanner.pastRecord("plugs", Double.NaN, Long.MIN_VALUE, 168000, today) == null, null);
        check("interval text", find(plan, "oil").item.intervalText(0).equals("5,000 miles / 6 months")
                && com.tacolink.core.service.TacomaSchedule.byId("tire_pressure").intervalText(0).equals("2 weeks")
                && com.tacolink.core.service.TacomaSchedule.byId("cabin_filter").intervalText(0).equals("20,000 miles / 2 years"),
                com.tacolink.core.service.TacomaSchedule.byId("cabin_filter").intervalText(0));
        check("attention list = OK + SERVICE", MaintenancePlanner.attention(MaintenancePlanner.plan(items, hist, 173100, today + 90, 1)).size() >= 2, null);

        System.out.println("== Simulated drive: healthy truck (false alarm check)");
        Result healthy = drive(new SimulatedTruck.Faults(), 40);
        check("fuel level read from the gauge cluster (no PID 2F)", healthy.cluster && "gauge".equals(healthy.levelSource), healthy.levelSource);
        check("cluster fuel level matches the tank", Math.abs(healthy.fuelLevel - (62 - 2400 / 120.0)) < 5, String.format("%.1f%%", healthy.fuelLevel));
        check("wheel speeds verified against the speedometer", healthy.wheelsVerified, "");
        check("healthy truck: no brake/wheel warnings", !names(healthy.findings).contains("wheel_") && !hasId(healthy.findings, "brake_fluid")
                && !hasId(healthy.findings, "abs_gentle") && !hasId(healthy.findings, "parking_brake"), names(healthy.findings));
        check("fuel range shows", healthy.range > 50 && healthy.range < 400, String.format("%.0f mi", healthy.range));
        int warnings = 0;
        for (Finding f : healthy.findings) if (f.severity.ordinal() >= Finding.Severity.WARNING.ordinal()) warnings++;
        check("no warnings on a healthy truck", warnings == 0, names(healthy.findings));
        check("no findings at all on a healthy truck", healthy.findings.isEmpty(), names(healthy.findings));
        check("odometer advanced with tire correction", healthy.miles > 10 && healthy.miles < 40, Units.f(healthy.miles, 2) + " mi");
        check("trip mpg plausible", healthy.mpg > 13 && healthy.mpg < 24, Units.f(healthy.mpg, 1));
        check("ATF temp read", !Double.isNaN(healthy.atf), Units.tempF(healthy.atf));
        check("samples logged", healthy.samples > 1000, "" + healthy.samples);
        check("gear seen", healthy.maxGear == 5, "max gear " + healthy.maxGear);

        System.out.println("== Simulated drive: vacuum leak, weak coil, pending P0171, towing heat");
        SimulatedTruck.Faults f = new SimulatedTruck.Faults();
        f.vacuumLeakBank1 = true; f.weakCoilCyl3 = true; f.pendingP0171 = true; f.towingHeat = true; f.agingCatBank2 = true;
        Result bad = drive(f, 45);
        check("lean finding", hasId(bad.findings, "trim"), names(bad.findings));
        Finding trim = byId(bad.findings, "trim");
        check("lean blamed on bank 1 air leak", trim != null && trim.causes.get(0).contains("bank 1"), trim == null ? "" : trim.causes.get(0));
        check("cylinder 3 misfire found before CEL", hasId(bad.findings, "misfire_cyl") && byId(bad.findings, "misfire_cyl").title.contains("3"), names(bad.findings));
        check("pending P0171 found", hasId(bad.findings, "pend:P0171"), names(bad.findings));
        check("hot transmission found", hasId(bad.findings, "atf_hot") || hasId(bad.findings, "atf_warm"), names(bad.findings));
        check("catalyst bank 2 margin flagged", hasId(bad.findings, "cat_margin"), names(bad.findings));
        check("each new issue spoken once, not nagging", bad.spoken.size() >= 4 && bad.spoken.size() <= 8, bad.spoken.size() + " alerts: " + bad.spoken);
        System.out.println("  Spoken: " + bad.spoken);
        System.out.println("  Q: why is the engine light on?  A: " + bad.answers.get(0));
        System.out.println("  Q: what's my oil life?           A: " + bad.answers.get(1));
        System.out.println("  Q: how's the truck?              A: " + bad.answers.get(2));
        System.out.println("  Q: transmission temp?            A: " + bad.answers.get(3));
        System.out.println("  Q: how fast am I going?          A: " + bad.answers.get(4));
        System.out.println("  --- What do I do now: " + (trim == null ? "" : "\n" + indent(trim.toText())));

        System.out.println("== Speed warning and diagnostics");
        {
            com.tacolink.core.analysis.Baseline bl = new com.tacolink.core.analysis.Baseline();
            com.tacolink.core.analysis.HealthMonitor hm = new com.tacolink.core.analysis.HealthMonitor(bl);
            com.tacolink.core.vehicle.LiveData ld = new com.tacolink.core.vehicle.LiveData();
            long t0 = 1000000;
            for (int i = 0; i < 6; i++) {
                long tt = t0 + i * 1000;
                ld.put(Sig.RPM, 3200, tt); ld.put(Sig.SPEED, Units.mphToKmh(102), tt);
                hm.update(ld, tt);
            }
            List<Finding> raised = hm.takeNewlyRaised();
            Finding sp = byId(hm.active(), "speed");
            check("speed warning over 99 mph", sp != null && sp.spoken.startsWith("Sir, slow down"), sp == null ? names(hm.active()) : sp.spoken);
            for (int i = 6; i < 30; i++) { long tt = t0 + i * 1000; ld.put(Sig.RPM, 3200, tt); ld.put(Sig.SPEED, Units.mphToKmh(102), tt); hm.update(ld, tt); }
            check("speed warning raised only once while speeding", hm.takeNewlyRaised().isEmpty() && raised.size() == 1, null);
            for (int i = 30; i < 33; i++) { long tt = t0 + i * 1000; ld.put(Sig.RPM, 2500, tt); ld.put(Sig.SPEED, Units.mphToKmh(70), tt); hm.update(ld, tt); }
            check("speed warning clears when slower", byId(hm.active(), "speed") == null, null);
            hm.speedLimitMph = 80;
            for (int i = 33; i < 40; i++) { long tt = t0 + i * 1000; ld.put(Sig.RPM, 2900, tt); ld.put(Sig.SPEED, Units.mphToKmh(84), tt); hm.update(ld, tt); }
            Finding sp2 = byId(hm.active(), "speed");
            check("custom 80 mph limit", sp2 != null && sp2.spoken.contains("80 mile per hour"), sp2 == null ? "" : sp2.spoken);

            ld.put(Sig.ECT, 88, t0 + 40000); ld.put(Sig.RPM, 690, t0 + 40000); ld.put(Sig.SPEED, 0, t0 + 40000);
            ld.put(Sig.LTFT1, 16.4, t0 + 40000); ld.put(Sig.LTFT2, 2.0, t0 + 40000); ld.put(Sig.MAF, 3.4, t0 + 40000);
            List<com.tacolink.core.analysis.DiagCatalog.Row> rows = com.tacolink.core.analysis.DiagCatalog.rows(
                    java.util.Arrays.asList(0x01, 0x05, 0x07, 0x09, 0x0C, 0x10, 0x20, 0x5A), ld, t0 + 40000);
            check("diagnostics flags lean bank 1 first", rows.get(0).pid == 0x07 && rows.get(0).flag != com.tacolink.core.analysis.DiagCatalog.Flag.OK,
                    rows.get(0).name + " " + rows.get(0).flag);
            check("diagnostics: idle rpm OK", rowFor(rows, 0x0C).flag == com.tacolink.core.analysis.DiagCatalog.Flag.OK, rowFor(rows, 0x0C).note);
            check("diagnostics: coolant in F", rowFor(rows, 0x05).value.equals("190 °F"), rowFor(rows, 0x05).value);
            check("diagnostics: unknown PID listed raw", rowFor(rows, 0x5A) != null && rowFor(rows, 0x5A).name.equals("PID 5A"), null);
            check("diagnostics: bitmaps hidden", rowFor(rows, 0x20) == null && rowFor(rows, 0x01) == null, null);
        }

        System.out.println("== Simulated drive: thermostat stuck open");
        SimulatedTruck.Faults th = new SimulatedTruck.Faults();
        th.thermostatStuckOpen = true;
        Result therm = drive(th, 40);
        check("thermostat finding", hasId(therm.findings, "thermostat"), names(therm.findings));

        System.out.println("== Simulated drive: weak alternator");
        SimulatedTruck.Faults alt = new SimulatedTruck.Faults();
        alt.lowCharging = true;
        Result a = drive(alt, 10);
        check("charging finding", hasId(a.findings, "charging_low"), names(a.findings));

        System.out.println();
        // ---- clearing warnings ----
        {
            com.tacolink.core.analysis.HealthMonitor hm = new com.tacolink.core.analysis.HealthMonitor(new com.tacolink.core.analysis.Baseline());
            java.util.List<String> none = new java.util.ArrayList<String>();
            java.util.List<String> pend = new java.util.ArrayList<String>(java.util.Arrays.asList("P0430"));
            hm.onCodes(none, pend, none, 1000);
            java.util.List<com.tacolink.core.analysis.Finding> a1 = hm.active();
            check("pending code raises a warning", a1.size() >= 1, "" + a1.size());
            check("new warning is spoken", hm.takeNewlyRaised().size() >= 1, "");
            String id = a1.get(0).id;
            hm.dismiss(id);
            check("cleared warning leaves the list", hm.active().isEmpty(), "" + hm.active().size());
            hm.onCodes(none, pend, none, 60000);
            check("still present: kept off the Dash", hm.active().isEmpty(), "" + hm.active().size());
            check("still present: not spoken again", hm.takeNewlyRaised().isEmpty(), "");
            check("still present: listed as cleared before", hm.clearedStillPresent().size() == 1, "" + hm.clearedStillPresent().size());
            String saved = hm.saveCleared();
            com.tacolink.core.analysis.HealthMonitor hm2 = new com.tacolink.core.analysis.HealthMonitor(new com.tacolink.core.analysis.Baseline());
            hm2.loadCleared(saved);
            hm2.onCodes(none, pend, none, 1000);
            check("cleared list survives a restart", hm2.active().isEmpty() && hm2.clearedStillPresent().size() == 1, saved);
            hm.restore(id);
            check("restore brings it back", hm.active().size() == 1, "" + hm.active().size());
        }

        // ---- fuel level fallbacks ----
        {
            com.tacolink.core.analysis.FuelTracker ft = new com.tacolink.core.analysis.FuelTracker();
            check("no level before a full fill-up", Double.isNaN(ft.countdownPct()), "");
            ft.tankGal = 7; ft.fillUp(18, 3.2, true);
            ft.tankGal = 5.275;
            check("count-down from a full tank", Math.abs(ft.countdownPct() - 75) < 0.5, String.format("%.1f%%", ft.countdownPct()));
            ft.fillUp(3, 3.2, false);
            check("partial fill-up added back", Math.abs(ft.countdownPct() - (21.1 - 5.275 + 3) / 21.1 * 100) < 0.5, String.format("%.1f%%", ft.countdownPct()));
            com.tacolink.core.analysis.FuelTracker hl = new com.tacolink.core.analysis.FuelTracker();
            for (int i = 0; i < 5; i++) hl.addClusterReading(120, i * 5000L);   // 120 half-liters = 60 L
            check("half-liter cluster units detected", Math.abs(hl.clusterPct - 60 / 79.87 * 100) < 1, String.format("%.1f%%", hl.clusterPct));
            com.tacolink.core.analysis.FuelTracker sl = new com.tacolink.core.analysis.FuelTracker();
            int[] slosh = {40, 41, 39, 55, 40, 25, 40, 41};
            for (int i = 0; i < slosh.length; i++) sl.addClusterReading(slosh[i], i * 5000L);
            check("sloshing smoothed out", Math.abs(sl.clusterPct - 40 / 79.87 * 100) < 2, String.format("%.1f%%", sl.clusterPct));
        }

        // ---- drive log ----
        {
            SimulatedTruck.Faults cf = new SimulatedTruck.Faults();
            cf.engineOffAt = 600;
            Result rc = drive(cf, 12);
            check("drive saved to the log", rc.trips == 1, "" + rc.trips);
            com.tacolink.core.analysis.TripLog.Trip trp = rc.trips > 0 ? rc.log.get(0) : null;
            check("drive log numbers", trp != null && trp.miles > 1.5 && trp.miles < 6 && trp.minutes() > 7 && trp.minutes() < 11, trp == null ? "" : trp.serialize());
            check("nothing spoken at shut-off", !joined(rc.spoken).contains("That drive was"), "");
        }
        // ---- brake and wheel-bearing watch ----
        {
            SimulatedTruck.Faults bf = new SimulatedTruck.Faults();
            bf.bearingFrontLeft = true; bf.brakeFluidLow = true;
            Result rb = drive(bf, 30);
            Finding flw = byId(rb.findings, "wheel_unsteady_1");
            check("bad front-left bearing flagged", flw != null, names(rb.findings));
            check("only the front-left wheel flagged", !hasId(rb.findings, "wheel_unsteady_0") && !hasId(rb.findings, "wheel_unsteady_2") && !hasId(rb.findings, "wheel_unsteady_3"), names(rb.findings));
            check("low brake fluid flagged", hasId(rb.findings, "brake_fluid"), names(rb.findings));
            check("wheel issue spoken", joined(rb.spoken).contains("front left wheel speed signal"), "");
        }
        {
            com.tacolink.core.analysis.BrakeWheelWatch w = new com.tacolink.core.analysis.BrakeWheelWatch();
            long t = 0;
            for (int i = 0; i < 40; i++) w.onWheels(new int[]{78, 78, 78, 78}, 100, 0, t += 1000);
            check("wheel watch verifies", w.wheelsVerified, "");
            w.newDrive();
            java.util.Random rnd = new java.util.Random(1);
            for (int i = 0; i < 1900; i++) { int[] rw = new int[4]; for (int j = 0; j < 4; j++) rw[j] = 78 + (rnd.nextDouble() < 0.3 ? 1 : 0); w.onWheels(rw, 100, 0, t += 1000); }
            check("learned normal wheel offsets", w.baseSamples >= 1800, "" + w.baseSamples);
            check("no offset warning when normal", w.takeRaised().isEmpty(), "");
            w.newDrive();
            for (int i = 0; i < 400; i++) { int[] rw = {78, 78, 81, 78}; w.onWheels(rw, 100, 0, t += 1000); }
            List<Finding> got = w.takeRaised();
            check("low rear-right tire spotted (turning faster)", !got.isEmpty() && got.get(got.size() - 1).id.equals("wheel_offset_2"), got.isEmpty() ? "none" : got.get(got.size() - 1).title);
        }

        // ---- headlight learning ----
        {
            Map<String, String> off1 = hl("brightness", "200", "prop:sys.ill.state", "0", "sys:car_ill", "0", "prop:sys.uptime.s", "100", "sys:counter", "5", "file:/sys/class/backlight/bl/brightness", "255");
            Map<String, String> still = hl("brightness", "200", "prop:sys.ill.state", "0", "sys:car_ill", "0", "prop:sys.uptime.s", "104", "sys:counter", "5", "file:/sys/class/backlight/bl/brightness", "255");
            Map<String, String> on = hl("brightness", "200", "prop:sys.ill.state", "1", "sys:car_ill", "1", "prop:sys.uptime.s", "112", "sys:counter", "6", "file:/sys/class/backlight/bl/brightness", "90");
            Map<String, String> off2 = hl("brightness", "200", "prop:sys.ill.state", "0", "sys:car_ill", "0", "prop:sys.uptime.s", "120", "sys:counter", "7", "file:/sys/class/backlight/bl/brightness", "252");
            List<com.tacolink.core.analysis.HeadlightLearner.Candidate> hc = com.tacolink.core.analysis.HeadlightLearner.compare(off1, still, on, off2);
            List<String> keys = new ArrayList<String>();
            for (com.tacolink.core.analysis.HeadlightLearner.Candidate x : hc) keys.add(x.key);
            check("headlights: finds the vendor signal first", !hc.isEmpty() && (hc.get(0).key.equals("prop:sys.ill.state") || hc.get(0).key.equals("sys:car_ill")), keys.toString());
            check("headlights: ignores clocks and counters", !keys.contains("prop:sys.uptime.s") && !keys.contains("sys:counter"), keys.toString());
            check("headlights: backlight that comes back close still counts", keys.contains("file:/sys/class/backlight/bl/brightness"), keys.toString());
            check("headlights: unchanged brightness setting ignored", !keys.contains("brightness"), keys.toString());
            Map<String, String> on2 = hl("brightness", "200", "prop:sys.ill.state", "1", "sys:car_ill", "0", "prop:sys.uptime.s", "130", "sys:counter", "8", "file:/sys/class/backlight/bl/brightness", "92");
            List<String> k2 = new ArrayList<String>();
            for (com.tacolink.core.analysis.HeadlightLearner.Candidate x : com.tacolink.core.analysis.HeadlightLearner.compare(off1, still, on, off2, on2)) k2.add(x.key);
            check("headlights: 4th step drops a value that didn't come on again", k2.contains("prop:sys.ill.state") && !k2.contains("sys:car_ill") && k2.contains("file:/sys/class/backlight/bl/brightness"), k2.toString());
            check("headlights: nothing visible gives nothing", com.tacolink.core.analysis.HeadlightLearner.compare(off1, off1, off1, off1).isEmpty(), "");
            check("headlights: follows learned levels", com.tacolink.core.analysis.HeadlightLearner.matchesOn("95", "255", "90", false)
                    && !com.tacolink.core.analysis.HeadlightLearner.matchesOn("250", "255", "90", true)
                    && com.tacolink.core.analysis.HeadlightLearner.matchesOn("1", "0", "1", false), "");
            java.util.TimeZone ny = java.util.TimeZone.getTimeZone("America/New_York");
            java.util.Calendar noon = java.util.Calendar.getInstance(ny); noon.set(2026, java.util.Calendar.DECEMBER, 31, 12, 0);
            java.util.Calendar dusk = java.util.Calendar.getInstance(ny); dusk.set(2026, java.util.Calendar.DECEMBER, 31, 16, 45);
            java.util.Calendar summerEve = java.util.Calendar.getInstance(ny); summerEve.set(2026, java.util.Calendar.JUNE, 21, 20, 0);
            java.util.Calendar summerLate = java.util.Calendar.getInstance(ny); summerLate.set(2026, java.util.Calendar.JUNE, 21, 20, 50);
            check("sunset fallback: winter noon light, 4:45 pm dark", !com.tacolink.core.analysis.HeadlightLearner.dark(noon, 40.95, -74.10)
                    && com.tacolink.core.analysis.HeadlightLearner.dark(dusk, 40.95, -74.10), "");
            check("sunset fallback: June 8 pm light, 8:50 pm dark", !com.tacolink.core.analysis.HeadlightLearner.dark(summerEve, 40.95, -74.10)
                    && com.tacolink.core.analysis.HeadlightLearner.dark(summerLate, 40.95, -74.10), "");
        }

        // ---- the truck's own lights signal, learned end to end on the simulated truck ----
        {
            final VClock clock = new VClock();
            clock.end = clock.t + 8 * 60000L;
            final TruckEngine eng = new TruckEngine(new TruckProfile(), new MemoryStore(), clock);
            clock.engine = eng;
            final SimulatedTruck sim = new SimulatedTruck(clock, new SimulatedTruck.Faults());
            final Transport slow = new Transport() {
                public void write(byte[] d) throws IOException { clock.advance(35); sim.write(d); }
                public int read(byte[] b, int t) throws IOException { return sim.read(b, t); }
                public void close() { sim.close(); }
                public String name() { return sim.name(); }
            };
            final Object[] learned = new Object[3];   // signal, number of blocks, candidates
            final List<Boolean> seen = new ArrayList<Boolean>();
            final long[] queuedAt = {0};
            eng.setListener(new TruckEngine.Listener() {
                public void onStatus(String st, boolean c) { }
                public void onSpeak(String text, int priority) { }
                public void onData() {
                    long el = clock.t - (clock.end - 8 * 60000L);
                    if (queuedAt[0] == 0 && el > 20000) {
                        queuedAt[0] = el;
                        eng.runJob(new TruckEngine.ObdJob() {
                            public void run(ObdClient obd) {
                                try {
                                    List<int[]> tg = com.tacolink.core.analysis.TruckLightLearner.discover(obd, null);
                                    List<Map<Integer, byte[]>> off = new ArrayList<Map<Integer, byte[]>>(), on = new ArrayList<Map<Integer, byte[]>>();
                                    off.add(com.tacolink.core.analysis.TruckLightLearner.read(obd, tg, null));
                                    clock.advance(2000);
                                    off.add(com.tacolink.core.analysis.TruckLightLearner.read(obd, tg, null));
                                    sim.faults.headlights = true; clock.advance(2000);
                                    on.add(com.tacolink.core.analysis.TruckLightLearner.read(obd, tg, null));
                                    clock.advance(1000);
                                    on.add(com.tacolink.core.analysis.TruckLightLearner.read(obd, tg, null));
                                    sim.faults.headlights = false; clock.advance(2000);
                                    off.add(com.tacolink.core.analysis.TruckLightLearner.read(obd, tg, null));
                                    clock.advance(1000);
                                    off.add(com.tacolink.core.analysis.TruckLightLearner.read(obd, tg, null));
                                    sim.faults.headlights = true; clock.advance(2000);
                                    on.add(com.tacolink.core.analysis.TruckLightLearner.read(obd, tg, null));
                                    clock.advance(1000);
                                    on.add(com.tacolink.core.analysis.TruckLightLearner.read(obd, tg, null));
                                    sim.faults.headlights = false;
                                    List<com.tacolink.core.analysis.TruckLightLearner.Signal> c = com.tacolink.core.analysis.TruckLightLearner.compare(off, on);
                                    learned[1] = tg.size();
                                    learned[2] = c;
                                    if (!c.isEmpty()) { learned[0] = c.get(0); eng.lightSignal = c.get(0); }
                                } catch (IOException e) { learned[2] = e.toString(); }
                            }
                        });
                    }
                    // after learning: switch the lights on for a while, then off, and watch what the engine reports
                    if (learned[0] != null) {
                        long since = el - queuedAt[0];
                        if (since > 60000 && since < 120000) sim.faults.headlights = true;
                        else if (since >= 120000) sim.faults.headlights = false;
                        if (since > 90000 && since < 100000 && eng.truckLights != null) seen.add(eng.truckLights);
                        if (since > 150000 && since < 160000 && eng.truckLights != null) seen.add(!eng.truckLights);
                    }
                }
            });
            eng.run(new TruckEngine.TransportFactory() {
                boolean opened = false;
                public Transport open() { if (opened) { eng.stop(); return null; } opened = true; return slow; }
            });
            com.tacolink.core.analysis.TruckLightLearner.Signal sig = (com.tacolink.core.analysis.TruckLightLearner.Signal) learned[0];
            check("truck lights: learned from the truck's data", sig != null && sig.header == 0x7E0 && sig.lid == 0xC1 && sig.index == 4 && sig.mask == 0x04,
                    learned[1] + " blocks, found " + learned[2]);
            check("truck lights: noisy values not mistaken for the lights", learned[2] instanceof List && ((List<?>) learned[2]).size() == 1, String.valueOf(learned[2]));
            boolean onOk = !seen.isEmpty() && !seen.contains(Boolean.FALSE);
            check("truck lights: follows the switch on and off while driving", onOk && seen.size() > 5, seen.size() + " readings " + seen);
            com.tacolink.core.analysis.TruckLightLearner.Signal back = sig == null ? null : com.tacolink.core.analysis.TruckLightLearner.Signal.decode(sig.encode());
            check("truck lights: remembered across restarts", back != null && back.encode().equals(sig.encode()), sig == null ? "" : sig.encode());
        }

        // ---- "Edit from your computer" web server ----
        {
            com.tacolink.core.remote.MiniHttpServer srv = new com.tacolink.core.remote.MiniHttpServer(new com.tacolink.core.remote.MiniHttpServer.Handler() {
                public com.tacolink.core.remote.MiniHttpServer.Response handle(com.tacolink.core.remote.MiniHttpServer.Request r) {
                    if (r.path.equals("/")) return new com.tacolink.core.remote.MiniHttpServer.Response(200, "text/html", "<p>page</p>");
                    if (r.path.equals("/api/echo")) return new com.tacolink.core.remote.MiniHttpServer.Response(200, "text/plain", r.header("x-pin") + ":" + r.bodyText());
                    return null;
                }
            });
            int port = srv.start(0);
            check("web server starts", port > 0 && srv.running(), srv.error());
            List<java.net.Socket> idle = new ArrayList<java.net.Socket>();
            for (int i = 0; i < 40; i++) idle.add(new java.net.Socket("127.0.0.1", port));
            check("answers while browsers hold idle connections", raw(port, "GET /ping HTTP/1.1\r\nHost: x\r\n\r\n").endsWith("tacolink-ok"), "");
            for (java.net.Socket x : idle) x.close();
            check("serves the page", raw(port, "GET / HTTP/1.1\r\nHost: x\r\n\r\n").contains("<p>page</p>"), "");
            check("reads PIN header and body", raw(port, "POST /api/echo HTTP/1.1\r\nX-Pin: 4821\r\nContent-Length: 5\r\n\r\nhello").endsWith("4821:hello"), "");
            check("unknown path is 404", raw(port, "GET /nope HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 404"), "");
            check("bare newlines accepted", raw(port, "GET /ping HTTP/1.0\n\n").endsWith("tacolink-ok"), "");
            long t0 = System.currentTimeMillis();
            String tls = raw(port, "\u0016\u0003\u0001\u0002\u0000\u0001\u0000\u0001\u00fc\u0003\u0003");
            check("https attempt closed at once (browser falls back to http)", tls.isEmpty() && System.currentTimeMillis() - t0 < 2000, tls);
            srv.stop();
            check("web server stops", !srv.running(), "");
        }

        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static Map<String, String> hl(String... kv) {
        Map<String, String> m = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    /** Sends raw bytes to the local web server and returns the whole reply. */
    static String raw(int port, String request) {
        try (java.net.Socket s = new java.net.Socket("127.0.0.1", port)) {
            s.setSoTimeout(5000);
            s.getOutputStream().write(request.getBytes("ISO-8859-1"));
            s.getOutputStream().flush();
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.getInputStream().read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        } catch (IOException e) {
            return "error: " + e;
        }
    }

    // ---- simulated drive harness -------------------------------------------------------------------------

    static final class VClock implements TruckEngine.Clock {
        long t = 1795000000000L;
        long end;
        TruckEngine engine;
        public long now() { return t; }
        public void sleep(long ms) { t += ms; if (t > end && engine != null) engine.stop(); }
        void advance(long ms) { t += ms; }
    }

    static final class Result {
        List<Finding> findings; List<String> spoken = new ArrayList<String>(); List<String> answers = new ArrayList<String>();
        double miles, mpg, atf, fuelLevel, range; int samples, maxGear; String levelSource; boolean cluster; int trips; boolean wheelsVerified; List<com.tacolink.core.analysis.TripLog.Trip> log;
    }

    static Result drive(SimulatedTruck.Faults faults, int minutes) throws Exception {
        final VClock clock = new VClock();
        clock.end = clock.t + minutes * 60000L;
        MemoryStore store = new MemoryStore();
        store.put("odometer", "168000");
        final TruckEngine eng = new TruckEngine(new TruckProfile(), store, clock);
        clock.engine = eng;
        final Result res = new Result();
        final int[] maxGear = {0};
        eng.setListener(new TruckEngine.Listener() {
            public void onStatus(String s, boolean connected) { }
            public void onSpeak(String text, int priority) { res.spoken.add(text); }
            public void onData() {
                double g = eng.live.get(Sig.GEAR);
                if (!Double.isNaN(g)) maxGear[0] = Math.max(maxGear[0], (int) g);
                if (res.answers.isEmpty() && clock.t > clock.end - 20000) {
                    QueryEngine q = new QueryEngine(eng);
                    res.answers.add(q.answer("why is the engine light on?"));
                    res.answers.add(q.answer("what's my oil life?"));
                    res.answers.add(q.answer("how's the truck doing?"));
                    res.answers.add(q.answer("what's the transmission temp"));
                    res.answers.add(q.answer("how fast am I going"));
                }
            }
        });
        final SimulatedTruck sim = new SimulatedTruck(clock, faults);
        // Real adapters take ~30-60 ms per request; advance virtual time per write so the timing is realistic.
        final Transport slow = new Transport() {
            public void write(byte[] d) throws IOException { clock.advance(35); sim.write(d); }
            public int read(byte[] b, int t) throws IOException { return sim.read(b, t); }
            public void close() { sim.close(); }
            public String name() { return sim.name(); }
        };
        eng.run(new TruckEngine.TransportFactory() {
            boolean opened = false;
            public Transport open() { if (opened) { eng.stop(); return null; } opened = true; return slow; }
        });
        res.findings = eng.health.active();
        res.miles = eng.odometer() - 168000;
        res.mpg = eng.fuel.tripMpg();
        res.atf = eng.live.get(Sig.ATF_PAN);
        res.samples = store.samples;
        res.maxGear = maxGear[0];
        res.fuelLevel = eng.live.get(Sig.FUEL_LEVEL);
        res.range = eng.live.get(Sig.RANGE_MILES);
        res.levelSource = eng.fuel.levelSource;
        res.cluster = eng.clusterAvailable;
        res.log = eng.driveLog();
        res.trips = res.log.size();
        res.wheelsVerified = eng.brakes.wheelsVerified;
        return res;
    }

    static MaintenancePlanner.Due find(List<MaintenancePlanner.Due> l, String id) {
        for (MaintenancePlanner.Due d : l) if (d.item.id.equals(id)) return d;
        return null;
    }
    static com.tacolink.core.analysis.DiagCatalog.Row rowFor(List<com.tacolink.core.analysis.DiagCatalog.Row> l, int pid) {
        for (com.tacolink.core.analysis.DiagCatalog.Row r : l) if (r.pid == pid) return r;
        return null;
    }
    static boolean hasId(List<Finding> l, String id) { return byId(l, id) != null; }
    static Finding byId(List<Finding> l, String id) { for (Finding f : l) if (f.id.equals(id)) return f; return null; }
    static String names(List<Finding> l) { StringBuilder sb = new StringBuilder(); for (Finding f : l) sb.append(f.id).append(' '); return sb.toString(); }
    static String joined(List<String> l) { StringBuilder sb = new StringBuilder(); for (String x : l) sb.append(x).append(" | "); return sb.toString(); }
    static String pad(String s, int n) { StringBuilder sb = new StringBuilder(s); while (sb.length() < n) sb.append(' '); return sb.toString(); }
    static String indent(String s) { return "    " + s.replace("\n", "\n    "); }
}
