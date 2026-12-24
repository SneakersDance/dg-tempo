package com.sneakersdance.dgtempo;

import org.json.JSONObject;

import java.util.List;

/**
 * Moving between videos on the Watch screen, a full-screen page per video that follows the finger
 * and snaps (swipe up: next, down: previous), in the order of the list the member opened the video
 * from (a VideoCache entry). Pure logic, tested in WatchNavTest; WatchActivity does the drawing.
 */
final class WatchNav {
    private WatchNav() {}

    /** Ask for the next page when the member is this close to the end of what is loaded. */
    static final int PAGE_AHEAD = 3;

    /**
     * Where video `id` is in `items`: by id (the list may have changed since it was opened), else
     * the old position `hint` clamped into the list, else -1 for an empty list.
     */
    static int indexOf(List<JSONObject> items, String id, int hint) {
        if (items == null || items.isEmpty()) return -1;
        for (int i = 0; i < items.size(); i++) if (id != null && id.equals(VideoCache.id(items.get(i)))) return i;
        return Math.max(0, Math.min(hint, items.size() - 1));
    }

    /** True when the next page should be fetched ahead of time while watching video `at`. */
    static boolean loadAhead(int at, int size, boolean more) {
        return more && at >= 0 && at >= size - PAGE_AHEAD;
    }

    /** How long a fetched playback address is used again (prefetched for the next page) before asking anew. */
    static final long PLAYBACK_FRESH_MS = 60_000;

    /** True when an address fetched at `fetchedAt` may still be used at `now`. */
    static boolean fresh(long fetchedAt, long now) { return fetchedAt > 0 && now >= fetchedAt && now - fetchedAt < PLAYBACK_FRESH_MS; }

    /** The page the feed settled on, clamped into a list of `size` pages; -1 for none. */
    static int settled(int pos, int size) { return size <= 0 || pos < 0 ? -1 : Math.min(pos, size - 1); }

    /** The feed category of a cache key ("feed:trivia" → "trivia"), null for none. */
    static String categoryOf(String key) {
        int i = key == null ? -1 : key.indexOf(':');
        return i < 0 ? null : key.substring(i + 1);
    }

    /** Full screen turns sideways for a video wider than tall; portrait otherwise (also when unknown). */
    static boolean landscape(int width, int height) { return width > 0 && height > 0 && width > height; }
}
