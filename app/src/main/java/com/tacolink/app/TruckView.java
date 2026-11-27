package com.tacolink.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.tacolink.R;

/**
 * Side view of the truck (facing left) with wheels that roll at the truck's real speed.
 * Up to about 10 mph the wheels turn at their true rate; above that they'd strobe on screen (wagon-wheel effect),
 * so they spin at a capped rate with motion blur that grows with speed. The dirt texture scrolls with the truck, in front of a mountain and pine-forest backdrop.
 */
public class TruckView extends View {
    // Layout of truck_body.png (pixels): wheel centres; the rear wheel is drawn slightly narrower in the art.
    private static final float IMG_W = 1254, IMG_H = 540;
    private static final float FX = 235, FY = 411, RX = 1000, RY = 404, REAR_SQUISH = 112f / 120f;
    private static final float TIRE_DIAMETER_M = 0.834f;       // LT285/75R16 = 32.8 in
    private static final float PX_PER_M = 236f;                // 127.4 in wheelbase = 765 px in the art
    private static final double MAX_TRUE_REVS = 1.5;            // ~10 mph

    private final Bitmap body, wheel, shade, scene, groundStrip;
    // scene_bg.png is 1800x560 with its ground line at y=470; the truck art sits at 0.62x of the scene's scale
    private static final float SCENE_W = 1800, SCENE_H = 560, SCENE_GROUND = 470, SCENE_PER_TRUCK = 1f / 0.62f;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG), fade = new Paint();
    private final RectF oval = new RectF();
    private double speedKmh = 0;
    private float angle = 0, groundOff = 0;
    private long lastNs = 0;

    public TruckView(Context c) {
        super(c);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        body = BitmapFactory.decodeResource(c.getResources(), R.drawable.truck_body, o);
        wheel = BitmapFactory.decodeResource(c.getResources(), R.drawable.truck_wheel, o);
        shade = BitmapFactory.decodeResource(c.getResources(), R.drawable.truck_wheel_shade, o);
        scene = BitmapFactory.decodeResource(c.getResources(), R.drawable.scene_bg, o);
        groundStrip = BitmapFactory.decodeResource(c.getResources(), R.drawable.ground_strip, o);
        shadow.setColor(0xFF000000);
    }

    /** True (tire-corrected) speed in km/h; NaN = unknown/stopped. */
    public void setSpeed(double kmh) {
        double v = Double.isNaN(kmh) ? 0 : Math.max(0, kmh);
        boolean wasStill = speedKmh < 0.3;
        speedKmh = v;
        if (wasStill && v >= 0.3) { lastNs = 0; invalidate(); }
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0 : Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;

        double mps = speedKmh / 3.6;
        double revs = mps / (Math.PI * TIRE_DIAMETER_M);
        double shownRevs = Math.min(revs, MAX_TRUE_REVS);
        float blur = revs > MAX_TRUE_REVS ? (float) Math.min(14, 3 + (revs - MAX_TRUE_REVS) * 2.2) : 0;
        angle -= (float) (shownRevs * 360 * dt);          // counter-clockwise: rolling to the left
        angle %= 360;

        float groundH = 40;
        // 0.88: a touch smaller than the space allows, so the snorkel and cab clear the dial labels above
        float s = 0.88f * Math.min(getWidth() / IMG_W, getHeight() / (IMG_H + groundH));
        float ox = (getWidth() - IMG_W * s) / 2f;
        float oy = getHeight() - (IMG_H + groundH) * s;
        float gy = oy + 531 * s;                            // tire contact line

        // mountains and pines behind, scaled to cover the width, ground line under the tires
        float ss = Math.max(s * SCENE_PER_TRUCK, getWidth() / SCENE_W);
        float sx0 = (getWidth() - SCENE_W * ss) / 2f, sy0 = gy - SCENE_GROUND * ss;
        c.save();
        c.translate(sx0, sy0);
        c.scale(ss, ss);
        bmp.setAlpha(255);
        c.drawBitmap(scene, 0, 0, bmp);
        c.restore();
        // dirt texture scrolling backwards as the truck rolls
        double groundMps = Math.min(mps, MAX_TRUE_REVS * Math.PI * TIRE_DIAMETER_M);
        float gs = ss;
        float tileW = groundStrip.getWidth() * gs;
        groundOff = (float) ((groundOff + groundMps * PX_PER_M * s * dt) % tileW);
        c.save();
        c.clipRect(0, gy - 6 * s, getWidth(), getHeight());
        for (float x = -tileW + groundOff; x < getWidth(); x += tileW) {
            c.save();
            c.translate(x, gy - 6 * s);
            c.scale(gs, gs);
            c.drawBitmap(groundStrip, 0, 0, bmp);
            c.restore();
        }
        c.restore();
        // fade the scene into the page at the top and sides
        fade.setShader(new LinearGradient(0, 0, 0, getHeight() * 0.42f, Ui.BG, Ui.BG & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, getWidth(), getHeight() * 0.42f, fade);
        float fw = getWidth() * 0.09f;
        fade.setShader(new LinearGradient(0, 0, fw, 0, Ui.BG, Ui.BG & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, fw, getHeight(), fade);
        fade.setShader(new LinearGradient(getWidth() - fw, 0, getWidth(), 0, Ui.BG & 0x00FFFFFF, Ui.BG, Shader.TileMode.CLAMP));
        c.drawRect(getWidth() - fw, 0, getWidth(), getHeight(), fade);
        // soft contact shadow
        for (int i = 0; i < 4; i++) {
            shadow.setAlpha(46);
            float g = (4 - i) * 6 * s;
            oval.set(ox + 30 * s - g, gy - 14 * s - g / 3, ox + (IMG_W - 20) * s + g, gy + 12 * s + g / 3);
            c.drawOval(oval, shadow);
        }

        // wheels go behind the body so the fender flares overlap them
        drawWheel(c, ox + FX * s, oy + FY * s, s, 1f, blur);
        drawWheel(c, ox + RX * s, oy + RY * s, s, REAR_SQUISH, blur);
        bmp.setAlpha(255);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        c.drawBitmap(body, 0, 0, bmp);
        c.restore();

        if (speedKmh >= 0.3 && isShown()) postInvalidateOnAnimation();
        else lastNs = 0;
    }

    private void drawWheel(Canvas c, float cx, float cy, float s, float sx, float blur) {
        float hw = wheel.getWidth() / 2f, hh = wheel.getHeight() / 2f;
        c.save();
        c.translate(cx, cy);
        c.scale(s * sx, s);
        int copies = blur > 0 ? 5 : 1;
        for (int i = 0; i < copies; i++) {
            c.save();
            c.rotate(angle + i * blur / copies);
            bmp.setAlpha(i == 0 ? 255 : 110);
            c.drawBitmap(wheel, -hw, -hh, bmp);
            c.restore();
        }
        bmp.setAlpha(255);
        c.drawBitmap(shade, -shade.getWidth() / 2f, -shade.getHeight() / 2f, bmp);   // lighting stays put
        c.restore();
    }
}
