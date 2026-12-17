package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

public class YokonexTest {
    @Test public void gen2Frames() {
        assertEquals("35110200321E3201141E322F", Protocol.hex(YokonexProtocol.gen2(50, 30, 50, 276, 30, 50)));
        assertEquals("35110200000100000001004A", Protocol.hex(YokonexProtocol.gen2(0, 0, 0, 0, 0, 0)));
    }

    @Test public void gen1Frames() {
        assertEquals("35110301011411643206", Protocol.hex(YokonexProtocol.gen1(3, 276, 100, 50)));
        assertEquals("35110300000000000049", Protocol.hex(YokonexProtocol.gen1(3, 0, 30, 50)));
        assertTrue(YokonexProtocol.checksumOk(YokonexProtocol.gen1(1, 20, 30, 50)));
    }

    @Test public void levelsNeverLeaveTheDeviceRange() {
        assertArrayEquals(YokonexProtocol.gen2(276, 100, 100, 0, 1, 0), YokonexProtocol.gen2(9999, 999, 999, -5, -1, -1));
        assertArrayEquals(YokonexProtocol.gen1(1, 276, 100, 100), YokonexProtocol.gen1(1, 9999, 999, 999));
    }

    @Test public void onlyTheExactNameIsGen1() {
        assertTrue(YokonexProtocol.isGen1Name("YYC-DJ"));
        for (String n : new String[]{"YYC-DJV2", "YYC-DJ-V2", "YCY-DJ", "YYC-DJ3", "(no name, svc FF30)", "", null})
            assertFalse(String.valueOf(n), YokonexProtocol.isGen1Name(n));
        assertEquals("yokonex", Protocol.deviceKind("YYC-DJ"));
        assertEquals("yokonex", Protocol.deviceKind("YCY-DJ"));
        assertEquals("coyote", Protocol.deviceKind("47L121000"));
    }

    @Test public void reports() {
        assertArrayEquals(new int[]{4, 80}, YokonexProtocol.parse(new byte[]{0x35, 0x71, 4, 80, (byte) (0x35 + 0x71 + 4 + 80)}));
        assertArrayEquals(new int[]{1, 1, 276}, YokonexProtocol.parse(new byte[]{0x35, 0x71, 1, 1, 1, 1, 0x14, 0x11, (byte) (0x35 + 0x71 + 1 + 1 + 1 + 1 + 0x14 + 0x11)}));
        assertNull(YokonexProtocol.parse(new byte[]{0x35, 0x71, 4, 80, 0}));
        assertNull(YokonexProtocol.parse(null));
    }

    /** Run the 25 ms ticker over frames and collect "ms:level" writes of channel A. */
    private static String run(YokonexPacer p, int[][] frames, int totalMs) {
        StringBuilder sb = new StringBuilder();
        for (int ms = 0; ms < totalMs; ms += 25) {
            if (ms % 100 == 0 && ms / 100 < frames.length) p.frame(ms / 1000.0, frames[ms / 100], new int[4]);
            int[] l = p.next(ms / 1000.0);
            if (l != null) sb.append(ms).append(':').append(l[0]).append(' ');
        }
        return sb.toString().trim();
    }

    @Test public void pulseStartsInItsSlotAndWritesKeep100ms() {
        int[] z = new int[4];
        // pulse from 150 to 250 ms; the OFF is refreshed at 550
        assertEquals("0:0 150:40 250:0 550:0", run(new YokonexPacer(), new int[][]{z, {0, 0, 40, 40}, {40, 40, 0, 0}, z, z, z}, 600));
        // 50 ms pulse: the box cannot switch off sooner than 100 ms after switching on
        assertEquals("0:0 100:40 200:0 500:0", run(new YokonexPacer(), new int[][]{z, {40, 40, 0, 0}, z, z, z, z}, 600));
    }

    @Test public void outputFallsToZeroWhenFramesStop() {
        int[] on = {40, 40, 40, 40};
        assertEquals("0:40 250:0 550:0", run(new YokonexPacer(), new int[][]{on}, 600));
    }

    @Test public void estimSharesTriggersButNotLevels() {
        Settings s = new Settings();
        s.coyoteSens = 3; s.vibSens = 9;
        assertEquals(3, s.sens("yokonex"));
        DeviceCfg c = s.device("coyote", "AA", ""), y = s.device("yokonex", "BB", "");
        c.a.max = 100; y.a.max = 12;
        assertEquals(12, y.chan(0).max);
        assertEquals(12, y.chan(1).max);      // linked
        y.setLinked(false); y.b.max = 5;
        assertEquals(5, y.chan(1).max);
        assertTrue(c.link);
    }
}
