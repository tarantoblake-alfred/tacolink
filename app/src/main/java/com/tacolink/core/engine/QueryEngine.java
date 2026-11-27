package com.tacolink.core.engine;

import com.tacolink.core.analysis.DtcKnowledge;
import com.tacolink.core.analysis.Finding;
import com.tacolink.core.service.MaintenancePlanner;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.Units;

import java.util.List;
import java.util.Locale;

/**
 * Answers spoken or typed questions ("what's my oil life?", "why is the engine light on?") from the truck's
 * live data, findings and maintenance plan. Works fully offline.
 */
public class QueryEngine {
    private final TruckEngine e;

    public QueryEngine(TruckEngine e) { this.e = e; }

    public String answer(String question) {
        String q = " " + question.toLowerCase(Locale.US).replaceAll("[^a-z0-9 ]", " ") + " ";
        if (has(q, "engine light", "check engine", "code", "codes", "light on", "mil")) return codes();
        if (has(q, "oil")) return dueAnswer("oil", "oil change");
        if (has(q, "spark plug", "plugs")) return dueAnswer("plugs", "spark plugs");
        if (has(q, "rotate", "rotation")) return dueAnswer("tire_rotation", "tire rotation");
        if (has(q, "air filter")) return dueAnswer("air_filter", "engine air filter");
        if (has(q, "coolant flush", "coolant change")) return dueAnswer("coolant", "coolant change");
        if (has(q, "service", "maintenance", "due", "next")) return nextService();
        if (has(q, "what do i do", "what should i do", "is it safe", "safe to drive")) return whatToDo();
        if (has(q, "wrong", "problem", "problems", "health", "how is the truck", "how s the truck", "issues", "anything")) return health();
        if (has(q, "transmission", "trans temp", "atf")) return atf();
        if (has(q, "coolant", "engine temp", "temperature", "hot", "overheat")) return coolant();
        if (has(q, "mpg", "economy", "efficiency", "mileage")) return mpg();
        if (has(q, "range", "how far", "fuel", "gas", "tank")) return fuel();
        if (has(q, "voltage", "battery", "alternator", "charging")) return volts();
        if (has(q, "trim", "lean", "rich")) return trims();
        if (has(q, "speed", "how fast", "speedometer")) return speed();
        if (has(q, "odometer", "miles on")) return "The odometer is at " + Units.miles(e.odometer()) + ".";
        if (has(q, "gear", "low range", "4 low", "four low")) return gear();
        if (has(q, "tire pressure", "tyre")) return "Tire pressures need the add-on sensor hub with Bluetooth TPMS caps. That's in a later phase.";
        return "I can tell you about codes, problems, oil and other maintenance, temperatures, fuel and range, mileage, voltage, fuel trims, speed and gear.";
    }

    private static boolean has(String q, String... words) {
        for (String w : words) if (q.contains(" " + w + " ") || (w.contains(" ") && q.contains(w))) return true;
        return false;
    }

    private double v(String sig) { return e.live.get(sig, e.now(), 15000); }

    private String codes() {
        List<String> cur = e.currentCodes, pend = e.pendingCodes;
        if (!e.isConnected()) return "I'm not connected to the truck right now, so I can't read codes.";
        if (cur.isEmpty() && pend.isEmpty()) return "No trouble codes, and nothing pending. The engine computer is happy.";
        StringBuilder sb = new StringBuilder();
        for (String c : cur) {
            DtcKnowledge.Entry k = DtcKnowledge.lookup(c);
            sb.append("Code ").append(c).append(": ").append(k.title).append(". Most likely ").append(lower(k.causes[0]))
              .append(". ").append(k.drive == null ? "" : drive(k.drive)).append(" ");
        }
        for (String c : pend) {
            if (cur.contains(c)) continue;
            DtcKnowledge.Entry k = DtcKnowledge.lookup(c);
            sb.append("Pending code ").append(c).append(", ").append(k.title).append(". No light yet. Most likely ").append(lower(k.causes[0])).append(". ");
        }
        return sb.toString().trim();
    }

    private static String drive(Finding.Drive d) { return d.label + "."; }

    private String dueAnswer(String id, String label) {
        for (MaintenancePlanner.Due d : e.maintenance()) {
            if (!d.item.id.equals(id)) continue;
            if (d.status == MaintenancePlanner.Status.NOT_LOGGED) return "I don't have a record of the last " + label + ". Log it on the Service page and I'll track it.";
            String when = d.summary;
            switch (d.status) {
                case SERVICE: return "The " + label + " needs doing: " + when + ".";
                case OK: return "The " + label + " is coming up: " + when + ".";
                default: return "The " + label + " is good: " + when + ".";
            }
        }
        return "That item isn't on your current schedule.";
    }

