package com.sneakersdance.dgtempo;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Point;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * Swipes up in whatever app is in front (TikTok, RedNote, X...) when the camera sees both hands above the head.
 * Android only lets an accessibility service do that. This one asks for gestures and nothing else.
 */
public final class SwipeService extends AccessibilityService {
    private static volatile SwipeService on;

    static boolean allowed() { return on != null; }

    /** One swipe to the next video. False when the user has not allowed it. */
    static boolean next(android.graphics.Rect miniWindow) {
        SwipeService s = on;
        return s != null && s.swipe(miniWindow);
    }

    /** {x, from y, to y}: clear of the system bars, and not starting on our own mini window, which would be dragged instead of the video. */
    static float[] track(int w, int h, int left, int top, int right, int bottom) {
        int gap = w / 25;
        float[][] tries = {{.45f, .72f, .25f}, {.15f, .72f, .25f}, {.8f, .72f, .25f}, {.45f, .55f, .12f}};
        for (float[] t : tries) {
            float x = t[0] * w, y = t[1] * h;
            if (x < left - gap || x > right + gap || y < top - gap || y > bottom + gap) return new float[]{x, y, t[2] * h};
        }
        return new float[]{.45f * w, .72f * h, .25f * h};
    }

    @SuppressWarnings("deprecation")
    private boolean swipe(android.graphics.Rect r) {
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        if (km != null && km.isKeyguardLocked()) return true;          // nothing to scroll, and the lock screen is not ours to touch
        Point p = new Point();
        getSystemService(WindowManager.class).getDefaultDisplay().getRealSize(p);
        float[] t = r == null ? track(p.x, p.y, -999, -999, -999, -999) : track(p.x, p.y, r.left, r.top, r.right, r.bottom);
        Path path = new Path();
        path.moveTo(t[0], t[1]);
        path.lineTo(t[0], t[2]);
        return dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path, 0, 180)).build(), null, null);
    }

    @Override protected void onServiceConnected() { on = this; }
    @Override public boolean onUnbind(android.content.Intent i) { on = null; return super.onUnbind(i); }
    @Override public void onDestroy() { on = null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
}
