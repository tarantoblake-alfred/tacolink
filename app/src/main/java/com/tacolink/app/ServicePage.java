package com.tacolink.app;

import android.app.DatePickerDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.service.MaintenanceItem;
import com.tacolink.core.service.MaintenancePlanner;
import com.tacolink.core.service.ServiceRecord;
import com.tacolink.core.service.TacomaSchedule;
import com.tacolink.core.vehicle.Units;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Maintenance list. Each item moves GOOD (green) → OK (yellow, coming due) → SERVICE (red) as miles and days add up,
 * and goes back to GOOD when it's logged. Due items rise to the top. Work can be logged as done now or done earlier
 * (at a date and/or mileage), and water crossings can be logged with a date.
 */
public class ServicePage extends Page {
    private LinearLayout list;
    private TextView header, waterLine;
    private String signature = "";

    public ServicePage(MainActivity a) { super(a); }

    public String title() { return "Service"; }

    private LinearLayout maintView, modsView, modList;
    private TextView tabMaint, tabMods, modsHeader;
    private boolean showingMods;
    private String modSignature = "";

    protected View build() {
        LinearLayout outer = Ui.vbox(ctx());
        // Tabs: Maintenance | Mods
        LinearLayout tabs = Ui.hbox(ctx());
        tabMaint = tab("Maintenance", false);
        tabMods = tab("Mods", true);
        tabs.addView(tabMaint);
        tabs.addView(space());
        tabs.addView(tabMods);
        outer.addView(tabs, Ui.margins(ctx(), LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 0));
        View rule = new View(ctx());
        rule.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        rl.setMargins(0, dp(6), 0, dp(8));
        outer.addView(rule, rl);
        maintView = buildMaintenance();
        modsView = buildMods();
        outer.addView(maintView, Ui.vweight(1));
        outer.addView(modsView, Ui.vweight(1));
        setTab(false);
        return outer;
    }

