package com.tacolink.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;

import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.remote.MiniHttpServer;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * "Edit from your computer": a small web page served by TacoLink on the head unit, so mods, service records and
 * water crossings can be typed on a computer on the same Wi-Fi. Only reachable on the local network, and every
 * request needs the 4-digit PIN shown in Settings. Five wrong PINs lock it for a minute.
 */
final class RemoteEdit {
    static final int[] PORTS = {8080, 8181, 8888, 9090};

    /** One address the page can be reached on. */
    static final class Addr {
        static final int HOME = 0, HOTSPOT = 1, OTHER = 2;
        final String ip, iface;
        final int kind;
        Addr(String ip, String iface, int kind) { this.ip = ip; this.iface = iface; this.kind = kind; }
    }

    private final TacoApp app;
    private final MiniHttpServer server;
    private WifiManager.WifiLock wifiLock;
    private byte[] page;

    RemoteEdit(final TacoApp app) {
        this.app = app;
        server = new MiniHttpServer(new RemoteApi(new RemoteApi.Source() {
            public TruckEngine engine() { return app.engine(); }
            public String pin() { return RemoteEdit.this.pin(); }
            public byte[] page() { return RemoteEdit.this.page(); }
        }));
    }

    boolean running() { return server.running(); }
    int port() { return server.port(); }
    String error() { return server.error(); }
    long lastVisitAt() { return server.lastVisitAt(); }
    String lastVisitFrom() { return server.lastVisitFrom(); }

    synchronized void start() {
        if (server.running()) return;
        server.start(PORTS);
        if (server.running()) holdWifi(true);
    }

    synchronized void stop() {
        server.stop();
        holdWifi(false);
    }

    /** Keeps the head unit's Wi-Fi from napping while the page is on. */
    private void holdWifi(boolean on) {
        try {
            if (on) {
                if (wifiLock == null) {
                    WifiManager wm = (WifiManager) app.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                    if (wm == null) return;
                    wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tacolink:remote");
                    wifiLock.setReferenceCounted(false);
                }
                wifiLock.acquire();
            } else if (wifiLock != null && wifiLock.isHeld()) {
                wifiLock.release();
            }
        } catch (RuntimeException e) { }
    }

    /**
     * Every address the page answers on, best first. The head unit's connection to your Wi-Fi comes from Android's
     * own network list; other addresses (the hotspot wireless CarPlay uses, for example) are listed after it.
     */
    static List<Addr> addresses(Context c) {
        List<Addr> out = new ArrayList<Addr>();
        List<String> wifiIfaces = new ArrayList<String>();
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                LinkProperties lp = cm.getLinkProperties(n);
                if (caps == null || lp == null) continue;
                boolean wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI), eth = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                if (!wifi && !eth) continue;
                for (LinkAddress la : lp.getLinkAddresses()) {
                    InetAddress a = la.getAddress();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        add(out, new Addr(a.getHostAddress(), lp.getInterfaceName(), wifi ? Addr.HOME : Addr.OTHER));
                        if (lp.getInterfaceName() != null) wifiIfaces.add(lp.getInterfaceName());
                    }
                }
            }
        } catch (RuntimeException e) { }
        try {   // older way, in case the list above is empty on this head unit
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int ip = wm == null || wm.getConnectionInfo() == null ? 0 : wm.getConnectionInfo().getIpAddress();
            if (ip != 0) add(out, new Addr(String.format(Locale.US, "%d.%d.%d.%d", ip & 255, (ip >> 8) & 255, (ip >> 16) & 255, (ip >> 24) & 255), null, Addr.HOME));
        } catch (RuntimeException e) { }
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName();
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || !a.isSiteLocalAddress()) continue;
                    String ip = a.getHostAddress();
                    boolean hotspot = name.matches("(?i)(ap|swlan|softap|wifi-ap|uap|p2p).*|wlan[1-9].*") || ip.startsWith("192.168.43.") || ip.startsWith("192.168.49.");
                    add(out, new Addr(ip, name, wifiIfaces.contains(name) ? Addr.HOME : hotspot ? Addr.HOTSPOT : Addr.OTHER));
                }
            }
        } catch (Exception e) { }
        return out;
    }

    private static void add(List<Addr> list, Addr a) {
        for (int i = 0; i < list.size(); i++) {
            Addr b = list.get(i);
            if (b.ip.equals(a.ip)) {
                if (b.iface == null && a.iface != null) list.set(i, new Addr(b.ip, a.iface, b.kind));
                return;
            }
        }
        int at = list.size();
        while (at > 0 && list.get(at - 1).kind > a.kind) at--;
        list.add(at, a);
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

    private synchronized byte[] page() {
        if (page != null) return page;
        try {
            InputStream in = app.getAssets().open("remote.html");
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            in.close();
            page = b.toByteArray();
        } catch (Exception e) {
            return "<p>TacoLink page missing from this build.</p>".getBytes();
        }
        return page;
    }

    /** Asks the page for itself over each address, like a computer would. Slow: call off the main thread. */
    String selfTest(Context c) {
        StringBuilder sb = new StringBuilder();
        if (!server.running()) return "The page isn't running" + (server.error().length() > 0 ? " (" + server.error() + ")" : "") + ". Turn it off and on again.";
        int port = server.port();
        boolean inside = ping("127.0.0.1", port);
        sb.append(inside ? "✓ The page is running inside TacoLink (port " + port + ").\n" : "✗ The page isn't answering even inside the head unit.\n");
        List<Addr> list = addresses(c);
        if (list.isEmpty()) sb.append("✗ The head unit has no network address: it isn't connected to Wi-Fi.\n");
        for (Addr a : list) {
            boolean ok = ping(a.ip, port);
            sb.append(ok ? "✓ " : "✗ ").append("http://").append(a.ip).append(":").append(port)
                    .append(a.kind == Addr.HOME ? "  (your Wi-Fi)" : a.kind == Addr.HOTSPOT ? "  (head unit's own hotspot)" : "  (" + a.iface + ")")
                    .append(ok ? " answers" : " doesn't answer").append("\n");
        }
        return sb.toString().trim();
    }

    private static boolean ping(String ip, int port) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(ip, port), 2500);
            s.setSoTimeout(3000);
            OutputStream o = s.getOutputStream();
            o.write(("GET /ping HTTP/1.1\r\nHost: " + ip + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            o.flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) > 0 && b.size() < 4096) b.write(buf, 0, n);
            return b.toString("UTF-8").contains("tacolink-ok");
        } catch (Exception e) {
            return false;
        } finally {
            try { s.close(); } catch (Exception e) { }
        }
    }
}
