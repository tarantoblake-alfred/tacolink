package com.tacolink.app;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/**
 * Page container that turns a deliberate left/right swipe into a page change.
 * Taps, vertical scrolling and short or diagonal drags (like a bump on the road) are ignored.
 */
public class SwipeFrame extends FrameLayout {
    public interface Listener { void onSwipe(int direction); }   // +1 = next page, -1 = previous

    private final Listener listener;
    private final float slop, minTravel;
    private float downX, downY;
    private boolean dragging, tracking;

    public SwipeFrame(Context c, Listener l) {
        super(c);
        listener = l;
        slop = Ui.dp(c, 28);
        minTravel = Ui.dp(c, 140);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX(); downY = ev.getY(); dragging = false; tracking = true;
                return false;
            case MotionEvent.ACTION_MOVE:
                if (tracking && !dragging && isHorizontal(ev)) { dragging = true; return true; }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX(); downY = ev.getY(); dragging = false; tracking = true;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && isHorizontal(ev)) dragging = true;
                if (dragging) follow(ev.getX() - downX);
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    float dx = ev.getX() - downX, dy = ev.getY() - downY;
                    boolean far = Math.abs(dx) >= Math.max(minTravel, getWidth() * 0.18f) && Math.abs(dx) > 2 * Math.abs(dy);
                    settle();
                    if (far && listener != null) listener.onSwipe(dx < 0 ? 1 : -1);
                }
                dragging = false; tracking = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) settle();
                dragging = false; tracking = false;
                return true;
            default:
                return true;
        }
    }

    private boolean isHorizontal(MotionEvent ev) {
        float dx = Math.abs(ev.getX() - downX), dy = Math.abs(ev.getY() - downY);
        return dx > slop && dx > 2.2f * dy;
    }

    /** Page follows the finger a little so the swipe feels connected. */
    private void follow(float dx) {
        if (getChildCount() == 0) return;
        getChildAt(0).setTranslationX(dx * 0.35f);
        getChildAt(0).setAlpha(1f - Math.min(0.35f, Math.abs(dx) / Math.max(1, getWidth())));
    }

    private void settle() {
        if (getChildCount() == 0) return;
        getChildAt(0).animate().translationX(0).alpha(1f).setDuration(140).start();
    }

    /** Slide the newly shown page in from the side it came from. */
    public void slideIn(int direction) {
        if (getChildCount() == 0 || direction == 0) return;
        android.view.View v = getChildAt(0);
        v.setTranslationX(direction * getWidth() * 0.25f);
        v.setAlpha(0.4f);
        v.animate().translationX(0).alpha(1f).setDuration(180).start();
    }
}
