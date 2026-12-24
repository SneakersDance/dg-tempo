package com.sneakersdance.dgtempo;

/**
 * DG-LAB PawPrints wireless button, protocol V1.1 (dungeonlab-open/dglab-bluetooth-protocol, paw-prints/README.md).
 * Same service and characteristics as the Coyote 3 (0x180C, write 0x150A, notify 0x150B); the name tells them apart.
 * The app only uses raw mode (D0): a reading every 100 ms, with the movement judged here. Presses (the D0 button
 * byte, PawPress) are only used by Multiple Choice Trivia.
 */
final class PawProtocol {
    private PawProtocol() {}

    /** V1.1, the version this protocol covers. */
    static final String NAME = "47L120300";
    /** V1.0: needs its firmware updated in the DG-LAB app before the app can use it. */
    static final String OLD_NAME = "47L120100";

    static boolean isName(String n) { return n != null && n.trim().startsWith(NAME); }
    static boolean isOldName(String n) { return n != null && n.trim().startsWith(OLD_NAME); }

    /** Light colours. The main indicator (0x50) takes 1-6, the shoulder lights (0x70) take 0-7. */
    static final int OFF = 0, YELLOW = 1, RED = 2, PURPLE = 3, BLUE = 4, CYAN = 5, GREEN = 6, WHITE = 7;
    /** The colours a button can be given, in the order the app offers them. */
    static final int[] COLORS = {CYAN, YELLOW, PURPLE, GREEN, BLUE, RED};
    /** ARGB for drawing each colour in the app, indexed by the protocol value. */
    static final int[] ARGB = {0xFF555555, 0xFFFFD54F, 0xFFFF5252, 0xFFB388FF, 0xFF448AFF, 0xFF18FFFF, 0xFF69F0AE, 0xFFFFFFFF};

    static int argb(int color) { return color >= 0 && color < ARGB.length ? ARGB[color] : ARGB[CYAN]; }

    private static int mainColor(int color) { return color >= 1 && color <= 6 ? color : CYAN; }

    /** 0x50 with trigger mode 0x00 ("no trigger"). Sent first, right after connecting, or the button disconnects. */
    static byte[] noTrigger(int color) {
        byte[] b = new byte[17];
        b[0] = 0x50; b[1] = (byte) mainColor(color);
        return b;                                     // b[2] = 0x00 no trigger, 14 bytes of padding
    }

    /** 0x50 with raw sensor mode: the button reports D0 every 100 ms. Layout: 50 color D0 01 + 13 × 00. */
    static byte[] rawMode(int color) {
        byte[] b = new byte[17];
        b[0] = 0x50; b[1] = (byte) mainColor(color); b[2] = (byte) 0xD0; b[3] = 0x01;
        return b;
    }

    /** 0x70: shoulder lights in one colour (0 = off). */
    static byte[] light(int color) { return new byte[]{0x70, (byte) (color & 0x07)}; }

    /** 0x70: shoulder lights flash between two colours, fast. Used by "Find". */
    static byte[] flash(int c1, int c2) { return new byte[]{0x70, (byte) (c1 & 0x07), (byte) (c2 & 0x07), 0x02}; }

    /** One D0 reading. Acceleration is overall movement with no direction; its unit is not documented. */
    static final class Reading {
        int color, seq, button, accel, angleX, angleY, angleZ, voltage;
    }

    /** D0 color seq button accel angleX angleY angleZ voltage; null if it is not a D0 message. */
    static Reading parseRaw(byte[] d) {
        if (d == null || d.length < 9 || (d[0] & 0xFF) != 0xD0) return null;
        Reading r = new Reading();
        r.color = d[1] & 0xFF; r.seq = d[2] & 0xFF; r.button = d[3] & 0xFF; r.accel = d[4] & 0xFF;
        r.angleX = d[5]; r.angleY = d[6]; r.angleZ = d[7];             // signed
        r.voltage = d[8] & 0xFF;
        return r;
    }

    /** 0x51 color type battery: battery level, or -1 if it is not a 0x51 message. */
    static int parseBattery(byte[] d) {
        if (d == null || d.length < 4 || (d[0] & 0xFF) != 0x51) return -1;
        return d[3] & 0xFF;
    }

    /** Readings lost between two sequence numbers (they wrap at 256). 0 when seq follows prev. */
    static int missed(int prev, int seq) {
        if (prev < 0) return 0;
        int d = (seq - prev) & 0xFF;
        return d == 0 ? 0 : d - 1;                     // 0: the same reading again
    }
}
