package com.tacolink.core.service;

import java.util.ArrayList;
import java.util.List;

/** One entry in the truck's service history. */
public class ServiceRecord {
    public long id;
    /** Days since 1970-01-01. */
    public long epochDay;
    public double odometer;
    /** Schedule item ids this service satisfied. */
    public List<String> itemIds = new ArrayList<String>();
    /** What was done / parts used, free text. */
    public String description = "";
    public double cost;
    public String shop = "";
    public String notes = "";
    /** Paths of receipt/photo files. */
    public List<String> attachments = new ArrayList<String>();

    public ServiceRecord() {}

    public ServiceRecord(long epochDay, double odometer, String description, String... items) {
        this.epochDay = epochDay;
        this.odometer = odometer;
        this.description = description;
        for (String i : items) itemIds.add(i);
    }

    public static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(','); sb.append(s); }
        return sb.toString();
    }

    public static List<String> split(String s) {
        List<String> l = new ArrayList<String>();
        if (s == null) return l;
        for (String p : s.split(",")) if (p.trim().length() > 0) l.add(p.trim());
        return l;
    }

    public static final String WATER_CROSSING = "water_crossing";
    /** Free-text modification entry (lift, bumpers, UCAs...), not tied to the maintenance schedule. */
    public static final String MODIFICATION = "mod";

    public boolean isModification() { return itemIds.contains(MODIFICATION); }

    /** The owner's recent work, entered at setup (dated today at the current odometer; editable later). */
    public static List<ServiceRecord> seed(long epochDay, double odometer) {
        List<ServiceRecord> l = new ArrayList<ServiceRecord>();
        l.add(new ServiceRecord(epochDay, odometer,
                "Engine oil and filter; transmission filter and fluid (ATF WS); rear differential fluid; transfer case fluid",
                "oil", "oil_filter", "atf", "rear_diff", "transfer"));
        l.add(new ServiceRecord(epochDay, odometer,
                "Suspension and driveline: upper control arms, lower control arms, shocks, front and rear springs, "
                        + "3 idler pulleys, driveshaft carrier bearing"));
        return l;
    }

    public static ServiceRecord waterCrossing(long epochDay, double odometer, String notes) {
        ServiceRecord r = new ServiceRecord(epochDay, odometer, "Water crossing", WATER_CROSSING);
        r.notes = notes == null ? "" : notes;
        return r;
    }
}
