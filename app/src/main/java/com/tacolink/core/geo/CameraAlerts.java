package com.tacolink.core.geo;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Warns about license-plate cameras (Flock and others) ahead on the road.
 * Camera locations are the crowdsourced OpenStreetMap / DeFlock list, bundled in the app at build time.
 * A camera counts as "ahead" when it is within the warning distance and within 30 degrees of the direction of travel.
 * Each camera is announced once; it can be announced again only after 30 minutes.
 */
public class CameraAlerts {
    public static final class Camera {
        public final double lat, lon;
        public final String maker;
        public Camera(double lat, double lon, String maker) { this.lat = lat; this.lon = lon; this.maker = maker == null ? "" : maker; }
        public boolean isFlock() { return maker.toLowerCase(Locale.US).contains("flock"); }
    }

    public static final class Alert {
        public final Camera camera;
        public final double miles;
        public final int count;
        public final String spoken;
        Alert(Camera c, double miles, int count, String spoken) { this.camera = c; this.miles = miles; this.count = count; this.spoken = spoken; }
    }

    private static final double CELL = 0.05;           // grid cell in degrees (~3.5 miles)
    private static final double CONE_DEG = 30;
    private static final double CLUSTER_MI = 0.15;     // cameras this close together are one warning
    private static final long REPEAT_MS = 30 * 60 * 1000L;
    private static final double MIN_SPEED_MPS = 2.0;   // ~4.5 mph

    private final List<Camera> cams = new ArrayList<Camera>();
    private final Map<Long, List<Integer>> grid = new HashMap<Long, List<Integer>>();
    private final Map<Integer, Long> announced = new HashMap<Integer, Long>();

    public volatile boolean enabled = true;
    public volatile boolean flockOnly = false;
    public volatile double rangeMiles = 0.5;

    private double lastLat = Double.NaN, lastLon = Double.NaN, heading = Double.NaN;
    /** Nearest camera ahead (for the Dash badge); miles, or NaN when none within 2x the warning distance. */
    public volatile double nearestAheadMiles = Double.NaN;
    public volatile boolean nearestIsFlock = false;
    public volatile boolean haveFix = false;

    public CameraAlerts() { }

    public int size() { return cams.size(); }

    /** CSV lines: lat,lon,maker  (a header line and blank lines are skipped). */
    public void load(Reader r) throws IOException {
        BufferedReader br = new BufferedReader(r);
        String line;
        while ((line = br.readLine()) != null) {
            line = line.trim();
            if (line.length() == 0 || line.startsWith("lat") || line.startsWith("#")) continue;
            String[] p = line.split(",", 3);
            if (p.length < 2) continue;
            try { add(new Camera(Double.parseDouble(p[0]), Double.parseDouble(p[1]), p.length > 2 ? p[2] : "")); }
            catch (NumberFormatException e) { }
        }
    }

    public void add(Camera c) {
        int idx = cams.size();
        cams.add(c);
        long k = key(cell(c.lat), cell(c.lon));
        List<Integer> l = grid.get(k);
        if (l == null) { l = new ArrayList<Integer>(); grid.put(k, l); }
        l.add(idx);
    }

    /**
     * Feed a GPS fix. bearingDeg may be NaN (heading is then worked out from movement).
     * Returns an alert to speak, or null.
     */
    public synchronized Alert update(double lat, double lon, double bearingDeg, double speedMps, long now) {
        haveFix = true;
        if (!Double.isNaN(lastLat)) {
            double moved = miles(lastLat, lastLon, lat, lon);
            if (moved > 0.012) {   // ~20 m
                heading = bearing(lastLat, lastLon, lat, lon);
                lastLat = lat; lastLon = lon;
            }
        } else { lastLat = lat; lastLon = lon; }
        if (!Double.isNaN(bearingDeg) && speedMps >= MIN_SPEED_MPS) heading = bearingDeg;

        nearestAheadMiles = Double.NaN;
        if (!enabled || Double.isNaN(heading) || speedMps < MIN_SPEED_MPS || cams.isEmpty()) return null;

        double look = Math.max(rangeMiles * 2, 0.5);
        int r = (int) Math.ceil(look / 69.0 / CELL) + 1;
        int cy = cell(lat), cx = cell(lon);
        int best = -1; double bestD = Double.MAX_VALUE;
        for (int dy = -r; dy <= r; dy++) for (int dx = -r; dx <= r; dx++) {
            List<Integer> l = grid.get(key(cy + dy, cx + dx));
            if (l == null) continue;
            for (int i : l) {
                Camera c = cams.get(i);
                if (flockOnly && !c.isFlock()) continue;
                double d = miles(lat, lon, c.lat, c.lon);
                if (d > look) continue;
                if (angle(heading, bearing(lat, lon, c.lat, c.lon)) > CONE_DEG) continue;
                if (d < bestD) { bestD = d; best = i; }
            }
        }
        if (best < 0) return null;
        Camera c = cams.get(best);
        nearestAheadMiles = bestD;
        nearestIsFlock = c.isFlock();
        if (bestD > rangeMiles) return null;
        Long last = announced.get(best);
        if (last != null && now - last < REPEAT_MS) return null;

        // Mark the whole cluster (e.g. several cameras at one intersection) so it is one warning.
        int count = 0; boolean anyFlock = false;
        for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
            List<Integer> l = grid.get(key(cell(c.lat) + dy, cell(c.lon) + dx));
            if (l == null) continue;
            for (int i : l) {
                Camera o = cams.get(i);
                if (flockOnly && !o.isFlock()) continue;
                if (miles(c.lat, c.lon, o.lat, o.lon) <= CLUSTER_MI) {
                    Long t = announced.get(i);
                    if (t == null || now - t >= REPEAT_MS) count++;
                    announced.put(i, now);
                    anyFlock |= o.isFlock();
                }
            }
        }
        if (count == 0) count = 1;
        return new Alert(c, bestD, count, phrase(anyFlock, count, bestD));
    }

    static String phrase(boolean flock, int count, double miles) {
        String what = flock ? "Flock camera" : "license plate camera";
        String dist = miles < 0.2 ? "just ahead" : miles < 0.38 ? "a quarter mile ahead" : miles < 0.75 ? "half a mile ahead" : "one mile ahead";
        if (count > 1) return "There are " + (count == 2 ? "two " : count == 3 ? "three " : "several ") + what + "s " + dist + ".";
        return "There is a " + what + " " + dist + ".";
    }

    // ---- geometry ----
    private static int cell(double deg) { return (int) Math.floor(deg / CELL); }
    private static long key(int y, int x) { return ((long) y << 32) ^ (x & 0xffffffffL); }

    public static double miles(double lat1, double lon1, double lat2, double lon2) {
        double R = 3958.8, p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * R * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    public static double bearing(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2), x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    static double angle(double a, double b) { double d = Math.abs(a - b) % 360; return d > 180 ? 360 - d : d; }
}
