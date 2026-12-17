package com.tacolink.core.obd;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Request/response over ISO 15765 (CAN). Sends a diagnostic request through the ELM adapter and reassembles
 * the CAN frames (ISO-TP single/first/consecutive frames) per responding ECU.
 */
public class ObdClient {
    public static final int BROADCAST = 0x7DF;
    public static final int ENGINE = 0x7E0;
    public static final int TRANSMISSION = 0x7E1;
    public static final int ABS = 0x7B0;
    /** Gauge cluster (combination meter). */
    public static final int CLUSTER = 0x7C0;

    private final ElmSession elm;
    public long noDataCount = 0;
    public long errorCount = 0;

    public ObdClient(ElmSession elm) {
        this.elm = elm;
    }

    public ElmSession elm() { return elm; }

    /**
     * Send a request (hex string such as "010C0D") to an address and return reassembled payloads keyed by the
     * responder CAN id (e.g. 0x7E8). Payload starts with the response service id (request SID + 0x40), or 0x7F
     * for a negative response.
     */
    public Map<Integer, byte[]> request(int header, String requestHex, int timeoutMs) throws IOException {
        elm.setHeader(header);
        List<String> lines = elm.command(requestHex, timeoutMs);
        return parse(lines);
    }

    public Map<Integer, byte[]> request(int header, String requestHex) throws IOException {
        return request(header, requestHex, 1500);
    }

    /** Convenience: first positive response payload with the given SID echo, or null. */
    public byte[] requestFirst(int header, String requestHex) throws IOException {
        Map<Integer, byte[]> r = request(header, requestHex);
        int sid = Integer.parseInt(requestHex.substring(0, 2), 16) + 0x40;
        for (byte[] p : r.values()) {
            if (p.length > 0 && (p[0] & 0xFF) == sid) return p;
        }
        return null;
    }

    /** Parse ELM output lines (headers on, spaces off or on) into reassembled ISO-TP payloads. */
    public Map<Integer, byte[]> parse(List<String> lines) {
        Map<Integer, byte[]> out = new LinkedHashMap<Integer, byte[]>();
        Map<Integer, Assembly> pending = new LinkedHashMap<Integer, Assembly>();
        for (String raw : lines) {
            String line = raw.replace(" ", "").toUpperCase();
            if (line.length() == 0) continue;
            if (isStatus(line)) {
                if (line.startsWith("NODATA")) noDataCount++; else errorCount++;
                continue;
            }
            if (!isHex(line)) { errorCount++; continue; }
            // 11-bit headers are 3 hex chars, 29-bit are 8: frame data is always an even number of chars.
            int headerLen = (line.length() % 2 == 1) ? 3 : 8;
            if (line.length() < headerLen + 2) continue;
            int id = (int) Long.parseLong(line.substring(0, headerLen), 16);
            byte[] frame = hexToBytes(line.substring(headerLen));
            if (frame.length == 0) continue;
            int pci = (frame[0] & 0xF0) >> 4;
            if (pci == 0) { // single frame
                int len = frame[0] & 0x0F;
                if (len == 0 || len > frame.length - 1) len = frame.length - 1;
                byte[] p = new byte[len];
                System.arraycopy(frame, 1, p, 0, len);
                out.put(id, p);
            } else if (pci == 1 && frame.length >= 2) { // first frame
                int len = ((frame[0] & 0x0F) << 8) | (frame[1] & 0xFF);
                Assembly a = new Assembly(len);
                a.add(frame, 2);
                pending.put(id, a);
                if (a.done()) { out.put(id, a.bytes()); pending.remove(id); }
            } else if (pci == 2) { // consecutive frame
                Assembly a = pending.get(id);
                if (a == null) continue;
                a.add(frame, 1);
                if (a.done()) { out.put(id, a.bytes()); pending.remove(id); }
            }
            // pci 3 = flow control, ignore
        }
        // Keep partially received messages too: better something than nothing.
        for (Map.Entry<Integer, Assembly> e : pending.entrySet()) {
            if (!out.containsKey(e.getKey())) out.put(e.getKey(), e.getValue().bytes());
        }
        return out;
    }

    static boolean isStatus(String l) {
        return l.startsWith("NODATA") || l.startsWith("CANERROR") || l.startsWith("STOPPED") || l.equals("?")
                || l.startsWith("BUFFERFULL") || l.startsWith("UNABLETOCONNECT") || l.startsWith("BUSINIT")
                || l.startsWith("ERROR") || l.startsWith("BUSBUSY") || l.startsWith("FBERROR") || l.startsWith("DATAERROR")
                || l.startsWith("<RXERROR") || l.startsWith("LVRESET") || l.startsWith("ACTALERT") || l.startsWith("OK");
    }

    static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'A' && c <= 'F'))) return false;
        }
        return true;
    }

    public static byte[] hexToBytes(String hex) {
        int n = hex.length() / 2;
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    public static String bytesToHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02X", x & 0xFF));
        return sb.toString();
    }

    private static class Assembly {
        final int total;
        final List<Byte> data = new ArrayList<Byte>();
        Assembly(int total) { this.total = total; }
        void add(byte[] f, int from) {
            for (int i = from; i < f.length && data.size() < total; i++) data.add(f[i]);
        }
        boolean done() { return data.size() >= total; }
        byte[] bytes() {
            byte[] b = new byte[data.size()];
            for (int i = 0; i < b.length; i++) b[i] = data.get(i);
            return b;
        }
    }
}
