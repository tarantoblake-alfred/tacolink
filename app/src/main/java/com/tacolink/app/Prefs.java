package com.tacolink.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.tacolink.core.vehicle.TruckProfile;

/** User settings (connection, truck details, alert options). */
public final class Prefs {
    public static final String MODE_AUTO = "auto", MODE_USB = "usb", MODE_BT = "bt", MODE_WIFI = "wifi", MODE_DEMO = "demo";

    private final SharedPreferences sp;

    public Prefs(Context c) { sp = c.getSharedPreferences("tacolink", Context.MODE_PRIVATE); }

    public String mode() { return sp.getString("mode", MODE_AUTO); }
    public void setMode(String m) { sp.edit().putString("mode", m).apply(); }
    public String btAddress() { return sp.getString("bt_addr", ""); }
    public void setBtAddress(String a) { sp.edit().putString("bt_addr", a).apply(); }
    public String wifiHost() { return sp.getString("wifi_host", "192.168.0.10:35000"); }
    public void setWifiHost(String h) { sp.edit().putString("wifi_host", h).apply(); }

    public boolean voiceAlerts() { return sp.getBoolean("voice", true); }
    public void setVoiceAlerts(boolean v) { sp.edit().putBoolean("voice", v).apply(); }
    public boolean coldStartAdvice() { return sp.getBoolean("cold_start", true); }
    public void setColdStartAdvice(boolean v) { sp.edit().putBoolean("cold_start", v).apply(); }
    public boolean tripSummary() { return sp.getBoolean("trip_summary", true); }
    public void setTripSummary(boolean v) { sp.edit().putBoolean("trip_summary", v).apply(); }
    public String voiceName() { return sp.getString("voice_name", ""); }
    public void setVoiceName(String v) { sp.edit().putString("voice_name", v).apply(); }
    /** Address the driver as "Sir" in spoken alerts. */
    public boolean formal() { return sp.getBoolean("formal", true); }
    public void setFormal(boolean v) { sp.edit().putBoolean("formal", v).apply(); }

    public boolean towMode() { return sp.getBoolean("tow_mode", false); }
    public void setTowMode(boolean v) { sp.edit().putBoolean("tow_mode", v).apply(); }
    public boolean setupDone() { return sp.getBoolean("setup_done", false); }
    public void setSetupDone(boolean v) { sp.edit().putBoolean("setup_done", v).apply(); }
    public boolean autoStart() { return sp.getBoolean("auto_start", true); }
    public void setAutoStart(boolean v) { sp.edit().putBoolean("auto_start", v).apply(); }
    public boolean cameraAlerts() { return sp.getBoolean("cam_alerts", true); }
    public void setCameraAlerts(boolean v) { sp.edit().putBoolean("cam_alerts", v).apply(); }
    public boolean cameraFlockOnly() { return sp.getBoolean("cam_flock_only", false); }
    public void setCameraFlockOnly(boolean v) { sp.edit().putBoolean("cam_flock_only", v).apply(); }
    public float cameraRange() { return sp.getFloat("cam_range", 0.5f); }
    public void setCameraRange(float v) { sp.edit().putFloat("cam_range", v).apply(); }
    public boolean openOnWake() { return sp.getBoolean("open_on_wake", true); }
    public void setOpenOnWake(boolean v) { sp.edit().putBoolean("open_on_wake", v).apply(); }
    /** Pinned apps in the Apps drawer, as package names separated by commas. */
    public java.util.List<String> pinnedApps() {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String p : sp.getString("pinned_apps", "").split(",")) if (p.length() > 0) out.add(p);
        return out;
    }
    public void setPinnedApps(java.util.List<String> pkgs) {
        StringBuilder b = new StringBuilder();
        for (String p : pkgs) { if (b.length() > 0) b.append(','); b.append(p); }
        sp.edit().putString("pinned_apps", b.toString()).apply();
    }

    public void loadInto(TruckProfile p) {
        p.actualTire = sp.getString("tire", p.actualTire);
        p.stockTire = sp.getString("stock_tire", p.stockTire);
        p.axleRatio = Double.parseDouble(sp.getString("axle", Double.toString(p.axleRatio)));
        p.towPackage = sp.getBoolean("tow_pkg", p.towPackage);
        p.dirtRoads = sp.getBoolean("cond_dirt", p.dirtRoads);
        p.saltRoads = sp.getBoolean("cond_salt", p.saltRoads);
        p.towing = sp.getBoolean("cond_tow", p.towing);
        p.speedWarnOn = sp.getBoolean("speed_warn", p.speedWarnOn);
        p.speedWarnMph = sp.getInt("speed_warn_mph", p.speedWarnMph);
    }

    public void saveFrom(TruckProfile p) {
        sp.edit().putString("tire", p.actualTire).putString("stock_tire", p.stockTire)
                .putString("axle", Double.toString(p.axleRatio)).putBoolean("tow_pkg", p.towPackage)
                .putBoolean("cond_dirt", p.dirtRoads).putBoolean("cond_salt", p.saltRoads).putBoolean("cond_tow", p.towing)
                .putBoolean("speed_warn", p.speedWarnOn).putInt("speed_warn_mph", p.speedWarnMph).apply();
    }
}
