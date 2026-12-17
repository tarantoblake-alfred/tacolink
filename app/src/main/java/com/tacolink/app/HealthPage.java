package com.tacolink.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tacolink.core.analysis.Finding;
import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.obd.Diag;
import com.tacolink.core.obd.Mode06Units;

import java.util.List;
import java.util.Locale;

/** Findings, trouble codes, "What do I do now?", readiness monitors and on-board test results. */
public class HealthPage extends Page {
    private LinearLayout list, detail;
    private TextView summary;
    private String signature = "";
    private Finding selected;

    public HealthPage(MainActivity a) { super(a); }

    public String title() { return "Health"; }

    protected View build() {
        LinearLayout root = Ui.hbox(ctx());
        root.setGravity(0);
        LinearLayout left = Ui.vbox(ctx());
        summary = Ui.text(ctx(), "", 15, Ui.MUTED, false);
        summary.setPadding(dp(6), dp(4), dp(6), dp(8));
        left.addView(summary);
        LinearLayout actions = Ui.hbox(ctx());
        actions.addView(Ui.button(ctx(), "Scan codes", new View.OnClickListener() {
            public void onClick(View v) { engine().requestCodeScan(); act.toast("Scanning..."); }
        }), Ui.margins(ctx(), 0, LinearLayout.LayoutParams.WRAP_CONTENT, 3));
        ((LinearLayout.LayoutParams) actions.getChildAt(0).getLayoutParams()).weight = 1;
        actions.addView(Ui.button(ctx(), "On-board tests", new View.OnClickListener() {
            public void onClick(View v) { engine().requestMode06(); showMode06(); }
        }), weighted());
        actions.addView(Ui.button(ctx(), "Readiness", new View.OnClickListener() {
            public void onClick(View v) { showReadiness(); }
        }), weighted());
        actions.addView(Ui.button(ctx(), "Clear codes", new View.OnClickListener() {
            public void onClick(View v) { confirmClear(); }
        }), weighted());
        left.addView(actions);
        list = Ui.vbox(ctx());
        ScrollView sl = new ScrollView(ctx());
        sl.addView(list);
        left.addView(sl, Ui.vweight(1));
        root.addView(left, Ui.weight(1));

        ScrollView sd = new ScrollView(ctx());
        detail = Ui.card(ctx());
        sd.addView(detail);
        LinearLayout.LayoutParams lp = Ui.weight(1.1f);
        lp.setMargins(dp(10), 0, 0, 0);
        root.addView(sd, lp);
        showDetail(null);
        return root;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams lp = Ui.margins(ctx(), 0, LinearLayout.LayoutParams.WRAP_CONTENT, 3);
        lp.weight = 1;
        return lp;
    }

