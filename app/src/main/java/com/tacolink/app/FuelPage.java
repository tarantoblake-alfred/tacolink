package com.tacolink.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tacolink.core.analysis.FuelTracker;
import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.Units;

import java.util.List;
import java.util.Locale;

/** Real MPG (tire-corrected), trip cost, fill-up logging that calibrates the estimate, and fill-up history. */
public class FuelPage extends Page {
    private Tile inst, trip, tank, cost, idle, cal;
    private TextView history;

    public FuelPage(MainActivity a) { super(a); }

    public String title() { return "Fuel"; }

    protected View build() {
        LinearLayout root = Ui.vbox(ctx());
        inst = new Tile(ctx(), "Instant MPG");
        trip = new Tile(ctx(), "Trip MPG");
        tank = new Tile(ctx(), "This tank");
        cost = new Tile(ctx(), "Trip cost");
        idle = new Tile(ctx(), "Fuel burned idling (trip)");
        cal = new Tile(ctx(), "Calibration");
        root.addView(row(inst, trip, tank), Ui.vweight(1));
        root.addView(row(cost, idle, cal), Ui.vweight(1));
        LinearLayout bottom = Ui.hbox(ctx());
        bottom.addView(Ui.primary(ctx(), "Log fill-up", new View.OnClickListener() { public void onClick(View v) { fillDialog(); } }));
        bottom.addView(Ui.button(ctx(), "Reset trip", new View.OnClickListener() {
            public void onClick(View v) { engine().fuel.resetTrip(); refresh(); }
        }), Ui.margins(ctx(), LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 6));
        bottom.addView(Ui.button(ctx(), "Drive log", new View.OnClickListener() {
            public void onClick(View v) { driveLog(); }
        }), Ui.margins(ctx(), LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 6));
        history = Ui.text(ctx(), "", 14, Ui.MUTED, false);
        history.setPadding(dp(12), 0, 0, 0);
        bottom.addView(history, Ui.weight(1));
        root.addView(bottom, Ui.vweight(0.9f));
        return root;
    }

    private LinearLayout row(Tile... tiles) {
        LinearLayout r = Ui.hbox(ctx());
        for (Tile t : tiles) {
            LinearLayout.LayoutParams lp = Ui.weight(1);
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            r.addView(t.view, lp);
        }
        return r;
    }

    public void refresh() {
        TruckEngine e = engine();
        FuelTracker f = e.fuel;
        double rate = e.live.get(Sig.FUEL_RATE, e.now(), 5000);
        inst.set(Units.f(f.instantMpg(), 1), Double.isNaN(rate) ? "" : String.format(Locale.US, "%.2f gal/hr", rate));
        trip.set(Units.f(f.tripMpg(), 1), String.format(Locale.US, "%.1f mi · %.2f gal", f.tripMiles, f.tripGal));
        String src = "gauge".equals(f.levelSource) ? "level from the gas gauge"
                : "count".equals(f.levelSource) ? "level counted from your last full fill-up"
                : "obd".equals(f.levelSource) ? "level from the engine computer" : "log a full fill-up for the fuel level";
        tank.set(Units.f(f.tankMpg(), 1) + " mpg", String.format(Locale.US, "%.0f mi since fill-up · %s", f.tankMiles, src));
        cost.set(Double.isNaN(f.tripCost()) ? "--" : String.format(Locale.US, "$%.2f", f.tripCost()),
                Double.isNaN(f.pricePerGal) ? "log a fill-up to set the price" : String.format(Locale.US, "at $%.3f/gal", f.pricePerGal));
        idle.set(String.format(Locale.US, "%.2f gal", f.tripIdleGal), f.tripGal > 0 ? String.format(Locale.US, "%.0f%% of trip fuel", f.tripIdleGal / f.tripGal * 100) : "");
        cal.set(String.format(Locale.US, "×%.3f", f.calibration), "learned from full fill-ups");
        if (history.getTag() == null) loadHistory();
    }

    private void loadHistory() {
        List<String> l = app.db.recentFills(6);
        StringBuilder sb = new StringBuilder(l.isEmpty() ? "No fill-ups logged yet. Log each one (fill to full) and the MPG numbers get more accurate." : "Recent fill-ups\n");
        for (String s : l) sb.append(s).append('\n');
        history.setText(sb.toString());
        history.setTag("loaded");
    }

