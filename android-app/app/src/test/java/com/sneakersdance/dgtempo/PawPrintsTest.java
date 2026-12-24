package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** PawPrints protocol bytes and the button rule (docs/dg-tempo/pawprints.md). */
public class PawPrintsTest {

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02X", x & 0xFF));
        return s.toString();
    }

    // ---- protocol

    @Test public void names() {
        assertEquals("pawprints", Protocol.deviceKind("47L120300"));
        assertEquals("pawprints-old", Protocol.deviceKind("47L120100"));
        assertEquals("coyote", Protocol.deviceKind("47L121000"));
        assertEquals("opossum", Protocol.deviceKind("47L127000"));
    }

    @Test public void commandsMatchTheDoc() {
        // 50 color 00 + 14 × 00: "no trigger", sent first after connecting
        assertEquals("5005" + "00".repeat(15), hex(PawProtocol.noTrigger(PawProtocol.CYAN)));
        // 50 color D0 01 + 13 × 00: raw readings every 100 ms
        assertEquals("5001D001" + "00".repeat(13), hex(PawProtocol.rawMode(PawProtocol.YELLOW)));
        assertEquals(17, PawProtocol.rawMode(3).length);
        assertEquals("7006", hex(PawProtocol.light(PawProtocol.GREEN)));
        assertEquals("70050702", hex(PawProtocol.flash(PawProtocol.CYAN, PawProtocol.WHITE)));
    }

    @Test public void mainIndicatorOnlyTakesOneToSix() {
        assertEquals(PawProtocol.CYAN, PawProtocol.rawMode(0)[1]);        // off is not a main-indicator colour
        assertEquals(PawProtocol.CYAN, PawProtocol.rawMode(7)[1]);
        assertEquals(PawProtocol.GREEN, PawProtocol.rawMode(6)[1]);
    }

    @Test public void parsesRawReadings() {
        byte[] d = {(byte) 0xD0, 0x05, 0x2A, 0x01, (byte) 0xC8, (byte) 0xF6, 0x14, 0x00, 0x33};
        PawProtocol.Reading r = PawProtocol.parseRaw(d);
        assertNotNull(r);
        assertEquals(5, r.color); assertEquals(42, r.seq); assertEquals(1, r.button);
        assertEquals(200, r.accel);                                       // unsigned
        assertEquals(-10, r.angleX); assertEquals(20, r.angleY); assertEquals(0x33, r.voltage);
        assertNull(PawProtocol.parseRaw(new byte[]{0x51, 1, 3, 80}));
        assertNull(PawProtocol.parseRaw(new byte[]{(byte) 0xD0, 1, 2}));   // too short
    }

    @Test public void parsesBattery() {
        assertEquals(80, PawProtocol.parseBattery(new byte[]{0x51, 0x05, 0x03, 80}));
        assertEquals(-1, PawProtocol.parseBattery(new byte[]{(byte) 0xD0, 0, 0, 0, 0, 0, 0, 0, 0}));
        assertEquals(-1, PawProtocol.parseBattery(new byte[]{0x51, 0x05}));
    }

    @Test public void countsMissedReadingsAcrossTheWrap() {
        assertEquals(0, PawProtocol.missed(-1, 7));
        assertEquals(0, PawProtocol.missed(7, 8));
        assertEquals(2, PawProtocol.missed(7, 10));
        assertEquals(0, PawProtocol.missed(255, 0));
        assertEquals(1, PawProtocol.missed(254, 0));
        assertEquals(0, PawProtocol.missed(9, 9));                        // the same reading twice
    }

    // ---- one button

    @Test public void meterKeepsThePeakOfTheLastSecond() {
        ButtonRule.Meter m = new ButtonRule.Meter();
        m.add(0.0, 80);
        for (int i = 1; i < 10; i++) m.add(i * 0.1, 5);
        assertEquals(80, m.peak(), 0);                                    // still inside the 10 readings
        m.add(1.0, 5);
        assertEquals(5, m.peak(), 0);                                     // pushed out
    }

    @Test public void scoreRunsFromRestToDance() {
        assertEquals(0, ButtonRule.score(10, 10, 60), 1e-9);
        assertEquals(0.5, ButtonRule.score(35, 10, 60), 1e-9);
        assertEquals(1, ButtonRule.score(200, 10, 60), 1e-9);
        assertEquals(0, ButtonRule.score(2, 10, 60), 1e-9);
        assertTrue(ButtonRule.score(30, -1, -1) > 0);                     // uncalibrated: defaults
        assertEquals(1, ButtonRule.score(11, 10, 10), 1e-9);              // dance not above rest: no divide by zero
    }

    // ---- the rule

    private static ButtonRule.Input in(String id, double score) { return new ButtonRule.Input(id, true, 10.0, score); }

    @Test public void allMustMoveUsesTheWeakestButton() {
        List<ButtonRule.Input> l = Arrays.asList(in("a", 0.9), in("b", 0.8), in("c", 0.2), in("d", 0.7));
        ButtonRule.Result r = ButtonRule.judge(l, 0, 0.3, 10.0);
        assertEquals(4, r.need); assertEquals(0.2, r.amount, 1e-9); assertFalse(r.moving);
        r = ButtonRule.judge(l, 3, 0.3, 10.0);                            // one limb may rest
        assertEquals(3, r.need); assertEquals(0.7, r.amount, 1e-9); assertTrue(r.moving);
        r = ButtonRule.judge(l, 9, 0.3, 10.0);                            // more than chosen = all
        assertEquals(4, r.need);
    }

    @Test public void aLostButtonIsIgnoredAndTheRestJudged() {
        List<ButtonRule.Input> l = Arrays.asList(in("a", 0.9), in("b", 0.8),
                new ButtonRule.Input("c", false, 10.0, 0.0),                 // disconnected
                new ButtonRule.Input("d", true, 9.0, 0.0));                  // connected, but nothing for a second
        ButtonRule.Result r = ButtonRule.judge(l, 0, 0.3, 10.0);
        assertEquals(2, r.live); assertEquals(2, r.need);
        assertEquals(Arrays.asList("c", "d"), r.lost);
        assertEquals(0.8, r.amount, 1e-9); assertTrue(r.moving); assertFalse(r.paused);
    }

    @Test public void noLiveButtonPausesInsteadOfShocking() {
        ButtonRule.Result r = ButtonRule.judge(Arrays.asList(new ButtonRule.Input("a", false, -1, 0)), 0, 0.3, 10.0);
        assertTrue(r.paused); assertFalse(r.moving);
        r = ButtonRule.judge(Arrays.asList(), 0, 0.3, 10.0);              // none chosen
        assertTrue(r.paused);
    }

    @Test public void freshnessLimit() {
        assertFalse(ButtonRule.judge(Arrays.asList(new ButtonRule.Input("a", true, 10.0 - ButtonRule.FRESH_S, 1)), 0, 0.3, 10.0).paused);
        assertTrue(ButtonRule.judge(Arrays.asList(new ButtonRule.Input("a", true, 10.0 - ButtonRule.FRESH_S - 0.01, 1)), 0, 0.3, 10.0).paused);
    }

    @Test public void thresholdIsInclusive() {
        assertTrue(ButtonRule.judge(Arrays.asList(in("a", 0.3)), 0, 0.3, 10.0).moving);
    }

    // ---- calibration

    @Test public void calibrationUsesPercentiles() {
        double[] still = {4, 5, 5, 6, 5, 4, 30, 5, 5, 6};                  // one bump while standing still
        double[] dance = {40, 60, 80, 70, 65, 90, 20, 75};
        double[] r = ButtonRule.calibrate(still, dance);
        assertEquals(6, r[0], 0);                                         // 90th percentile ignores the single bump
        assertEquals(75, r[1], 0);
        assertFalse(ButtonRule.hardlyMoved(r[0], r[1]));
        assertTrue(ButtonRule.hardlyMoved(6, 8));
        double[] none = ButtonRule.calibrate(new double[0], new double[0]);
        assertEquals(ButtonRule.DEFAULT_REST, none[0], 0);
        assertEquals(ButtonRule.DEFAULT_DANCE, none[1], 0);
    }

    // ---- body hits

    private static final java.util.Set<String> ABCD = new java.util.HashSet<>(Arrays.asList("a", "b", "c", "d"));

    @Test public void edgeFiresOnceWhenRisingAboveTheLevel() {
        HitDetector.Edge e = new HitDetector.Edge();
        assertFalse(e.step(10, 60));
        assertTrue(e.step(70, 60));
        assertFalse(e.step(90, 60));                                     // still above: same spike
        assertFalse(e.step(20, 60));
        assertTrue(e.step(60, 60));                                      // the level itself counts
    }

    @Test public void hitNeedsEnoughButtonsWithin200ms() {
        HitDetector h = new HitDetector();
        assertFalse(h.spike("a", 1.00, ABCD, 3));
        assertFalse(h.spike("b", 1.05, ABCD, 3));
        assertTrue(h.spike("c", 1.15, ABCD, 3));                          // a, b, c within 0.15 s
        h = new HitDetector();
        assertFalse(h.spike("a", 1.00, ABCD, 2));
        assertFalse(h.spike("b", 1.25, ABCD, 2));                         // 0.25 s apart: two lone spikes
    }

    @Test public void oneBurstMakesOneHit() {
        HitDetector h = new HitDetector();
        assertTrue(h.spike("a", 1.00, ABCD, 1));
        assertFalse(h.spike("b", 1.05, ABCD, 1));                         // refractory
        assertFalse(h.spike("a", 1.30, ABCD, 1));
        assertTrue(h.spike("a", 1.40, ABCD, 1));                          // after 0.35 s: a new hit
    }

    @Test public void unchosenButtonsAndNoNeedNeverHit() {
        HitDetector h = new HitDetector();
        assertFalse(h.spike("x", 1.0, ABCD, 1));
        assertFalse(h.spike("a", 1.0, ABCD, 0));                          // rule paused: need 0
    }

    @Test public void theSameButtonTwiceIsOneButton() {
        HitDetector h = new HitDetector();
        assertFalse(h.spike("a", 1.00, ABCD, 2));
        assertFalse(h.spike("a", 1.10, ABCD, 2));
        assertTrue(h.spike("b", 1.15, ABCD, 2));
    }

    // ---- presses (Multiple Choice Trivia): the D0 button byte, released -> pressed, 300 ms debounce

    /** Feeds D0 readings 100 ms apart with these button bytes; returns the indexes that were presses. */
    private static List<Integer> presses(int... buttons) {
        PawPress p = new PawPress();
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (int i = 0; i < buttons.length; i++) {
            byte[] d = {(byte) 0xD0, 5, (byte) i, (byte) buttons[i], 10, 0, 0, 0, 90};
            PawProtocol.Reading r = PawProtocol.parseRaw(d);
            if (p.step(r.button, i * 0.1)) out.add(i);
        }
        return out;
    }

    @Test public void aPressIsReleasedToPressed() {
        assertEquals(Arrays.asList(2), presses(0, 0, 1, 1, 0, 0));
        assertEquals("any non-zero value is pressed", Arrays.asList(1), presses(0, 0x80, 0));
    }

    @Test public void heldDownCountsOnce() {
        assertEquals(Arrays.asList(1), presses(0, 1, 1, 1, 1, 1, 1, 1, 1, 0));
    }

    @Test public void bouncesWithin300msAreIgnored() {
        assertEquals(Arrays.asList(1), presses(0, 1, 0, 1, 0, 0, 0));            // pressed again 200 ms later: a bounce
        assertEquals(Arrays.asList(1, 4), presses(0, 1, 0, 0, 1, 0));            // 300 ms later: a second press
    }

    @Test public void startingHeldIsOnePress() {
        assertEquals(Arrays.asList(0), presses(1, 1, 0));
    }
}
