package com.tacolink.core.engine;

import com.tacolink.core.analysis.Baseline;
import com.tacolink.core.analysis.Finding;
import com.tacolink.core.analysis.FuelTracker;
import com.tacolink.core.analysis.HealthMonitor;
import com.tacolink.core.analysis.TowingAdvisor;
import com.tacolink.core.obd.Diag;
import com.tacolink.core.obd.ElmSession;
import com.tacolink.core.obd.ObdClient;
import com.tacolink.core.obd.Pids;
import com.tacolink.core.obd.ToyotaPids;
import com.tacolink.core.obd.Transport;
import com.tacolink.core.service.MaintenanceItem;
import com.tacolink.core.service.MaintenancePlanner;
import com.tacolink.core.service.ServiceRecord;
import com.tacolink.core.service.TacomaSchedule;
import com.tacolink.core.vehicle.GearEstimator;
import com.tacolink.core.vehicle.LiveData;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.TruckProfile;
import com.tacolink.core.vehicle.Units;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The heart of the app, independent of Android: connects through a {@link Transport}, polls the truck on a
 * schedule (fast/medium/slow groups), derives true speed, gear, fuel use and odometer, runs the health,
 * towing and maintenance logic, logs data, and tells the UI what to show and say.
 */
public class TruckEngine {
    public interface Listener {
        void onStatus(String status, boolean connected);
        /** priority 0 info, 1 caution, 2 urgent */
        void onSpeak(String text, int priority);
        void onData();
    }

    public interface TransportFactory { Transport open() throws IOException; }

    public interface Clock {
        long now();
        void sleep(long ms) throws InterruptedException;
    }

    public static final Clock SYSTEM_CLOCK = new Clock() {
        public long now() { return System.currentTimeMillis(); }
        public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
    };

    public final TruckProfile profile;
    public final LiveData live = new LiveData();
    public final Baseline baseline = new Baseline();
    public final HealthMonitor health;
    public final FuelTracker fuel = new FuelTracker();
    public volatile com.tacolink.core.geo.CameraAlerts cameras = new com.tacolink.core.geo.CameraAlerts();
    public final TowingAdvisor towing;
    public final GearEstimator gear;
    private final Store store;
    private final Clock clock;
    private Listener listener;

    public volatile boolean towMode = false;
    public volatile boolean voiceAlerts = true;
    private volatile boolean running = false;

    // Connection state
    private volatile boolean connected = false;
    private volatile String status = "Not connected";
    public volatile String adapterName = "";
    public volatile String protocol = "";
    private final Set<Integer> supported = new LinkedHashSet<Integer>();
    private List<ToyotaPids.Enhanced> enhanced = ToyotaPids.GEN2_2006_2009;
    private int enhancedFailures = 0;
    private int clusterFailures = 0;
    private int absWheelFails = 0, absSwitchFails = 0, absFluidFails = 0;

    /** Brake and wheel-bearing watch (ABS module), cold-start advice and the drive log. */
    public final com.tacolink.core.analysis.BrakeWheelWatch brakes = new com.tacolink.core.analysis.BrakeWheelWatch();
    public final com.tacolink.core.analysis.ColdStart coldStart = new com.tacolink.core.analysis.ColdStart();
    public final com.tacolink.core.analysis.TripLog trips = new com.tacolink.core.analysis.TripLog();
    public volatile boolean coldStartAdvice = true;
    public volatile boolean tripSummary = true;
    private double prevKmh = Double.NaN, accel = Double.NaN;
    private long prevKmhTime = -1;
    public volatile boolean atfAvailable = false;

    // Diagnostics state
    public volatile List<String> currentCodes = new ArrayList<String>();
    public volatile List<String> pendingCodes = new ArrayList<String>();
    public volatile List<String> permanentCodes = new ArrayList<String>();
    public volatile Diag.Readiness readiness;
    public volatile String lastFreezeFrame = "";
    private final Set<String> seenCodes = new LinkedHashSet<String>();

    /** True while the Diagnostics page is open: every supported reading is polled. */
    public volatile boolean diagMode = false;
    /** PIDs this truck supports (mode 01), known after connecting. */
    public volatile List<Integer> supportedPids = new ArrayList<Integer>();

    // Requests from the UI
    private volatile boolean wantCodeScan = false, wantMode06 = false, wantClear = false;
    private volatile CaptureRequest wantCapture;

    // Odometer
    private double odometer;
    private long lastSaveMs = 0, lastLogMs = 0, lastDataMs = 0;
    private double preStartVoltage = Double.NaN;
    private boolean wasRunning = false;
    private long lastHealthMs = 0;
    private final Map<String, Long> spokenAt = new HashMap<String, Long>();

