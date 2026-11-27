package com.tacolink.core.analysis;

import java.util.ArrayList;
import java.util.List;

/**
 * Colour rules for the Dash: the three dials (voltage, coolant, transmission fluid) and the overall health box.
 * Every dial has a yellow stage before red.
 */
public final class DashStatus {
    private DashStatus() {}

    public enum Level { UNKNOWN, OK, CAUTION, DANGER }

    // Coolant: yellow 221°F, red 230°F
    public static final double COOLANT_CAUTION_C = 105.0;
    public static final double COOLANT_DANGER_C = 110.0;
    // Transmission fluid: yellow 210°F, red 230°F
    public static final double ATF_CAUTION_C = 98.9;
    public static final double ATF_DANGER_C = 110.0;
    // Voltage with the engine running: red below 13.0 / above 15.0, yellow below 13.3 / above 14.8
    public static final double VOLT_DANGER_LOW = 13.0, VOLT_DANGER_HIGH = 15.0;
    public static final double VOLT_CAUTION_LOW = 13.3, VOLT_CAUTION_HIGH = 14.8;

    public static Level coolant(double c) {
        if (Double.isNaN(c)) return Level.UNKNOWN;
        if (c >= COOLANT_DANGER_C) return Level.DANGER;
        if (c >= COOLANT_CAUTION_C) return Level.CAUTION;
        return Level.OK;
    }

    public static Level atf(double c) {
        if (Double.isNaN(c)) return Level.UNKNOWN;
        if (c >= ATF_DANGER_C) return Level.DANGER;
        if (c >= ATF_CAUTION_C) return Level.CAUTION;
        return Level.OK;
    }

    /** A resting battery (~12.6 V) is normal, so voltage is only judged while the engine runs. */
    public static Level voltage(double v, boolean engineRunning) {
        if (Double.isNaN(v)) return Level.UNKNOWN;
        if (!engineRunning) return Level.OK;
        if (v < VOLT_DANGER_LOW || v > VOLT_DANGER_HIGH) return Level.DANGER;
        if (v < VOLT_CAUTION_LOW || v > VOLT_CAUTION_HIGH) return Level.CAUTION;
        return Level.OK;
    }

    /** What the overall health box shows. */
    public static final class Health {
        public Level level = Level.OK;
        public String headline = "All clear";
        public String detail = "Nothing unusual";
        public int count = 0;
        public Finding top;
    }

    /**
     * Green: nothing. Yellow: exactly one minor issue. Red: any serious issue, or two or more issues.
     * Info items (low fuel, permanent-code notes) don't count.
     */
    public static Health health(List<Finding> active) {
        List<Finding> issues = new ArrayList<Finding>();
        for (Finding f : active) {
            if (f.severity == Finding.Severity.INFO || "low_fuel".equals(f.id)) continue;
            issues.add(f);
        }
        Health h = new Health();
        h.count = issues.size();
        if (issues.isEmpty()) return h;
        Finding top = issues.get(0);
        for (Finding f : issues) if (f.severity.ordinal() > top.severity.ordinal()) top = f;
        h.top = top;
        boolean serious = top.severity.ordinal() >= Finding.Severity.WARNING.ordinal();
        h.level = (serious || issues.size() >= 2) ? Level.DANGER : Level.CAUTION;
        h.headline = issues.size() == 1 ? top.title : issues.size() + " issues";
        h.detail = issues.size() == 1 ? top.drive.label : top.title;
        return h;
    }
}