    private TextView tab(String text, final boolean mods) {
        TextView t = Ui.caps(ctx(), text, 15, Ui.MUTED);
        t.setPadding(dp(16), dp(8), dp(16), dp(8));
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setTab(mods); } });
        return t;
    }

    private void setTab(boolean mods) {
        showingMods = mods;
        maintView.setVisibility(mods ? View.GONE : View.VISIBLE);
        modsView.setVisibility(mods ? View.VISIBLE : View.GONE);
        tabMaint.setTextColor(mods ? Ui.MUTED : Ui.ACCENT);
        tabMods.setTextColor(mods ? Ui.ACCENT : Ui.MUTED);
        tabMaint.setBackground(mods ? null : Ui.framed(ctx(), Ui.ACCENT_BG, Ui.ACCENT_LINE, 10));
        tabMods.setBackground(mods ? Ui.framed(ctx(), Ui.ACCENT_BG, Ui.ACCENT_LINE, 10) : null);
        signature = ""; modSignature = "";
        refresh();
    }

    // ---------------- Mods tab ----------------

    private LinearLayout buildMods() {
        LinearLayout root = Ui.vbox(ctx());
        LinearLayout top = Ui.hbox(ctx());
        modsHeader = Ui.number(ctx(), "", 26, Ui.TEXT);
        top.addView(modsHeader, Ui.weight(1));
        top.addView(Ui.primary(ctx(), "Add mod", new View.OnClickListener() { public void onClick(View v) { modDialog(null); } }));
        root.addView(top);
        modList = Ui.vbox(ctx());
        ScrollView sv = new ScrollView(ctx());
        sv.addView(modList);
        LinearLayout.LayoutParams lp = Ui.vweight(1);
        lp.setMargins(0, dp(8), 0, 0);
        root.addView(sv, lp);
        return root;
    }

    private List<ServiceRecord> mods() {
        List<ServiceRecord> out = new ArrayList<ServiceRecord>();
        for (ServiceRecord r : engine().store().loadRecords()) if (r.isModification()) out.add(r);
        java.util.Collections.sort(out, new java.util.Comparator<ServiceRecord>() {
            public int compare(ServiceRecord a, ServiceRecord b) { int c = Long.compare(b.epochDay, a.epochDay); return c != 0 ? c : Long.compare(b.id, a.id); }
        });
        return out;
    }

    private void refreshMods() {
        List<ServiceRecord> list = mods();
        StringBuilder sig = new StringBuilder();
        for (ServiceRecord r : list) sig.append(r.id).append(',');
        if (sig.toString().equals(modSignature)) return;
        modSignature = sig.toString();
        modsHeader.setText(list.isEmpty() ? "No mods logged yet" : list.size() + (list.size() == 1 ? " mod logged" : " mods logged"));
        modList.removeAllViews();
        if (list.isEmpty()) {
            modList.addView(Ui.text(ctx(), "Tap Add mod to log an upgrade or install: what you did, the date and the miles.", 16, Ui.MUTED, false));
        }
        for (final ServiceRecord r : list) {
            LinearLayout c = Ui.card(ctx());
            c.setPadding(dp(16), dp(12), dp(16), dp(12));
            c.addView(Ui.text(ctx(), r.description, 18, Ui.TEXT, true));
            c.addView(Ui.text(ctx(), date(r.epochDay) + "  ·  " + Units.miles(r.odometer)
                    + (r.cost > 0 ? String.format(Locale.US, "  ·  $%,.2f", r.cost) : ""), 14, Ui.MUTED, false));
            if (r.notes != null && r.notes.length() > 0) c.addView(Ui.text(ctx(), r.notes, 14, Ui.MUTED, false));
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { modDialog(r); } });
            modList.addView(c, Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 3));
        }
    }

    /** Add a mod (existing == null) or edit/delete one. */
    private void modDialog(final ServiceRecord existing) {
        LinearLayout form = Ui.vbox(ctx());
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        form.addView(label("What did you install or change?"));
        final EditText what = Ui.input(ctx(), "e.g. Installed JBA upper control arms", existing == null ? "" : existing.description, false);
        what.setSingleLine(false);
        what.setMinLines(2);
        form.addView(what);
        form.addView(label("Date"));
        final DateField when = new DateField(existing == null ? engine().today() : existing.epochDay);
        form.addView(when.button);
        form.addView(label("Miles"));
        final EditText odo = Ui.input(ctx(), "Odometer (miles)", Long.toString(Math.round(existing == null ? engine().odometer() : existing.odometer)), true);
        form.addView(odo);
        form.addView(label("Notes (optional)"));
        final EditText notes = Ui.input(ctx(), "Brand, part number, shop...", existing == null ? "" : existing.notes, false);
        form.addView(notes);
        final EditText cost = Ui.input(ctx(), "Cost $ (optional)", existing == null || existing.cost <= 0 ? "" : String.format(Locale.US, "%.2f", existing.cost), true);
        form.addView(cost);
        ScrollView sv = new ScrollView(ctx());
        sv.addView(form);
        android.app.AlertDialog.Builder b = Ui.dialog(act).setTitle(existing == null ? "Add mod" : "Edit mod").setView(sv)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface di, int w) {
                        String text = what.getText().toString().trim();
                        if (text.length() == 0) { act.toast("Type what you installed"); return; }
                        ServiceRecord m = new ServiceRecord(when.epochDay, parse(odo.getText().toString(), engine().odometer()), text, ServiceRecord.MODIFICATION);
                        m.notes = notes.getText().toString().trim();
                        m.cost = parse(cost.getText().toString(), 0);
                        m.shop = "";
                        if (existing != null) engine().deleteService(existing.id);
                        engine().logService(m);
                        modSignature = "";
                        refresh();
                        act.toast(existing == null ? "Mod logged" : "Mod updated");
                    }
                })
                .setNegativeButton("Cancel", null);
        if (existing != null) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface di, int w) {
                    engine().deleteService(existing.id);
                    modSignature = "";
                    refresh();
                    act.toast("Mod deleted");
                }
            });
        }
        b.show();
    }

    // ---------------- Maintenance tab ----------------

    private LinearLayout buildMaintenance() {
        LinearLayout root = Ui.vbox(ctx());
        LinearLayout top = Ui.hbox(ctx());
        LinearLayout info = Ui.vbox(ctx());
        header = Ui.number(ctx(), "", 26, Ui.TEXT);
        info.addView(header);
        waterLine = Ui.text(ctx(), "", 13, Ui.MUTED, false);
        info.addView(waterLine);
        top.addView(info, Ui.weight(1));
        top.addView(Ui.primary(ctx(), "Log service", new View.OnClickListener() { public void onClick(View v) { logDialog(); } }));
        top.addView(space());
        top.addView(Ui.button(ctx(), "Log water crossing", new View.OnClickListener() { public void onClick(View v) { waterDialog(); } }));
        top.addView(space());
        top.addView(Ui.button(ctx(), "History", new View.OnClickListener() { public void onClick(View v) { historyDialog(); } }));
        top.addView(space());
        top.addView(Ui.button(ctx(), "Odometer", new View.OnClickListener() { public void onClick(View v) { act.odometerDialog(); } }));
        root.addView(top);
        list = Ui.vbox(ctx());
        ScrollView sv = new ScrollView(ctx());
        sv.addView(list);
        LinearLayout.LayoutParams lp = Ui.vweight(1);
        lp.setMargins(0, dp(8), 0, 0);
        root.addView(sv, lp);
        return root;
    }

    private View space() {
        View v = new View(ctx());
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        return v;
    }

    public void refresh() {
        if (maintView == null) return;
        if (showingMods) { refreshMods(); return; }
        TruckEngine e = engine();
        double odo = e.odometer();
        List<MaintenancePlanner.Due> plan = e.maintenance();
        StringBuilder sig = new StringBuilder(Long.toString(Math.round(odo / 10)));
        for (MaintenancePlanner.Due d : plan) sig.append(d.item.id).append(d.status).append(d.summary);
        if (sig.toString().equals(signature)) return;
        signature = sig.toString();
        int service = 0, ok = 0;
        for (MaintenancePlanner.Due d : plan) {
            if (d.status == MaintenancePlanner.Status.SERVICE) service++;
            if (d.status == MaintenancePlanner.Status.OK) ok++;
        }
        header.setText(Units.miles(odo) + "  ·  " + (service + ok == 0 ? "everything logged is good"
                : service + " need service, " + ok + " coming up"));
        ServiceRecord w = e.lastWaterCrossing();
        waterLine.setText(w == null ? "No water crossings logged" : "Last water crossing: " + date(w.epochDay)
                + (w.notes != null && w.notes.length() > 0 ? " · " + w.notes : ""));
        list.removeAllViews();
        boolean notLoggedHeader = false;
        for (final MaintenancePlanner.Due d : plan) {
            if (d.status == MaintenancePlanner.Status.NOT_LOGGED && !notLoggedHeader) {
                notLoggedHeader = true;
                TextView h = Ui.caps(ctx(), "Not logged yet: tap an item to record when it was last done", 12, Ui.MUTED);
                h.setPadding(dp(4), dp(14), 0, dp(4));
                list.addView(h);
            }
            list.addView(row(d), Ui.margins(ctx(), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 3));
        }
    }

    private View row(final MaintenancePlanner.Due d) {
        LinearLayout row = Ui.card(ctx());
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout line = Ui.hbox(ctx());
        TextView chip = Ui.chip(ctx(), Ui.label(d.status), Ui.color(d.status));
        chip.setSingleLine(true);
        chip.setGravity(android.view.Gravity.CENTER);
        line.addView(chip, new LinearLayout.LayoutParams(dp(126), LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView name = Ui.text(ctx(), "  " + d.item.name + (d.item.ifEquipped ? " (if equipped)" : ""), 17, Ui.TEXT, false);
        line.addView(name, Ui.weight(1));
        line.addView(Ui.text(ctx(), d.summary, 14, d.status == MaintenancePlanner.Status.SERVICE ? Ui.CRIT : Ui.MUTED, false));
        row.addView(line);
        if (d.status != MaintenancePlanner.Status.NOT_LOGGED) {
            // how much of the interval is used up
            LinearLayout bar = new LinearLayout(ctx());
            bar.setBackground(Ui.rounded(ctx(), 0xFF22272A, 3));
            View fill = new View(ctx());
            fill.setBackground(Ui.rounded(ctx(), Ui.color(d.status), 3));
            float f = (float) Math.max(0.02, Math.min(1, d.used));
            bar.addView(fill, new LinearLayout.LayoutParams(0, dp(4), f));
            View rest = new View(ctx());
            bar.addView(rest, new LinearLayout.LayoutParams(0, dp(4), 1 - f + 0.0001f));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4));
            bp.setMargins(dp(138), dp(8), 0, 0);
            row.addView(bar, bp);
        }
        row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { itemDialog(d); } });
        return row;
    }

    // ---- dialogs ------------------------------------------------------------------------------------------

    private void itemDialog(final MaintenancePlanner.Due d) {
        StringBuilder sb = new StringBuilder();
        sb.append("Every ").append(d.item.intervalText(engine().conditions())).append(", whichever comes first.\n\n");
        if (d.item.spec.length() > 0) sb.append(d.item.spec).append("\n\n");
        if (d.last != null) {
            sb.append("Last done: ").append(date(d.last.epochDay)).append(" at ").append(Units.miles(d.last.odometer));
            if (d.last.notes != null && d.last.notes.length() > 0) sb.append(" (").append(d.last.notes.toLowerCase(Locale.US)).append(")");
            sb.append('\n');
        }
        sb.append(Ui.label(d.status)).append(": ").append(d.summary);
        Ui.dialog(act).setTitle(d.item.name).setMessage(sb.toString())
                .setPositiveButton("Done now", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface di, int w) {
                        ServiceRecord r = new ServiceRecord(engine().today(), engine().odometer(), d.item.name, d.item.id);
                        engine().logService(r);
                        saved(d.item.name + " logged");
                    }
                })
                .setNeutralButton("Done earlier…", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface di, int w) { pastDialog(d.item); }
                })
                .setNegativeButton("Close", null).show();
    }

    /** Log work done in the past at a date and/or a mileage. */
    private void pastDialog(final MaintenanceItem item) {
        LinearLayout form = Ui.vbox(ctx());
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        form.addView(Ui.text(ctx(), "Enter the date, the mileage, or both. If you only know one, TacoLink estimates the other "
                + "at about 12,000 miles a year.", 15, Ui.MUTED, false));
        form.addView(label("Date"));
        final DateField when = new DateField(engine().today());
        form.addView(when.button);
        final CheckBox noDate = new CheckBox(ctx());
        noDate.setText("I don't remember the date");
        noDate.setTextColor(Ui.TEXT);
        form.addView(noDate);
        form.addView(label("Odometer at the time"));
        final EditText odo = Ui.input(ctx(), "Mileage (leave blank if unknown)", "", true);
        form.addView(odo);
        Ui.dialog(act).setTitle(item.name + ": done earlier").setView(form)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface di, int w) {
                        double mi = parse(odo.getText().toString(), Double.NaN);
                        long day = noDate.isChecked() ? Long.MIN_VALUE : when.epochDay;
                        if (!Double.isNaN(mi) && mi > engine().odometer() + 1) { act.toast("That mileage is higher than the odometer"); return; }
                        ServiceRecord r = MaintenancePlanner.pastRecord(item.id, mi, day, engine().odometer(), engine().today());
                        if (r == null) { act.toast("Enter a date or a mileage"); return; }
                        engine().logService(r);
                        saved(item.name + " logged for " + date(r.epochDay) + " at " + Units.miles(r.odometer));
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void waterDialog() {
        LinearLayout form = Ui.vbox(ctx());
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        form.addView(label("Date of the crossing"));
        final DateField when = new DateField(engine().today());
        form.addView(when.button);
        form.addView(label("Notes (optional)"));
        final EditText notes = Ui.input(ctx(), "Where, how deep", "", false);
        form.addView(notes);
        TextView check = Ui.text(ctx(), "Afterwards: " + TacomaSchedule.WATER_CHECK, 14, Ui.MUTED, false);
        check.setPadding(0, dp(12), 0, 0);
        form.addView(check);
        Ui.dialog(act).setTitle("Log water crossing").setView(form)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface di, int w) {
                        engine().logWaterCrossing(when.epochDay, notes.getText().toString().trim());
                        saved("Water crossing logged for " + date(when.epochDay));
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    /** Log several items at once (e.g. a shop visit). */
    private void logDialog() {
        LinearLayout form = Ui.vbox(ctx());
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        form.addView(label("Date"));
        final DateField when = new DateField(engine().today());
        form.addView(when.button);
        form.addView(label("Odometer"));
        final EditText odo = Ui.input(ctx(), "Odometer (miles)", Long.toString(Math.round(engine().odometer())), true);
        form.addView(odo);
        form.addView(label("What was done"));
        final List<CheckBox> boxes = new ArrayList<CheckBox>();
        final List<MaintenanceItem> items = TacomaSchedule.items();
        for (MaintenanceItem it : items) {
            CheckBox cb = new CheckBox(ctx());
            cb.setText(it.name);
            cb.setTextColor(Ui.TEXT);
            boxes.add(cb);
            form.addView(cb);
        }
        form.addView(label("Details"));
        final EditText descr = Ui.input(ctx(), "Parts used, notes", "", false);
        final EditText cost = Ui.input(ctx(), "Cost $ (optional)", "", true);
        final EditText shop = Ui.input(ctx(), "Shop or DIY (optional)", "DIY", false);
        form.addView(descr); form.addView(cost); form.addView(shop);
        ScrollView sv = new ScrollView(ctx());
        sv.addView(form);
        Ui.dialog(act).setTitle("Log service").setView(sv)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface di, int w) {
                        double odoVal = parse(odo.getText().toString(), engine().odometer());
                        ServiceRecord r = new ServiceRecord();
                        r.odometer = odoVal;
                        r.epochDay = when.epochDay;
                        StringBuilder names = new StringBuilder();
                        for (int i = 0; i < boxes.size(); i++) {
                            if (!boxes.get(i).isChecked()) continue;
                            r.itemIds.add(items.get(i).id);
                            if (names.length() > 0) names.append("; ");
                            names.append(items.get(i).name);
                        }
                        String extra = descr.getText().toString().trim();
                        r.description = names.length() == 0 ? extra : extra.length() == 0 ? names.toString() : names + ". " + extra;
                        if (r.description.length() == 0) { act.toast("Tick what was done or add details"); return; }
                        r.cost = parse(cost.getText().toString(), 0);
                        r.shop = shop.getText().toString().trim();
                        engine().logService(r);
                        saved("Saved");
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void historyDialog() {
        final List<ServiceRecord> recs = new ArrayList<ServiceRecord>();
        for (ServiceRecord r : engine().store().loadRecords()) if (!r.isModification()) recs.add(r);   // mods have their own tab
        if (recs.isEmpty()) {
            Ui.dialog(act).setTitle("Service history").setMessage("Nothing logged yet.").setPositiveButton("OK", null).show();
            return;
        }
        java.util.Collections.sort(recs, new java.util.Comparator<ServiceRecord>() {
            public int compare(ServiceRecord a, ServiceRecord b) { int c = Long.compare(b.epochDay, a.epochDay); return c != 0 ? c : Long.compare(b.id, a.id); }
        });
        String[] lines = new String[recs.size()];
        double total = 0;
        for (int i = 0; i < recs.size(); i++) {
            ServiceRecord r = recs.get(i);
            total += r.cost;
            lines[i] = date(r.epochDay) + " · " + Units.miles(r.odometer) + "\n" + r.description
                    + (r.cost > 0 ? String.format(Locale.US, " · $%.2f", r.cost) : "")
                    + (r.notes != null && r.notes.length() > 0 ? "\n" + r.notes : "");
        }
        Ui.dialog(act).setTitle(String.format(Locale.US, "Service history (%d entries, $%,.0f logged)", recs.size(), total))
                .setItems(lines, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface di, int which) {
                        final ServiceRecord r = recs.get(which);
                        Ui.dialog(act).setTitle("Delete this entry?").setMessage(r.description)
                                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface d2, int w) { engine().deleteService(r.id); saved("Deleted"); }
                                }).setNegativeButton("Keep", null).show();
                    }
                })
                .setPositiveButton("Close", null).show();
    }

    private void saved(String msg) {
        signature = "";
        refresh();
        act.toast(msg);
    }

    private TextView label(String s) {
        TextView t = Ui.caps(ctx(), s, 12, Ui.ACCENT);
        t.setPadding(0, dp(12), 0, dp(2));
        return t;
    }

    /** A button that shows a date and opens a date picker; defaults to the given day. */
    private class DateField {
        long epochDay;
        final Button button;

        DateField(long day) {
            epochDay = day;
            button = Ui.button(ctx(), date(day), new View.OnClickListener() {
                public void onClick(View v) {
                    Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
                    c.setTimeInMillis(epochDay * 86400000L);
                    DatePickerDialog dp = new DatePickerDialog(act, Ui.DIALOG_THEME, new DatePickerDialog.OnDateSetListener() {
                        public void onDateSet(DatePicker p, int y, int m, int d) {
                            Calendar k = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
                            k.clear();
                            k.set(y, m, d);
                            long picked = k.getTimeInMillis() / 86400000L;
                            if (picked > engine().today()) { act.toast("That date is in the future"); return; }
                            epochDay = picked;
                            button.setText(date(epochDay));
                        }
                    }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
                    dp.show();
                }
            });
        }
    }

    static String date(long epochDay) {
        SimpleDateFormat f = new SimpleDateFormat("MMM d, yyyy", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(epochDay * 86400000L));
    }

    static long today() {
        long now = System.currentTimeMillis();
        return (now + TimeZone.getDefault().getOffset(now)) / 86400000L;
    }

    static double parse(String s, double def) {
        try { return Double.parseDouble(s.replace(",", "").trim()); } catch (Exception e) { return def; }
    }
}
