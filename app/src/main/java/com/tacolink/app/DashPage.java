package com.tacolink.app;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tacolink.core.analysis.DashStatus;
import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.service.MaintenancePlanner;
import com.tacolink.core.vehicle.LiveData;
import com.tacolink.core.vehicle.Sig;
import com.tacolink.core.vehicle.Units;

import java.util.List;
import java.util.Locale;

/**
 * Main driving screen: three dials (voltage, coolant, transmission fluid) that go yellow then red,
 * the truck with wheels rolling at real speed, and four boxes (fuel trim, range, load, overall health).
 */
public class DashPage extends Page {
    private GaugeView volts, coolant, atf;
    private TruckView truck;
    private Tile trim, range, load;
    private View healthDot;
    private TextView healthHead, healthSub;
    private LinearLayout camBadge;
    private TextView camWhat, camDist;

    public DashPage(MainActivity a) { super(a); }

    public String title() { return "Dash"; }

    protected View build() {
        android.widget.FrameLayout frame = new android.widget.FrameLayout(ctx());
        LinearLayout root = Ui.vbox(ctx());
        frame.addView(root);
        frame.addView(buildServicePopup(), new android.widget.FrameLayout.LayoutParams(dp(560),
                LinearLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        camBadge = Ui.hbox(ctx());
        camBadge.setGravity(Gravity.CENTER_VERTICAL);
        camBadge.setBackground(Ui.framed(ctx(), 0xF21A1E1D, Ui.WATCH, 14));
        camBadge.setPadding(dp(14), dp(8), dp(16), dp(8));
        View camDot = new View(ctx());
        camDot.setBackground(Ui.rounded(ctx(), Ui.WATCH, 6));
        LinearLayout.LayoutParams cdl = new LinearLayout.LayoutParams(dp(12), dp(12));
        cdl.setMargins(0, 0, dp(10), 0);
        camBadge.addView(camDot, cdl);
        LinearLayout camTxt = Ui.vbox(ctx());
        camWhat = Ui.caps(ctx(), "Flock camera ahead", 12, Ui.WATCH);
        camDist = Ui.number(ctx(), "--", 26, Ui.TEXT);
        camTxt.addView(camWhat);
        camTxt.addView(camDist);
        camBadge.addView(camTxt);
        camBadge.setVisibility(View.GONE);
        android.widget.FrameLayout.LayoutParams cbl = new android.widget.FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, Gravity.LEFT | Gravity.CENTER_VERTICAL);
        cbl.setMargins(dp(18), 0, 0, 0);
        frame.addView(camBadge, cbl);
        LinearLayout gauges = Ui.hbox(ctx());
        volts = new GaugeView(ctx()).setup("Voltage", "volts", 10, 16, Double.NaN, Double.NaN).icon(com.tacolink.R.drawable.ic_bolt);
        coolant = new GaugeView(ctx()).setup("Coolant", "°F", 100, 260, Double.NaN, Double.NaN).icon(com.tacolink.R.drawable.ic_temp);
        atf = new GaugeView(ctx()).setup("Trans fluid", "°F", 100, 260, Double.NaN, Double.NaN).icon(com.tacolink.R.drawable.ic_settings);
        gauges.addView(volts, Ui.weight(1));
        gauges.addView(coolant, Ui.weight(1));
        gauges.addView(atf, Ui.weight(1));
        root.addView(gauges, Ui.vweight(1.0f));

        truck = new TruckView(ctx());
        root.addView(truck, Ui.vweight(1.25f));

        LinearLayout row = Ui.hbox(ctx());
        trim = new Tile(ctx(), "Fuel trim (B1 / B2)", com.tacolink.R.drawable.ic_fuel);
        range = new Tile(ctx(), "Fuel range", com.tacolink.R.drawable.ic_road);
        load = new Tile(ctx(), "Engine load", com.tacolink.R.drawable.ic_engine);
        for (Tile t : new Tile[]{trim, range, load}) row.addView(t.view, tileParams(1));
        row.addView(buildHealthTile(), tileParams(1.5f));
        root.addView(row, Ui.vweight(0.62f));
        return frame;
    }

    // ---- service reminder pop-up -----------------------------------------------------------------------

    private LinearLayout popup;
    private View popupBar;
    private TextView popupTitle, popupBody;
    private String popupSig = "";

    private View buildServicePopup() {
        popup = Ui.hbox(ctx());
        popup.setBackground(Ui.framed(ctx(), 0xF21A1E1D, Ui.LINE, 14));
        popup.setPadding(dp(14), dp(12), dp(8), dp(12));
        popupBar = new View(ctx());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(4), LinearLayout.LayoutParams.MATCH_PARENT);
        bl.setMargins(0, 0, dp(12), 0);
        popup.addView(popupBar, bl);
        android.widget.ImageView ic = Ui.icon(ctx(), com.tacolink.R.drawable.ic_service, Ui.ICON, 26);
        ((LinearLayout.LayoutParams) ic.getLayoutParams()).setMargins(0, 0, dp(12), 0);
        popup.addView(ic);
        LinearLayout txt = Ui.vbox(ctx());
        popupTitle = Ui.number(ctx(), "", 22, Ui.TEXT);
        popupBody = Ui.text(ctx(), "", 14, Ui.MUTED, false);
        txt.addView(popupTitle);
        txt.addView(popupBody);
        popup.addView(txt, Ui.weight(1));
        TextView close = Ui.text(ctx(), "✕", 22, Ui.MUTED, false);
        close.setPadding(dp(14), dp(4), dp(10), dp(4));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                engine().store().put("svc_popup_dismissed", popupSig);   // stays hidden until something new comes due
                popup.setVisibility(View.GONE);
            }
        });
        popup.addView(close);
        txt.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { act.show(3); } });
        popup.setVisibility(View.GONE);
        return popup;
    }

    private void refreshPopup(TruckEngine e) {
        List<MaintenancePlanner.Due> due = MaintenancePlanner.attention(e.maintenance());
        StringBuilder sig = new StringBuilder();
        for (MaintenancePlanner.Due d : due) sig.append(d.item.id).append(':').append(d.status).append(',');
        popupSig = sig.toString();
        if (due.isEmpty() || popupSig.equals(e.store().get("svc_popup_dismissed", ""))) {
            popup.setVisibility(View.GONE);
            return;
        }
        int service = 0;
        for (MaintenancePlanner.Due d : due) if (d.status == MaintenancePlanner.Status.SERVICE) service++;
        MaintenancePlanner.Due top = due.get(0);
        popupBar.setBackground(Ui.rounded(ctx(), service > 0 ? Ui.CRIT : Ui.WATCH, 2));
        popupTitle.setText(service > 0 ? (service == 1 ? "Service due" : service + " services due") : "Service coming up");
        popupBody.setText(top.item.name + " · " + top.summary + (due.size() > 1 ? "  (+" + (due.size() - 1) + " more)" : "") + "  ›");
        popup.setVisibility(View.VISIBLE);
    }

    private LinearLayout.LayoutParams tileParams(float w) {
        LinearLayout.LayoutParams lp = Ui.weight(w);
        lp.setMargins(dp(5), dp(4), dp(5), dp(4));
        return lp;
    }

    private View buildHealthTile() {
        LinearLayout card = Ui.card(ctx());
        card.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout head = Ui.hbox(ctx());
        android.widget.ImageView ic = Ui.icon(ctx(), com.tacolink.R.drawable.ic_shield, Ui.ICON, 20);
        ((LinearLayout.LayoutParams) ic.getLayoutParams()).setMargins(0, 0, dp(10), 0);
        head.addView(ic);
        head.addView(Ui.caps(ctx(), "Overall health", 12, Ui.MUTED));
        card.addView(head);
        LinearLayout line = Ui.hbox(ctx());
        healthDot = new View(ctx());
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(20), dp(20));
        dl.setMargins(0, 0, dp(10), 0);
        line.addView(healthDot, dl);
        healthHead = Ui.number(ctx(), "All Clear", 30, Ui.TEXT);
        healthHead.setSingleLine(true);
        line.addView(healthHead);
        card.addView(line);
        healthSub = Ui.text(ctx(), "", 13, Ui.MUTED, false);
        healthSub.setSingleLine(true);
        card.addView(healthSub);
        card.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { act.show(1); } });
        return card;
    }

    static int color(DashStatus.Level l) {
        switch (l) {
            case DANGER: return Ui.CRIT;
            case CAUTION: return Ui.WATCH;
            case OK: return Ui.OK;
            default: return Ui.MUTED;
        }
    }

    public void refresh() {
        TruckEngine e = engine();
        double cm = e.cameras.nearestAheadMiles;
        if (camBadge != null) {
            if (Double.isNaN(cm) || !e.cameras.enabled) camBadge.setVisibility(View.GONE);
            else {
                camBadge.setVisibility(View.VISIBLE);
                camWhat.setText(e.cameras.nearestIsFlock ? "FLOCK CAMERA AHEAD" : "PLATE CAMERA AHEAD");
                camDist.setText(cm < 0.1 ? Math.round(cm * 5280 / 50) * 50 + " ft" : String.format(java.util.Locale.US, "%.1f mi", cm));
            }
        }
        LiveData d = e.live;
        long now = e.now();
        double rpm = d.get(Sig.RPM, now, 5000);
        boolean running = !Double.isNaN(rpm) && rpm > 400;

        double v = d.get(Sig.VOLTAGE, now, 10000);
        volts.setValue(v, Double.isNaN(v) ? "--" : String.format(Locale.US, "%.1f", v),
                running ? "" : "engine off", color(DashStatus.voltage(v, running)));
        double c = d.get(Sig.ECT, now, 15000);
        coolant.setValue(Units.cToF(c), Double.isNaN(c) ? "--" : Long.toString(Math.round(Units.cToF(c))), "",
                color(DashStatus.coolant(c)));
        double a = d.get(Sig.ATF_PAN, now, 15000);
        atf.setValue(Units.cToF(a), Double.isNaN(a) ? "--" : Long.toString(Math.round(Units.cToF(a))),
                Double.isNaN(a) && !e.atfAvailable ? "waiting for data" : "", color(DashStatus.atf(a)));

        truck.setSpeed(d.get(Sig.SPEED, now, 3000));

        double s1 = d.get(Sig.STFT1, now, 5000), l1 = d.get(Sig.LTFT1, now, 10000);
        double s2 = d.get(Sig.STFT2, now, 5000), l2 = d.get(Sig.LTFT2, now, 10000);
        if (Double.isNaN(l1)) trim.set("--", "");
        else {
            double t1 = nz(s1) + nz(l1), t2 = nz(s2) + nz(l2);
            trim.set(String.format(Locale.US, "%+.0f%% / %+.0f%%", t1, t2), "Long-term: " + Units.pct(l1) + " / " + Units.pct(l2),
                    Math.max(Math.abs(t1), Math.abs(t2)) > 12 ? Ui.WATCH : Ui.TEXT);
        }
        double lvl = d.get(Sig.FUEL_LEVEL, now, 120000), rng = d.get(Sig.RANGE_MILES, now, 120000);
        range.set(Double.isNaN(rng) ? "--" : "~" + Math.round(rng) + " mi",
                Double.isNaN(lvl) ? "Log a full fill-up to start" : "(" + Math.round(lvl) + "% tank" + ("count".equals(e.fuel.levelSource) ? ", est." : "") + ")",
                !Double.isNaN(lvl) && lvl < 12 ? Ui.WATCH : Ui.TEXT);
        double ld = d.get(Sig.LOAD, now, 5000);
        load.set(Double.isNaN(ld) ? "--" : Math.round(ld) + "%", "");

        refreshPopup(e);
        DashStatus.Health h = DashStatus.health(e.health.active());
        int col = h.level == DashStatus.Level.OK ? Ui.OK : color(h.level);
        healthDot.setBackground(Ui.rounded(ctx(), col, 10));
        healthHead.setText(h.count == 0 ? "All Clear" : h.headline);
        healthHead.setTextColor(h.level == DashStatus.Level.OK ? Ui.TEXT : col);
        healthSub.setText(h.count == 0 ? (e.isConnected() ? "No codes, nothing unusual" : "Not connected") : h.detail + "  ›");
    }

    private static double nz(double x) { return Double.isNaN(x) ? 0 : x; }
}
