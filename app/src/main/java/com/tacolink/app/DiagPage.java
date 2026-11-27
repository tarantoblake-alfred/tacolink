package com.tacolink.app;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tacolink.core.analysis.DiagCatalog;
import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.obd.Diag;
import com.tacolink.core.obd.Mode06Units;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Diagnostics mode: every reading the engine computer offers, live, next to what's normal for this engine, with
 * anything unusual flagged and moved to the top. While this page is open the app polls every supported reading.
 */
public class DiagPage extends Page {
    private LinearLayout list;
    private TextView summary;
    private final List<RowViews> rowViews = new ArrayList<RowViews>();
    private String layoutSig = "";
    private long lastRefresh = 0;

    private static final class RowViews {
        LinearLayout card; TextView chip, name, value, normal, note;
    }

    public DiagPage(MainActivity a) { super(a); }

    public String title() { return "Diag"; }

    @Override public void onShown() { engine().diagMode = true; }
    @Override public void onHidden() { engine().diagMode = false; }

    protected View build() {
        LinearLayout root = Ui.vbox(ctx());
        LinearLayout top = Ui.hbox(ctx());
        LinearLayout info = Ui.vbox(ctx());
        info.addView(Ui.number(ctx(), "Diagnostics", 26, Ui.TEXT));
        summary = Ui.text(ctx(), "", 13, Ui.MUTED, false);
        info.addView(summary);
        top.addView(info, Ui.weight(1));
        top.addView(Ui.button(ctx(), "On-board tests", new View.OnClickListener() { public void onClick(View v) { mode06(); } }));
        top.addView(gap());
        top.addView(Ui.button(ctx(), "Freeze frame", new View.OnClickListener() { public void onClick(View v) { freeze(); } }));
        top.addView(gap());
        top.addView(Ui.button(ctx(), "Readiness", new View.OnClickListener() { public void onClick(View v) { readiness(); } }));
        top.addView(gap());
        top.addView(Ui.primary(ctx(), "Save snapshot", new View.OnClickListener() { public void onClick(View v) { save(); } }));
        root.addView(top);
        list = Ui.vbox(ctx());
        ScrollView sv = new ScrollView(ctx());
        sv.addView(list);
        LinearLayout.LayoutParams lp = Ui.vweight(1);
        lp.setMargins(0, dp(8), 0, 0);
        root.addView(sv, lp);
        return root;
    }

    private View gap() {
        View v = new View(ctx());
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        return v;
    }

