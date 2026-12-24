package com.sneakersdance.dgtempo;

import org.json.JSONObject;

import java.util.List;

/**
 * Moving between videos on the Watch screen: swipe up for the next one, down for the previous one,
 * in the order of the list the member opened the video from (a VideoCache entry). Pure logic,
 * tested in WatchNavTest; WatchActivity does the fetching and drawing.
 */
final class WatchNav {
    private WatchNav() {}

    /** Ask for the next page when the member is this close to the end of what is loaded. */
    static final int PAGE_AHEAD = 3;

    /** What a step resolves to. */
    static final int AT_END = -1, AT_START = -2, LOADING = -3, NONE = -4;

    /**
     * Where video `id` is in `items`: by id (the list may have changed since it was opened), else
     * the old position `hint` clamped into the list, else -1 for an empty list.
     */
    static int indexOf(List<JSONObject> items, String id, int hint) {
        if (items == null || items.isEmpty()) return -1;
        for (int i = 0; i < items.size(); i++) if (id != null && id.equals(VideoCache.id(items.get(i)))) return i;
        return Math.max(0, Math.min(hint, items.size() - 1));
    }

    /**
     * The index one step (`dir` +1 next, -1 previous) from `at` in a list of `size` videos:
     * the index, or AT_START before the first, AT_END after the last when nothing more can be
     * loaded, LOADING after the last while a further page exists (fetch it, then step again), NONE
     * for no list.
     */
    static int step(int at, int dir, int size, boolean more) {
        if (size <= 0 || at < 0) return NONE;
        int to = at + (dir >= 0 ? 1 : -1);
        if (to < 0) return AT_START;
        if (to >= size) return more ? LOADING : AT_END;
        return to;
    }

    /** True when the next page should be fetched ahead of time while watching video `at`. */
    static boolean loadAhead(int at, int size, boolean more) {
        return more && at >= 0 && at >= size - PAGE_AHEAD;
    }

    /**
     * A finished swipe: +1 (up: the next video), -1 (down: the previous one) or 0 (not a vertical
     * fling). `dx`/`dy` are the finger's travel, `vy` the speed at release; the travel must be
     * mostly vertical so the seek bar's sideways drags never count.
     */
    static int fling(float dx, float dy, float vy, float minTravel, float minSpeed) {
        if (Math.abs(dy) < minTravel || Math.abs(vy) < minSpeed) return 0;
        if (Math.abs(dy) < 1.5f * Math.abs(dx)) return 0;
        if (Math.signum(dy) != Math.signum(vy)) return 0;
        return dy < 0 ? 1 : -1;
    }

    /** The feed category of a cache key ("feed:trivia" → "trivia"), null for none. */
    static String categoryOf(String key) {
        int i = key == null ? -1 : key.indexOf(':');
        return i < 0 ? null : key.substring(i + 1);
    }

    /** Full screen turns sideways for a video wider than tall; portrait otherwise (also when unknown). */
    static boolean landscape(int width, int height) { return width > 0 && height > 0 && width > height; }
}
