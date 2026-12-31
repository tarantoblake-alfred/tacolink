package com.tacolink.app;

import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.service.MaintenanceItem;
import com.tacolink.core.service.MaintenancePlanner;
import com.tacolink.core.service.ServiceRecord;
import com.tacolink.core.service.TacomaSchedule;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Edit from your computer": a small web page served by TacoLink on the head unit, so mods, service records and
 * water crossings can be typed on a computer on the same Wi-Fi. Only reachable on the local network, and every
 * request needs the 4-digit PIN shown in Settings. Five wrong PINs lock it for a minute.
 */
final class RemoteEdit {
    static final int PORT = 8080;
    private static final int MAX_BODY = 64 * 1024;

    private final TacoApp app;
    private volatile ServerSocket server;
    private Thread acceptThread;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private int badPins;
    private long lockedUntil;

    RemoteEdit(TacoApp app) { this.app = app; }

    boolean running() { return server != null && !server.isClosed(); }

    synchronized void start() {
        if (running()) return;
        try {
            final ServerSocket ss = new ServerSocket(PORT);
            ss.setReuseAddress(true);
            server = ss;
            acceptThread = new Thread(new Runnable() {
                public void run() {
                    while (!ss.isClosed()) {
                        try {
                            final Socket s = ss.accept();
                            pool.execute(new Runnable() { public void run() { handle(s); } });
                        } catch (Exception e) {
                            if (ss.isClosed()) break;
                        }
                    }
                }
            }, "remote-edit");
            acceptThread.setDaemon(true);
            acceptThread.start();
        } catch (Exception e) {
            server = null;
        }
    }

    synchronized void stop() {
        try { if (server != null) server.close(); } catch (Exception e) { }
        server = null;
    }

