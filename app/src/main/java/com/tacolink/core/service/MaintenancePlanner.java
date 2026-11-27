package com.tacolink.core.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Works out each item's status from the service history, odometer and today's date.
 * GOOD (green) → OK (yellow, coming due) → SERVICE (red, due or overdue). Logging the work puts it back to GOOD,
 * and it moves through OK to SERVICE again as the miles and days add up.
 */
public class MaintenancePlanner {
    /** Declared in list order: due items first. */
    public enum Status { SERVICE, OK, GOOD, NOT_LOGGED }

    public static class Due {
        public MaintenanceItem item;
        public Status status;
        public double dueMiles = Double.NaN;   // odometer at which it's due
        public double milesLeft = Double.NaN;  // negative = overdue by
        public long daysLeft = Long.MIN_VALUE;
        /** Share of the interval used, 0 = just done, 1 = due. */
        public double used = 0;
        public ServiceRecord last;
        public String summary;
    }

    /** Yellow when within 20% of the interval, capped at 1,000 miles / 30 days. */
    static double warnMiles(int interval) { return Math.min(interval * 0.2, 1000); }
    static double warnDays(int interval) { return Math.min(interval * 0.2, 30); }

    /** Assumed driving rate, used when only the date or only the mileage of past work is known. */
    public static final double MILES_PER_DAY = 33;   // ~12,000 miles a year

    public static List<Due> plan(List<MaintenanceItem> items, List<ServiceRecord> history, double odometer, long today, int conditions) {
        List<Due> out = new ArrayList<Due>();
        for (MaintenanceItem it : items) {
            int[] iv = it.interval(conditions);
            Due d = new Due();
            d.item = it;
            d.last = lastFor(it.id, history);
            if (d.last == null) {
                d.status = Status.NOT_LOGGED;
                d.summary = "No record yet · tap to log when it was last done";
                out.add(d);
                continue;
            }
            boolean service = false, ok = false;
            if (iv[0] > 0) {
                d.dueMiles = d.last.odometer + iv[0];
                d.milesLeft = d.dueMiles - odometer;
                d.used = Math.max(d.used, (odometer - d.last.odometer) / iv[0]);
                if (d.milesLeft <= 0) service = true; else if (d.milesLeft <= warnMiles(iv[0])) ok = true;
            }
            if (iv[1] > 0) {
                d.daysLeft = d.last.epochDay + iv[1] - today;
                d.used = Math.max(d.used, (double) (today - d.last.epochDay) / iv[1]);
                if (d.daysLeft <= 0) service = true; else if (d.daysLeft <= warnDays(iv[1])) ok = true;
            }
            d.status = service ? Status.SERVICE : ok ? Status.OK : Status.GOOD;
            d.summary = summarize(d);
            out.add(d);
        }
        Collections.sort(out, new Comparator<Due>() {
            public int compare(Due a, Due b) {
                int c = a.status.ordinal() - b.status.ordinal();
                if (c != 0) return c;
                if (a.status == Status.NOT_LOGGED) return 0;                 // keep list order
                return Double.compare(b.used, a.used);                       // most used up first
            }
        });
        return out;
    }

    /** Items that should prompt the Dash pop-up (coming due or due, with a known last service). */
    public static List<Due> attention(List<Due> plan) {
        List<Due> l = new ArrayList<Due>();
        for (Due d : plan) if (d.status == Status.SERVICE || d.status == Status.OK) l.add(d);
        return l;
    }

    static ServiceRecord lastFor(String id, List<ServiceRecord> history) {
        ServiceRecord best = null;
        for (ServiceRecord r : history) {
            if (!r.itemIds.contains(id)) continue;
            if (best == null || r.epochDay > best.epochDay || (r.epochDay == best.epochDay && r.odometer > best.odometer)) best = r;
        }
        return best;
    }

    private static String summarize(Due d) {
        String mi = null, tm = null;
        if (!Double.isNaN(d.milesLeft)) {
            mi = d.milesLeft >= 0 ? String.format(Locale.US, "%,.0f mi", d.milesLeft) : String.format(Locale.US, "%,.0f mi over", -d.milesLeft);
        }
        if (d.daysLeft != Long.MIN_VALUE) {
            tm = d.daysLeft >= 0 ? formatDays(d.daysLeft) : formatDays(-d.daysLeft) + " over";
        }
        if (d.status == Status.SERVICE) {
            StringBuilder sb = new StringBuilder("Due now");
            if (!Double.isNaN(d.milesLeft) && d.milesLeft <= 0) sb.append(" · ").append(mi);
            if (d.daysLeft != Long.MIN_VALUE && d.daysLeft <= 0) sb.append(" · ").append(tm);
            return sb.toString();
        }
        if (mi != null && tm != null) return mi + " or " + tm + " left";
        return (mi != null ? mi : tm) + " left";
    }

    static String formatDays(long days) {
        if (days >= 60) return (days / 30) + " months";
        if (days >= 14) return (days / 7) + " weeks";
        return days + (days == 1 ? " day" : " days");
    }

    /**
     * Build a record for work done in the past. Either the odometer or the date may be unknown (NaN / Long.MIN_VALUE);
     * the missing one is estimated at {@link #MILES_PER_DAY}.
     * @return null if both are unknown.
     */
    public static ServiceRecord pastRecord(String itemId, double odometerThen, long dayThen, double odometerNow, long today) {
        boolean haveMi = !Double.isNaN(odometerThen), haveDay = dayThen != Long.MIN_VALUE;
        if (!haveMi && !haveDay) return null;
        ServiceRecord r = new ServiceRecord();
        r.itemIds.add(itemId);
        MaintenanceItem it = TacomaSchedule.byId(itemId);
        r.description = it != null ? it.name : itemId;
        if (haveMi && haveDay) { r.odometer = odometerThen; r.epochDay = dayThen; }
        else if (haveDay) {
            r.epochDay = dayThen;
            r.odometer = Math.max(0, odometerNow - Math.max(0, today - dayThen) * MILES_PER_DAY);
            r.notes = "Mileage estimated from the date";
        } else {
            r.odometer = odometerThen;
            r.epochDay = today - Math.max(0, Math.round((odometerNow - odometerThen) / MILES_PER_DAY));
            r.notes = "Date estimated from the mileage";
        }
        return r;
    }
}
