package com.sneakersdance.dgtempo;

/**
 * When an open conversation asks for new messages next (docs/groups/messages.md, "Live updates"):
 * every 4 s while it is on screen, every 15 s while the app or tab is in the background, and not at
 * all after 10 minutes in the background. After failed calls the wait doubles, up to 2 minutes.
 */
final class MessagePoll {
    static final long FOREGROUND_MS = 4_000, BACKGROUND_MS = 15_000, BACKGROUND_STOP_MS = 10 * 60_000, MAX_MS = 2 * 60_000;
    static final long STOP = -1;

    private MessagePoll() {}

    /**
     * The wait before the next poll, or STOP.
     * @param backgroundSince when the conversation left the screen (ms, same clock as now); ignored in the foreground
     * @param failures failed calls in a row
     */
    static long next(boolean foreground, long backgroundSince, long now, int failures) {
        if (!foreground && now - backgroundSince >= BACKGROUND_STOP_MS) return STOP;
        long d = foreground ? FOREGROUND_MS : BACKGROUND_MS;
        for (int i = 0; i < failures && d < MAX_MS; i++) d *= 2;
        return Math.min(d, MAX_MS);
    }
}