    private String nextService() {
        List<MaintenancePlanner.Due> l = e.maintenance();
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (MaintenancePlanner.Due d : l) {
            if (d.status == MaintenancePlanner.Status.GOOD || d.status == MaintenancePlanner.Status.NOT_LOGGED) continue;
            sb.append(d.item.name).append(", ").append(d.summary).append(". ");
            if (++n == 3) break;
        }
        if (n == 0) {
            for (MaintenancePlanner.Due d : l) {
                if (d.status == MaintenancePlanner.Status.GOOD) return "Nothing is due. Next up: " + d.item.name + ", " + d.summary + ".";
            }
            return "Nothing is due.";
        }
        return sb.toString().trim();
    }

    private String health() {
        List<Finding> f = e.health.active();
        if (f.isEmpty()) return e.isConnected() ? "Everything looks normal. No codes and nothing unusual in the data." : "I'm not connected to the truck right now.";
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Finding x : f) {
            if (x.severity == Finding.Severity.INFO) continue;
            sb.append(x.severity.label).append(": ").append(x.title).append(". ");
            if (++n == 3) break;
        }
        return n == 0 ? "Nothing important. " + f.get(0).title + "." : sb.toString().trim();
    }

    private String whatToDo() {
        List<Finding> f = e.health.active();
        if (f.isEmpty()) return "Nothing needs attention right now.";
        Finding x = f.get(0);
        StringBuilder sb = new StringBuilder(x.title + ". " + x.drive.label + ". ");
        if (!x.steps.isEmpty()) sb.append("First: ").append(x.steps.get(0)).append(".");
        return sb.toString();
    }

    private String atf() {
        double a = v(Sig.ATF_PAN);
        if (Double.isNaN(a)) return "I don't have a transmission temperature reading yet.";
        String s = "Transmission fluid is " + Math.round(Units.cToF(a)) + " degrees.";
        if (a < 60) s += " Still warming up.";
        else if (a < 99) s += " That's normal.";
        else if (a < 110) s += " Warm. Fine for towing, but keep an eye on it.";
        else s += " That's hot. Ease off and use a lower gear.";
        return s;
    }

    private String coolant() {
        double c = v(Sig.ECT);
        if (Double.isNaN(c)) return "I don't have a coolant reading right now.";
        String s = "Coolant is " + Math.round(Units.cToF(c)) + " degrees.";
        if (c < 70) s += " Still warming up.";
        else if (c < 102) s += " Normal.";
        else s += " That's high. Turn off the A C and ease off.";
        return s;
    }

    private String mpg() {
        double t = e.fuel.tripMpg(), k = e.fuel.tankMpg();
        if (Double.isNaN(t) && Double.isNaN(k)) return "Not enough driving yet to work out fuel economy.";
        StringBuilder sb = new StringBuilder();
        if (!Double.isNaN(t)) sb.append(String.format(Locale.US, "This trip: %.1f miles per gallon. ", t));
        if (!Double.isNaN(k)) sb.append(String.format(Locale.US, "This tank: %.1f.", k));
        return sb.toString().trim();
    }

    private String fuel() {
        double lvl = v(Sig.FUEL_LEVEL), range = v(Sig.RANGE_MILES);
        if (Double.isNaN(lvl)) return "I don't have a fuel level reading right now.";
        String s = "The tank is about " + Math.round(lvl) + " percent full";
        if (!Double.isNaN(range)) s += ", roughly " + Math.round(range) + " miles of range";
        return s + ".";
    }

    private String volts() {
        double vv = v(Sig.VOLTAGE), rpm = v(Sig.RPM);
        if (Double.isNaN(vv)) return "I don't have a voltage reading.";
        String s = String.format(Locale.US, "System voltage is %.1f volts.", vv);
        if (!Double.isNaN(rpm) && rpm > 400) s += vv < 13.0 ? " That's low for a running engine." : vv > 15 ? " That's high." : " Charging normally.";
        else s += vv < 12.2 ? " The battery is low." : " Battery looks fine.";
        return s;
    }

    private String trims() {
        double l1 = v(Sig.LTFT1), l2 = v(Sig.LTFT2), s1 = v(Sig.STFT1), s2 = v(Sig.STFT2);
        if (Double.isNaN(l1)) return "I don't have fuel trim data right now.";
        return String.format(Locale.US, "Long-term fuel trims are %s on bank 1 and %s on bank 2, short-term %s and %s. Within plus or minus 10 is normal.",
                Units.pct(l1), Units.pct(l2), Units.pct(s1), Units.pct(s2));
    }

    private String speed() {
        double s = v(Sig.SPEED), o = v(Sig.SPEED_OBD);
        if (Double.isNaN(s)) return "I don't have a speed reading.";
        return "You're doing " + Math.round(Units.kmhToMph(s)) + " miles per hour. Your speedometer shows about " + Math.round(Units.kmhToMph(o)) + " because of the bigger tires.";
    }

    private String gear() {
        double g = v(Sig.GEAR), low = v(Sig.RANGE_LOW);
        if (Double.isNaN(g) || g < 1) return "I can't tell the gear right now.";
        return "You're in gear " + (int) g + (low > 0.5 ? ", in four low." : ".");
    }

    private static String lower(String s) { return s.length() == 0 ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1); }
}