    /** The head unit's address on the local network, e.g. 192.168.1.23, or null when it isn't on Wi-Fi. */
    static String localAddress() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            if (ifs == null) return null;
            for (NetworkInterface ni : Collections.list(ifs)) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    if (!a.isSiteLocalAddress()) continue;
                    String ip = a.getHostAddress();
                    if (ni.getName().startsWith("wlan")) return ip;
                    if (fallback == null) fallback = ip;
                }
            }
        } catch (Exception e) { }
        return fallback;
    }

    /** The PIN shown in Settings; made once and kept. */
    String pin() {
        String p = app.prefs.remotePin();
        if (p.length() != 4) {
            p = String.format(Locale.US, "%04d", new SecureRandom().nextInt(10000));
            app.prefs.setRemotePin(p);
        }
        return p;
    }

    void newPin() { app.prefs.setRemotePin(""); pin(); }

    // ---------------- HTTP ----------------

    private void handle(Socket s) {
        try {
            s.setSoTimeout(15000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String head = readHead(in);
            if (head == null) { s.close(); return; }
            String[] lines = head.split("\r\n");
            String[] req = lines[0].split(" ");
            if (req.length < 2) { s.close(); return; }
            String method = req[0], path = req[1];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            int len = 0;
            String pinHeader = "";
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c < 0) continue;
                String k = lines[i].substring(0, c).trim().toLowerCase(Locale.US), v = lines[i].substring(c + 1).trim();
                if (k.equals("content-length")) try { len = Integer.parseInt(v); } catch (NumberFormatException e) { }
                if (k.equals("x-pin")) pinHeader = v;
            }
            if (len > MAX_BODY) { send(out, 413, "text/plain", "Too large"); s.close(); return; }
            byte[] body = new byte[Math.max(0, len)];
            int got = 0;
            while (got < len) { int n = in.read(body, got, len - got); if (n < 0) break; got += n; }

            if (method.equals("GET") && (path.equals("/") || path.equals("/index.html"))) {
                send(out, 200, "text/html; charset=utf-8", page());
            } else if (path.startsWith("/api/")) {
                String err = checkPin(pinHeader);
                if (err != null) send(out, 403, "application/json", new JSONObject().put("error", err).toString());
                else send(out, 200, "application/json", api(method, path, new String(body, 0, got, "UTF-8")));
            } else {
                send(out, 404, "text/plain", "Not found");
            }
            out.flush();
        } catch (SocketTimeoutException e) {
            // slow or idle client
        } catch (Exception e) {
            try { send(s.getOutputStream(), 500, "application/json", "{\"error\":\"Something went wrong on the head unit.\"}"); } catch (Exception e2) { }
        } finally {
            try { s.close(); } catch (Exception e) { }
        }
    }

    private static String readHead(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int state = 0, c;
        while ((c = in.read()) >= 0) {
            b.write(c);
            if (b.size() > 16384) return null;
            state = (c == '\r' && (state == 0 || state == 2)) ? state + 1 : (c == '\n' && (state == 1 || state == 3)) ? state + 1 : 0;
            if (state == 4) return b.toString("UTF-8");
        }
        return null;
    }

    private static void send(OutputStream out, int code, String type, String body) throws Exception {
        byte[] b = body.getBytes("UTF-8");
        String status = code == 200 ? "OK" : code == 403 ? "Forbidden" : code == 404 ? "Not Found" : code == 413 ? "Too Large" : "Error";
        String h = "HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes("UTF-8"));
        out.write(b);
    }

    private synchronized String checkPin(String given) {
        long now = System.currentTimeMillis();
        if (now < lockedUntil) return "Too many wrong PINs. Wait a minute and try again.";
        if (pin().equals(given)) { badPins = 0; return null; }
        if (++badPins >= 5) { badPins = 0; lockedUntil = now + 60000; }
        return "Wrong PIN. It's shown in TacoLink under Settings → Edit from your computer.";
    }

    // ---------------- API ----------------

    private String api(String method, String path, String body) throws Exception {
        TruckEngine e = app.engine();
        if (method.equals("GET") && path.equals("/api/state")) return state(e).toString();
        if (method.equals("POST") && path.equals("/api/save")) {
            JSONObject j = new JSONObject(body);
            String kind = j.optString("kind", "service");
            long day = j.optLong("day", e.today());
            if (day > e.today()) day = e.today();
            double odo = j.optDouble("odo", e.odometer());
            if (Double.isNaN(odo) || odo < 0) odo = e.odometer();
            String text = clip(j.optString("text", "").trim(), 500);
            String notes = clip(j.optString("notes", "").trim(), 1000);
            double cost = j.optDouble("cost", 0);
            if (Double.isNaN(cost) || cost < 0) cost = 0;
            ServiceRecord r;
            if (kind.equals("mod")) {
                if (text.length() == 0) return err("Type what you installed.");
                r = new ServiceRecord(day, odo, text, ServiceRecord.MODIFICATION);
            } else if (kind.equals("water")) {
                r = ServiceRecord.waterCrossing(day, odo, notes);
            } else {
                List<String> ids = new ArrayList<String>();
                JSONArray a = j.optJSONArray("items");
                for (int i = 0; a != null && i < a.length(); i++) {
                    String id = a.optString(i, "");
                    if (TacomaSchedule.byId(id) != null && !ids.contains(id)) ids.add(id);
                }
                if (ids.isEmpty()) return err("Tick at least one item that was done.");
                StringBuilder names = new StringBuilder();
                for (String id : ids) { if (names.length() > 0) names.append("; "); names.append(TacomaSchedule.byId(id).name); }
                r = new ServiceRecord(day, odo, text.length() > 0 ? text : names.toString(), ids.toArray(new String[0]));
            }
            r.notes = notes;
            r.cost = cost;
            long replace = j.optLong("id", 0);
            if (replace > 0) e.deleteService(replace);
            e.logService(r);
            return new JSONObject().put("ok", true).toString();
        }
        if (method.equals("POST") && path.equals("/api/delete")) {
            long id = new JSONObject(body).optLong("id", 0);
            if (id > 0) e.deleteService(id);
            return new JSONObject().put("ok", true).toString();
        }
        return err("Unknown request.");
    }

    private static String err(String m) throws Exception { return new JSONObject().put("error", m).toString(); }

    private static String clip(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }

    private static JSONObject state(TruckEngine e) throws Exception {
        JSONObject o = new JSONObject();
        o.put("odometer", Math.round(e.odometer()));
        o.put("today", e.today());
        JSONArray items = new JSONArray();
        for (MaintenanceItem it : TacomaSchedule.items()) items.put(new JSONObject().put("id", it.id).put("name", it.name));
        o.put("items", items);
        JSONArray due = new JSONArray();
        try {
            for (MaintenancePlanner.Due d : e.maintenance()) {
                if (d.status == MaintenancePlanner.Status.SERVICE || d.status == MaintenancePlanner.Status.OK)
                    due.put(new JSONObject().put("name", d.item.name).put("status", d.status.name()));
            }
        } catch (RuntimeException ex) { }
        o.put("due", due);
        JSONArray recs = new JSONArray();
        for (ServiceRecord r : e.store().loadRecords()) {
            JSONArray ids = new JSONArray();
            for (String id : r.itemIds) ids.put(id);
            recs.put(new JSONObject().put("id", r.id).put("day", r.epochDay).put("odo", Math.round(r.odometer))
                    .put("text", r.description).put("notes", r.notes == null ? "" : r.notes).put("cost", r.cost)
                    .put("items", ids)
                    .put("kind", r.isModification() ? "mod" : r.itemIds.contains(ServiceRecord.WATER_CROSSING) ? "water" : "service"));
        }
        o.put("records", recs);
        return o;
    }

    // ---------------- page ----------------

    private String page() {
        try {
            InputStream in = app.getAssets().open("remote.html");
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            in.close();
            return b.toString("UTF-8");
        } catch (Exception e) {
            return "<p>TacoLink page missing from this build.</p>";
        }
    }
}