    public TruckEngine(TruckProfile profile, Store store, Clock clock) {
        this.profile = profile;
        this.store = store;
        this.clock = clock;
        this.health = new HealthMonitor(baseline);
        this.towing = new TowingAdvisor(profile);
        this.gear = new GearEstimator(profile);
        loadState();
    }

    public void setListener(Listener l) { this.listener = l; }
    public boolean isConnected() { return connected; }
    public String status() { return status; }
    public Store store() { return store; }
    public long now() { return clock.now(); }

    // ---- persistent state ---------------------------------------------------------------------------------

    private void loadState() {
        odometer = parse(store.get("odometer", "0"), 0);
        baseline.load(store.get("baseline", ""));
        fuel.calibration = parse(store.get("fuel_cal", "1"), 1);
        health.loadCleared(store.get("cleared_findings", ""));
        brakes.load(store.get("wheel_base", ""));
        savedClearedVersion = health.clearedVersion;
        fuel.pricePerGal = parse(store.get("fuel_price", "NaN"), Double.NaN);
        fuel.tankMiles = parse(store.get("tank_miles", "0"), 0);
        fuel.tankGal = parse(store.get("tank_gal", "0"), 0);
        fuel.fullKnown = "1".equals(store.get("fuel_full_known", "0"));
        fuel.partialGal = parse(store.get("fuel_partial", "0"), 0);
        fuel.lastTankMpg = parse(store.get("fuel_last_tank_mpg", "NaN"), Double.NaN);
        live.put(Sig.ODOMETER, odometer, clock.now());
    }

    private int savedClearedVersion;

    /** Clear a warning (see HealthMonitor.dismiss) and save the list right away. */
    public void dismissFinding(String id) { health.dismiss(id); saveCleared(); }

    /** Turn alerts back on for a cleared warning. */
    public void restoreFinding(String id) { health.restore(id); saveCleared(); }

    private void saveCleared() {
        store.put("cleared_findings", health.saveCleared());
        savedClearedVersion = health.clearedVersion;
    }

    public synchronized void saveState() {
        store.put("odometer", String.format(Locale.US, "%.2f", odometer));
        store.put("wheel_base", brakes.save());
        store.put("baseline", baseline.serialize());
        store.put("fuel_cal", String.format(Locale.US, "%.4f", fuel.calibration));
        if (!Double.isNaN(fuel.pricePerGal)) store.put("fuel_price", String.format(Locale.US, "%.3f", fuel.pricePerGal));
        store.put("tank_miles", String.format(Locale.US, "%.2f", fuel.tankMiles));
        store.put("tank_gal", String.format(Locale.US, "%.3f", fuel.tankGal));
        store.put("fuel_full_known", fuel.fullKnown ? "1" : "0");
        store.put("fuel_partial", String.format(Locale.US, "%.3f", fuel.partialGal));
        store.put("fuel_last_tank_mpg", Double.isNaN(fuel.lastTankMpg) ? "NaN" : String.format(Locale.US, "%.2f", fuel.lastTankMpg));
    }

    private static double parse(String s, double def) {
        try { return Double.parseDouble(s); } catch (Exception e) { return def; }
    }

    public synchronized double odometer() { return odometer; }

    public synchronized void setOdometer(double miles) {
        odometer = miles;
        planCache = null;
        live.put(Sig.ODOMETER, odometer, clock.now());
        saveState();
    }

    public int conditions() {
        int c = 0;
        if (profile.dirtRoads) c |= MaintenanceItem.WHEN_DIRT;
        if (profile.towing) c |= MaintenanceItem.WHEN_TOWING;
        if (profile.saltRoads) c |= MaintenanceItem.WHEN_SALT;
        return c;
    }

    private List<MaintenancePlanner.Due> planCache;
    private long planCacheMs = 0;
    private double planCacheOdo = -1;

    /** Today's local calendar day number. */
    public long today() {
        long now = clock.now();
        return (now + java.util.TimeZone.getDefault().getOffset(now)) / 86400000L;
    }

    /** Maintenance plan, cached briefly (it's read on every screen refresh). */
    public synchronized List<MaintenancePlanner.Due> maintenance() {
        long now = clock.now();
        if (planCache != null && now - planCacheMs < 15000 && Math.abs(odometer - planCacheOdo) < 1) return planCache;
        planCache = computeMaintenance();
        planCacheMs = now;
        planCacheOdo = odometer;
        return planCache;
    }

