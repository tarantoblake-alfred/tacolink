package com.tacolink.core.service;

/** One recurring maintenance task. Intervals are "miles or time, whichever comes first"; 0 = not used. */
public class MaintenanceItem {
    public static final int WHEN_DIRT = 1, WHEN_TOWING = 2, WHEN_SALT = 4;

    public final String id;
    public final String name;
    public final int miles, days;
    /** Optional shorter interval when the truck is used off-road or for towing (only the transmission uses this). */
    public final int severeMiles, severeDays, severeWhen;
    /** Spec / how-to shown with the item (fluid type, capacity, torque, Owner's Manual page). */
    public final String spec;
    /** Only applies if the truck has the part (e.g. a double Cardan joint, a rear locker). */
    public final boolean ifEquipped;

    public MaintenanceItem(String id, String name, int miles, int days, String spec) {
        this(id, name, miles, days, 0, 0, 0, spec, false);
    }

    public MaintenanceItem(String id, String name, int miles, int days, int severeMiles, int severeDays, int severeWhen,
                           String spec, boolean ifEquipped) {
        this.id = id; this.name = name; this.miles = miles; this.days = days;
        this.severeMiles = severeMiles; this.severeDays = severeDays; this.severeWhen = severeWhen;
        this.spec = spec; this.ifEquipped = ifEquipped;
    }

    /** Effective {miles, days} for the given conditions bitmask. */
    public int[] interval(int conditions) {
        if (severeWhen != 0 && (severeWhen & conditions) != 0) return new int[]{severeMiles, severeDays};
        return new int[]{miles, days};
    }

    /** "5,000 miles / 6 months", "2 weeks", ... */
    public String intervalText(int conditions) {
        int[] iv = interval(conditions);
        StringBuilder sb = new StringBuilder();
        if (iv[0] > 0) sb.append(String.format(java.util.Locale.US, "%,d miles", iv[0]));
        if (iv[1] > 0) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(daysText(iv[1]));
        }
        return sb.toString();
    }

    public static String daysText(int d) {
        if (d % 365 == 0 || (d >= 700 && Math.abs(d - Math.round(d / 365.25) * 365.25) < 3)) {
            long y = Math.round(d / 365.25);
            return y + (y == 1 ? " year" : " years");
        }
        if (d >= 28) {
            long m = Math.round(d / 30.44);
            return m + (m == 1 ? " month" : " months");
        }
        if (d % 7 == 0) {
            int w = d / 7;
            return w + (w == 1 ? " week" : " weeks");
        }
        return d + (d == 1 ? " day" : " days");
    }
}
