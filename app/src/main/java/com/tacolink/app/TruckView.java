package com.tacolink.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.tacolink.R;

/**
 * Side view of the truck (facing left) with wheels that roll at the truck's real speed.
 * Two looks (open bed / bed cap on), each with a lights-off and a lights-on picture; the lit picture fades in
 * when the headlights come on. The art is used exactly as drawn: each whole tire and rim (a disk around the hub)
 * turns, with only the outermost edge of the tread staying put, so at rest the picture is untouched. The turning
 * disk always comes from the lights-off picture; on the lit picture the rock-light glow on the tires is laid back
 * over it as a still layer, so the light doesn't spin with the tread.
 * Up to about 10 mph the wheels turn at their true rate; above that they'd strobe on screen (wagon-wheel effect),
 * so they spin at a capped rate with motion blur that grows with speed.
 */
public class TruckView extends View {
    public static final String OPEN = "open", CAP = "cap";

    // All four pictures are 1280x534 with the tires touching the ground at y=528.
    private static final float IMG_W = 1280, IMG_H = 534, GROUND_Y = 528;
    private static final float DISK_R = 108;                   // turning part: the tire and rim, almost to the tread edge
    private static final float TIRE_DIAMETER_M = 0.834f;       // LT285/75R16 = 32.8 in
    private static final float PX_PER_M = 241f;                // 127.4 in wheelbase = 780 px in the art
    private static final double MAX_TRUE_REVS = 1.5;            // ~10 mph
    // Hub centres (front x, y, rear x, y) measured from the rim rivets of each picture.
    private static final float[] HUB_OPEN = {240.2f, 412.6f, 1020.2f, 412.7f};
    private static final float[] HUB_OPEN_LIT = {242.6f, 413.2f, 1022.4f, 413.4f};
    private static final float[] HUB_CAP = {239.7f, 412.7f, 1019.8f, 412.6f};
    private static final float[] HUB_CAP_LIT = {240.3f, 412.6f, 1019.9f, 412.8f};

    // scene_bg.png is 1800x560 with its ground line at y=470; the truck art sits at 0.62x of the scene's scale
    private static final float SCENE_W = 1800, SCENE_GROUND = 470, SCENE_PER_TRUCK = 1f / 0.62f;