    private List<MaintenancePlanner.Due> computeMaintenance() {
        long now = clock.now();
        long today = (now + java.util.TimeZone.getDefault().getOffset(now)) / 86400000L; // local calendar day
        return MaintenancePlanner.plan(TacomaSchedule.items(), store.loadRecords(), odometer(), today, conditions());
    }

    public synchronized void logService(ServiceRecord r) {
        store.saveRecord(r);
        store.logEvent(clock.now(), "service", r.description);
        planCache = null;
    }

    public synchronized void deleteService(long id) {
        store.deleteRecord(id);
        planCache = null;
    }

    public void logWaterCrossing(long epochDay, String notes) {
        long t = today();
        double odo = epochDay >= t ? odometer() : Math.max(0, odometer() - (t - epochDay) * MaintenancePlanner.MILES_PER_DAY);
        logService(ServiceRecord.waterCrossing(epochDay, odo, notes));
    }

    /** Most recent water crossing, or null. */
    public ServiceRecord lastWaterCrossing() {
        ServiceRecord best = null;
        for (ServiceRecord r : store.loadRecords()) {
            if (r.itemIds.contains(ServiceRecord.WATER_CROSSING) && (best == null || r.epochDay > best.epochDay)) best = r;
        }
        return best;
    }

    public double logFillUp(double gallons, double price, boolean full) {
        double mpgNormalBefore = parse(store.get("mpg_normal", "NaN"), Double.NaN);
        double mpg = fuel.fillUp(gallons, price, full);
        store.logFillUp(clock.now(), odometer(), gallons, price, full, mpg);
        if (!Double.isNaN(mpg)) {
            health.onTankEconomy(mpg, mpgNormalBefore, clock.now());
            double normal = Double.isNaN(mpgNormalBefore) ? mpg : mpgNormalBefore * 0.7 + mpg * 0.3;
            store.put("mpg_normal", String.format(Locale.US, "%.2f", normal));
        }
        saveState();
        return mpg;
    }

    // ---- UI requests ----------------------------------------------------------------------------------------

    public void requestCodeScan() { wantCodeScan = true; }
    public void requestMode06() { wantMode06 = true; }
    public void requestClearCodes() { wantClear = true; }

    public interface CaptureCallback { void onDone(String text); boolean onProgress(int done, int total); }
    private static final class CaptureRequest { CaptureCallback cb; }

    /** Capture raw Toyota enhanced data (mode 21) from the engine, transmission and ABS modules. */
    public void requestEnhancedCapture(CaptureCallback cb) {
        CaptureRequest r = new CaptureRequest();
        r.cb = cb;
        wantCapture = r;
    }

    // ---- main loop ----------------------------------------------------------------------------------------

    public void stop() { running = false; }

    /** Runs until {@link #stop()}; reconnects automatically. Call on a background thread. */
    public void run(TransportFactory factory) {
        running = true;
        while (running) {
            Transport t = null;
            try {
                setStatus("Looking for the OBD adapter...", false);
                t = factory.open();
                if (t == null) {
                    setStatus("No OBD adapter found. Plug it in, or choose Demo mode in Settings.", false);
                } else {
                    session(t);
                }
            } catch (IOException e) {
                setStatus("Connection lost: " + e.getMessage(), false);
            } catch (InterruptedException e) {
                break;
            } catch (RuntimeException e) {
                setStatus("Error: " + e, false);
            } finally {
                if (t != null) t.close();
                connected = false;
                saveState();
            }
            try { clock.sleep(3000); } catch (InterruptedException e) { break; }
        }
        connected = false;
        setStatus("Stopped", false);
    }

    private void setStatus(String s, boolean c) {
        status = s;
        connected = c;
        if (listener != null) listener.onStatus(s, c);
    }