    private void fillDialog() {
        LinearLayout form = Ui.vbox(ctx());
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        final EditText gal = Ui.input(ctx(), "Gallons pumped", "", true);
        final EditText price = Ui.input(ctx(), "Price per gallon", Double.isNaN(engine().fuel.pricePerGal) ? "" : String.format(Locale.US, "%.3f", engine().fuel.pricePerGal), true);
        final CheckBox full = new CheckBox(ctx());
        full.setText("Filled to full (needed for accurate MPG)");
        full.setTextColor(Ui.TEXT);
        full.setChecked(true);
        form.addView(gal); form.addView(price); form.addView(full);
        Ui.dialog(act).setTitle("Log fill-up").setView(form)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        double g = ServicePage.parse(gal.getText().toString(), Double.NaN);
                        double p = ServicePage.parse(price.getText().toString(), Double.NaN);
                        if (Double.isNaN(g) || g <= 0) { act.toast("Enter the gallons pumped"); return; }
                        double mpg = engine().logFillUp(g, p, full.isChecked());
                        history.setTag(null);
                        refresh();
                        act.toast(Double.isNaN(mpg) ? "Saved" : String.format(Locale.US, "Saved · that tank: %.1f mpg", mpg));
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    /** Every saved drive, newest first: distance, time, MPG, top temperatures, hard stops and anything that came up. */
    private void driveLog() {
        java.util.List<com.tacolink.core.analysis.TripLog.Trip> log = engine().driveLog();
        LinearLayout box = Ui.vbox(ctx());
        box.setPadding(dp(18), dp(8), dp(18), dp(8));
        if (log.isEmpty()) {
            box.addView(Ui.text(ctx(), "No drives yet. Each drive is saved here when you shut the engine off.", 16, Ui.MUTED, false));
        }
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("EEE MMM d · h:mm a", Locale.US);
        double price = engine().fuel.pricePerGal;
        for (com.tacolink.core.analysis.TripLog.Trip t : log) {
            LinearLayout c = Ui.card(ctx());
            double mpg = t.mpg();
            c.addView(Ui.text(ctx(), df.format(new java.util.Date(t.startMs)), 14, Ui.MUTED, false));
            c.addView(Ui.text(ctx(), String.format(Locale.US, "%.1f mi · %d min%s%s", t.miles, Math.round(t.minutes()),
                    Double.isNaN(mpg) || t.miles < 2 ? "" : String.format(Locale.US, " · %.1f mpg", mpg),
                    Double.isNaN(price) || t.gallons < 0.05 ? "" : String.format(Locale.US, " · $%.2f", t.gallons * price)), 19, Ui.TEXT, true));
            StringBuilder sb = new StringBuilder();
            if (!Double.isNaN(t.maxEctC)) sb.append("Coolant max ").append(Math.round(t.maxEctC * 9 / 5 + 32)).append("°F");
            if (!Double.isNaN(t.maxAtfC)) sb.append(sb.length() > 0 ? " · " : "").append("Trans max ").append(Math.round(t.maxAtfC * 9 / 5 + 32)).append("°F");
            sb.append(sb.length() > 0 ? " · " : "").append("Top ").append(Math.round(t.maxMph)).append(" mph");
            if (t.idleSec > 60) sb.append(" · Idle ").append(Math.round(t.idleSec / 60)).append(" min");
            if (t.hardStops > 0) sb.append(" · ").append(t.hardStops).append(t.hardStops == 1 ? " hard stop" : " hard stops");
            if (!Double.isNaN(t.outsideF)) sb.append(" · Started at ").append(Math.round(t.outsideF)).append("°F");
            c.addView(Ui.text(ctx(), sb.toString(), 14, Ui.MUTED, false));
            c.addView(Ui.text(ctx(), t.issues.isEmpty() ? "No issues" : "Came up: " + t.issues.toString().replaceAll("^\\[|\\]$", ""), 14,
                    t.issues.isEmpty() ? Ui.OK : Ui.WATCH, false));
            box.addView(c, Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 4));
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(ctx());
        sv.addView(box);
        Ui.dialog(act).setTitle("Drive log (" + log.size() + ")").setView(sv).setPositiveButton("Close", null).show();
    }
}
