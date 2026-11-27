package com.tacolink.app;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tacolink.core.analysis.Finding;
import com.tacolink.core.service.MaintenancePlanner;

/**
 * Small helpers for building the (code-only) UI. Look: dark "backcountry" dash, warm cream text, olive accents,
 * bold italic serif numbers (Crimson Pro) and tracked uppercase labels (Barlow).
 */
public final class Ui {
    private Ui() {}

    public static final int BG = 0xFF141717;          // page
    public static final int RAIL = 0xFF111414;        // navigation rail
    public static final int CARD = 0xFF171B1B;        // card fill
    public static final int CARD_HI = 0xFF1E2323;     // buttons, pressed areas
    public static final int LINE = 0xFF2C312F;        // hairline borders
    public static final int TEXT = 0xFFEFE8DA;        // warm cream
    public static final int MUTED = 0xFF9A9384;       // warm grey labels
    public static final int DIM = 0xFF6B675E;
    public static final int ACCENT = 0xFF94A65B;      // olive
    public static final int ACCENT_BG = 0xFF33361F;   // active nav / primary button
    public static final int ACCENT_LINE = 0xFF5F6340;
    public static final int ICON = 0xFFB3AE8A;        // sage-tan icons
    public static final int OK = 0xFF8FB45E;
    public static final int WATCH = 0xFFD9A441;
    public static final int WARN = 0xFFD9803F;
    public static final int CRIT = 0xFFD2544A;
    public static final int INFO = 0xFF86A9B5;

    private static Typeface serif, label, body;

    /** Load the bundled fonts once (call from TacoApp.onCreate). */
    public static void init(Context c) {
        try {
            serif = c.getResources().getFont(com.tacolink.R.font.crimson_bold_italic);
            label = c.getResources().getFont(com.tacolink.R.font.barlow_medium);
            body = c.getResources().getFont(com.tacolink.R.font.barlow_regular);
        } catch (RuntimeException e) {
            serif = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC);
            label = Typeface.DEFAULT_BOLD;
            body = Typeface.DEFAULT;
        }
    }

    public static Typeface serif() { return serif != null ? serif : Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC); }
    public static Typeface labelFont() { return label != null ? label : Typeface.DEFAULT_BOLD; }
    public static Typeface bodyFont() { return body != null ? body : Typeface.DEFAULT; }

    /** Big italic serif number or heading. */
    public static TextView number(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(serif());
        t.setIncludeFontPadding(false);
        return t;
    }

    /** Small tracked uppercase label, like "FUEL RANGE". */
    public static TextView caps(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s.toUpperCase(java.util.Locale.US));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(labelFont());
        t.setLetterSpacing(0.16f);
        return t;
    }

    /** A tinted line icon from res/drawable. */
    public static android.widget.ImageView icon(Context c, int res, int color, float sizeDp) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    /** Rounded fill with a hairline border. */
    public static GradientDrawable framed(Context c, int fill, int border, float radiusDp) {
        GradientDrawable g = rounded(c, fill, radiusDp);
        g.setStroke(Math.max(1, dp(c, 1)), border);
        return g;
    }

    /** Dark dialog theme, so dialogs match the app regardless of the head unit's system theme. */
    public static final int DIALOG_THEME = android.R.style.Theme_Material_Dialog_Alert;

    public static android.app.AlertDialog.Builder dialog(Context c) {
        return new android.app.AlertDialog.Builder(c, DIALOG_THEME);
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        // Headings (bold, 20sp+) use the italic serif; other bold text the label face.
        t.setTypeface(bold ? (sp >= 20 ? serif() : labelFont()) : bodyFont());
        return t;
    }

    public static Button button(Context c, String label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(true);
        b.setLetterSpacing(0.12f);
        b.setTypeface(labelFont());
        b.setTextColor(TEXT);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setBackground(framed(c, CARD_HI, LINE, 10));
        b.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        b.setMinHeight(dp(c, 52));
        b.setOnClickListener(l);
        return b;
    }

    public static Button primary(Context c, String label, View.OnClickListener l) {
        Button b = button(c, label, l);
        b.setBackground(framed(c, ACCENT_BG, ACCENT_LINE, 10));
        b.setTextColor(TEXT);
        return b;
    }

    public static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = vbox(c);
        l.setBackground(framed(c, CARD, LINE, 14));
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        return l;
    }

    public static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w);
    }

    public static LinearLayout.LayoutParams vweight(float w) {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, w);
    }

    public static LinearLayout.LayoutParams margins(Context c, int w, int h, float m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        int px = dp(c, m);
        lp.setMargins(px, px, px, px);
        return lp;
    }

    public static EditText input(Context c, String hint, String value, boolean number) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setText(value);
        e.setTextColor(TEXT);
        e.setHintTextColor(DIM);
        e.setTypeface(bodyFont());
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setSingleLine(true);
        if (number) e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return e;
    }

    public static int color(Finding.Severity s) {
        switch (s) {
            case CRITICAL: return CRIT;
            case WARNING: return WARN;
            case WATCH: return WATCH;
            default: return INFO;
        }
    }

    public static int color(MaintenancePlanner.Status s) {
        switch (s) {
            case SERVICE: return CRIT;
            case OK: return WATCH;
            case GOOD: return OK;
            default: return MUTED;
        }
    }

    public static String label(MaintenancePlanner.Status s) {
        switch (s) {
            case SERVICE: return "SERVICE";
            case OK: return "OK";
            case GOOD: return "GOOD";
            default: return "NOT LOGGED";
        }
    }

    public static TextView chip(Context c, String s, int color) {
        TextView t = caps(c, s, 11, color);
        t.setBackground(framed(c, (color & 0x00FFFFFF) | 0x22000000, color, 8));
        t.setPadding(dp(c, 8), dp(c, 3), dp(c, 8), dp(c, 3));
        return t;
    }
}
