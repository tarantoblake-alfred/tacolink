package com.tacolink.core.analysis;

/**
 * "What do I do now?": turns a trouble code into a finding with likely causes, whether it's safe to drive,
 * first steps, and what to ask for at a parts store.
 */
public final class Advisor {
    private Advisor() {}

    public static Finding forCode(String code, String idPrefix, boolean pending) {
        DtcKnowledge.Entry e = DtcKnowledge.lookup(code);
        Finding.Severity sev = e.severity;
        if (pending && sev.ordinal() > Finding.Severity.WATCH.ordinal()) sev = Finding.Severity.WATCH;
        String title = (pending ? "Pending " : "") + code + ": " + e.title;
        Finding f = new Finding(idPrefix + code, sev, title);
        f.code = code;
        if (pending) {
            f.detail("Seen once by the engine computer but not confirmed yet, so no check engine light. "
                    + "If the same fault shows up on the next drive, the light comes on. Catching it now gives you a head start.");
            f.drive(e.drive == Finding.Drive.STOP ? Finding.Drive.LIMIT : (e.drive == Finding.Drive.LIMIT ? Finding.Drive.GENTLE : e.drive));
        } else {
            f.detail("Confirmed trouble code: the check engine light is on (or was).");
            f.drive(e.drive);
        }
        for (String c : e.causes) f.cause(c);
        for (String s : e.steps) f.step(s);
        f.parts(e.partsQuery);
        f.manual(DtcKnowledge.isKnown(code)
                ? "Detailed test procedure: 2009 Tacoma Repair Manual (Toyota TIS), DTC " + code
                : "Look up " + code + " in the 2009 Tacoma Repair Manual (Toyota TIS)");
        f.say((pending ? "New pending code " : "Check engine code ") + spell(code) + ". " + e.title + ". " + f.drive.label + ".");
        return f;
    }

    /** "P0171" → "P 0 1 7 1" so text-to-speech reads it clearly. */
    static String spell(String code) {
        StringBuilder sb = new StringBuilder();
        for (char c : code.toCharArray()) { if (sb.length() > 0) sb.append(' '); sb.append(c); }
        return sb.toString();
    }
}
