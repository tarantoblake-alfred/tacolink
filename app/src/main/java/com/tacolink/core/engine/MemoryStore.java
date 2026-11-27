package com.tacolink.core.engine;

import com.tacolink.core.service.ServiceRecord;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** In-memory store for tests and demo mode. */
public class MemoryStore implements Store {
    private final Map<String, String> kv = new HashMap<String, String>();
    private final List<ServiceRecord> records = new ArrayList<ServiceRecord>();
    public final List<String> events = new ArrayList<String>();
    public int samples = 0;
    private long nextId = 1;

    public synchronized String get(String key, String def) { String v = kv.get(key); return v == null ? def : v; }
    public synchronized void put(String key, String value) { kv.put(key, value); }
    public synchronized List<ServiceRecord> loadRecords() { return new ArrayList<ServiceRecord>(records); }
    public synchronized long saveRecord(ServiceRecord r) {
        if (r.id == 0) { r.id = nextId++; records.add(r); }
        else { for (int i = 0; i < records.size(); i++) if (records.get(i).id == r.id) records.set(i, r); }
        return r.id;
    }
    public synchronized void deleteRecord(long id) {
        for (int i = records.size() - 1; i >= 0; i--) if (records.get(i).id == id) records.remove(i);
    }
    public synchronized void logSample(long timeMs, Map<String, Double> values) { samples++; }
    public synchronized void logFillUp(long timeMs, double odometer, double gallons, double price, boolean full, double mpg) {
        events.add("fill " + gallons + " " + mpg);
    }
    public synchronized void logEvent(long timeMs, String type, String text) { events.add(type + ": " + text); }
}
