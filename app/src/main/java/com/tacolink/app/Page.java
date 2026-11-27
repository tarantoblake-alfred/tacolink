package com.tacolink.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tacolink.core.engine.TruckEngine;

/** One screen of the app. Pages build their views once and refresh them about twice a second. */
public abstract class Page {
    protected final MainActivity act;
    protected final TacoApp app;
    private View root;

    protected Page(MainActivity act) {
        this.act = act;
        this.app = TacoApp.get(act);
    }

    public abstract String title();
    protected abstract View build();
    public abstract void refresh();

    /** Called when the page becomes visible / is left. */
    public void onShown() {}
    public void onHidden() {}

    public View view() {
        if (root == null) root = build();
        return root;
    }

    protected TruckEngine engine() { return app.engine(); }
    protected Context ctx() { return act; }
    protected int dp(float v) { return Ui.dp(act, v); }

    /** A labeled value tile used on several pages. */
    public static class Tile {
        public final LinearLayout view;
        private final TextView value, sub;

        public Tile(Context c, String label) { this(c, label, 0); }

        public Tile(Context c, String label, int iconRes) {
            view = Ui.card(c);
            view.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout head = Ui.hbox(c);
            if (iconRes != 0) {
                android.widget.ImageView ic = Ui.icon(c, iconRes, Ui.ICON, 20);
                ((LinearLayout.LayoutParams) ic.getLayoutParams()).setMargins(0, 0, Ui.dp(c, 10), 0);
                head.addView(ic);
            }
            head.addView(Ui.caps(c, label, 12, Ui.MUTED));
            view.addView(head);
            value = Ui.number(c, "--", 32, Ui.TEXT);
            value.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 2));
            view.addView(value);
            sub = Ui.text(c, "", 13, Ui.MUTED, false);
            sub.setSingleLine(true);
            view.addView(sub);
        }

        public void set(String v, String s) { set(v, s, Ui.TEXT); }

        public void set(String v, String s, int color) {
            value.setText(v);
            value.setTextColor(color);
            sub.setText(s == null ? "" : s);
        }
    }
}
