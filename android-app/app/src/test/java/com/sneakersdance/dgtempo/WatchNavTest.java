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

    @Test public void stepsThroughTheListAndStopsAtTheEnds() {
        assertEquals(1, WatchNav.step(0, 1, 3, false));
        assertEquals(2, WatchNav.step(1, 1, 3, true));
        assertEquals(0, WatchNav.step(1, -1, 3, false));
        assertEquals(WatchNav.AT_START, WatchNav.step(0, -1, 3, true));
        assertEquals(WatchNav.AT_END, WatchNav.step(2, 1, 3, false));
        assertEquals(WatchNav.LOADING, WatchNav.step(2, 1, 3, true));          // a further page: fetch it, then step
        assertEquals(WatchNav.AT_END, WatchNav.step(0, 1, 1, false));
        assertEquals(WatchNav.AT_START, WatchNav.step(0, -1, 1, false));
        assertEquals(WatchNav.NONE, WatchNav.step(0, 1, 0, true));
        assertEquals(WatchNav.NONE, WatchNav.step(-1, 1, 3, true));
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

    @Test public void onlyAVerticalFlingMoves() {
        float t = 60, v = 300;
        assertEquals(1, WatchNav.fling(5, -200, -1500, t, v));                  // up: next
        assertEquals(-1, WatchNav.fling(-5, 200, 1500, t, v));                  // down: previous
        assertEquals(0, WatchNav.fling(300, -100, -1500, t, v));                // sideways (the seek bar)
        assertEquals(0, WatchNav.fling(0, -40, -1500, t, v));                   // too short
        assertEquals(0, WatchNav.fling(0, -200, -100, t, v));                   // too slow: a drag that stopped
        assertEquals(0, WatchNav.fling(0, -200, 1500, t, v));                   // dragged up, flicked back down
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