    public void refresh() {
        TruckEngine e = engine();
        List<Finding> f = e.health.active();
        final List<Finding> hidden = e.health.clearedStillPresent();
        StringBuilder sig = new StringBuilder();
        for (Finding x : f) sig.append(x.id).append(x.severity).append(x.title).append('|');
        sig.append("#");
        for (Finding x : hidden) sig.append(x.id).append(x.severity).append('|');
        String s = e.isConnected()
                ? String.format(Locale.US, "%d codes · %d pending · %d findings", e.currentCodes.size(), e.pendingCodes.size(), f.size())
                : "Not connected: showing the last known state";
        summary.setText(s);
        if (sig.toString().equals(signature)) return;
        signature = sig.toString();
        list.removeAllViews();
        if (f.isEmpty()) {
            LinearLayout c = Ui.card(ctx());
            if (!hidden.isEmpty()) {
                c.addView(Ui.text(ctx(), "All clear", 22, Ui.OK, true));
                c.addView(Ui.text(ctx(), "Nothing new. The warnings you cleared are listed below.", 15, Ui.MUTED, false));
                list.addView(c, Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 4));
                c = null;
            }
            if (c != null) {
            c.addView(Ui.text(ctx(), "All clear", 22, Ui.OK, true));
            c.addView(Ui.text(ctx(), "No trouble codes, nothing pending, and nothing unusual in the data. "
                    + "TacoLink keeps learning what's normal for your truck as you drive.", 15, Ui.MUTED, false));
            list.addView(c, Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 4));
            }
        }
        for (final Finding x : f) {
            LinearLayout c = Ui.card(ctx());
            LinearLayout top = Ui.hbox(ctx());
            top.addView(Ui.chip(ctx(), x.severity.label.toUpperCase(Locale.US), Ui.color(x.severity)));
            TextView t = Ui.text(ctx(), "  " + x.title, 18, Ui.TEXT, true);
            top.addView(t);
            c.addView(top);
            c.addView(Ui.text(ctx(), x.drive.label, 14, Ui.MUTED, false));
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showDetail(x); } });
            list.addView(c, Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 4));
        }
        if (!hidden.isEmpty()) {
            TextView h = Ui.caps(ctx(), "Cleared before, still present", 13, Ui.MUTED);
            h.setPadding(dp(6), dp(14), dp(6), dp(4));
            list.addView(h);
            for (final Finding x : hidden) {
                LinearLayout c = Ui.card(ctx());
                LinearLayout top = Ui.hbox(ctx());
                top.addView(Ui.chip(ctx(), "CLEARED", Ui.MUTED));
                top.addView(Ui.text(ctx(), "  " + x.title, 17, Ui.MUTED, true));
                c.addView(top);
                c.addView(Ui.text(ctx(), "Cleared before, still present. Not shown on the Dash or spoken.", 14, Ui.MUTED, false));
                c.setAlpha(0.75f);
                c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showDetail(x); } });
                list.addView(c, Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 4));
            }
        }
        List<Finding> both = new java.util.ArrayList<Finding>(f);
        both.addAll(hidden);
        if (selected == null && !f.isEmpty()) showDetail(f.get(0));
        else if (selected != null) {
            Finding still = null;
            for (Finding x : both) if (x.id.equals(selected.id)) still = x;
            showDetail(still != null ? still : (f.isEmpty() ? null : f.get(0)));
        }
    }

    /** The "What do I do now?" panel. */
    private void showDetail(final Finding f) {
        selected = f;
        detail.removeAllViews();
        if (f == null) {
            detail.addView(Ui.text(ctx(), "What do I do now?", 22, Ui.TEXT, true));
            detail.addView(Ui.text(ctx(), "When something comes up, tap it to see the likely cause, whether it's safe to keep driving, "
                    + "what to check first and what part you might need.", 16, Ui.MUTED, false));
            return;
        }
        detail.addView(Ui.text(ctx(), f.title, 22, Ui.color(f.severity), true));
        if (f.detail != null) detail.addView(gap(Ui.text(ctx(), f.detail, 16, Ui.TEXT, false)));
        detail.addView(gap(Ui.text(ctx(), "Driving: " + f.drive.label, 18,
                f.drive == Finding.Drive.STOP ? Ui.CRIT : f.drive == Finding.Drive.OK ? Ui.OK : Ui.WATCH, true)));
        if (!f.causes.isEmpty()) {
            detail.addView(gap(Ui.text(ctx(), "Likely causes", 17, Ui.ACCENT, true)));
            int n = 1;
            for (String c : f.causes) detail.addView(Ui.text(ctx(), (n++) + ". " + c, 16, Ui.TEXT, false));
        }
        if (!f.steps.isEmpty()) {
            detail.addView(gap(Ui.text(ctx(), "What to do", 17, Ui.ACCENT, true)));
            int n = 1;
            for (String s : f.steps) detail.addView(Ui.text(ctx(), (n++) + ". " + s, 16, Ui.TEXT, false));
        }
        if (f.manualRef.length() > 0) detail.addView(gap(Ui.text(ctx(), f.manualRef, 14, Ui.MUTED, false)));
        if (f.code.length() > 0 && engine().lastFreezeFrame.startsWith(f.code)) {
            detail.addView(gap(Ui.text(ctx(), engine().lastFreezeFrame, 13, Ui.MUTED, false)));
        }
        LinearLayout b = Ui.hbox(ctx());
        if (f.partsQuery.length() > 0) {
            b.addView(Ui.button(ctx(), "Nearest parts store", new View.OnClickListener() {
                public void onClick(View v) { openMaps("auto parts store"); }
            }));
            TextView pq = Ui.text(ctx(), "  Ask for: " + f.partsQuery, 14, Ui.MUTED, false);
            b.addView(pq);
        }
        detail.addView(gap(b));
        final boolean wasCleared = engine().health.isCleared(f.id);
        if (wasCleared) {
            detail.addView(gap(Ui.text(ctx(), "You cleared this before and it's still being detected. It stays off the Dash and won't be "
                    + "spoken again unless it gets worse.", 15, Ui.MUTED, false)));
        }
        LinearLayout cb = Ui.hbox(ctx());
        cb.addView(wasCleared
                ? Ui.button(ctx(), "Turn alerts back on", new View.OnClickListener() {
                    public void onClick(View v) { engine().restoreFinding(f.id); signature = ""; act.toast("Alerts back on for this one"); refresh(); }
                })
                : Ui.primary(ctx(), "Clear this warning", new View.OnClickListener() {
                    public void onClick(View v) { confirmDismiss(f); }
                }));
        detail.addView(gap(cb));
        detail.addView(gap(Ui.button(ctx(), "Read it out loud", new View.OnClickListener() {
            public void onClick(View v) {
                app.speaker.say(f.title + ". " + f.drive.label + "." + (f.causes.isEmpty() ? "" : " Most likely: " + f.causes.get(0) + ".")
                        + (f.steps.isEmpty() ? "" : " First, " + f.steps.get(0) + "."), 1);
            }
        })));
    }

    private void confirmDismiss(final Finding f) {
        String extra = f.code.length() > 0
                ? "\n\nThis only hides TacoLink's warning. The " + f.code + " code stays in the engine computer; use Clear codes for that."
                : "";
        Ui.dialog(act)
                .setTitle("Clear this warning?")
                .setMessage("\"" + f.title + "\" will be removed. If it keeps coming back, it won't show on the Dash or be spoken; "
                        + "it'll be listed here as \"Cleared before, still present\". If it gets worse, you'll be alerted again." + extra)
                .setPositiveButton("Clear", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        engine().dismissFinding(f.id);
                        selected = null; signature = "";
                        act.toast("Warning cleared");
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private View gap(View v) {
        v.setPadding(v.getPaddingLeft(), dp(10), v.getPaddingRight(), v.getPaddingBottom());
        return v;
    }

    private void openMaps(String q) {
        try {
            act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q))));
        } catch (Exception e) {
            act.toast("No maps app found on the head unit. Install Google Maps or Waze.");
        }
    }

    private void confirmClear() {
        Ui.dialog(act)
                .setTitle("Clear trouble codes?")
                .setMessage("This turns off the check engine light and erases freeze-frame data. It also resets the emissions readiness "
                        + "monitors, so the truck will fail an inspection until you've driven enough for them to complete (often 50-100 miles). "
                        + "If the problem is still there, the code will come back.\n\nDo this only after fixing the cause.")
                .setPositiveButton("Clear codes", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { engine().requestClearCodes(); act.toast("Clearing..."); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showReadiness() {
        Diag.Readiness r = engine().readiness;
        StringBuilder sb = new StringBuilder();
        if (r == null) sb.append("Not read yet. Connect with the key on.");
        else {
            sb.append(r.mil ? "Check engine light: ON\n" : "Check engine light: off\n");
            sb.append("Stored codes: ").append(r.dtcCount).append("\n\n");
            for (Diag.Monitor m : r.monitors) {
                if (!m.supported) continue;
                sb.append(m.complete ? "✓ " : "✗ ").append(m.name).append(m.complete ? "" : " (not complete)").append('\n');
            }
            sb.append(r.incompleteCount() == 0 ? "\nReady for an emissions inspection." : "\nNot ready: keep driving normally (mix of highway and town) for the monitors to finish.");
        }
        Ui.dialog(act).setTitle("Emissions readiness").setMessage(sb.toString()).setPositiveButton("OK", null).show();
    }

    private void showMode06() {
        List<Diag.TestResult> l = engine().health.lastMode06;
        StringBuilder sb = new StringBuilder();
        if (l.isEmpty()) sb.append("Requesting the engine computer's self-test results now. They'll appear here and on this page within a minute.\n\n");
        sb.append("These are the tests the engine computer runs before it turns on a check engine light. "
                + "Margin shows how close each result is to failing.\n\n");
        for (Diag.TestResult t : l) {
            String margin = t.passed() ? String.format(Locale.US, "%.0f%% margin", t.margin() * 100) : "FAILING";
            if (Mode06Units.isMisfireCylinder(t.mid)) {
                if (t.tid != 0x0B) continue;
                sb.append(String.format(Locale.US, "%s: %.0f misfires/cycle (10-drive average)\n", Mode06Units.midName(t.mid), t.value));
            } else {
                sb.append(String.format(Locale.US, "%s: %s\n", t.name(), margin));
            }
        }
        Ui.dialog(act).setTitle("On-board tests (Mode 06)").setMessage(sb.toString()).setPositiveButton("OK", null).show();
    }
}
