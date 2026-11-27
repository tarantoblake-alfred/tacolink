package com.tacolink.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.tacolink.core.engine.Store;
import com.tacolink.core.service.ServiceRecord;
import com.tacolink.core.vehicle.Sig;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** SQLite persistence: settings/state, service history, 1 Hz data log, fill-ups and events. */
public class SqlStore extends SQLiteOpenHelper implements Store {
    private static final int VERSION = 1;

    /** Signals stored in the 1 Hz log, in column order. */
    public static final String[] LOG_COLS = {Sig.RPM, Sig.SPEED, Sig.ECT, Sig.LOAD, Sig.MAF, Sig.THROTTLE, Sig.STFT1, Sig.LTFT1,
            Sig.STFT2, Sig.LTFT2, Sig.VOLTAGE, Sig.ATF_PAN, Sig.ATF_CONV, Sig.IAT, Sig.FUEL_LEVEL, Sig.GEAR};

    public SqlStore(Context c) { super(c, "tacolink.db", null, VERSION); }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE kv (k TEXT PRIMARY KEY, v TEXT)");
        db.execSQL("CREATE TABLE records (id INTEGER PRIMARY KEY AUTOINCREMENT, day INTEGER, odo REAL, items TEXT, descr TEXT, "
                + "cost REAL, shop TEXT, notes TEXT, attach TEXT)");
        StringBuilder cols = new StringBuilder("t INTEGER");
        for (String c : LOG_COLS) cols.append(", ").append(c).append(" REAL");
        db.execSQL("CREATE TABLE samples (" + cols + ")");
        db.execSQL("CREATE INDEX samples_t ON samples(t)");
        db.execSQL("CREATE TABLE fills (t INTEGER, odo REAL, gal REAL, price REAL, full INTEGER, mpg REAL)");
        db.execSQL("CREATE TABLE events (t INTEGER, type TEXT, text TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) { }

    // ---- key/value ----
    public synchronized String get(String key, String def) {
        Cursor c = getReadableDatabase().rawQuery("SELECT v FROM kv WHERE k=?", new String[]{key});
        try { return c.moveToFirst() ? c.getString(0) : def; } finally { c.close(); }
    }

    public synchronized void put(String key, String value) {
        ContentValues v = new ContentValues();
        v.put("k", key);
        v.put("v", value);
        getWritableDatabase().insertWithOnConflict("kv", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    // ---- service records ----
    public synchronized List<ServiceRecord> loadRecords() {
        List<ServiceRecord> l = new ArrayList<ServiceRecord>();
        Cursor c = getReadableDatabase().rawQuery("SELECT id, day, odo, items, descr, cost, shop, notes, attach FROM records ORDER BY odo DESC, day DESC", null);
        try {
            while (c.moveToNext()) {
                ServiceRecord r = new ServiceRecord();
                r.id = c.getLong(0); r.epochDay = c.getLong(1); r.odometer = c.getDouble(2);
                r.itemIds = ServiceRecord.split(c.getString(3)); r.description = c.getString(4);
                r.cost = c.getDouble(5); r.shop = c.getString(6); r.notes = c.getString(7);
                r.attachments = ServiceRecord.split(c.getString(8));
                l.add(r);
            }
        } finally { c.close(); }
        return l;
    }

    public synchronized long saveRecord(ServiceRecord r) {
        ContentValues v = new ContentValues();
        v.put("day", r.epochDay); v.put("odo", r.odometer); v.put("items", ServiceRecord.join(r.itemIds));
        v.put("descr", r.description); v.put("cost", r.cost); v.put("shop", r.shop); v.put("notes", r.notes);
        v.put("attach", ServiceRecord.join(r.attachments));
        SQLiteDatabase db = getWritableDatabase();
        if (r.id == 0) r.id = db.insert("records", null, v);
        else db.update("records", v, "id=?", new String[]{Long.toString(r.id)});
        return r.id;
    }

    public synchronized void deleteRecord(long id) {
        getWritableDatabase().delete("records", "id=?", new String[]{Long.toString(id)});
    }

    // ---- logs ----
    public synchronized void logSample(long timeMs, Map<String, Double> values) {
        ContentValues v = new ContentValues();
        v.put("t", timeMs);
        for (String c : LOG_COLS) {
            Double d = values.get(c);
            if (d != null && !d.isNaN()) v.put(c, d);
        }
        getWritableDatabase().insert("samples", null, v);
    }

    public synchronized void logFillUp(long timeMs, double odometer, double gallons, double price, boolean full, double mpg) {
        ContentValues v = new ContentValues();
        v.put("t", timeMs); v.put("odo", odometer); v.put("gal", gallons); v.put("price", price); v.put("full", full ? 1 : 0);
        if (!Double.isNaN(mpg)) v.put("mpg", mpg);
        getWritableDatabase().insert("fills", null, v);
    }

    public synchronized void logEvent(long timeMs, String type, String text) {
        ContentValues v = new ContentValues();
        v.put("t", timeMs); v.put("type", type); v.put("text", text);
        getWritableDatabase().insert("events", null, v);
    }

    /** Recent fill-ups as display lines. */
    public synchronized List<String> recentFills(int n) {
        List<String> l = new ArrayList<String>();
        Cursor c = getReadableDatabase().rawQuery("SELECT t, odo, gal, price, full, mpg FROM fills ORDER BY t DESC LIMIT " + n, null);
        try {
            while (c.moveToNext()) {
                String mpg = c.isNull(5) ? "" : String.format(java.util.Locale.US, " · %.1f mpg", c.getDouble(5));
                l.add(String.format(java.util.Locale.US, "%tF · %,.0f mi · %.2f gal @ $%.2f%s%s", c.getLong(0), c.getDouble(1),
                        c.getDouble(2), c.getDouble(3), c.getInt(4) == 1 ? "" : " (partial)", mpg));
            }
        } finally { c.close(); }
        return l;
    }

    public synchronized List<String> recentEvents(int n) {
        List<String> l = new ArrayList<String>();
        Cursor c = getReadableDatabase().rawQuery("SELECT t, type, text FROM events ORDER BY t DESC LIMIT " + n, null);
        try {
            while (c.moveToNext()) l.add(String.format(java.util.Locale.US, "%tF %<tR  %s: %s", c.getLong(0), c.getString(1), c.getString(2)));
        } finally { c.close(); }
        return l;
    }

    /** CSV export of the data log for a time range. */
    public synchronized String samplesCsv(long fromMs, long toMs) {
        StringBuilder sb = new StringBuilder("time");
        for (String c : LOG_COLS) sb.append(',').append(c);
        sb.append('\n');
        Cursor c = getReadableDatabase().rawQuery("SELECT * FROM samples WHERE t BETWEEN " + fromMs + " AND " + toMs + " ORDER BY t", null);
        try {
            while (c.moveToNext()) {
                sb.append(c.getLong(0));
                for (int i = 1; i < c.getColumnCount(); i++) { sb.append(','); if (!c.isNull(i)) sb.append(c.getDouble(i)); }
                sb.append('\n');
            }
        } finally { c.close(); }
        return sb.toString();
    }

    /** Keep the database small: drop raw samples older than 90 days. */
    public synchronized void prune(long nowMs) {
        getWritableDatabase().delete("samples", "t < ?", new String[]{Long.toString(nowMs - 90L * 86400000L)});
    }
}
