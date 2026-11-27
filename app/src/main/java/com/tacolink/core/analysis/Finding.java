package com.tacolink.core.analysis;

import java.util.ArrayList;
import java.util.List;

/** Something the app noticed about the truck, with an explanation and what to do about it. */
public class Finding {
    public enum Severity {
        INFO("Info"), WATCH("Watch"), WARNING("Warning"), CRITICAL("Critical");
        public final String label;
        Severity(String label) { this.label = label; }
    }

    public enum Drive {
        OK("OK to keep driving"),
        GENTLE("OK to drive gently; get it checked soon"),
        LIMIT("Limit driving; fix before long trips, towing or trails"),
        STOP("Stop safely as soon as you can");
        public final String label;
        Drive(String label) { this.label = label; }
    }

    public final String id;
    public Severity severity;
    public String title;
    public String detail;
    public Drive drive = Drive.OK;
    public final List<String> causes = new ArrayList<String>();
    public final List<String> steps = new ArrayList<String>();
    /** Owner's Manual references, e.g. "Owner's Manual p. 456 (If your vehicle overheats)". */
    public String manualRef = "";
    /** What to search for at a parts store / what part is likely needed. */
    public String partsQuery = "";
    /** Short sentence for spoken alerts. */
    public String spoken = "";
    public long firstSeenMs;
    public long lastSeenMs;
    /** DTC code if this finding is a trouble code. */
    public String code = "";

    public Finding(String id, Severity severity, String title) {
        this.id = id;
        this.severity = severity;
        this.title = title;
    }

    public Finding cause(String... c) { for (String s : c) causes.add(s); return this; }
    public Finding step(String... s) { for (String x : s) steps.add(x); return this; }
    public Finding detail(String d) { this.detail = d; return this; }
    public Finding drive(Drive d) { this.drive = d; return this; }
    public Finding manual(String m) { this.manualRef = m; return this; }
    public Finding parts(String p) { this.partsQuery = p; return this; }
    public Finding say(String s) { this.spoken = s; return this; }

    /** Plain-text version (used for sharing and the voice assistant). */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append(severity.label.toUpperCase()).append(": ").append(title).append('\n');
        if (detail != null && detail.length() > 0) sb.append(detail).append('\n');
        sb.append("Driving: ").append(drive.label).append('\n');
        if (!causes.isEmpty()) {
            sb.append("Likely causes (most likely first):\n");
            for (String c : causes) sb.append(" - ").append(c).append('\n');
        }
        if (!steps.isEmpty()) {
            sb.append("What to do:\n");
            int n = 1;
            for (String s : steps) sb.append(' ').append(n++).append(". ").append(s).append('\n');
        }
        if (manualRef.length() > 0) sb.append("Reference: ").append(manualRef).append('\n');
        return sb.toString();
    }
}
