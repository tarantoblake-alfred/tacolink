package com.tacolink.app;

import android.Manifest;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.os.Build;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.vehicle.TruckProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Connection, truck details, maintenance conditions, alerts, and data tools. */
public class SettingsPage extends Page {
    private TextView connInfo, tireInfo;

    public SettingsPage(MainActivity a) { super(a); }

    public String title() { return "Settings"; }

    protected View build() {
        LinearLayout cols = Ui.hbox(ctx());
        cols.setGravity(0);
        LinearLayout left = Ui.vbox(ctx()), right = Ui.vbox(ctx());
        ScrollView sl = new ScrollView(ctx()), sr = new ScrollView(ctx());
        sl.addView(left);
        sr.addView(right);
        cols.addView(sl, Ui.weight(1));
        LinearLayout.LayoutParams lp = Ui.weight(1);
        lp.setMargins(dp(12), 0, 0, 0);
        cols.addView(sr, lp);

        // ---- Connection ----
        LinearLayout conn = section(left, "Connection");
        final RadioGroup rg = new RadioGroup(ctx());
        final String[] modes = {Prefs.MODE_AUTO, Prefs.MODE_USB, Prefs.MODE_BT, Prefs.MODE_WIFI, Prefs.MODE_DEMO};
        String[] labels = {"Automatic (USB, then Bluetooth)", "USB adapter (recommended)", "Bluetooth adapter", "Wi-Fi adapter", "Demo truck (no adapter needed)"};
        for (int i = 0; i < modes.length; i++) {
            RadioButton rb = new RadioButton(ctx());
            rb.setText(labels[i]);
            rb.setTextColor(Ui.TEXT);
            rb.setTextSize(17);
            rb.setId(1000 + i);
            rg.addView(rb);
            if (modes[i].equals(app.prefs.mode())) rb.setChecked(true);
        }
        rg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            public void onCheckedChanged(RadioGroup g, int id) {
                String m = modes[id - 1000];
                if (m.equals(app.prefs.mode())) return;
                app.prefs.setMode(m);
                ObdService.restart(act);
                act.toast(m.equals(Prefs.MODE_DEMO) ? "Demo mode: pretend data, your real records aren't touched" : "Reconnecting...");
            }
        });
        conn.addView(rg);
        LinearLayout bt = Ui.hbox(ctx());
        bt.addView(Ui.button(ctx(), "Choose Bluetooth adapter", new View.OnClickListener() { public void onClick(View v) { pickBluetooth(); } }));
        conn.addView(bt);
        final EditText wifi = Ui.input(ctx(), "Wi-Fi adapter address", app.prefs.wifiHost(), false);
        conn.addView(wifi);
        conn.addView(Ui.button(ctx(), "Reconnect", new View.OnClickListener() {
            public void onClick(View v) { app.prefs.setWifiHost(wifi.getText().toString().trim()); ObdService.restart(act); act.toast("Reconnecting..."); }
        }));
        connInfo = Ui.text(ctx(), "", 14, Ui.MUTED, false);
        conn.addView(connInfo);

        // ---- Truck ----
        LinearLayout truck = section(left, "Truck");
        truck.addView(Ui.text(ctx(), app.profile.name + ", A750F 5-speed automatic", 15, Ui.MUTED, false));
        final EditText tire = Ui.input(ctx(), "Your tire size", app.profile.actualTire, false);
        final EditText stock = Ui.input(ctx(), "Factory tire size", app.profile.stockTire, false);
        final EditText axle = Ui.input(ctx(), "Axle ratio", Double.toString(app.profile.axleRatio), true);
        truck.addView(label("Your tires")); truck.addView(tire);
        truck.addView(label("Factory tires (door sticker)")); truck.addView(stock);
        truck.addView(label("Axle ratio")); truck.addView(axle);
        final Switch towPkg = sw("Factory towing package (6,500 lb rating)", app.profile.towPackage);
        truck.addView(towPkg);
        tireInfo = Ui.text(ctx(), "", 14, Ui.MUTED, false);
        truck.addView(tireInfo);
        truck.addView(Ui.primary(ctx(), "Save truck details", new View.OnClickListener() {
            public void onClick(View v) {
                TruckProfile p = app.profile;
                if (Double.isNaN(TruckProfile.tireDiameterIn(tire.getText().toString()))) { act.toast("Tire size not understood, e.g. LT285/75R16"); return; }
                p.actualTire = tire.getText().toString().trim();
                p.stockTire = stock.getText().toString().trim();
                p.axleRatio = ServicePage.parse(axle.getText().toString(), 3.73);
                p.towPackage = towPkg.isChecked();
                app.prefs.saveFrom(p);
                updateTireInfo();
                act.toast("Saved");
            }
        }));
        updateTireInfo();

        // ---- Maintenance conditions ----
        LinearLayout cond = section(right, "How the truck is used");
        cond.addView(Ui.text(ctx(), "Toyota's schedule adds extra items under these \"special operating conditions\".", 14, Ui.MUTED, false));
        cond.addView(condSwitch("Dirt or dusty roads / off-road", 1));
        cond.addView(condSwitch("Salted winter roads", 2));
        cond.addView(condSwitch("Towing, camper or heavy loads", 3));

        // ---- Home screen ----
        LinearLayout home = section(right, "Home screen and startup");
        homeStatus = Ui.text(ctx(), "", 14, Ui.MUTED, false);
        home.addView(homeStatus);
        LinearLayout hrow = Ui.hbox(ctx());
        hrow.addView(Ui.primary(ctx(), "Make TacoLink the home screen", new View.OnClickListener() {
            public void onClick(View v) { openHomeSettings(); }
        }));
        View hg = new View(ctx()); hg.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1)); hrow.addView(hg);
        hrow.addView(Ui.button(ctx(), "Allow opening on wake", new View.OnClickListener() {
            public void onClick(View v) { openOverlaySettings(); }
        }));
        home.addView(hrow);
        final Switch wake = sw("Open TacoLink when the head unit starts or wakes", app.prefs.openOnWake());
        wake.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { app.prefs.setOpenOnWake(on); }
        });
        home.addView(wake);

        // ---- Alerts ----
        LinearLayout alerts = section(right, "Alerts and startup");
        final Switch voice = sw("Spoken alerts", app.prefs.voiceAlerts());
        voice.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { app.prefs.setVoiceAlerts(on); engine().voiceAlerts = on; }
        });
        alerts.addView(voice);
        final Switch auto = sw("Connect automatically when the head unit starts", app.prefs.autoStart());
        auto.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { app.prefs.setAutoStart(on); }
        });
        alerts.addView(auto);
        final Switch sir = sw("Call me \"Sir\" in spoken alerts", app.prefs.formal());
        sir.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { app.prefs.setFormal(on); }
        });
        alerts.addView(sir);
        final Switch cold = sw("Cold-start advice (\"It's 18 degrees, take it easy...\")", app.prefs.coldStartAdvice());
        cold.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { app.prefs.setColdStartAdvice(on); engine().coldStartAdvice = on; }
        });
        alerts.addView(cold);
        final Switch tripSw = sw("Spoken trip summary when I shut off", app.prefs.tripSummary());
        tripSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { app.prefs.setTripSummary(on); engine().tripSummary = on; }
        });
        alerts.addView(tripSw);
        LinearLayout vrow = Ui.hbox(ctx());
        vrow.addView(Ui.button(ctx(), "Choose voice", new View.OnClickListener() { public void onClick(View v) { pickVoice(); } }));
        View g = new View(ctx()); g.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1)); vrow.addView(g);
        vrow.addView(Ui.button(ctx(), "Test voice", new View.OnClickListener() {
            public void onClick(View v) {
                if (!app.speaker.isReady()) act.toast("Text-to-speech isn't available. Install Speech Services by Google from the head unit's app store.");
                app.speaker.say(app.formal("Good evening. TacoLink is ready, and I shall let you know if anything needs attention."), 1);
            }
        }));
        alerts.addView(vrow);
        alerts.addView(Ui.text(ctx(), "Each new issue is spoken once when it appears, then just listed on screen.", 13, Ui.MUTED, false));

        // ---- Camera alerts ----
        LinearLayout cam = section(right, "Camera alerts");
        camInfo = Ui.text(ctx(), "", 14, Ui.MUTED, false);
        cam.addView(camInfo);
        final Switch camOn = sw("Warn me about license plate cameras ahead", app.prefs.cameraAlerts());
        camOn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                app.prefs.setCameraAlerts(on); app.applyCameraPrefs();
                if (on) { act.askPermissions(); ObdService.restart(act); }
            }
        });
        cam.addView(camOn);
        final Switch flockOnly = sw("Flock cameras only (skip other brands)", app.prefs.cameraFlockOnly());
        flockOnly.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { app.prefs.setCameraFlockOnly(on); app.applyCameraPrefs(); }
        });
        cam.addView(flockOnly);
        cam.addView(Ui.text(ctx(), "Warn this far ahead:", 14, Ui.MUTED, false));
        final RadioGroup crg = new RadioGroup(ctx());
        crg.setOrientation(LinearLayout.HORIZONTAL);
        final float[] ranges = {0.25f, 0.5f, 1f};
        String[] rl = {"\u00BC mile", "\u00BD mile", "1 mile"};
        for (int i = 0; i < ranges.length; i++) {
            RadioButton rb = new RadioButton(ctx());
            rb.setText(rl[i]); rb.setTextColor(Ui.TEXT); rb.setTextSize(17); rb.setId(2000 + i);
            crg.addView(rb);
            if (Math.abs(ranges[i] - app.prefs.cameraRange()) < 0.01f) rb.setChecked(true);
        }
        crg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            public void onCheckedChanged(RadioGroup g, int id) { app.prefs.setCameraRange(ranges[id - 2000]); app.applyCameraPrefs(); }
        });
        cam.addView(crg);

        // ---- Speed warning ----
        LinearLayout speed = section(right, "Speed warning");
        final Switch spOn = sw("Warn me when I'm going too fast", app.profile.speedWarnOn);
        speed.addView(spOn);
        speed.addView(label("Warn above (true mph)"));
        final EditText mph = Ui.input(ctx(), "mph", Integer.toString(app.profile.speedWarnMph), true);
        speed.addView(mph);
        speed.addView(Ui.text(ctx(), "Your Toyo Open Country C/Ts are Q-rated (99 mph). Above that the warning says the tires aren't rated "
                + "for the speed; set it lower to use it as your own limit. Uses your true speed, not the dash.", 13, Ui.MUTED, false));
        speed.addView(Ui.button(ctx(), "Save speed warning", new View.OnClickListener() {
            public void onClick(View v) {
                int m = (int) ServicePage.parse(mph.getText().toString(), 99);
                if (m < 25 || m > 140) { act.toast("Enter a speed between 25 and 140 mph"); return; }
                app.profile.speedWarnOn = spOn.isChecked();
                app.profile.speedWarnMph = m;
                app.prefs.saveFrom(app.profile);
                act.toast(spOn.isChecked() ? "Speed warning set at " + m + " mph" : "Speed warning off");
            }
        }));
        alerts.addView(Ui.button(ctx(), "Grant permissions (Bluetooth, notifications)", new View.OnClickListener() {
            public void onClick(View v) { askPermissions(); }
        }));

        // ---- Data ----
        LinearLayout data = section(right, "Data");
        data.addView(Ui.button(ctx(), "Set odometer", new View.OnClickListener() { public void onClick(View v) { act.odometerDialog(); } }));
        data.addView(Ui.button(ctx(), "Capture Toyota data (helps add more sensors)", new View.OnClickListener() { public void onClick(View v) { capture(); } }));
        data.addView(Ui.button(ctx(), "Export last 24 hours of data (CSV)", new View.OnClickListener() {
            public void onClick(View v) {
                long now = System.currentTimeMillis();
                act.saveToDownloads("tacolink-data-" + now + ".csv", "text/csv", app.db.samplesCsv(now - 86400000L, now));
            }
        }));
        data.addView(Ui.button(ctx(), "Event log", new View.OnClickListener() {
            public void onClick(View v) {
                StringBuilder sb = new StringBuilder();
                for (String s : app.db.recentEvents(60)) sb.append(s).append('\n');
                Ui.dialog(act).setTitle("Recent events").setMessage(sb.length() == 0 ? "Nothing yet." : sb.toString()).setPositiveButton("OK", null).show();
            }
        }));
        data.addView(Ui.text(ctx(), "TacoLink 0.1 · data stays on the head unit", 13, Ui.MUTED, false));
        return cols;
    }

    private LinearLayout section(LinearLayout parent, String title) {
        LinearLayout c = Ui.card(ctx());
        c.addView(Ui.text(ctx(), title, 20, Ui.ACCENT, true));
        parent.addView(c, Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 5));
        return c;
    }

    private TextView label(String s) {
        TextView t = Ui.text(ctx(), s, 14, Ui.MUTED, false);
        t.setPadding(0, dp(8), 0, 0);
        return t;
    }

    private Switch sw(String label, boolean on) {
        Switch s = new Switch(ctx());
        s.setText(label);
        s.setTextColor(Ui.TEXT);
        s.setTextSize(17);
        s.setChecked(on);
        s.setPadding(0, dp(8), 0, dp(8));
        return s;
    }

    private Switch condSwitch(String label, final int which) {
        final TruckProfile p = app.profile;
        boolean on = which == 1 ? p.dirtRoads : which == 2 ? p.saltRoads : p.towing;
        Switch s = sw(label, on);
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean v) {
                if (which == 1) p.dirtRoads = v; else if (which == 2) p.saltRoads = v; else p.towing = v;
                app.prefs.saveFrom(p);
            }
        });
        return s;
    }

    private void updateTireInfo() {
        double c = app.profile.speedCorrection();
        tireInfo.setText(String.format(Locale.US, "Your tires are %.1f%% taller than stock: at an indicated 60 mph you're doing %.0f. "
                + "Speed, mileage, MPG and service intervals are all corrected.", (c - 1) * 100, 60 * c));
    }

    private void pickVoice() {
        final java.util.List<String> voices = app.speaker.englishVoices();
        if (voices.isEmpty()) {
            Ui.dialog(act).setTitle("No voices found").setMessage("Install \"Speech Services by Google\" from the head unit's app store, then "
                    + "in Android Settings > Language > Text-to-speech, install the English (United Kingdom) voice data.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        String[] names = new String[voices.size()];
        for (int i = 0; i < names.length; i++) {
            String n = voices.get(i);
            names[i] = (n.contains("gb") ? "British · " : n.contains("us") ? "American · " : n.contains("au") ? "Australian · " : "")
                    + n + (n.equals(app.speaker.voiceName) ? "  (current)" : "");
        }
        Ui.dialog(act).setTitle("Voice (tap to hear it)").setItems(names, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                app.prefs.setVoiceName(voices.get(which));
                app.speaker.useVoice(voices.get(which));
                app.speaker.say(app.formal("This is how I shall sound."), 2);
            }
        }).show();
    }

    private void pickBluetooth() {
        if (!NetTransports.hasBtPermission(act)) { askPermissions(); return; }
        final List<String[]> l = NetTransports.pairedAdapters(act);
        if (l.isEmpty()) {
            Ui.dialog(act).setTitle("No paired devices").setMessage("Pair the adapter in the head unit's Android Bluetooth settings first. "
                    + "Note: many head units only let their built-in phone app use Bluetooth, which is why a USB adapter is recommended.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        String[] names = new String[l.size()];
        for (int i = 0; i < names.length; i++) names[i] = l.get(i)[0] + "  (" + l.get(i)[1] + ")";
        Ui.dialog(act).setTitle("Bluetooth adapter").setItems(names, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                app.prefs.setBtAddress(l.get(which)[1]);
                app.prefs.setMode(Prefs.MODE_BT);
                ObdService.restart(act);
                act.toast("Connecting to " + l.get(which)[0]);
            }
        }).show();
    }

    private void askPermissions() {
        List<String> p = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31) p.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
        act.requestPermissions(p.toArray(new String[0]), 1);
    }

    @SuppressWarnings("deprecation")
    private void capture() {
        TruckEngine e = engine();
        if (!e.isConnected()) { act.toast("Connect to the truck first (key on, engine running is fine)"); return; }
        final ProgressDialog pd = new ProgressDialog(act, Ui.DIALOG_THEME);
        pd.setTitle("Capturing Toyota data");
        pd.setMessage("Asking the engine, transmission and ABS computers for every data block. Takes about 2 minutes; keep the key on.");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        final boolean[] cancelled = {false};
        pd.setButton(DialogInterface.BUTTON_NEGATIVE, "Stop", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { cancelled[0] = true; }
        });
        pd.show();
        e.requestEnhancedCapture(new TruckEngine.CaptureCallback() {
            public boolean onProgress(final int done, final int total) {
                act.runOnUiThread(new Runnable() { public void run() { pd.setProgress(done * 100 / total); } });
                return !cancelled[0];
            }
            public void onDone(final String text) {
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        pd.dismiss();
                        act.saveToDownloads("tacolink-toyota-capture-" + System.currentTimeMillis() + ".txt", "text/plain", text);
                    }
                });
            }
        });
    }

    private long homeChecked;

    public void refresh() {
        long t = android.os.SystemClock.elapsedRealtime();
        if (t - homeChecked > 3000) { homeChecked = t; updateHomeStatus(); }
        if (camInfo != null) {
            boolean perm = act.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            camInfo.setText(app.cameraInfo + (!perm ? "\nLocation permission is off; tap the switch to allow it."
                    : app.cameras.haveFix ? "\nGPS: working." : "\nGPS: waiting for a signal."));
        }
        TruckEngine e = engine();
        connInfo.setText(e.isConnected()
                ? "Adapter: " + e.adapterName + "\nProtocol: " + e.protocol + (e.atfAvailable ? "\nToyota transmission data: working" : "\nToyota transmission data: not seen yet")
                : e.status());
    }

    private TextView homeStatus, camInfo;

    @Override
    public void onShown() { updateHomeStatus(); }

    private void updateHomeStatus() {
        if (homeStatus == null) return;
        boolean isHome = isDefaultHome(act);
        boolean overlay = AutoOpen.canOpenFromBackground(act);
        homeStatus.setText((isHome ? "TacoLink is the home screen." : "TacoLink is not the home screen yet. Tap the button, pick TacoLink, then Always.")
                + (overlay ? "" : "\nTo open on wake, tap \"Allow opening on wake\" and turn TacoLink on."));
        homeStatus.setTextColor(isHome && overlay ? Ui.OK : Ui.WATCH);
    }

    static boolean isDefaultHome(android.content.Context c) {
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_MAIN);
            i.addCategory(android.content.Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = c.getPackageManager().resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && c.getPackageName().equals(ri.activityInfo.packageName);
        } catch (RuntimeException e) { return false; }
    }

    private void openHomeSettings() {
        String[] actions = {android.provider.Settings.ACTION_HOME_SETTINGS, android.provider.Settings.ACTION_SETTINGS};
        for (String a : actions) {
            try { act.startActivity(new android.content.Intent(a)); return; } catch (RuntimeException e) { }
        }
        act.toast("Press the Home button and choose TacoLink, then Always.");
    }

    private void openOverlaySettings() {
        try {
            act.startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + act.getPackageName())));
        } catch (RuntimeException e) {
            try { act.startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION)); }
            catch (RuntimeException e2) { act.toast("This head unit has no setting for that. Making TacoLink the home screen is enough."); }
        }
    }
}