    private void session(Transport t) throws IOException, InterruptedException {
        setStatus("Adapter found (" + t.name() + "). Talking to the truck...", false);
        ElmSession elm = new ElmSession(t);
        if (!elm.initialise()) {
            setStatus("Adapter connected, but the truck isn't answering. Turn the key to ON or start the engine.", false);
            clock.sleep(5000);
            return;
        }
        ObdClient obd = new ObdClient(elm);
        adapterName = elm.adapterId();
        protocol = elm.protocol();
        discoverSupported(obd);
        setStatus("Connected · " + adapterName, true);
        store.logEvent(clock.now(), "connect", adapterName + " / " + protocol + " / PIDs " + supported.size());

        List<String> fast = groups(new int[]{0x0C, 0x0D, 0x04, 0x11, 0x10, 0x44});
        List<String> medium = groups(new int[]{0x05, 0x0F, 0x06, 0x07, 0x08, 0x09, 0x42, 0x0E, 0x15, 0x19, 0x34, 0x38, 0x49});
        List<String> slow = groups(new int[]{0x2F, 0x46, 0x33, 0x3C, 0x3D, 0x1F, 0x31, 0x43});
        java.util.Set<Integer> routine = new java.util.HashSet<Integer>(java.util.Arrays.asList(0x0C, 0x0D, 0x04, 0x11, 0x10, 0x44,
                0x05, 0x0F, 0x06, 0x07, 0x08, 0x09, 0x42, 0x0E, 0x15, 0x19, 0x34, 0x38, 0x49, 0x2F, 0x46, 0x33, 0x3C, 0x3D, 0x1F, 0x31, 0x43));
        List<Integer> extra = new ArrayList<Integer>();
        for (int pid : supported) if (pid % 0x20 != 0 && pid != 0x01 && !routine.contains(pid)) extra.add(pid);
        int[] extraArr = new int[extra.size()];
        for (int i = 0; i < extraArr.length; i++) extraArr[i] = extra.get(i);
        List<String> diag = groups(extraArr);
        supportedPids = new ArrayList<Integer>(supported);
        fuel.pidLevelSupported = supported.contains(0x2F);
        clusterFailures = 0;
        long lastDiag = 0;

        long lastMedium = 0, lastSlow = 0, lastAtf = 0, lastCluster = 0, lastWheels = 0, lastBrakeSw = 0, lastFluid = 0, lastCodes = 0, lastMode06 = clock.now() - 15 * 60000L + 5 * 60000L;
        long lastCycle = clock.now();
        int silentCycles = 0;
        List<Integer> mode06Queue = new ArrayList<Integer>();

        while (running) {
            long now = clock.now();
            double dt = Math.max(0.05, Math.min(5, (now - lastCycle) / 1000.0));
            lastCycle = now;

            boolean gotAny = false;
            for (String req : fast) gotAny |= pollMode01(obd, req, now);
            if (now - lastMedium >= 2000) { for (String req : medium) pollMode01(obd, req, now); lastMedium = now; }
            if (now - lastSlow >= 30000) {
                for (String req : slow) pollMode01(obd, req, now);
                pollMode01(obd, "0101", now);
                lastSlow = now;
            }
            if (enhancedFailures < 10 && now - lastAtf >= 3000) { pollEnhanced(obd, now); lastAtf = now; }
            {
                double k = live.get(Sig.SPEED_OBD, now, 3000);
                boolean moving = !Double.isNaN(k) && k > 5;
                boolean doWheels = moving && absWheelFails < 10 && !brakes.wheelsRejected && now - lastWheels >= 1000;
                boolean doSw = absSwitchFails < 10 && now - lastBrakeSw >= (moving ? 1000 : 4000);
                boolean doFluid = absFluidFails < 10 && now - lastFluid >= 5000;
                if (doWheels || doSw || doFluid) pollAbs(obd, now, doWheels, doSw, doFluid);
                if (doWheels) lastWheels = now;
                if (doSw) lastBrakeSw = now;
                if (doFluid) lastFluid = now;
            }
            if (!fuel.pidLevelSupported && clusterFailures < 10 && now - lastCluster >= 5000) { pollCluster(obd, now); lastCluster = now; }
            if (diagMode && now - lastDiag >= 2500) {
                for (String req : slow) pollMode01(obd, req, now);
                for (String req : diag) pollMode01(obd, req, now);
                lastDiag = now;
                if (now - lastMode06 > 60000) { wantMode06 = true; }
            }

            if (!gotAny) {
                silentCycles++;
                if (silentCycles == 10) setStatus("Connected · truck is off (no data). Waiting...", true);
                // Key off: watch the resting battery voltage through the adapter
                double v = elm.readAdapterVoltage();
                if (!Double.isNaN(v)) { preStartVoltage = v; live.put(Sig.VOLTAGE, v, now); }
                clock.sleep(silentCycles > 10 ? 3000 : 500);
                continue;
            }
            if (silentCycles >= 10) setStatus("Connected · " + adapterName, true);
            silentCycles = 0;

            derive(now, dt);

            if (wantCodeScan || now - lastCodes >= 60000) { scanCodes(obd, now); lastCodes = now; wantCodeScan = false; }
            if (wantMode06 || now - lastMode06 >= 15 * 60000L) {
                mode06Queue = mode06Mids(obd);
                lastMode06 = now;
                wantMode06 = false;
                pendingMode06.clear();
            }
            if (!mode06Queue.isEmpty()) pollMode06(obd, mode06Queue.remove(0), mode06Queue.isEmpty(), now);
            if (wantClear) { clearCodes(obd, now); wantClear = false; }
            CaptureRequest cap = wantCapture;
            if (cap != null) {
                wantCapture = null;
                final CaptureCallback cb = cap.cb;
                String text = ToyotaPids.capture(obd, new int[]{ObdClient.ENGINE, ObdClient.TRANSMISSION, ObdClient.ABS},
                        new ToyotaPids.ProgressListener() { public boolean onProgress(int d, int tot) { return cb.onProgress(d, tot) && running; } });
                cb.onDone(text);
            }

            if (now - lastLogMs >= 1000) { store.logSample(now, live.snapshot()); lastLogMs = now; }
            if (now - lastSaveMs >= 30000) { saveState(); lastSaveMs = now; }
            if (now - lastDataMs >= 400 && listener != null) { listener.onData(); lastDataMs = now; }
            clock.sleep(20);
        }
    }

