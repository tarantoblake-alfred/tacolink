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

        // ---- Edit from your computer ----
        LinearLayout rem = section(right, "Edit from your computer");
        final Switch remOn = sw("Let my computer edit mods and service over Wi-Fi", app.prefs.remoteEdit());
        remOn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                app.prefs.setRemoteEdit(on);
                if (on) app.remote.start(); else app.remote.stop();
                updateRemote();
            }
        });
        rem.addView(remOn);
        remInfo = Ui.text(ctx(), "", 15, Ui.TEXT, false);
        rem.addView(remInfo);
        LinearLayout remRow = Ui.hbox(ctx());
        remRow.addView(Ui.button(ctx(), "Test it", new View.OnClickListener() {
            public void onClick(View v) { testRemote(); }
        }));
        remRow.addView(Ui.button(ctx(), "Wi-Fi settings", new View.OnClickListener() {
            public void onClick(View v) {
                try { act.startActivity(new android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); }
                catch (RuntimeException e) { act.toast("Open Android's Settings, then Wi-Fi."); }
            }
        }));
        remRow.addView(Ui.button(ctx(), "New PIN", new View.OnClickListener() {
            public void onClick(View v) { app.remote.newPin(); updateRemote(); }
        }));
        rem.addView(remRow);
        rem.addView(Ui.text(ctx(), "Works when the head unit and your computer are on the same Wi-Fi network (truck on, parked in range). "
                + "Type the address exactly as shown, starting with http:// (not https). Only devices on that network can reach it, and they need the PIN.", 13, Ui.MUTED, false));

        // ---- Truck look ----
        LinearLayout lookSec = section(right, "Dash truck");
        final RadioGroup lg = new RadioGroup(ctx());
        lg.setOrientation(LinearLayout.HORIZONTAL);
        final String[] looks = {TruckView.OPEN, TruckView.CAP};
        String[] lookNames = {"Open Bed", "Bed Cap On"};
        for (int i = 0; i < looks.length; i++) {
            RadioButton rb = new RadioButton(ctx());
            rb.setText(lookNames[i]); rb.setTextColor(Ui.TEXT); rb.setTextSize(17); rb.setId(3000 + i);
            lg.addView(rb);
            if (looks[i].equals(app.prefs.truckLook())) rb.setChecked(true);
        }
        lg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            public void onCheckedChanged(RadioGroup g, int id) { app.prefs.setTruckLook(looks[id - 3000]); }
        });
        lookSec.addView(lg);
        lookSec.addView(Ui.text(ctx(), "The truck's lights turn on by themselves when your headlights do. Tap Teach headlights once (parked, TacoLink connected) so TacoLink can find where your truck reports them.", 13, Ui.MUTED, false));
        hlReadout = Ui.text(ctx(), "", 14, Ui.MUTED, false);
        lookSec.addView(hlReadout);
        LinearLayout hlRow = Ui.hbox(ctx());
        hlRow.addView(Ui.button(ctx(), "Teach headlights", new View.OnClickListener() {
            public void onClick(View v) { teachHeadlights(); }
        }));
        lookSec.addView(hlRow);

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
        if (hlReadout != null) hlReadout.setText(app.headlights.readout(act));
        updateRemote();
        TruckEngine e = engine();
        connInfo.setText(e.isConnected()
                ? "Adapter: " + e.adapterName + "\nProtocol: " + e.protocol + (e.atfAvailable ? "\nToyota transmission data: working" : "\nToyota transmission data: not seen yet")
                : e.status());
    }

    private TextView homeStatus, hlReadout, remInfo;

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

    // ---------------- Teach headlights ----------------

    /** Everything collected during one Teach headlights run. */
    private static final class Teach {
        final List<java.util.Map<String, String>> snaps = new ArrayList<java.util.Map<String, String>>();
        final List<java.util.Set<String>> notes = new ArrayList<java.util.Set<String>>();
        HeadlightScan.Watcher watch;
        // the truck's own data (over OBD)
        List<int[]> targets = new ArrayList<int[]>();
        final List<java.util.Map<Integer, byte[]>> truckOff = new ArrayList<java.util.Map<Integer, byte[]>>();
        final List<java.util.Map<Integer, byte[]>> truckOn = new ArrayList<java.util.Map<Integer, byte[]>>();
        boolean truckSeen = true;
        volatile boolean cancelled;
    }

    /**
     * Four steps: lights off, on, off, on again. Each step reads the truck's own computers (over the OBD adapter) and
     * everything the head unit lets apps see, then keeps whichever value follows the lights. The truck comes first.
     */
    private void teachHeadlights() {
        Teach t = new Teach();
        t.watch = new HeadlightScan.Watcher(act);
        t.watch.start();
        teachStep(1, "Park with the engine running (or the key on) and TacoLink connected.\n\n"
                + "Turn the headlight switch fully OFF (not Auto), then tap Next. The first time, TacoLink spends a minute or two "
                + "learning what data your truck reports; keep the lights off until it asks.", t);
    }

    private void teachStep(final int step, String msg, final Teach t) {
        Ui.dialog(act).setTitle("Teach headlights (" + step + " of 4)").setMessage(msg).setCancelable(false)
                .setPositiveButton("Next", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { teachRead(step, t); }
                })
                .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { t.watch.stop(); }
                }).show();
    }

    private void teachRead(final int step, final Teach t) {
        final ProgressDialog pd = new ProgressDialog(act);
        pd.setMessage(step % 2 == 1 ? "Reading with the lights off..." : "Reading with the lights on...");
        pd.setCancelable(false);
        pd.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { t.cancelled = true; }
        });
        pd.show();
        new Thread(new Runnable() {
            public void run() {
                try {
                    if (step == 1) {
                        t.watch.changed.clear();
                        t.snaps.add(HeadlightScan.snapshot(act));          // 0: off
                        if (truck(t, pd, true)) t.truckOff.add(truckRead(t, pd));
                        Thread.sleep(2000);
                        t.snaps.add(HeadlightScan.snapshot(act));          // 1: still off (shows what changes by itself)
                        if (t.truckSeen) t.truckOff.add(truckRead(t, pd));
                        synchronized (t.watch.changed) { t.notes.add(new java.util.LinkedHashSet<String>(t.watch.changed)); }
                    } else {
                        Thread.sleep(2000);                                 // let things settle
                        t.snaps.add(HeadlightScan.snapshot(act));          // 2: on / 3: off again / 4: on again
                        List<java.util.Map<Integer, byte[]>> into = step % 2 == 0 ? t.truckOn : t.truckOff;
                        if (t.truckSeen && truck(t, pd, false)) {
                            into.add(truckRead(t, pd));
                            Thread.sleep(1000);
                            into.add(truckRead(t, pd));
                        }
                        synchronized (t.watch.changed) { t.notes.add(new java.util.LinkedHashSet<String>(t.watch.changed)); }
                    }
                    t.watch.changed.clear();
                } catch (InterruptedException e) { }
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        pd.dismiss();
                        if (t.cancelled) { t.watch.stop(); return; }
                        if (step == 1) teachStep(2, "Now turn the headlights ON (the head unit's buttons light up), then tap Next.", t);
                        else if (step == 2) teachStep(3, "Now turn the headlights OFF again, then tap Next.", t);
                        else if (step == 3) teachStep(4, "Last one: turn the headlights ON again, then tap Next. (This rules out anything that only changed by chance.)", t);
                        else { t.watch.stop(); teachFinish(t); }
                    }
                });
            }
        }).start();
    }

    /** Whether the truck is connected; on the first step, also finds which data the truck answers (once, then remembered). */
    private boolean truck(final Teach t, final ProgressDialog pd, boolean first) {
        final TruckEngine e = engine();
        if (app.isDemo() || e == null || !e.isConnected()) { t.truckSeen = false; return false; }
        if (!first) return true;
        t.targets = app.headlights.obdTargets();
        if (!t.targets.isEmpty()) return true;
        @SuppressWarnings("unchecked")
        List<int[]> found = (List<int[]>) onTruck(e, new TruckWork() {
            public Object run(com.tacolink.core.obd.ObdClient obd) throws java.io.IOException {
                return com.tacolink.core.analysis.TruckLightLearner.discover(obd, progress(t, pd, "Learning what your truck reports (one time only)"));
            }
        }, 6 * 60000L);
        if (found == null || found.isEmpty()) { t.truckSeen = false; return false; }
        if (!t.cancelled) app.headlights.saveObdTargets(found);
        t.targets = found;
        return true;
    }

    @SuppressWarnings("unchecked")
    private java.util.Map<Integer, byte[]> truckRead(final Teach t, final ProgressDialog pd) {
        Object r = onTruck(engine(), new TruckWork() {
            public Object run(com.tacolink.core.obd.ObdClient obd) throws java.io.IOException {
                return com.tacolink.core.analysis.TruckLightLearner.read(obd, t.targets, progress(t, pd, "Reading the truck"));
            }
        }, 90000L);
        if (r == null) { t.truckSeen = false; return new java.util.HashMap<Integer, byte[]>(); }
        return (java.util.Map<Integer, byte[]>) r;
    }

    private com.tacolink.core.analysis.TruckLightLearner.Progress progress(final Teach t, final ProgressDialog pd, final String what) {
        return new com.tacolink.core.analysis.TruckLightLearner.Progress() {
            long shown;
            public boolean onProgress(final int done, final int total) {
                long now = System.currentTimeMillis();
                if (now - shown > 400) {
                    shown = now;
                    act.runOnUiThread(new Runnable() {
                        public void run() { pd.setMessage(what + "... " + (total > 0 ? Math.min(99, done * 100 / total) : 0) + "%"); }
                    });
                }
                return !t.cancelled;
            }
        };
    }

    private interface TruckWork { Object run(com.tacolink.core.obd.ObdClient obd) throws java.io.IOException; }

    /** Runs work on the adapter's thread (between its normal readings) and waits for the answer; null if it failed. */
    private static Object onTruck(TruckEngine e, final TruckWork w, long timeoutMs) {
        final Object[] out = new Object[1];
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        boolean queued = e != null && e.runJob(new TruckEngine.ObdJob() {
            public void run(com.tacolink.core.obd.ObdClient obd) {
                try { out[0] = w.run(obd); } catch (Exception ex) { out[0] = null; } finally { done.countDown(); }
            }
        });
        if (!queued) return null;
        try { if (!done.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) return null; } catch (InterruptedException ex) { return null; }
        return out[0];
    }

    private void teachFinish(Teach t) {
        // 1. The truck's own signal
        List<com.tacolink.core.analysis.TruckLightLearner.Signal> truckFound = new ArrayList<com.tacolink.core.analysis.TruckLightLearner.Signal>();
        String truckReport;
        if (t.truckSeen && t.truckOff.size() >= 4 && t.truckOn.size() >= 4) {
            truckFound = com.tacolink.core.analysis.TruckLightLearner.compare(t.truckOff, t.truckOn);
            java.util.Set<Integer> mods = new java.util.LinkedHashSet<Integer>();
            for (int[] x : t.targets) mods.add(x[0]);
            StringBuilder names = new StringBuilder();
            for (Integer m : mods) { if (names.length() > 0) names.append(", "); names.append(com.tacolink.core.analysis.TruckLightLearner.module(m)); }
            truckReport = "Truck: read " + t.targets.size() + " blocks of data (" + names + "). "
                    + (truckFound.isEmpty() ? "None followed the lights." : truckFound.size() + " value(s) followed the lights.");
        } else {
            truckReport = "Truck: not checked (TacoLink wasn't connected to the truck).";
        }
        // 2. The head unit
        List<com.tacolink.core.analysis.HeadlightLearner.Candidate> found = com.tacolink.core.analysis.HeadlightLearner.compare(t.snaps.get(0), t.snaps.get(1), t.snaps.get(2), t.snaps.get(3), t.snaps.get(4));
        // settings that announced a change when the lights went on and when they went off, but never by themselves
        java.util.Set<String> notifyOnly = new java.util.LinkedHashSet<String>();
        if (t.notes.size() >= 4) for (String k : t.notes.get(1)) if (t.notes.get(2).contains(k) && t.notes.get(3).contains(k) && !t.notes.get(0).contains(k)) notifyOnly.add(k);
        String report = truckReport + "\nHead unit: " + com.tacolink.core.analysis.HeadlightLearner.summary(t.snaps.get(2), found, notifyOnly);

        String msg = !truckFound.isEmpty() ? app.headlights.learnTruck(truckFound.get(0), report) : app.headlights.learn(found, notifyOnly, report);
        if (msg != null) {
            Ui.dialog(act).setTitle("Headlights").setMessage(msg + "\n\nYou can switch the lights off now. To check it, watch the Headlights line here in Settings (or the truck on the Dash) as you switch them on and off.\n\n" + report)
                    .setPositiveButton("OK", null).show();
        } else {
            Ui.dialog(act).setTitle("Headlights")
                    .setMessage((t.truckSeen ? "Neither the truck nor the head unit reports the lights in a way TacoLink can read."
                                    : "The head unit doesn't share its lights signal with apps, and TacoLink wasn't connected to the truck, "
                                    + "so it couldn't check the truck. Try again with the truck on and TacoLink connected.")
                            + "\n\nTacoLink can turn the truck's lights on from sunset to sunrise instead.\n\n" + report)
                    .setPositiveButton("Use sunset to sunrise", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) { app.headlights.useSun(); refresh(); }
                    })
                    .setNegativeButton("Not now", null).show();
        }
        refresh();
    }

    // ---------------- Edit from your computer ----------------

    private void updateRemote() {
        if (remInfo == null) return;
        if (!app.prefs.remoteEdit()) { remInfo.setText("Off."); remInfo.setTextColor(Ui.MUTED); return; }
        if (!app.remote.running()) app.remote.start();
        if (!app.remote.running()) {
            remInfo.setText("Couldn't start the page (" + app.remote.error() + "). Turn the switch off and on, or restart TacoLink.");
            remInfo.setTextColor(Ui.WATCH);
            return;
        }
        List<RemoteEdit.Addr> list = RemoteEdit.addresses(act);
        int port = app.remote.port();
        StringBuilder sb = new StringBuilder();
        RemoteEdit.Addr home = null;
        for (RemoteEdit.Addr a : list) if (a.kind == RemoteEdit.Addr.HOME) { home = a; break; }
        if (home != null) {
            sb.append("On your computer, open:  http://").append(home.ip).append(":").append(port);
        } else {
            sb.append("The head unit isn't connected to a Wi-Fi network. Tap Wi-Fi settings and join your home Wi-Fi "
                    + "(if wireless CarPlay is using the head unit's Wi-Fi, it may need to be disconnected first).");
        }
        sb.append("\nPIN:  ").append(app.remote.pin());
        for (RemoteEdit.Addr a : list) {
            if (a == home) continue;
            sb.append("\nAlso answers on http://").append(a.ip).append(":").append(port)
                    .append(a.kind == RemoteEdit.Addr.HOTSPOT ? " (the head unit's own hotspot: only for devices joined to it)" : " (" + a.iface + ")");
        }
        long at = app.remote.lastVisitAt();
        sb.append("\nLast visit: ").append(at == 0 ? "none yet" : app.remote.lastVisitFrom() + " at "
                + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(new java.util.Date(at)));
        remInfo.setText(sb.toString());
        remInfo.setTextColor(home != null ? Ui.TEXT : Ui.WATCH);
    }

    private void testRemote() {
        final ProgressDialog pd = new ProgressDialog(act);
        pd.setMessage("Testing the page...");
        pd.setCancelable(false);
        pd.show();
        new Thread(new Runnable() {
            public void run() {
                if (!app.remote.running()) app.remote.start();
                final String r = app.remote.selfTest(act);
                act.runOnUiThread(new Runnable() {
                    public void run() {
                        pd.dismiss();
                        boolean homeOk = r.contains("✓ http://") && r.contains("(your Wi-Fi) answers");
                        Ui.dialog(act).setTitle("Edit from your computer").setMessage(r + "\n\n" + (homeOk
                                ? "The head unit is answering. If your computer still can't open the page:\n"
                                  + "• Put the computer on the same Wi-Fi network as the head unit (not a guest network or a different band's separate name).\n"
                                  + "• Type http:// at the start, exactly as shown.\n"
                                  + "• Some routers stop devices talking to each other (\"AP isolation\" or \"client isolation\"). Turn that off in the router's app.\n"
                                  + "• Watch \"Last visit\" here: if it stays \"none yet\" while you try, your computer's request isn't reaching the truck."
                                : "The head unit isn't answering on your Wi-Fi. Make sure it's connected to Wi-Fi (Wi-Fi settings button), then test again."))
                                .setPositiveButton("OK", null).show();
                        updateRemote();
                    }
                });
            }
        }).start();
    }
}
