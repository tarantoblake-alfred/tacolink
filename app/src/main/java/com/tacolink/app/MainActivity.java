package com.tacolink.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tacolink.core.analysis.Finding;
import com.tacolink.core.engine.QueryEngine;
import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.service.ServiceRecord;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Hosts the pages: a navigation rail on the left, status/alert bar on top, page content in the middle. */
public class MainActivity extends Activity implements TacoApp.UiListener {
    private TacoApp app;
    private final List<Page> pages = new ArrayList<Page>();
    private final List<LinearLayout> navItems = new ArrayList<LinearLayout>();
    private final List<android.widget.ImageView> navIcons = new ArrayList<android.widget.ImageView>();
    private final List<TextView> navLabels = new ArrayList<TextView>();
    private static final int[] NAV_ICONS = {com.tacolink.R.drawable.ic_dash, com.tacolink.R.drawable.ic_health,
            com.tacolink.R.drawable.ic_service, com.tacolink.R.drawable.ic_fuel, com.tacolink.R.drawable.ic_settings};
    private android.widget.ImageView alertIcon;
    private FrameLayout content;
    private Page current;
    private TextView statusText, alertText;
    private View statusDot;
    private SpeechRecognizer recognizer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        public void run() { onTruckData(); handler.postDelayed(this, 1000); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = TacoApp.get(this);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        pages.add(new DashPage(this));
        pages.add(new HealthPage(this));
        pages.add(new ServicePage(this));
        pages.add(new FuelPage(this));
        pages.add(new SettingsPage(this));

        LinearLayout root = Ui.hbox(this);
        root.setGravity(0);
        root.setBackgroundColor(Ui.BG);

        LinearLayout rail = Ui.vbox(this);
        rail.setBackground(Ui.framed(this, Ui.RAIL, Ui.LINE, 18));
        rail.setPadding(dp(8), dp(10), dp(8), dp(10));
        for (int i = 0; i < pages.size(); i++) {
            final int idx = i;
            LinearLayout item = navItem(NAV_ICONS[i], pages.get(i).title(), new View.OnClickListener() { public void onClick(View v) { show(idx); } });
            rail.addView(item, railParams());
        }
        View sep = new View(this);
        sep.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        sp.setMargins(dp(14), dp(6), dp(14), dp(6));
        rail.addView(sep, sp);
        LinearLayout ask = navItem(com.tacolink.R.drawable.ic_ask, "Ask", new View.OnClickListener() { public void onClick(View v) { ask(); } });
        navItems.remove(ask);
        ask.setBackground(Ui.framed(this, Ui.ACCENT_BG, Ui.ACCENT_LINE, 12));
        rail.addView(ask, railParams());
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(112), LinearLayout.LayoutParams.MATCH_PARENT);
        rp.setMargins(dp(8), dp(8), dp(6), dp(8));
        root.addView(rail, rp);

