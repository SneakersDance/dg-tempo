package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Next / previous on the Watch screen (WatchNav). */
public class WatchNavTest {
    private static List<JSONObject> list(String... ids) throws Exception {
        List<JSONObject> out = new ArrayList<>();
        for (String id : ids) out.add(new JSONObject().put("id", id));
        return out;
    }

    @Test public void findsTheVideoByIdEvenWhenTheListMoved() throws Exception {
        assertEquals(2, WatchNav.indexOf(list("a", "b", "c"), "c", 0));
        assertEquals(0, WatchNav.indexOf(list("new", "a", "b"), "new", 2));
        assertEquals(1, WatchNav.indexOf(list("a", "b", "c"), "gone", 1));       // deleted: the old place
        assertEquals(2, WatchNav.indexOf(list("a", "b", "c"), "gone", 9));       // clamped
        assertEquals(0, WatchNav.indexOf(list("a"), "gone", -1));
        assertEquals(-1, WatchNav.indexOf(list(), "a", 0));
        assertEquals(-1, WatchNav.indexOf(null, "a", 0));
    }

    @Test public void settlesOnAPageInsideTheList() {
        assertEquals(0, WatchNav.settled(0, 3));
        assertEquals(2, WatchNav.settled(2, 3));
        assertEquals(2, WatchNav.settled(5, 3));                                // the list shrank
        assertEquals(-1, WatchNav.settled(-1, 3));                              // nothing snapped
        assertEquals(-1, WatchNav.settled(0, 0));
    }

    @Test public void aPrefetchedAddressIsUsedOnlyWhileFresh() {
        assertTrue(WatchNav.fresh(1000, 1000));
        assertTrue(WatchNav.fresh(1000, 1000 + WatchNav.PLAYBACK_FRESH_MS - 1));
        assertFalse(WatchNav.fresh(1000, 1000 + WatchNav.PLAYBACK_FRESH_MS));
        assertFalse(WatchNav.fresh(0, 5));                                      // never fetched
        assertFalse(WatchNav.fresh(5000, 1000));                                // the clock went back
    }

    @Test public void loadsTheNextPageAheadNearTheEnd() {
        assertFalse(WatchNav.loadAhead(0, 10, true));
        assertFalse(WatchNav.loadAhead(6, 10, true));
        assertTrue(WatchNav.loadAhead(7, 10, true));
        assertTrue(WatchNav.loadAhead(9, 10, true));
        assertFalse(WatchNav.loadAhead(9, 10, false));                          // nothing more to load
        assertTrue(WatchNav.loadAhead(0, 2, true));
        assertFalse(WatchNav.loadAhead(-1, 2, true));
    }

    @Test public void readsTheCategoryOfAListKey() {
        assertEquals("trivia", WatchNav.categoryOf(VideoCache.key(VideoCache.FEED, "trivia")));
        assertNull(WatchNav.categoryOf(VideoCache.key(VideoCache.FEED, null)));
        assertNull(WatchNav.categoryOf(VideoCache.SAVED));
        assertNull(WatchNav.categoryOf(null));
    }

    @Test public void fullScreenTurnsSidewaysOnlyForWideVideos() {
        assertTrue(WatchNav.landscape(1920, 1080));
        assertFalse(WatchNav.landscape(1080, 1920));
        assertFalse(WatchNav.landscape(1000, 1000));
        assertFalse(WatchNav.landscape(0, 0));
    }
}
