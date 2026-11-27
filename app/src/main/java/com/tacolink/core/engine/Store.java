package com.tacolink.core.engine;

import com.tacolink.core.service.ServiceRecord;

import java.util.List;
import java.util.Map;

/** Persistence used by the engine. Android implements it with SQLite; tests use {@link MemoryStore}. */
public interface Store {
    String get(String key, String def);
    void put(String key, String value);

    List<ServiceRecord> loadRecords();
    long saveRecord(ServiceRecord r);
    void deleteRecord(long id);

    /** One row of live data (about once per second while connected). */
    void logSample(long timeMs, Map<String, Double> values);

    void logFillUp(long timeMs, double odometer, double gallons, double price, boolean full, double mpg);

    /** History events: "dtc", "pending", "finding", "freeze", "connect", "trip". */
    void logEvent(long timeMs, String type, String text);
}