    public void refresh() {
        TruckEngine e = engine();
        long now = e.now();
        if (now - lastRefresh < 900) return;
        lastRefresh = now;
        List<DiagCatalog.Row> rows = DiagCatalog.rows(e.supportedPids, e.live, now);
        int bad = 0, odd = 0;
        for (DiagCatalog.Row r : rows) { if (r.flag == DiagCatalog.Flag.BAD) bad++; else if (r.flag == DiagCatalog.Flag.ODD) odd++; }
        if (!e.isConnected()) summary.setText("Not connected: connect to the truck to see live readings");
        else if (rows.isEmpty()) summary.setText("Reading what the engine computer supports...");
        else summary.setText(String.format(Locale.US, "%d readings · %s", rows.size(),
                bad + odd == 0 ? "nothing looks odd" : (bad > 0 ? bad + " out of range" : "") + (bad > 0 && odd > 0 ? ", " : "") + (odd > 0 ? odd + " a little off" : "")));
        // rebuild the row views only when the order changes; otherwise update text in place
        StringBuilder sig = new StringBuilder();
        for (DiagCatalog.Row r : rows) sig.append(r.pid).append(',');
        if (!sig.toString().equals(layoutSig)) {
            layoutSig = sig.toString();
            list.removeAllViews();
            rowViews.clear();
            for (int i = 0; i < rows.size(); i++) {
                RowViews rv = new RowViews();
                rv.card = Ui.card(ctx());
                rv.card.setPadding(dp(14), dp(8), dp(14), dp(8));
                LinearLayout line = Ui.hbox(ctx());
                rv.chip = Ui.chip(ctx(), "", Ui.MUTED);
                rv.chip.setSingleLine(true);
                rv.chip.setGravity(android.view.Gravity.CENTER);
                line.addView(rv.chip, new LinearLayout.LayoutParams(dp(86), LinearLayout.LayoutParams.WRAP_CONTENT));
                LinearLayout names = Ui.vbox(ctx());
                names.setPadding(dp(12), 0, 0, 0);
                rv.name = Ui.text(ctx(), "", 16, Ui.TEXT, false);
                rv.normal = Ui.text(ctx(), "", 12, Ui.MUTED, false);
                names.addView(rv.name);
                names.addView(rv.normal);
                line.addView(names, Ui.weight(1));
                LinearLayout vals = Ui.vbox(ctx());
                vals.setGravity(android.view.Gravity.END);
                rv.value = Ui.number(ctx(), "", 22, Ui.TEXT);
                rv.value.setGravity(android.view.Gravity.END);
                rv.note = Ui.text(ctx(), "", 12, Ui.MUTED, false);
                rv.note.setGravity(android.view.Gravity.END);
                vals.addView(rv.value);
                vals.addView(rv.note);
                line.addView(vals);
                rv.card.addView(line);
                list.addView(rv.card, Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 3));
                rowViews.add(rv);
            }
        }
        for (int i = 0; i < rows.size() && i < rowViews.size(); i++) {
            DiagCatalog.Row r = rows.get(i);
            RowViews rv = rowViews.get(i);
            int col = r.flag == DiagCatalog.Flag.BAD ? Ui.CRIT : r.flag == DiagCatalog.Flag.ODD ? Ui.WATCH : r.flag == DiagCatalog.Flag.OK ? Ui.OK : Ui.MUTED;
            String label = r.flag == DiagCatalog.Flag.BAD ? "CHECK" : r.flag == DiagCatalog.Flag.ODD ? "ODD" : r.flag == DiagCatalog.Flag.OK ? "NORMAL" : "INFO";
            rv.chip.setText(label);
            rv.chip.setTextColor(col);
            rv.chip.setBackground(Ui.framed(ctx(), (col & 0x00FFFFFF) | 0x22000000, col, 8));
            rv.name.setText(r.name);
            rv.normal.setText(r.normal.length() > 0 ? "Normal: " + r.normal : "");
            rv.value.setText(r.value);
            rv.value.setTextColor(r.flag == DiagCatalog.Flag.BAD || r.flag == DiagCatalog.Flag.ODD ? col : Ui.TEXT);
            rv.note.setText(r.note);
        }
    }

    private void mode06() {
        engine().requestMode06();
        List<Diag.TestResult> l = engine().health.lastMode06;
        StringBuilder sb = new StringBuilder("The tests the engine computer runs before it turns on a check engine light. "
                + "Margin shows how close each result is to failing.\n\n");
        if (l.isEmpty()) sb.append("Requesting results now. Open this again in a minute.");
        for (Diag.TestResult t : l) {
            if (Mode06Units.isMisfireCylinder(t.mid)) {
                if (t.tid == 0x0B) sb.append(String.format(Locale.US, "%s: %.0f misfires per drive (10-drive average)\n", Mode06Units.midName(t.mid), t.value));
            } else {
                sb.append(String.format(Locale.US, "%s: %s (%.3f, limits %.3f to %.3f %s)\n", t.name(),
                        t.passed() ? Math.round(t.margin() * 100) + "% margin" : "FAILING", t.value, t.min, t.max, t.unit));
            }
        }
        Ui.dialog(act).setTitle("On-board tests (Mode 06)").setMessage(sb.toString()).setPositiveButton("OK", null).show();
    }

    private void freeze() {
        String f = engine().lastFreezeFrame;
        Ui.dialog(act).setTitle("Freeze frame")
                .setMessage(f.length() == 0 ? "No freeze frame stored. The engine computer saves one when a trouble code sets, "
                        + "recording the conditions at that moment." : f)
                .setPositiveButton("OK", null).show();
    }

    private void readiness() {
        Diag.Readiness r = engine().readiness;
        StringBuilder sb = new StringBuilder();
        if (r == null) sb.append("Not read yet. Connect with the key on.");
        else {
            sb.append(r.mil ? "Check engine light: ON\n" : "Check engine light: off\n").append("Stored codes: ").append(r.dtcCount).append("\n\n");
            for (Diag.Monitor m : r.monitors) if (m.supported) sb.append(m.complete ? "✓ " : "✗ ").append(m.name).append(m.complete ? "" : " (not complete)").append('\n');
            sb.append(r.incompleteCount() == 0 ? "\nReady for an emissions inspection." : "\nNot ready yet: keep driving normally.");
        }
        Ui.dialog(act).setTitle("Emissions readiness").setMessage(sb.toString()).setPositiveButton("OK", null).show();
    }

    private void save() {
        TruckEngine e = engine();
        String csv = DiagCatalog.snapshot(DiagCatalog.rows(e.supportedPids, e.live, e.now()));
        act.saveToDownloads("tacolink-diagnostics-" + System.currentTimeMillis() + ".csv", "text/csv", csv);
    }
}
