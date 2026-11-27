package com.tacolink.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * Arc gauge in the dash style: thin olive arc on a dark track, a line icon, the value in bold italic serif,
 * the unit and name in tracked capitals. The arc (and the number) turn yellow, then red, when out of range.
 */
public class GaugeView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG),
            big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG), name = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private String label = "", unit = "", valueText = "--", sub = "";
    private int forced = 0;
    private Drawable icon;
    private double min = 0, max = 100, value = Double.NaN, caution = Double.NaN, danger = Double.NaN;

    public GaugeView(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(0xFF202427);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        big.setColor(Ui.TEXT);
        big.setTypeface(Ui.serif());
        big.setTextAlign(Paint.Align.CENTER);
        small.setColor(Ui.MUTED);
        small.setTypeface(Ui.labelFont());
        small.setLetterSpacing(0.18f);
        small.setTextAlign(Paint.Align.CENTER);
        name.setColor(Ui.TEXT);
        name.setTypeface(Ui.labelFont());
        name.setLetterSpacing(0.28f);
        name.setTextAlign(Paint.Align.CENTER);
    }

    public GaugeView setup(String label, String unit, double min, double max, double caution, double danger) {
        this.label = label.toUpperCase(java.util.Locale.US);
        this.unit = unit.toUpperCase(java.util.Locale.US);
        this.min = min; this.max = max; this.caution = caution; this.danger = danger;
        return this;
    }

    public GaugeView icon(int res) {
        icon = getContext().getDrawable(res);
        if (icon != null) icon.setTint(Ui.ICON);
        return this;
    }

    /** Value with an explicit colour for the arc (and the number, when yellow or red). */
    public void setValue(double v, String text, String sub, int color) {
        this.forced = color;
        setValue(v, text, sub);
    }

    public void setValue(double v, String text, String sub) {
        this.value = v;
        this.valueText = text;
        this.sub = sub == null ? "" : sub;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h * 0.98f);   // keeps the label inside the view
        float stroke = size * 0.045f;
        track.setStrokeWidth(stroke);
        arc.setStrokeWidth(stroke);
        float r = size / 2 - stroke * 1.5f;
        float cx = w / 2, cy = h * 0.5f;
        box.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(box, 135, 270, false, track);
        int col = Ui.ACCENT;
        if (!Double.isNaN(value)) {
            double f = Math.max(0.004, Math.min(1, (value - min) / (max - min)));
            if (forced != 0 && forced != Ui.OK) col = forced;
            else if (!Double.isNaN(danger) && value >= danger) col = Ui.CRIT;
            else if (!Double.isNaN(caution) && value >= caution) col = Ui.WATCH;
            arc.setColor(col);
            c.drawArc(box, 135, (float) (270 * f), false, arc);
        }
        if (icon != null) {
            int is = Math.round(size * 0.11f);
            int ix = Math.round(cx - is / 2f), iy = Math.round(cy - size * 0.30f);
            icon.setBounds(ix, iy, ix + is, iy + is);
            icon.setTint(col == Ui.CRIT || col == Ui.WATCH ? col : Ui.ICON);
            icon.draw(c);
        }
        big.setColor(col == Ui.CRIT || col == Ui.WATCH ? col : Ui.TEXT);
        big.setTextSize(size * 0.26f);
        c.drawText(valueText, cx, cy + size * 0.07f, big);
        small.setTextSize(size * 0.062f);
        small.setColor(Ui.MUTED);
        c.drawText(sub.length() > 0 ? sub.toUpperCase(java.util.Locale.US) : unit, cx, cy + size * 0.18f, small);
        name.setTextSize(size * 0.075f);
        c.drawText(label, cx, cy + r + stroke * 0.6f, name);
    }
}
