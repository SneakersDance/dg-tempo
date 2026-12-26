package com.sneakersdance.dgtempo;

import java.util.ArrayList;
import java.util.List;

/**
 * When the app sends the phone's location (website docs/social/location.md, "Sending locations"):
 * only while "Share my location" is on, the permission is granted and the app is in the foreground;
 * when the app comes to the foreground, when Nearby opens, and every 10 minutes while it stays open.
 * Nothing in the background, ever. Also which providers to ask (network first, GPS only with the fine
 * permission). Pure Java, no Android (LocationPingTest).
 */
final class LocationPing {
    private LocationPing() {}

    static final long EVERY_MS = 10 * 60_000;
    /** Coming back to the app or opening Nearby twice within this sends once. */
    static final long MIN_GAP_MS = 60_000;
    /** A timer firing a little early still counts as "10 minutes". */
    static final long SLACK_MS = 5_000;
    /** A last known position younger than this is good enough (no new fix). */
    static final long FRESH_FIX_MS = 2 * 60_000;

    enum Reason { FOREGROUND, NEARBY, TIMER }

    /** What the member allowed: nothing, approximate only, or precise. */
    enum Permission { NONE, COARSE, FINE }

    static boolean shouldSend(Reason r, boolean sharing, Permission p, boolean foreground, long lastSentAt, long now) {
        if (!sharing || p == Permission.NONE || !foreground) return false;
        long since = lastSentAt <= 0 ? Long.MAX_VALUE : now - lastSentAt;
        if (r == Reason.TIMER) return since >= EVERY_MS - SLACK_MS;
        return since >= MIN_GAP_MS;
    }

    /** How long until the next timer ping is due (0: now). */
    static long nextDelay(long lastSentAt, long now) {
        if (lastSentAt <= 0) return 0;
        return Math.max(0, lastSentAt + EVERY_MS - now);
    }

    /** Providers to ask, in order: "network" first, "gps" when precise location is allowed; only those switched on. */
    static List<String> providers(Permission p, boolean networkOn, boolean gpsOn) {
        List<String> out = new ArrayList<>();
        if (p == Permission.NONE) return out;
        if (networkOn) out.add("network");
        if (p == Permission.FINE && gpsOn) out.add("gps");
        return out;
    }

    static Permission permission(boolean coarse, boolean fine) {
        return fine ? Permission.FINE : coarse ? Permission.COARSE : Permission.NONE;
    }

    /** Whether a last known fix taken at `fixAt` (wall clock ms) can be sent instead of asking for a new one. */
    static boolean freshEnough(long fixAt, long now) { return fixAt > 0 && now - fixAt >= 0 && now - fixAt <= FRESH_FIX_MS; }
}