    private void discoverSupported(ObdClient obd) throws IOException {
        supported.clear();
        int base = 0x00;
        while (base <= 0x80) {
            byte[] p = obd.requestFirst(ObdClient.BROADCAST, String.format("01%02X", base));
            if (p == null) break;
            Map<Integer, int[]> m = Pids.splitMode01(p);
            int[] d = m.get(base);
            if (d == null) break;
            List<Integer> s = Pids.supportedFromBitmap(base, d);
            supported.addAll(s);
            if (!s.contains(base + 0x20)) break;
            base += 0x20;
        }
        if (supported.isEmpty()) {
            // Some adapters/ECUs don't answer the bitmap requests cleanly: assume the common set.
            for (int pid : Pids.ALL.keySet()) supported.add(pid);
        }
        supported.add(0x01);
    }

    private List<String> groups(int[] pids) {
        List<String> out = new ArrayList<String>();
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (int pid : pids) {
            if (!supported.contains(pid)) continue;
            if (n == 6) { out.add(sb.toString()); sb.setLength(0); n = 0; }
            if (n == 0) sb.append("01");
            sb.append(String.format("%02X", pid));
            n++;
        }
        if (n > 0) out.add(sb.toString());
        return out;
    }

    private boolean pollMode01(ObdClient obd, String req, long now) throws IOException {
        Map<Integer, byte[]> r = obd.request(ObdClient.BROADCAST, req, 1000);
        byte[] p = r.get(0x7E8);
        if (p == null) for (byte[] x : r.values()) if (x.length > 0 && (x[0] & 0xFF) == 0x41) { p = x; break; }
        if (p == null) return false;
        Map<Integer, int[]> m = Pids.splitMode01(p);
        for (Map.Entry<Integer, int[]> e : m.entrySet()) {
            int pid = e.getKey();
            if (pid == 0x01) {
                Diag.Readiness rd = Diag.parseReadiness(e.getValue());
                readiness = rd;
                live.put(Sig.MIL, rd.mil ? 1 : 0, now);
                live.put(Sig.DTC_COUNT, rd.dtcCount, now);
                continue;
            }
            Pids.Pid def = Pids.ALL.get(pid);
            if (def != null && e.getValue().length >= def.len) live.put(def.sig, def.dec.decode(e.getValue()), now);
            else if (def == null && e.getValue().length > 0) {
                int[] v = e.getValue();
                live.put(String.format("pid_%02X", pid), v.length >= 2 ? v[0] * 256 + v[1] : v[0], now);   // raw, for Diagnostics
            }
        }
        return !m.isEmpty();
    }

    /**
     * Fuel level from the gauge cluster: Toyota request 21 29 to module 7C0, answer "61 29 A" with A = liters left.
     * Seen answering on 2007, 2008, 2010 and 2011 Tacomas in the OBDb community scans. If the cluster never answers,
     * polling stops after 10 tries and the count-down from logged fill-ups is used instead.
     */
    private void pollCluster(ObdClient obd, long now) throws IOException {
        byte[] p = obd.requestFirst(ObdClient.CLUSTER, "2129");
        if (p != null && p.length >= 3 && (p[1] & 0xFF) == 0x29) {
            fuel.addClusterReading(p[2] & 0xFF, now);
            clusterFailures = 0;
            clusterAvailable = true;
        } else {
            clusterFailures++;
        }
        obd.elm().setHeader(ObdClient.BROADCAST);
    }

