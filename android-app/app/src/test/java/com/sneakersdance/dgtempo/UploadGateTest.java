package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

/** The share form's Upload button while the video, account and statements load (UploadGate). */
public class UploadGateTest {
    private static final long MIN = 60_000, MB = 1024 * 1024;

    @Test public void theVideoIsCheckedUntilItsLengthIsRead() {
        assertEquals(UploadGate.CHECKING, UploadGate.video(false, 0, -1));
        assertEquals(UploadGate.CHECKING, UploadGate.video(false, 0, 5 * MB));
        assertEquals(UploadGate.SIZE, UploadGate.video(false, 0, 2048 * MB));    // too big shows before the length is known
        assertEquals(UploadGate.OK, UploadGate.video(true, MIN, 5 * MB));
        assertEquals(UploadGate.DURATION, UploadGate.video(true, 31 * MIN, 5 * MB));
        assertEquals(UploadGate.SIZE, UploadGate.video(true, MIN, 1024 * MB + 1));
        assertEquals(UploadGate.UNREADABLE, UploadGate.video(true, 0, 5 * MB));
        assertEquals(UploadGate.UNREADABLE, UploadGate.video(true, MIN, -1));
        assertEquals(UploadGate.OK, UploadGate.video(true, 30 * MIN, 1024 * MB)); // exactly at the limits
    }

    @Test public void uploadNeedsEverythingKnownAndTicked() {
        assertTrue(UploadGate.canUpload(UploadGate.OK, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.CHECKING, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.DURATION, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.SIZE, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.UNREADABLE, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.OK, false, 3, 3, true, false));     // account not loaded yet
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 0, 0, true, false));      // statements not loaded yet
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 3, 2, true, false));      // one not ticked
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 2, 2, true, false));      // the server must send three
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 3, 3, false, false));     // no title
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 3, 3, true, true));       // already starting
    }

    @Test public void thePreviewHasSoundUntilMuted() {
        assertFalse(UploadGate.MUTED_DEFAULT);
        assertEquals("previewMuted", UploadGate.MUTED);
    }
}
