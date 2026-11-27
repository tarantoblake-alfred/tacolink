package com.tacolink.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;

import com.tacolink.core.obd.Transport;

import java.io.IOException;
import java.nio.charset.Charset;

/**
 * USB serial driver for OBD adapters plugged into the head unit's USB port. Supports FTDI chips (OBDLink EX/SX,
 * vLinker FS USB and most quality USB ELM327s), Silicon Labs CP210x and standard CDC-ACM devices, using
 * Android's USB host API directly (no extra libraries).
 */
public class UsbSerialTransport implements Transport {
    public static final String ACTION_USB_PERMISSION = "com.tacolink.USB_PERMISSION";
    private static final int VID_FTDI = 0x0403, VID_SILABS = 0x10C4, VID_WCH = 0x1A86;

    private enum Chip { FTDI, CP210X, CDC }

    private final UsbDeviceConnection conn;
    private final UsbInterface intf;
    private final UsbEndpoint in, out;
    private final Chip chip;
    private final String name;
    private final byte[] rx;
    private boolean closed;

    private UsbSerialTransport(UsbDeviceConnection conn, UsbInterface intf, UsbEndpoint in, UsbEndpoint out, Chip chip, String name) {
        this.conn = conn; this.intf = intf; this.in = in; this.out = out; this.chip = chip; this.name = name;
        this.rx = new byte[Math.max(64, in.getMaxPacketSize()) * 4];
    }

    /** Find a likely OBD adapter on USB. */
    public static UsbDevice findDevice(Context ctx) {
        UsbManager um = (UsbManager) ctx.getSystemService(Context.USB_SERVICE);
        if (um == null) return null;
        UsbDevice fallback = null;
        for (UsbDevice d : um.getDeviceList().values()) {
            int vid = d.getVendorId();
            if (vid == VID_FTDI || vid == VID_SILABS) return d;
            if (vid == VID_WCH) { fallback = d; continue; }
            for (int i = 0; i < d.getInterfaceCount(); i++) {
                if (d.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA) fallback = d;
            }
        }
        return fallback;
    }

    /**
     * Open the adapter. Returns null (and asks the user for permission) if we don't have USB permission yet;
     * the engine retries every few seconds, so it connects as soon as the user taps OK.
     */
    public static UsbSerialTransport open(Context ctx) throws IOException {
        UsbManager um = (UsbManager) ctx.getSystemService(Context.USB_SERVICE);
        UsbDevice dev = findDevice(ctx);
        if (um == null || dev == null) return null;
        if (dev.getVendorId() == VID_WCH) {
            throw new IOException("CH340-based adapters aren't supported yet. Use an FTDI-based adapter such as OBDLink EX or vLinker FS USB.");
        }
        if (!um.hasPermission(dev)) {
            Intent i = new Intent(ACTION_USB_PERMISSION).setPackage(ctx.getPackageName());
            int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            um.requestPermission(dev, PendingIntent.getBroadcast(ctx, 0, i, flags));
            return null;
        }
        Chip chip = dev.getVendorId() == VID_FTDI ? Chip.FTDI : dev.getVendorId() == VID_SILABS ? Chip.CP210X : Chip.CDC;
        UsbInterface dataIntf = null, ctrlIntf = null;
        for (int i = 0; i < dev.getInterfaceCount(); i++) {
            UsbInterface ui = dev.getInterface(i);
            if (chip == Chip.CDC) {
                if (ui.getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA) dataIntf = ui;
                if (ui.getInterfaceClass() == UsbConstants.USB_CLASS_COMM) ctrlIntf = ui;
            } else if (dataIntf == null) {
                dataIntf = ui;
            }
        }
        if (dataIntf == null) throw new IOException("USB adapter has no usable interface");
        UsbEndpoint epIn = null, epOut = null;
        for (int i = 0; i < dataIntf.getEndpointCount(); i++) {
            UsbEndpoint ep = dataIntf.getEndpoint(i);
            if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (ep.getDirection() == UsbConstants.USB_DIR_IN) epIn = ep; else epOut = ep;
        }
        if (epIn == null || epOut == null) throw new IOException("USB adapter has no bulk endpoints");
        UsbDeviceConnection c = um.openDevice(dev);
        if (c == null) throw new IOException("Couldn't open the USB adapter");
        if (!c.claimInterface(dataIntf, true)) { c.close(); throw new IOException("Couldn't claim the USB adapter"); }
        String product = Build.VERSION.SDK_INT >= 21 && dev.getProductName() != null ? dev.getProductName() : "USB serial";
        UsbSerialTransport t = new UsbSerialTransport(c, dataIntf, epIn, epOut, chip, "USB " + product);
        t.configure(ctrlIntf, 115200);
        return t;
    }

    /** Try the common adapter speeds until one answers "ATI". */
    private void configure(UsbInterface ctrlIntf, int firstBaud) throws IOException {
        int[] bauds = {firstBaud, 38400, 500000, 230400, 9600};
        for (int b : bauds) {
            setBaud(ctrlIntf, b);
            if (probe()) return;
        }
        setBaud(ctrlIntf, firstBaud);
    }

