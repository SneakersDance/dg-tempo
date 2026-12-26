package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

/** When a view is sent: 3 s of playback for a video, 1 s half on screen for a moment. */
public class ViewPingTest {
    @Test public void videoAfterThreeSecondsOfPlayback() {
        ViewPing p = ViewPing.video();
        assertFalse(p.update(true, 0));
        assertFalse(p.update(true, 2500));
        assertTrue(p.update(true, 3000));
        assertFalse("once per visit", p.update(true, 9000));
    }

    @Test public void videoPausesKeepWhatWasPlayed() {
        ViewPing p = ViewPing.video();
        p.update(true, 0);
        p.update(false, 2000);          // paused after 2 s
        assertFalse(p.update(false, 10_000));
        assertFalse(p.update(true, 11_000));
        assertTrue(p.update(true, 12_000));
    }

    @Test public void momentNeedsOneSecondInOneStretch() {
        ViewPing p = ViewPing.moment();
        p.update(true, 0);
        p.update(false, 900);           // scrolled away
        p.update(true, 1000);
        assertFalse(p.update(true, 1900));
        assertTrue(p.update(true, 2000));
    }

    @Test public void resetIsANewVisit() {
        ViewPing p = ViewPing.video();
        p.update(true, 0);
        assertTrue(p.update(true, 3000));
        p.reset();
        assertFalse(p.update(true, 4000));
        assertTrue(p.update(true, 7000));
    }
}