    private final Context ctx;
    private final Bitmap scene, groundStrip;
    private String look = "";
    private Bitmap body, bodyLit, glow;
    private final Bitmap[] disks = new Bitmap[2];
    private final Paint add = new Paint(Paint.FILTER_BITMAP_FLAG);
    private float[] hub = HUB_OPEN, hubLit = HUB_OPEN_LIT;
    private boolean lightsOn;
    private float litMix = 0;                                  // 0 = lights off picture, 1 = lit picture

    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG), fade = new Paint();
    private final RectF oval = new RectF();
    private double speedKmh = 0;
    private float angle = 0, groundOff = 0;
    private long lastNs = 0;

    public TruckView(Context c) {
        super(c);
        ctx = c;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        scene = BitmapFactory.decodeResource(c.getResources(), R.drawable.scene_bg, o);
        groundStrip = BitmapFactory.decodeResource(c.getResources(), R.drawable.ground_strip, o);
        shadow.setColor(0xFF000000);
        setLook(OPEN);
    }

    /** "open" or "cap". Loads that look's two pictures. */
    public void setLook(String l) {
        String want = CAP.equals(l) ? CAP : OPEN;
        if (want.equals(look)) return;
        look = want;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        boolean cap = CAP.equals(look);
        Bitmap b = BitmapFactory.decodeResource(ctx.getResources(), cap ? R.drawable.truck_cap : R.drawable.truck_open, o);
        Bitmap bl = BitmapFactory.decodeResource(ctx.getResources(), cap ? R.drawable.truck_cap_lit : R.drawable.truck_open_lit, o);
        Bitmap gl = BitmapFactory.decodeResource(ctx.getResources(), cap ? R.drawable.truck_cap_glow : R.drawable.truck_open_glow, o);
        hub = cap ? HUB_CAP : HUB_OPEN;
        hubLit = cap ? HUB_CAP_LIT : HUB_OPEN_LIT;
        for (int i = 0; i < 2; i++) disks[i] = disk(b, hub[i * 2], hub[i * 2 + 1]);
        body = b;
        bodyLit = bl;
        glow = gl;
        invalidate();
    }

    /** Headlights on: the lit picture fades in. */
    public void setLights(boolean on) {
        if (on == lightsOn) return;
        lightsOn = on;
        lastNs = 0;
        invalidate();
    }

    /** True (tire-corrected) speed in km/h; NaN = unknown/stopped. */
    public void setSpeed(double kmh) {
        double v = Double.isNaN(kmh) ? 0 : Math.max(0, kmh);
        boolean wasStill = speedKmh < 0.3;
        speedKmh = v;
        if (wasStill && v >= 0.3) { lastNs = 0; invalidate(); }
    }

    /** Copies the round rim area around a hub, with a soft edge, so it can be turned in place. */
    private static Bitmap disk(Bitmap src, float hx, float hy) {
        int size = (int) (DISK_R * 2) + 4;
        float mid = size / 2f;
        Bitmap d = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(d);
        c.drawBitmap(src, mid - hx, mid - hy, null);
        Paint m = new Paint(Paint.ANTI_ALIAS_FLAG);
        m.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        m.setShader(new RadialGradient(mid, mid, DISK_R, new int[]{0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, (DISK_R - 6f) / DISK_R, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, size, size, m);
        return d;
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0 : Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;

        float target = lightsOn ? 1f : 0f;
        if (litMix != target) {
            float step = dt > 0 ? dt / 0.45f : 0.04f;              // ~half-second cross-fade
            litMix = target > litMix ? Math.min(target, litMix + step) : Math.max(target, litMix - step);
        }

        double mps = speedKmh / 3.6;
        double revs = mps / (Math.PI * TIRE_DIAMETER_M);
        double shownRevs = Math.min(revs, MAX_TRUE_REVS);
        float blur = revs > MAX_TRUE_REVS ? (float) Math.min(14, 3 + (revs - MAX_TRUE_REVS) * 2.2) : 0;
        angle -= (float) (shownRevs * 360 * dt);          // counter-clockwise: rolling to the left
        angle %= 360;

        float groundH = 40;
        // a touch smaller than the space allows, so the snorkel and cab clear the dial labels above
        float s = 0.82f * Math.min(getWidth() / IMG_W, getHeight() / (IMG_H + groundH));
        float ox = (getWidth() - IMG_W * s) / 2f;
        float oy = getHeight() - (IMG_H + groundH) * s;
        float gy = oy + GROUND_Y * s;                       // tire contact line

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
        float tileW = groundStrip.getWidth() * ss;
        groundOff = (float) ((groundOff + groundMps * PX_PER_M * s * dt) % tileW);
        c.save();
        c.clipRect(0, gy - 6 * s, getWidth(), getHeight());
        for (float x = -tileW + groundOff; x < getWidth(); x += tileW) {
            c.save();
            c.translate(x, gy - 6 * s);
            c.scale(ss, ss);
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

        // the truck: lights-off picture, the lit one faded over it, then each picture's turning wheel disks
        if (litMix < 1f) drawTruck(c, body, null, hub, ox, oy, s, blur, 255);
        if (litMix > 0f) drawTruck(c, bodyLit, glow, hubLit, ox, oy, s, blur, Math.round(litMix * 255));
        bmp.setAlpha(255);

        boolean fading = litMix != target;
        if ((speedKmh >= 0.3 || fading) && isShown()) postInvalidateOnAnimation();
        else lastNs = 0;
    }

    private void drawTruck(Canvas c, Bitmap b, Bitmap glowLayer, float[] h, float ox, float oy, float s, float blur, int alpha) {
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        bmp.setAlpha(alpha);
        c.drawBitmap(b, 0, 0, bmp);
        for (int i = 0; i < 2; i++) {
            Bitmap d = disks[i];
            float hw = d.getWidth() / 2f;
            int copies = blur > 0 ? 5 : 1;
            for (int k = 0; k < copies; k++) {
                c.save();
                c.translate(h[i * 2], h[i * 2 + 1]);
                c.rotate(angle + k * blur / copies);
                bmp.setAlpha(k == 0 ? alpha : alpha * 110 / 255);
                c.drawBitmap(d, -hw, -hw, bmp);
                c.restore();
            }
        }
        if (glowLayer != null) {                            // rock-light glow on the tires, added back on top
            add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            add.setAlpha(alpha);
            c.drawBitmap(glowLayer, 0, 0, add);
        }
        c.restore();
    }
}