        LinearLayout main = Ui.vbox(this);
        main.setBackground(Ui.framed(this, Ui.BG, Ui.LINE, 18));
        LinearLayout bar = Ui.hbox(this);
        bar.setPadding(dp(14), dp(8), dp(14), dp(8));
        statusDot = new View(this);
        statusDot.setBackground(Ui.rounded(this, Ui.MUTED, 6));
        bar.addView(statusDot, new LinearLayout.LayoutParams(dp(12), dp(12)));
        statusText = Ui.text(this, "  Starting...", 15, Ui.TEXT, false);
        statusText.setSingleLine(true);
        bar.addView(statusText, Ui.weight(1));
        alertText = Ui.caps(this, "", 14, Ui.OK);
        alertText.setGravity(Gravity.END);
        alertText.setSingleLine(true);
        alertText.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { show(1); } });
        bar.addView(alertText, Ui.weight(1.4f));
        alertIcon = Ui.icon(this, com.tacolink.R.drawable.ic_check, Ui.OK, 20);
        ((LinearLayout.LayoutParams) alertIcon.getLayoutParams()).setMargins(dp(8), 0, 0, 0);
        bar.addView(alertIcon);
        main.addView(bar);
        View rule = new View(this);
        rule.setBackgroundColor(Ui.LINE);
        main.addView(rule, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        content = new FrameLayout(this);
        content.setPadding(dp(8), dp(6), dp(8), dp(8));
        main.addView(content, Ui.vweight(1));
        LinearLayout.LayoutParams mp = Ui.weight(1);
        mp.setMargins(0, dp(8), dp(8), dp(8));
        root.addView(main, mp);
        setContentView(root);
        show(0);

        if (!app.prefs.setupDone()) firstRunSetup();
        else ObdService.start(this);
    }

    private LinearLayout navItem(int iconRes, String label, View.OnClickListener l) {
        LinearLayout item = Ui.vbox(this);
        item.setGravity(Gravity.CENTER);
        item.setPadding(0, dp(6), 0, dp(6));
        android.widget.ImageView ic = Ui.icon(this, iconRes, Ui.ICON, 28);
        item.addView(ic);
        TextView t = Ui.caps(this, label, 13, Ui.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(6), 0, 0);
        item.addView(t);
        item.setOnClickListener(l);
        navItems.add(item);
        navIcons.add(ic);
        navLabels.add(t);
        return item;
    }

    private LinearLayout.LayoutParams railParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        lp.setMargins(0, dp(3), 0, dp(3));
        return lp;
    }

    int dp(float v) { return Ui.dp(this, v); }

    void show(int idx) {
        current = pages.get(idx);
        content.removeAllViews();
        View v = current.view();
        if (v.getParent() != null) ((FrameLayout) v.getParent()).removeView(v);
        content.addView(v);
        for (int i = 0; i < pages.size(); i++) {
            boolean on = i == idx;
            if (on) navItems.get(i).setBackground(Ui.framed(this, Ui.ACCENT_BG, Ui.ACCENT_LINE, 12));
            else navItems.get(i).setBackground(null);
            navIcons.get(i).setColorFilter(on ? Ui.TEXT : Ui.ICON);
            navLabels.get(i).setTextColor(on ? Ui.TEXT : Ui.MUTED);
        }
        current.refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        app.addUi(this);
        handler.post(tick);
        if (app.prefs.setupDone()) ObdService.start(this);
    }

    @Override
    protected void onPause() {
        app.removeUi(this);
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // USB adapter plugged in: the service picks it up on its next connection attempt.
        if (app.prefs.setupDone()) ObdService.start(this);
    }

    @Override
    public void onTruckData() {
        if (current != null) current.refresh();
        TruckEngine e = app.engine();
        List<Finding> f = e.health.active();
        if (f.isEmpty()) {
            alertText.setText(e.isConnected() ? "ALL CLEAR" : "");
            alertText.setTextColor(Ui.OK);
            alertIcon.setVisibility(e.isConnected() ? View.VISIBLE : View.GONE);
            alertIcon.setColorFilter(Ui.OK);
        } else {
            Finding top = f.get(0);
            alertText.setText((top.title + (f.size() > 1 ? "  +" + (f.size() - 1) : "")).toUpperCase(java.util.Locale.US) + "  ›");
            alertText.setTextColor(Ui.color(top.severity));
            alertIcon.setVisibility(View.GONE);
        }
        onTruckStatus(e.status(), e.isConnected());
    }

    @Override
    public void onTruckStatus(String status, boolean connected) {
        statusText.setText("   " + status.replace(" · ", " — ") + (app.isDemo() ? "  [DEMO]" : ""));
        statusDot.setBackground(Ui.rounded(this, connected ? Ui.OK : Ui.MUTED, 6));
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ---- first run ----

    private void firstRunSetup() {
        LinearLayout form = Ui.vbox(this);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        form.addView(Ui.text(this, "Welcome to TacoLink for your 2009 Tacoma 4.0L 4WD.\n\nWhat does the odometer read right now? "
                + "(The truck's computer doesn't report it, so TacoLink tracks it from here, corrected for your 285/75R16 tires.)", 16, Ui.TEXT, false));
        final EditText odo = Ui.input(this, "Odometer miles", "", true);
        form.addView(odo);
        final CheckBox seed = new CheckBox(this);
        seed.setText("Add the work I just did: oil & filter, trans filter & fluid, rear diff and transfer case fluid, "
                + "UCAs, LCAs, shocks, springs, 3 idler pulleys, carrier bearing (dated today, editable later)");
        seed.setTextColor(Ui.TEXT);
        seed.setChecked(true);
        form.addView(seed);
        final CheckBox demo = new CheckBox(this);
        demo.setText("I don't have the OBD adapter yet: start in Demo mode");
        demo.setTextColor(Ui.TEXT);
        demo.setChecked(UsbSerialTransport.findDevice(this) == null);
        form.addView(demo);
        Ui.dialog(this).setTitle("Set up").setView(form).setCancelable(false)
                .setPositiveButton("Start", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        double miles = ServicePage.parse(odo.getText().toString(), 0);
                        TruckEngine e = app.engine();
                        e.setOdometer(miles);
                        app.db.put("odometer", String.format(Locale.US, "%.2f", miles));
                        if (seed.isChecked()) for (ServiceRecord r : ServiceRecord.seed(ServicePage.today(), miles)) app.db.saveRecord(r);
                        if (demo.isChecked()) app.prefs.setMode(Prefs.MODE_DEMO);
                        app.prefs.setSetupDone(true);
                        askPermissions();
                        ObdService.start(MainActivity.this);
                        show(0);
                    }
                }).show();
    }

    private void askPermissions() {
        List<String> p = new ArrayList<String>();
        p.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 31) p.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(p.toArray(new String[0]), 1);
    }

    void odometerDialog() {
        final EditText odo = Ui.input(this, "Odometer miles", Long.toString(Math.round(app.engine().odometer())), true);
        LinearLayout f = Ui.vbox(this);
        f.setPadding(dp(20), dp(10), dp(20), dp(10));
        f.addView(Ui.text(this, "Enter what the dash odometer shows. Note: with your bigger tires the dash reads about 7% low; "
                + "TacoLink's own count is the true distance, so it will slowly run ahead of the dash.", 15, Ui.MUTED, false));
        f.addView(odo);
        Ui.dialog(this).setTitle("Odometer").setView(f)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        double m = ServicePage.parse(odo.getText().toString(), Double.NaN);
                        if (!Double.isNaN(m)) app.engine().setOdometer(m);
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    // ---- voice questions ----

    private void ask() {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (mic && SpeechRecognizer.isRecognitionAvailable(this)) {
            listen();
        } else {
            typedQuestion(mic ? "Speech recognition isn't installed on this head unit, so type your question." : null);
        }
    }

    private void listen() {
        if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        final AlertDialog listening = Ui.dialog(this).setTitle("Listening...")
                .setMessage("Try: \"Why is the engine light on?\", \"What's my oil life?\", \"Transmission temp?\", \"How far can I go?\"")
                .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { recognizer.cancel(); }
                }).show();
        recognizer.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle p) { }
            public void onBeginningOfSpeech() { }
            public void onRmsChanged(float v) { }
            public void onBufferReceived(byte[] b) { }
            public void onEndOfSpeech() { }
            public void onPartialResults(Bundle p) { }
            public void onEvent(int t, Bundle p) { }
            public void onError(int error) {
                listening.dismiss();
                typedQuestion("Didn't catch that (or speech recognition needs internet on this unit). You can type instead.");
            }
            public void onResults(Bundle r) {
                listening.dismiss();
                ArrayList<String> l = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (l != null && !l.isEmpty()) answer(l.get(0));
            }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        recognizer.startListening(i);
    }

    private void typedQuestion(String note) {
        final EditText q = Ui.input(this, "Ask about your truck", "", false);
        LinearLayout f = Ui.vbox(this);
        f.setPadding(dp(20), dp(10), dp(20), dp(10));
        if (note != null) f.addView(Ui.text(this, note, 14, Ui.MUTED, false));
        f.addView(q);
        Ui.dialog(this).setTitle("Ask TacoLink").setView(f)
                .setPositiveButton("Ask", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { answer(q.getText().toString()); }
                }).setNegativeButton("Cancel", null).show();
    }

    private void answer(String question) {
        String a = new QueryEngine(app.engine()).answer(question);
        app.speaker.say(a, 1);
        Ui.dialog(this).setTitle("“" + question + "”").setMessage(a).setPositiveButton("OK", null).show();
    }

    // ---- files ----

    /** Save text to the head unit's Downloads folder (so it can be copied to a USB stick or shared). */
    void saveToDownloads(String name, String mime, String text) {
        try {
            byte[] bytes = text.getBytes(Charset.forName("UTF-8"));
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/TacoLink");
                ContentResolver cr = getContentResolver();
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new java.io.IOException("Couldn't create the file");
                OutputStream os = cr.openOutputStream(uri);
                if (os == null) throw new java.io.IOException("Couldn't open the file");
                try { os.write(bytes); } finally { os.close(); }
                toast("Saved to Download/TacoLink/" + name);
            } else {
                File dir = new File(getExternalFilesDir(null), "exports");
                if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("Couldn't create folder");
                File f = new File(dir, name);
                FileOutputStream fo = new FileOutputStream(f);
                try { fo.write(bytes); } finally { fo.close(); }
                toast("Saved to " + f.getAbsolutePath());
            }
        } catch (Exception e) {
            toast("Couldn't save: " + e.getMessage());
        }
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        super.onDestroy();
    }
}