    /**
     * ABS module (7B0) requests from the OBDb community scans: 21 03 wheel speeds, 21 1F brake pedal / parking brake,
     * 21 1D brake fluid reservoir switch. Each stops after 10 unanswered tries.
     */
    private void pollAbs(ObdClient obd, long now, boolean wheels, boolean sw, boolean fluid) throws IOException {
        double obdKmh = live.get(Sig.SPEED_OBD, now, 3000), kmh = live.get(Sig.SPEED, now, 3000);
        if (wheels) {
            byte[] p = obd.requestFirst(ObdClient.ABS, "2103");
            if (p != null && p.length >= 6 && (p[1] & 0xFF) == 0x03) {
                absWheelFails = 0;
                int[] raw = {p[2] & 0xFF, p[3] & 0xFF, p[4] & 0xFF, p[5] & 0xFF};
                brakes.onWheels(raw, obdKmh, accel, now);
            } else absWheelFails++;
        }
        if (sw) {
            byte[] p = obd.requestFirst(ObdClient.ABS, "211F");
            if (p != null && p.length >= 3 && (p[1] & 0xFF) == 0x1F) {
                absSwitchFails = 0;
                brakes.onBrakeSwitches((p[2] & 0x80) != 0, (p[2] & 0x40) != 0, kmh, now);
            } else absSwitchFails++;
        }
        if (fluid) {
            byte[] p = obd.requestFirst(ObdClient.ABS, "211D");
            if (p != null && p.length >= 3 && (p[1] & 0xFF) == 0x1D) {
                absFluidFails = 0;
                brakes.onReservoir((p[2] & 0x40) != 0, now);
            } else absFluidFails++;
        }
        obd.elm().setHeader(ObdClient.BROADCAST);
    }

    /** True once the gauge cluster has answered with a fuel level. */
    public volatile boolean clusterAvailable = false;

    private void pollEnhanced(ObdClient obd, long now) throws IOException {
        Map<String, byte[]> cache = new HashMap<String, byte[]>();
        boolean any = false;
        for (ToyotaPids.Enhanced e : enhanced) {
            String key = e.header + e.request;
            byte[] p = cache.get(key);
            if (!cache.containsKey(key)) { p = obd.requestFirst(e.header, e.request); cache.put(key, p); }
            double v = e.decode(p);
            if (!Double.isNaN(v)) { live.put(e.sig, v, now); any = true; }
        }
        if (any) { enhancedFailures = 0; atfAvailable = true; }
        else {
            enhancedFailures++;
            if (enhancedFailures == 5 && enhanced == ToyotaPids.GEN2_2006_2009) { enhanced = ToyotaPids.GEN2_2010_2015; enhancedFailures = 0; }
        }
        obd.elm().setHeader(ObdClient.BROADCAST);
    }

    /** Everything computed from the raw readings. */
    private synchronized void derive(long now, double dt) {
        double obdKmh = live.get(Sig.SPEED_OBD, now, 3000);
        double rpm = live.get(Sig.RPM, now, 3000);
        if (!Double.isNaN(obdKmh)) {
            double kmh = obdKmh * profile.speedCorrection();
            live.put(Sig.SPEED, kmh, now);
            odometer += Units.kmhToMph(kmh) * dt / 3600.0;
            live.put(Sig.ODOMETER, odometer, now);
            gear.update(rpm, kmh);
            live.put(Sig.GEAR, gear.gear, now);
            live.put(Sig.RANGE_LOW, gear.isLowRange() ? 1 : 0, now);
            if (!Double.isNaN(gear.slipRpm)) live.put(Sig.TCC_SLIP, gear.slipRpm, now);
            // Acceleration from fresh speed readings only (m/s², negative when slowing).
            long st = live.time(Sig.SPEED_OBD);
            if (st != prevKmhTime) {
                if (!Double.isNaN(prevKmh) && prevKmhTime > 0) {
                    double sdt = (st - prevKmhTime) / 1000.0;
                    if (sdt > 0.15 && sdt < 3) {
                        double a = (kmh - prevKmh) / 3.6 / sdt;
                        accel = Double.isNaN(accel) ? a : accel + (a - accel) * 0.6;
                    }
                }
                prevKmh = kmh; prevKmhTime = st;
            }
            brakes.onMotion(kmh, accel, now);
        }
        boolean isRunning = !Double.isNaN(rpm) && rpm > 400;
        if (!isRunning && !Double.isNaN(rpm)) {
            double v = live.get(Sig.VOLTAGE, now, 5000);
            if (!Double.isNaN(v)) preStartVoltage = v;
        }
        if (isRunning && !wasRunning) {
            health.onKeyOnVoltage(preStartVoltage, now);
            fuel.resetTrip();
            coldStart.onEngineStart(now);
            brakes.newDrive();
            store.logEvent(now, "trip", "Engine started at " + Math.round(odometer) + " mi");
        }
        wasRunning = isRunning;

        // Cold-start advice and the drive log.
        String cs = coldStart.update(live.get(Sig.IAT, now, 60000), live.get(Sig.ECT, now, 60000), now);
        if (cs != null) {
            store.logEvent(now, "cold_start", cs);
            if (coldStartAdvice) speak("cold", cs, 0, 0);
        }
        if (!Double.isNaN(coldStart.lastOutsideF)) trips.noteOutside(coldStart.lastOutsideF);
        trips.noteHardStops(brakes.hardStops);
        com.tacolink.core.analysis.TripLog.Trip done = trips.update(live, now, dt, isRunning, !Double.isNaN(rpm), odometer);
        if (done != null) endTrip(done, now);
        for (Finding f : brakes.takeRaised()) health.report(f, now);
        for (String id : brakes.takeResolved()) health.resolve(id);

        health.speedWarnOn = profile.speedWarnOn;
        health.speedLimitMph = profile.speedWarnMph;
        health.tireRatingMph = profile.tireSpeedRatingMph;
        fuel.update(live, now, dt);
        // The rules are designed around ~1 Hz updates (and the learned baselines assume it).
        if (now - lastHealthMs < 1000) return;
        lastHealthMs = now;
        health.update(live, now);
        TowingAdvisor.Advice adv = towing.update(live, now);
        // Level-2 situations (very hot ATF/coolant) are already announced by the health monitor.
        if (towMode && adv != null && adv.spoken != null && adv.level < 2) speak("tow", adv.spoken, adv.level, 0);

        for (Finding f : health.takeNewlyRaised()) {
            store.logEvent(now, "finding", f.severity.label + ": " + f.title);
            trips.noteIssue(f.title);
            announce(f, now);
        }
    }

