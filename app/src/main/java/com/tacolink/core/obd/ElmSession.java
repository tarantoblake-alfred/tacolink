package com.tacolink.core.obd;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * Talks the ELM327 text protocol (also understood by OBDLink/STN and vLinker adapters).
 * Sends a command terminated by CR and collects response lines until the '>' prompt.
 */
public class ElmSession {
    private static final Charset ASCII = Charset.forName("US-ASCII");

    private final Transport transport;
    private final byte[] buf = new byte[512];
    private String adapterId = "";
    private boolean isStn = false;
    private String protocol = "";
    private String currentHeader = null;
    private String currentRxFilter = null;
    /** Total commands sent, for diagnostics. */
    public long commandCount = 0;

    public ElmSession(Transport transport) {
        this.transport = transport;
    }

    public Transport transport() { return transport; }
    public String adapterId() { return adapterId; }
    public boolean isStn() { return isStn; }
    public String protocol() { return protocol; }

    /** Send a raw command and return the non-empty response lines (prompt removed). */
    public synchronized List<String> command(String cmd, int timeoutMs) throws IOException {
        commandCount++;
        transport.write((cmd + "\r").getBytes(ASCII));
        StringBuilder sb = new StringBuilder();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) break;
            int n = transport.read(buf, (int) Math.min(left, 200));
            if (n < 0) throw new IOException("Adapter link closed");
            if (n == 0) continue;
            sb.append(new String(buf, 0, n, ASCII));
            if (sb.indexOf(">") >= 0) break;
        }
        List<String> lines = new ArrayList<String>();
        String text = sb.toString().replace(">", "");
        for (String raw : text.split("[\r\n]+")) {
            String line = raw.trim();
            if (line.length() == 0) continue;
            if (line.equalsIgnoreCase(cmd)) continue; // echo, if echo is still on
            if (line.startsWith("SEARCHING")) continue;
            lines.add(line);
        }
        return lines;
    }

    /**
     * Initialise the adapter for a 2009 Tacoma (ISO 15765-4 CAN, 11 bit, 500 kbaud), falling back to
     * automatic protocol search for other vehicles.
     * @return true if the vehicle answered.
     */
    public boolean initialise() throws IOException {
        command("ATZ", 2500);              // reset
        command("ATE0", 1000);             // echo off
        List<String> id = command("ATI", 1000);
        adapterId = id.isEmpty() ? "unknown" : id.get(0);
        List<String> sti = command("STI", 1000);
        if (!sti.isEmpty() && !sti.get(0).contains("?")) {
            isStn = true;
            adapterId = sti.get(0);
        }
        command("ATL0", 1000);             // no linefeeds
        command("ATS0", 1000);             // no spaces: faster to transfer and parse
        command("ATH1", 1000);             // show CAN headers so we can tell ECUs apart
        command("ATAT1", 1000);            // adaptive timing
        command("ATSP6", 1000);            // CAN 11 bit 500k (2008+ Toyota)
        currentHeader = null;
        currentRxFilter = null;
        if (probeVehicle()) {
            protocol = "ISO 15765-4 CAN (11/500)";
            return true;
        }
        command("ATSP0", 1000);            // auto search
        if (probeVehicle()) {
            List<String> dp = command("ATDP", 1000);
            protocol = dp.isEmpty() ? "auto" : dp.get(0);
            return true;
        }
        return false;
    }

    private boolean probeVehicle() throws IOException {
        List<String> r = command("0100", 6000);
        for (String l : r) {
            String s = l.replace(" ", "");
            if (s.contains("4100")) return true;
        }
        return false;
    }

    /** Read the adapter's measurement of the OBD port voltage (pin 16), e.g. "12.6V". */
    public double readAdapterVoltage() throws IOException {
        List<String> r = command("ATRV", 1000);
        if (r.isEmpty()) return Double.NaN;
        try {
            return Double.parseDouble(r.get(0).replace("V", "").trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /**
     * Select which ECU we talk to. 0x7DF is the functional broadcast address (all emissions ECUs);
     * 0x7E0 is the engine ECU; 0x7E1 the transmission; 0x7B0 the ABS/VSC module on Toyotas.
     */
    public void setHeader(int header) throws IOException {
        String h = String.format("%03X", header);
        if (!h.equals(currentHeader)) {
            command("ATSH" + h, 1000);
            currentHeader = h;
        }
        // Responses from non-standard modules (e.g. ABS 7B8) are filtered out by default, so open the
        // receive filter for them; for standard addresses go back to automatic filtering.
        String filter = (header >= 0x7E0 && header <= 0x7E7) || header == 0x7DF ? "" : String.format("%03X", header + 8);
        if (!filter.equals(currentRxFilter)) {
            command("ATCRA" + filter, 1000);
            currentRxFilter = filter;
        }
    }
}
