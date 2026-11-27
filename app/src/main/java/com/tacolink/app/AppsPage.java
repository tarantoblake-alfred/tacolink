package com.tacolink.app;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** The app drawer, so TacoLink can be the head unit's home screen. Long-press an app to pin it to the top. */
public class AppsPage extends Page {
    private GridLayout grid;
    private TextView hint;

    public AppsPage(MainActivity a) { super(a); }

    public String title() { return "Apps"; }

    protected View build() {
        LinearLayout root = Ui.vbox(ctx());
        root.setPadding(dp(14), dp(10), dp(14), dp(10));
        hint = Ui.text(ctx(), "Tap to open. Long-press to pin or unpin.", 13, Ui.MUTED, false);
        root.addView(hint);
        grid = new GridLayout(ctx());
        grid.setColumnCount(6);
        ScrollView sv = new ScrollView(ctx());
        sv.addView(grid);
        root.addView(sv, Ui.vweight(1));
        return root;
    }

    @Override
    public void onShown() { fill(); }

    public void refresh() { }

    private void fill() {
        if (grid == null) return;
        grid.removeAllViews();
        PackageManager pm = act.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> all = new ArrayList<ResolveInfo>();
        try { all.addAll(pm.queryIntentActivities(q, 0)); } catch (RuntimeException e) { }
        final List<String> pinned = app.prefs.pinnedApps();
        final PackageManager fpm = pm;
        Collections.sort(all, new Comparator<ResolveInfo>() {
            public int compare(ResolveInfo a, ResolveInfo b) {
                int pa = pinned.indexOf(a.activityInfo.packageName), pb = pinned.indexOf(b.activityInfo.packageName);
                if (pa >= 0 || pb >= 0) return (pa < 0 ? 999 : pa) - (pb < 0 ? 999 : pb);
                return label(fpm, a).compareToIgnoreCase(label(fpm, b));
            }
        });
        int cell = dp(118);
        for (final ResolveInfo ri : all) {
            final String pkg = ri.activityInfo.packageName;
            if (pkg.equals(act.getPackageName())) continue;
            LinearLayout tile = Ui.vbox(ctx());
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(6), dp(10), dp(6), dp(10));
            boolean pin = pinned.contains(pkg);
            tile.setBackground(Ui.framed(ctx(), pin ? Ui.ACCENT_BG : Ui.BG, pin ? Ui.ACCENT_LINE : Ui.LINE, 14));
            ImageView ic = new ImageView(ctx());
            try { Drawable d = ri.loadIcon(pm); ic.setImageDrawable(d); } catch (RuntimeException e) { }
            tile.addView(ic, new LinearLayout.LayoutParams(dp(56), dp(56)));
            TextView name = Ui.text(ctx(), label(pm, ri), 13, Ui.TEXT, false);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            tile.addView(name);
            tile.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Intent i = new Intent(Intent.ACTION_MAIN);
                    i.addCategory(Intent.CATEGORY_LAUNCHER);
                    i.setClassName(pkg, ri.activityInfo.name);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    try { act.startActivity(i); } catch (RuntimeException e) { act.toast("Couldn't open that app."); }
                }
            });
            tile.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    List<String> p = app.prefs.pinnedApps();
                    if (p.contains(pkg)) p.remove(pkg); else p.add(pkg);
                    app.prefs.setPinnedApps(p);
                    fill();
                    return true;
                }
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cell;
            lp.setMargins(dp(6), dp(6), dp(6), dp(6));
            grid.addView(tile, lp);
        }
        hint.setText(all.isEmpty() ? "No apps found." : "Tap to open. Long-press to pin or unpin.");
    }

    private static String label(PackageManager pm, ResolveInfo ri) {
        try { CharSequence s = ri.loadLabel(pm); return s == null ? ri.activityInfo.packageName : s.toString(); }
        catch (RuntimeException e) { return ri.activityInfo.packageName; }
    }
}