    private final Map<String, Integer> spokenSeverity = new HashMap<String, Integer>();

    private static final int MAX_TRIPS = 300;

    /** A drive finished: keep it (unless it was just moving the truck a few feet) and say the summary. */
    private void endTrip(com.tacolink.core.analysis.TripLog.Trip t, long now) {
        if (t.miles < 0.3 && t.sec < 120) return;
        String all = store.get("trips", "");
        StringBuilder sb = new StringBuilder(t.serialize()).append('\n').append(all);
        String[] lines = sb.toString().split("\n");
        if (lines.length > MAX_TRIPS) {
            sb.setLength(0);
            for (int i = 0; i < MAX_TRIPS; i++) sb.append(lines[i]).append('\n');
        }
        store.put("trips", sb.toString());
        store.logEvent(now, "trip_end", String.format(Locale.US, "%.1f mi, %.0f min", t.miles, t.minutes()));
        if (tripSummary && t.miles >= 1) {
            String due = null;
            try {
                for (MaintenancePlanner.Due d : maintenance()) {
                    if (d.status == MaintenancePlanner.Status.SERVICE) { due = d.item.name.toLowerCase(Locale.US); break; }
                }
            } catch (RuntimeException e) { }
            speak("trip", com.tacolink.core.analysis.TripLog.summary(t, due), 0, 0);
        }
    }

    /** Saved drives, newest first. */
    public List<com.tacolink.core.analysis.TripLog.Trip> driveLog() {
        List<com.tacolink.core.analysis.TripLog.Trip> out = new ArrayList<com.tacolink.core.analysis.TripLog.Trip>();
        for (String line : store.get("trips", "").split("\n")) {
            if (line.trim().length() == 0) continue;
            com.tacolink.core.analysis.TripLog.Trip t = com.tacolink.core.analysis.TripLog.Trip.parse(line.trim());
            if (t != null) out.add(t);
        }
        return out;
    }

    /**
     * Every new issue is spoken once, when it appears, and then only listed on screen. It's spoken again only if it
     * gets worse, or if it comes back after being gone a while (2 minutes for the speed warning, 30 for others).
     */
    private void announce(Finding f, long now) {
        if (!voiceAlerts || listener == null) return;
        Long last = spokenAt.get("f:" + f.id);
        Integer lastSev = spokenSeverity.get(f.id);
        long quiet = "speed".equals(f.id) ? 120000L : 1800000L;
        boolean worse = lastSev == null || f.severity.ordinal() > lastSev;
        if (last != null && !worse && now - last < quiet) return;
        spokenAt.put("f:" + f.id, now);
        spokenSeverity.put(f.id, f.severity.ordinal());
        String text = f.spoken.length() > 0 ? f.spoken : f.title + ".";
        listener.onSpeak(text, f.severity == Finding.Severity.CRITICAL ? 2 : f.severity == Finding.Severity.INFO ? 0 : 1);
    }

