package com.sneakersdance.dgtempo;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * A moment's media with double-tap to like (DoubleTap): a double tap calls `onDouble` with where the
 * finger was, and the pictures' own taps (open the viewer, play the video) happen only once the
 * double-tap time has passed without a second tap. Scrolling and long-presses reach the children
 * as before.
 */
final class TapLayout extends FrameLayout {
    interface OnDouble { void at(float x, float y); }

    private final DoubleTap taps;
    private final int slop;
    OnDouble onDouble;
    private float downX, downY;
    private long downAt;
    private boolean still;

    TapLayout(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        taps = new DoubleTap(48 * c.getResources().getDisplayMetrics().density);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return track(e); }

    @Override public boolean onTouchEvent(MotionEvent e) { track(e); return true; }

    private boolean track(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); downAt = e.getEventTime(); still = true;
                return false;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop) { still = false; taps.cancel(); }
                return false;
            case MotionEvent.ACTION_CANCEL:
                still = false;
                return false;
            case MotionEvent.ACTION_UP:
                if (!still || e.getEventTime() - downAt > ViewConfiguration.getLongPressTimeout()) return false;
                still = false;
                float x = e.getX(), y = e.getY();
                if (taps.tap(e.getEventTime(), x, y) == DoubleTap.Result.DOUBLE) {
                    if (onDouble != null) onDouble.at(x, y);
                } else {
                    postDelayed(() -> { if (taps.singleDue(SystemClock.uptimeMillis())) clickAt(this, x, y); }, DoubleTap.TIMEOUT_MS + 10);
                }
                return true;            // the child's own click is held back (it gets a cancel)
            default:
                return false;
        }
    }

    /** The innermost clickable view under (x, y) gets the click. */
    private static boolean clickAt(ViewGroup g, float x, float y) {
        for (int i = g.getChildCount() - 1; i >= 0; i--) {
            View c = g.getChildAt(i);
            if (c.getVisibility() != VISIBLE) continue;
            float cx = x - c.getLeft() + g.getScrollX(), cy = y - c.getTop() + g.getScrollY();
            if (cx < 0 || cy < 0 || cx >= c.getWidth() || cy >= c.getHeight()) continue;
            if (c instanceof ViewGroup && clickAt((ViewGroup) c, cx, cy)) return true;
            if (c.isClickable()) { c.performClick(); return true; }
        }
        return false;
    }
}
