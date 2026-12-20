package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

/** The upload percentage and the expired-link rule (docs/dg-tempo/app-navigation.md). */
public class UploadProgressTest {
    static final long GB = 1024L * 1024 * 1024;

    @Test public void roundsDownAndNeverShows100Early() {
        assertEquals(0, UploadProgress.percent(0, 1000));
        assertEquals(0, UploadProgress.percent(9, 1000));
        assertEquals(1, UploadProgress.percent(10, 1000));
        assertEquals(49, UploadProgress.percent(499, 1000));
        assertEquals(99, UploadProgress.percent(999, 1000));
        assertEquals(99, UploadProgress.percent(GB - 1, GB));   // one byte short is not done
        assertEquals(100, UploadProgress.percent(1000, 1000));
    }

    @Test public void largeFilesDoNotOverflow() {
        assertEquals(50, UploadProgress.percent(GB / 2, GB));
        assertEquals(37, UploadProgress.percent(3L * GB * 37 / 100 + 1, 3L * GB));
    }

    @Test public void oddInputsStayInRange() {
        assertEquals(0, UploadProgress.percent(0, 0));          // size unknown
        assertEquals(0, UploadProgress.percent(5, -1));
        assertEquals(0, UploadProgress.percent(-5, 100));
        assertEquals(100, UploadProgress.percent(150, 100));    // server confirmed more than we think
    }

    @Test public void onlyGoneAddressesCountAsExpired() {
        assertTrue(UploadProgress.expired(404));
        assertTrue(UploadProgress.expired(410));
        for (int s : new int[]{200, 204, 400, 401, 403, 409, 412, 460, 500, 502, 503})
            assertFalse(String.valueOf(s), UploadProgress.expired(s));
    }
}
