package com.sneakersdance.dgtempo;

/**
 * Double-tap versus single tap on a video or a moment's media (website docs/social/engagement.md). A
 * tap waits TIMEOUT_MS: a second tap close by in that time is a double tap (like, heart burst) and the
 * first tap's own job is dropped; otherwise the single tap is due and does its usual job (show the
 * player's controls, open the picture). Taps that keep coming fast after a double tap are more double
 * taps (more hearts; liking twice changes nothing). Pure Java, no Android (DoubleTapTest).
 */
final class DoubleTap {
    static final long TIMEOUT_MS = 250;

    enum Result { SINGLE_PENDING, DOUBLE }

    private final float slopPx;
    private long lastAt = Long.MIN_VALUE / 2;
    private float lastX, lastY;
    private boolean pending;

    /** `slopPx`: how far apart two taps may land and still be one double tap. */
    DoubleTap(float slopPx) { this.slopPx = slopPx; }

    /** A finished tap (finger down and up without moving) at time `t` (ms) and position x, y. */
    Result tap(long t, float x, float y) {
        boolean near = Math.abs(x - lastX) <= slopPx && Math.abs(y - lastY) <= slopPx;
        boolean quick = t - lastAt <= TIMEOUT_MS;
        lastAt = t; lastX = x; lastY = y;
        if (quick && near) { pending = false; return Result.DOUBLE; }
        pending = true;
        return Result.SINGLE_PENDING;
    }

    /** True once, when the waiting single tap's time has come (call it TIMEOUT_MS after the tap). */
    boolean singleDue(long now) {
        if (!pending || now - lastAt < TIMEOUT_MS) return false;
        pending = false;
        return true;
    }

    boolean pending() { return pending; }

    /** The finger moved on (a swipe, the page changed): nothing is waiting any more. */
    void cancel() { pending = false; lastAt = Long.MIN_VALUE / 2; }
}
