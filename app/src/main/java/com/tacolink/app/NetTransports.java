package com.tacolink.app;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import com.tacolink.core.obd.Transport;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Bluetooth Classic (SPP) and Wi-Fi (TCP) adapter connections. */
public final class NetTransports {
    private NetTransports() {}

    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    /** Stream-based transport shared by Bluetooth and TCP. */
    static class StreamTransport implements Transport {
        private final InputStream in;
        private final OutputStream out;
        private final java.io.Closeable closer;
        private final String name;
        private final Socket tcp;
        private volatile boolean closed;

        StreamTransport(InputStream in, OutputStream out, java.io.Closeable closer, String name, Socket tcp) {
            this.in = in; this.out = out; this.closer = closer; this.name = name; this.tcp = tcp;
        }

        public void write(byte[] d) throws IOException { out.write(d); out.flush(); }

        public int read(byte[] buf, int timeoutMs) throws IOException {
            if (closed) return -1;
            if (tcp != null) {
                tcp.setSoTimeout(Math.max(1, timeoutMs));
                try { return in.read(buf); } catch (SocketTimeoutException e) { return 0; }
            }
            long end = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < end) {
                if (in.available() > 0) return in.read(buf, 0, Math.min(buf.length, in.available()));
                try { Thread.sleep(5); } catch (InterruptedException e) { return 0; }
            }
            return 0;
        }

        public void close() {
            closed = true;
            try { closer.close(); } catch (IOException ignored) { }
        }

        public String name() { return name; }
    }

    public static boolean hasBtPermission(Context c) {
        return Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private static BluetoothAdapter adapter(Context c) {
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    /** Paired devices that look like OBD adapters: [name, address] pairs. */
    @SuppressWarnings("MissingPermission")
    public static List<String[]> pairedAdapters(Context c) {
        List<String[]> l = new ArrayList<String[]>();
        BluetoothAdapter a = adapter(c);
        if (a == null || !hasBtPermission(c)) return l;
        try {
            for (BluetoothDevice d : a.getBondedDevices()) {
                String n = d.getName() == null ? d.getAddress() : d.getName();
                l.add(new String[]{n, d.getAddress()});
            }
        } catch (SecurityException ignored) { }
        return l;
    }

    static boolean looksLikeObd(String name) {
        String n = name.toUpperCase(Locale.US);
        return n.contains("OBD") || n.contains("ELM") || n.contains("LINK") || n.contains("VGATE") || n.contains("VEEPEAK") || n.contains("KONNWEI");
    }

    @SuppressWarnings("MissingPermission")
    public static Transport openBluetooth(Context c, String address) throws IOException {
        BluetoothAdapter a = adapter(c);
        if (a == null) throw new IOException("This head unit doesn't expose Bluetooth to apps");
        if (!hasBtPermission(c)) throw new IOException("Bluetooth permission needed (Settings page)");
        try {
            String addr = address;
            if (addr == null || addr.length() == 0) {
                for (String[] p : pairedAdapters(c)) if (looksLikeObd(p[0])) { addr = p[1]; break; }
            }
            if (addr == null || addr.length() == 0) return null;
            BluetoothDevice dev = a.getRemoteDevice(addr);
            a.cancelDiscovery();
            BluetoothSocket s;
            try {
                s = dev.createRfcommSocketToServiceRecord(SPP);
                s.connect();
            } catch (IOException first) {
                // Many cheap adapters only work on channel 1 via the hidden API.
                try {
                    Method m = dev.getClass().getMethod("createRfcommSocket", int.class);
                    s = (BluetoothSocket) m.invoke(dev, 1);
                    s.connect();
                } catch (Exception e) {
                    throw new IOException("Bluetooth connect failed: " + first.getMessage());
                }
            }
            String name = dev.getName() == null ? addr : dev.getName();
            return new StreamTransport(s.getInputStream(), s.getOutputStream(), s, "Bluetooth " + name, null);
        } catch (SecurityException e) {
            throw new IOException("Bluetooth permission denied");
        }
    }

    public static Transport openWifi(String hostPort) throws IOException {
        String host = hostPort;
        int port = 35000;
        int colon = hostPort.lastIndexOf(':');
        if (colon > 0) {
            host = hostPort.substring(0, colon);
            try { port = Integer.parseInt(hostPort.substring(colon + 1).trim()); } catch (NumberFormatException ignored) { }
        }
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host.trim(), port), 4000);
        s.setTcpNoDelay(true);
        return new StreamTransport(s.getInputStream(), s.getOutputStream(), s, "Wi-Fi " + host + ":" + port, s);
    }
}
