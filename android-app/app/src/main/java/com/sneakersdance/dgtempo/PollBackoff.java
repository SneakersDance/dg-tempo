package com.sneakersdance.dgtempo;

/**
 * When to ask for the bell's unread count next (docs/groups/app.md, "Polling"): every 30 s while the
 * Groups tab is on screen; after a failed call the wait doubles, up to 10 minutes, and drops back to
 * 30 s after the first answer. A signed-out answer stops polling until the tab is shown again.
 */
final class PollBackoff {
    static final long BASE_MS = 30_000, MAX_MS = 10 * 60_000;

    private final long base, max;
    private int failures = 0;

    PollBackoff() { this(BASE_MS, MAX_MS); }
    PollBackoff(long base, long max) { this.base = base; this.max = max; }

    /** The wait before the next poll after an answer. */
    long success() { failures = 0; return base; }

    /** The wait before the next poll after a failure: base × 2^n, capped at max. */
    long failure() {
        failures = Math.min(failures + 1, 30);
        long d = base;
        for (int i = 0; i < failures && d < max; i++) d *= 2;
        return Math.min(d, max);
    }

    int failures() { return failures; }

    /** Showing the tab again starts fresh. */
    void reset() { failures = 0; }
}
