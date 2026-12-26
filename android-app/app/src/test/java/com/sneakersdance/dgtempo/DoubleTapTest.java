package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

/** Double tap likes; a single tap does its job only after the double-tap time. */
public class DoubleTapTest {
    @Test public void singleTapWaitsThenFires() {
        DoubleTap t = new DoubleTap(50);
        assertEquals(DoubleTap.Result.SINGLE_PENDING, t.tap(1000, 10, 10));
        assertFalse("not before the timeout", t.singleDue(1000 + DoubleTap.TIMEOUT_MS - 1));
        assertTrue(t.singleDue(1000 + DoubleTap.TIMEOUT_MS));
        assertFalse("only once", t.singleDue(2000));
    }

    @Test public void secondTapCloseByIsADouble() {
        DoubleTap t = new DoubleTap(50);
        t.tap(1000, 10, 10);
        assertEquals(DoubleTap.Result.DOUBLE, t.tap(1200, 30, 20));
        assertFalse("the single tap is dropped", t.singleDue(1500));
    }

    @Test public void fastTapsAfterADoubleAreMoreDoubles() {
        DoubleTap t = new DoubleTap(50);
        t.tap(0, 0, 0);
        assertEquals(DoubleTap.Result.DOUBLE, t.tap(100, 0, 0));
        assertEquals(DoubleTap.Result.DOUBLE, t.tap(250, 0, 0));
        assertFalse(t.singleDue(1000));
    }

    @Test public void slowOrFarTapsAreSingles() {
        DoubleTap t = new DoubleTap(50);
        t.tap(0, 0, 0);
        assertEquals("too late", DoubleTap.Result.SINGLE_PENDING, t.tap(DoubleTap.TIMEOUT_MS + 1, 0, 0));
        DoubleTap far = new DoubleTap(50);
        far.tap(0, 0, 0);
        assertEquals("too far", DoubleTap.Result.SINGLE_PENDING, far.tap(100, 200, 0));
        assertTrue(far.singleDue(100 + DoubleTap.TIMEOUT_MS));
    }

    @Test public void cancelDropsTheWaitingTap() {
        DoubleTap t = new DoubleTap(50);
        t.tap(0, 0, 0);
        t.cancel();
        assertFalse(t.singleDue(1000));
        assertEquals("a new start, not a double", DoubleTap.Result.SINGLE_PENDING, t.tap(100, 0, 0));
    }
}