    /** GPS fix from the head unit. Speaks a camera warning when one is coming up. */
    public void onLocation(double lat, double lon, double bearingDeg, double speedMps) {
        long now = clock.now();
        com.tacolink.core.geo.CameraAlerts.Alert a = cameras.update(lat, lon, bearingDeg, speedMps, now);
        if (a == null) return;
        store.logEvent(now, "camera", a.spoken);
        if (voiceAlerts && listener != null) listener.onSpeak(a.spoken, 1);
    }

    private void speak(String key, String text, int priority, long repeatMs) {
        if (!voiceAlerts || listener == null || text == null) return;
        long now = clock.now();
        Long last = spokenAt.get(key);
        if (repeatMs > 0 && last != null && now - last < repeatMs) return;
        if (repeatMs == 0 && last != null && now - last < 10000) return;
        spokenAt.put(key, now);
        listener.onSpeak(text, priority);
    }

    private void scanCodes(ObdClient obd, long now) throws IOException {
        List<String> cur = codes(obd, "03"), pend = codes(obd, "07"), perm = codes(obd, "0A");
        for (String c : cur) if (seenCodes.add("c" + c)) { store.logEvent(now, "dtc", c); captureFreezeFrame(obd, c, now); }
        for (String c : pend) if (seenCodes.add("p" + c)) store.logEvent(now, "pending", c);
        currentCodes = cur; pendingCodes = pend; permanentCodes = perm;
        health.onCodes(cur, pend, perm, now);
    }

    private List<String> codes(ObdClient obd, String mode) throws IOException {
        Map<Integer, byte[]> r = obd.request(ObdClient.BROADCAST, mode, 2000);
        Set<String> all = new LinkedHashSet<String>();
        int sid = Integer.parseInt(mode, 16) + 0x40;
        for (byte[] p : r.values()) if (p.length > 0 && (p[0] & 0xFF) == sid) all.addAll(Diag.parseDtcs(p));
        return new ArrayList<String>(all);
    }

    private void captureFreezeFrame(ObdClient obd, String code, long now) throws IOException {
        StringBuilder sb = new StringBuilder(code + " freeze frame:");
        int[] pids = {0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0C, 0x0D, 0x0F, 0x10, 0x11};
        for (int pid : pids) {
            byte[] p = obd.requestFirst(ObdClient.BROADCAST, String.format("02%02X00", pid));
            if (p == null || p.length < 4) continue;
            // 42 pid frame data...
            int[] d = new int[p.length - 3];
            for (int i = 0; i < d.length; i++) d[i] = p[3 + i] & 0xFF;
            Pids.Pid def = Pids.ALL.get(pid);
            if (def != null && d.length >= def.len) sb.append(' ').append(def.sig).append('=').append(Units.f(def.dec.decode(d), 1));
        }
        lastFreezeFrame = sb.toString();
        store.logEvent(now, "freeze", lastFreezeFrame);
    }

    private void clearCodes(ObdClient obd, long now) throws IOException {
        obd.request(ObdClient.BROADCAST, "04", 3000);
        store.logEvent(now, "clear", "Codes cleared by user at " + Math.round(odometer()) + " mi");
        seenCodes.clear();
        scanCodes(obd, now);
    }

    private final List<Diag.TestResult> pendingMode06 = new ArrayList<Diag.TestResult>();

    private List<Integer> mode06Mids(ObdClient obd) throws IOException {
        List<Integer> mids = new ArrayList<Integer>();
        for (int base = 0x00; base <= 0xE0; base += 0x20) {
            byte[] p = obd.requestFirst(ObdClient.BROADCAST, String.format("06%02X", base));
            if (p == null || p.length < 6) break;
            int[] d = {p[2] & 0xFF, p[3] & 0xFF, p[4] & 0xFF, p[5] & 0xFF};
            List<Integer> s = Pids.supportedFromBitmap(base, d);
            for (int mid : s) if (mid % 0x20 != 0) mids.add(mid);
            if (!s.contains(base + 0x20)) break;
        }
        Collections.sort(mids);
        return mids;
    }

    private void pollMode06(ObdClient obd, int mid, boolean last, long now) throws IOException {
        byte[] p = obd.requestFirst(ObdClient.BROADCAST, String.format("06%02X", mid));
        if (p != null) pendingMode06.addAll(Diag.parseMode06(p));
        if (last) health.onMode06(new ArrayList<Diag.TestResult>(pendingMode06), now);
    }
}
