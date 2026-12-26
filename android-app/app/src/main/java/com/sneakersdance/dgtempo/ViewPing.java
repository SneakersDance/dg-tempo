package com.sneakersdance.dgtempo;

/**
 * When to send a view (website docs/social/README.md): a shared video after 3 s of playback on the
 * page the feed settled on, a moment after it was at least half on screen for 1 s. Fed by a ticker
 * with whether the condition holds now; `due` is true exactly once per visit. `continuous`: the time
 * must be in one stretch (a moment scrolled away starts again); otherwise it adds up (a paused video
 * keeps what it played). The server decides whether the view counts. Pure Java (ViewPingTest).
 */
final class ViewPing {
    static final long VIDEO_MS = 3000, MOMENT_MS = 1000;

    private final long needMs;
    private final boolean continuous;
    private long total, since = -1;
    private boolean sent;

    ViewPing(long needMs, boolean continuous) { this.needMs = needMs; this.continuous = continuous; }

    static ViewPing video() { return new ViewPing(VIDEO_MS, false); }
    static ViewPing moment() { return new ViewPing(MOMENT_MS, true); }

    /** Whether it holds at `now` (ms). True once, when the view should be sent. */
    boolean update(boolean holds, long now) {
        if (sent) return false;
        if (!holds) {
            if (since >= 0 && !continuous) total += now - since;
            if (continuous) total = 0;
            since = -1;
            return false;
        }
        if (since < 0) { since = now; return false; }
        if (total + (now - since) >= needMs) { sent = true; return true; }
        return false;
    }

    boolean sent() { return sent; }

    /** A new visit (the page was left and settled on again). */
    void reset() { total = 0; since = -1; sent = false; }
}
