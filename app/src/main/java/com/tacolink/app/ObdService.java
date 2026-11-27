package com.tacolink.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;

import com.tacolink.R;
import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.obd.Transport;
import com.tacolink.core.sim.SimulatedTruck;

import java.io.IOException;

/**
 * Foreground service that keeps the truck connection, logging and alerts running while CarPlay or another app is
 * on screen.
 */
public class ObdService extends Service {
    private static final String CHANNEL = "tacolink";
    private static final int NOTIFICATION_ID = 1;

    /** True while the service is alive (so status updates don't post an orphan notification). */
    static volatile boolean running = false;
    private Thread worker;
    private TruckEngine engine;

    public static void start(Context c) {
        c.startForegroundService(new Intent(c, ObdService.class));
    }

    public static void restart(Context c) {
        c.stopService(new Intent(c, ObdService.class));
        start(c);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel(this);
        startForeground(NOTIFICATION_ID, build(this, "Starting..."));
        running = true;
    }

    static void ensureChannel(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Truck connection", NotificationManager.IMPORTANCE_LOW));
        }
    }

    static Notification build(Context c, String text) {
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, CHANNEL)
                .setContentTitle("TacoLink")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_truck)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    static void updateNotification(Context c, String text) {
        if (!running) return;
        ensureChannel(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIFICATION_ID, build(c, text));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (worker == null) {
            final TacoApp app = TacoApp.get(this);
            engine = app.buildEngine();
            final Context ctx = this;
            worker = new Thread(new Runnable() {
                public void run() {
                    engine.run(new TruckEngine.TransportFactory() {
                        public Transport open() throws IOException { return openTransport(ctx, app); }
                    });
                }
            }, "truck-engine");
            worker.start();
            AutoOpen.listen(getApplicationContext());
            startGps();
        }
        return START_STICKY;
    }

    static Transport openTransport(Context ctx, TacoApp app) throws IOException {
        String mode = app.prefs.mode();
        if (Prefs.MODE_DEMO.equals(mode)) {
            SimulatedTruck.Faults f = new SimulatedTruck.Faults();
            f.vacuumLeakBank1 = true;   // so the demo has something to show on the Health page
            f.agingCatBank2 = true;
            f.pendingP0171 = true;
            return new SimulatedTruck(TruckEngine.SYSTEM_CLOCK, f);
        }
        if (Prefs.MODE_USB.equals(mode)) return UsbSerialTransport.open(ctx);
        if (Prefs.MODE_BT.equals(mode)) return NetTransports.openBluetooth(ctx, app.prefs.btAddress());
        if (Prefs.MODE_WIFI.equals(mode)) return NetTransports.openWifi(app.prefs.wifiHost());
        // Auto: USB first (recommended), then a paired Bluetooth adapter.
        Transport t = UsbSerialTransport.open(ctx);
        if (t != null) return t;
        if (UsbSerialTransport.findDevice(ctx) != null) return null; // waiting for the USB permission tap
        try {
            return NetTransports.openBluetooth(ctx, app.prefs.btAddress());
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        AutoOpen.stopListening(getApplicationContext());
        stopGps();
        if (engine != null) { engine.stop(); engine.saveState(); }
        if (worker != null) worker.interrupt();
        worker = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    // ---- GPS for camera alerts ----
    private LocationManager lm;
    private LocationListener gps;
    private Location prevFix;

    private void startGps() {
        if (gps != null) return;
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm == null) return;
        gps = new LocationListener() {
            public void onLocationChanged(Location l) { onFix(l); }
            public void onProviderEnabled(String p) { }
            public void onProviderDisabled(String p) { }
            public void onStatusChanged(String p, int s, android.os.Bundle b) { }
        };
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, gps, android.os.Looper.getMainLooper());
        } catch (RuntimeException e) {
            gps = null;
        }
    }

    private void stopGps() {
        if (lm != null && gps != null) { try { lm.removeUpdates(gps); } catch (RuntimeException e) { } }
        gps = null;
    }

    private void onFix(Location l) {
        TruckEngine e = engine;
        if (e == null || l == null) return;
        double speed = l.hasSpeed() ? l.getSpeed() : Double.NaN;
        if (Double.isNaN(speed) && prevFix != null) {
            double dt = (l.getTime() - prevFix.getTime()) / 1000.0;
            if (dt > 0) speed = prevFix.distanceTo(l) / dt;
        }
        prevFix = l;
        final double lat = l.getLatitude(), lon = l.getLongitude(), sp = Double.isNaN(speed) ? 0 : speed;
        final double brg = l.hasBearing() ? l.getBearing() : Double.NaN;
        try { e.onLocation(lat, lon, brg, sp); } catch (RuntimeException ex) { }
    }
}