    private boolean probe() throws IOException {
        byte[] junk = new byte[256];
        while (read(junk, 50) > 0) { /* drain */ }
        write("\rATI\r".getBytes(Charset.forName("US-ASCII")));
        StringBuilder sb = new StringBuilder();
        long end = System.currentTimeMillis() + 800;
        while (System.currentTimeMillis() < end) {
            int n = read(junk, 100);
            if (n > 0) sb.append(new String(junk, 0, n, Charset.forName("US-ASCII")));
            if (sb.indexOf(">") >= 0) break;
        }
        String s = sb.toString().toUpperCase();
        return s.contains("ELM") || s.contains("STN") || s.contains("OBD") || s.contains(">");
    }

    private void setBaud(UsbInterface ctrlIntf, int baud) throws IOException {
        int t = 1000;
        switch (chip) {
            case FTDI: {
                ctl(0x40, 0, 0, 0, null, t);                 // reset
                ctl(0x40, 1, 0x0303, 0, null, t);            // DTR + RTS on
                ctl(0x40, 2, 0, 0, null, t);                 // no flow control
                int[] enc = ftdiBaud(baud);
                ctl(0x40, 3, enc[0], enc[1], null, t);       // baud rate
                ctl(0x40, 4, 0x0008, 0, null, t);            // 8N1
                ctl(0x40, 9, 2, 0, null, t);                 // 2 ms latency timer for snappy responses
                break;
            }
            case CP210X: {
                ctl(0x41, 0x00, 1, 0, null, t);              // enable interface
                byte[] b = {(byte) baud, (byte) (baud >> 8), (byte) (baud >> 16), (byte) (baud >> 24)};
                ctl(0x41, 0x1E, 0, 0, b, t);                 // baud
                ctl(0x41, 0x03, 0x0800, 0, null, t);         // 8N1
                ctl(0x41, 0x07, 0x0303, 0, null, t);         // DTR/RTS
                break;
            }
            case CDC: {
                int idx = ctrlIntf != null ? ctrlIntf.getId() : 0;
                byte[] lc = {(byte) baud, (byte) (baud >> 8), (byte) (baud >> 16), (byte) (baud >> 24), 0, 0, 8};
                ctl(0x21, 0x20, 0, idx, lc, t);              // SET_LINE_CODING
                ctl(0x21, 0x22, 0x03, idx, null, t);         // SET_CONTROL_LINE_STATE
                break;
            }
        }
    }

    /** FT232R/FT-X baud divisor encoding (3 MHz base clock, 1/8 fractional steps). */
    static int[] ftdiBaud(int baud) {
        int div8 = (int) Math.round(24000000.0 / baud);
        int whole = div8 >> 3, frac = div8 & 7;
        int[] code = {0, 3, 2, 4, 1, 5, 6, 7};
        int value = (whole & 0x3FFF) | ((code[frac] & 3) << 14);
        int index = (code[frac] >> 2) & 1;
        return new int[]{value, index};
    }

    private void ctl(int type, int req, int value, int index, byte[] data, int timeout) throws IOException {
        int r = conn.controlTransfer(type, req, value, index, data, data == null ? 0 : data.length, timeout);
        if (r < 0) throw new IOException("USB control transfer failed (" + req + ")");
    }

    @Override
    public void write(byte[] data) throws IOException {
        if (closed) throw new IOException("closed");
        int off = 0;
        while (off < data.length) {
            byte[] chunk = data;
            int len = data.length - off;
            if (off > 0) { chunk = new byte[len]; System.arraycopy(data, off, chunk, 0, len); }
            int n = conn.bulkTransfer(out, chunk, len, 1000);
            if (n < 0) throw new IOException("USB write failed (adapter unplugged?)");
            off += n;
        }
    }

    @Override
    public int read(byte[] buf, int timeoutMs) throws IOException {
        if (closed) return -1;
        long end = System.currentTimeMillis() + timeoutMs;
        do {
            int wait = (int) Math.max(10, Math.min(100, end - System.currentTimeMillis()));
            int n = conn.bulkTransfer(in, rx, rx.length, wait);
            if (n > 0) {
                int got = chip == Chip.FTDI ? stripFtdiStatus(rx, n, in.getMaxPacketSize()) : n;
                if (got > 0) {
                    int c = Math.min(got, buf.length);
                    System.arraycopy(rx, 0, buf, 0, c);
                    return c;
                }
            }
        } while (System.currentTimeMillis() < end);
        return 0;
    }

    /** FTDI chips prefix every USB packet with 2 modem-status bytes; remove them in place. */
    static int stripFtdiStatus(byte[] b, int n, int packet) {
        if (packet <= 2) packet = 64;
        int outPos = 0;
        for (int p = 0; p < n; p += packet) {
            int end = Math.min(p + packet, n);
            for (int i = p + 2; i < end; i++) b[outPos++] = b[i];
        }
        return outPos;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try { conn.releaseInterface(intf); } catch (Exception ignored) { }
        conn.close();
    }

    @Override
    public String name() { return name; }
}
