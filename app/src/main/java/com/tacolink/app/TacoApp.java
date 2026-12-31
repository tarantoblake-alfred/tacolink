package com.tacolink.app;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.tacolink.core.engine.MemoryStore;
import com.tacolink.core.engine.Store;
import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.service.ServiceRecord;
import com.tacolink.core.vehicle.TruckProfile;

import java.util.ArrayList;
import java.util.List;

/** App-wide singletons: settings, database, the truck engine and the speech output. */
public class TacoApp extends Application implements TruckEngine.Listener {
    public interface UiListener {
        void onTruckData();
        void onTruckStatus(String status, boolean connected);
    }

    public Prefs prefs;

    /** Watches the head unit's dimming to tell when the headlights are on. */

    public HeadlightWatch headlights;
    /** "Edit from your computer" web page. */
    public RemoteEdit remote;
    public SqlStore db;
    public TruckProfile profile;
    public Speaker speaker;
    private volatile TruckEngine engine;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<UiListener> ui = new ArrayList<UiListener>();

    public static TacoApp get(Context c) { return (TacoApp) c.getApplicationContext(); }

    @Override
    public void onCreate() {
        super.onCreate();
        Ui.init(this);
        prefs = new Prefs(this);
        headlights = new HeadlightWatch(this);
        remote = new RemoteEdit(this);
        if (prefs.remoteEdit()) remote.start();
        db = new SqlStore(this);
        profile = new TruckProfile();
        prefs.loadInto(profile);
        speaker = new Speaker(this, prefs);
        buildEngine();
        new Thread(new Runnable() { public void run() { db.prune(System.currentTimeMillis()); } }).start();
    }

    public TruckEngine engine() { return engine; }


    public boolean isDemo() { return Prefs.MODE_DEMO.equals(prefs.mode()); }

    /**
     * (Re)create the engine. Demo mode gets its own in-memory store so pretend driving never touches your real
     * odometer, history or learned baselines.
     */
    public synchronized TruckEngine buildEngine() {
        Store store = db;
        if (isDemo()) {
            // Pretend driving stays in memory, but service records you log are real, so they go to the database.
            MemoryStore ms = new MemoryStore() {
                @Override public List<ServiceRecord> loadRecords() { return db.loadRecords(); }
                @Override public long saveRecord(ServiceRecord r) { return db.saveRecord(r); }
                @Override public void deleteRecord(long id) { db.deleteRecord(id); }
            };
            ms.put("odometer", db.get("odometer", "150000"));
            store = ms;
        }
        TruckEngine e = new TruckEngine(profile, store, TruckEngine.SYSTEM_CLOCK);
        e.towMode = prefs.towMode();
        e.voiceAlerts = prefs.voiceAlerts();
        e.setListener(this);
        if (headlights != null) e.lightSignal = headlights.truckSignal();
        engine = e;
        return e;
    }

    public void addUi(UiListener l) { synchronized (ui) { if (!ui.contains(l)) ui.add(l); } }
    public void removeUi(UiListener l) { synchronized (ui) { ui.remove(l); } }

    private List<UiListener> uiCopy() { synchronized (ui) { return new ArrayList<UiListener>(ui); } }

    // ---- engine callbacks (worker thread) ----
    @Override
    public void onStatus(final String status, final boolean connected) {
        main.post(new Runnable() {
            public void run() {
                for (UiListener l : uiCopy()) l.onTruckStatus(status, connected);
                ObdService.updateNotification(TacoApp.this, status);
            }
        });
    }

    @Override
    public void onSpeak(String text, int priority) { speaker.say(formal(text), priority); }

    /** "Coolant is running hot..." becomes "Sir, coolant is running hot..." when the formal option is on. */
    String formal(String text) {
        if (!prefs.formal() || text == null || text.startsWith("Sir")) return text;
        String t = text.startsWith("Warning. ") ? text.substring(9) : text;
        boolean keepCap = t.length() > 1 && Character.isUpperCase(t.charAt(1));   // acronyms like "A C" or codes
        return "Sir, " + (keepCap ? t : Character.toLowerCase(t.charAt(0)) + t.substring(1));
    }

    @Override
    public void onData() {
        main.post(new Runnable() {
            public void run() { for (UiListener l : uiCopy()) l.onTruckData(); }
        });
    }
}
