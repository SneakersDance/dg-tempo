package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

/** When the app sends its location, and which providers it asks. */
public class LocationPingTest {
    private static final LocationPing.Permission FINE = LocationPing.Permission.FINE, COARSE = LocationPing.Permission.COARSE, NONE = LocationPing.Permission.NONE;
    private static final long T = 1_000_000_000L;

    @Test public void onlyWhileSharingPermittedAndInTheForeground() {
        assertTrue(LocationPing.shouldSend(LocationPing.Reason.FOREGROUND, true, FINE, true, 0, T));
        assertFalse(LocationPing.shouldSend(LocationPing.Reason.FOREGROUND, false, FINE, true, 0, T));
        assertFalse(LocationPing.shouldSend(LocationPing.Reason.FOREGROUND, true, NONE, true, 0, T));
        assertFalse("never in the background", LocationPing.shouldSend(LocationPing.Reason.TIMER, true, FINE, false, 0, T));
        assertTrue(LocationPing.shouldSend(LocationPing.Reason.NEARBY, true, COARSE, true, 0, T));
    }

    @Test public void foregroundAndNearbyAtMostOncePerMinute() {
        long last = T - 30_000;
        assertFalse(LocationPing.shouldSend(LocationPing.Reason.FOREGROUND, true, FINE, true, last, T));
        assertFalse(LocationPing.shouldSend(LocationPing.Reason.NEARBY, true, FINE, true, last, T));
        assertTrue(LocationPing.shouldSend(LocationPing.Reason.NEARBY, true, FINE, true, T - LocationPing.MIN_GAP_MS, T));
    }

    @Test public void timerEveryTenMinutes() {
        assertFalse(LocationPing.shouldSend(LocationPing.Reason.TIMER, true, FINE, true, T - 5 * 60_000, T));
        assertTrue("a little early still counts", LocationPing.shouldSend(LocationPing.Reason.TIMER, true, FINE, true, T - LocationPing.EVERY_MS + 2000, T));
        assertEquals(4 * 60_000, LocationPing.nextDelay(T - 6 * 60_000, T));
        assertEquals(0, LocationPing.nextDelay(T - 11 * 60_000, T));
        assertEquals(0, LocationPing.nextDelay(0, T));
    }

    @Test public void networkFirstGpsOnlyWhenPrecise() {
        assertEquals(Arrays.asList("network", "gps"), LocationPing.providers(FINE, true, true));
        assertEquals(Collections.singletonList("network"), LocationPing.providers(COARSE, true, true));
        assertEquals(Collections.singletonList("gps"), LocationPing.providers(FINE, false, true));
        assertTrue(LocationPing.providers(COARSE, false, true).isEmpty());
        assertTrue(LocationPing.providers(NONE, true, true).isEmpty());
    }

    @Test public void permissionAndFreshFix() {
        assertEquals(FINE, LocationPing.permission(true, true));
        assertEquals(COARSE, LocationPing.permission(true, false));
        assertEquals(NONE, LocationPing.permission(false, false));
        assertTrue(LocationPing.freshEnough(T - 60_000, T));
        assertFalse(LocationPing.freshEnough(T - 3 * 60_000, T));
        assertFalse(LocationPing.freshEnough(0, T));
    }
}
