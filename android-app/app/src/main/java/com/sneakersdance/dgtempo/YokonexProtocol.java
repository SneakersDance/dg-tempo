package com.sneakersdance.dgtempo;

import java.util.Locale;
import java.util.UUID;

/** YokoNex (役次元) e-stim BLE frames: YSKJ_EMS_BLE V1.6 (gen 1) and V2.0 (gen 2), github.com/YCY-YOKONEX/YCY-YOKONEX-OpenSource. */
public final class YokonexProtocol {
    public static final UUID SERVICE = UUID.fromString("0000ff30-0000-1000-8000-00805f9b34fb");
    public static final UUID CHAR_WRITE = UUID.fromString("0000ff31-0000-1000-8000-00805f9b34fb");
    public static final UUID CHAR_NOTIFY = UUID.fromString("0000ff32-0000-1000-8000-00805f9b34fb");
    public static final int MAX_LEVEL = 276, MAX_HZ = 100, MAX_US = 100;
    public static final int Q_A = 1, Q_B = 2, Q_BATTERY = 4, R_ERROR = 0x55;

    private YokonexProtocol() {}

    public static boolean isName(String name) {
        if (name == null) return false;
        String n = name.trim().toUpperCase(Locale.ROOT);
        return n.startsWith("YYC-DJ") || n.startsWith("YCY-DJ");
    }

    /**
     * Only the exact gen 1 name counts. SAFETY: a gen 1 frame has the length and checksum of a gen 2 fixed-mode frame,
     * where its "channel on" byte lands in the strength high byte = level 256+. Anything doubtful must be gen 2,
     * whose frames a gen 1 box rejects.
     */
    public static boolean isGen1Name(String name) { return name != null && "YYC-DJ".equalsIgnoreCase(name.trim()); }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private static byte[] sum(int... v) {
        byte[] f = new byte[v.length + 1];
        int s = 0;
        for (int i = 0; i < v.length; i++) { f[i] = (byte) v[i]; s += v[i] & 0xFF; }
        f[v.length] = (byte) s;
        return f;
    }

    /** Gen 1, custom mode 0x11. channel: 1 = A, 2 = B, 3 = both. Level 0 = channel off. */
    public static byte[] gen1(int channel, int level, int hz, int us) {
        int l = clamp(level, 0, MAX_LEVEL);
        if (l == 0) return sum(0x35, 0x11, channel, 0, 0, 0, 0, 0, 0);
        return sum(0x35, 0x11, channel, 1, l >> 8, l & 0xFF, 0x11, clamp(hz, 1, MAX_HZ), clamp(us, 0, MAX_US));
    }

    /** Gen 2, real-time mode 0x02: both channels in one frame. Level 0 = channel off. */
    public static byte[] gen2(int la, int hzA, int usA, int lb, int hzB, int usB) {
        int a = clamp(la, 0, MAX_LEVEL), b = clamp(lb, 0, MAX_LEVEL);
        return sum(0x35, 0x11, 0x02, a >> 8, a & 0xFF, clamp(hzA, 1, MAX_HZ), clamp(usA, 0, MAX_US),
                b >> 8, b & 0xFF, clamp(hzB, 1, MAX_HZ), clamp(usB, 0, MAX_US));
    }

    public static byte[] query(int type) { return sum(0x35, 0x71, type); }

    /** Firmware query; only gen 2 boxes answer it (reply starts 36 13). Not in the PDF: taken from the YokoWave client. */
    public static byte[] queryVersion() { return new byte[]{0x36, 0x13, 0, 0, 0x35}; }

    public static boolean isVersionReply(byte[] d) {
        return d != null && d.length == 5 && d[0] == 0x36 && d[1] == 0x13 && checksumOk(d);
    }

    static boolean checksumOk(byte[] d) {
        int s = 0;
        for (int i = 0; i < d.length - 1; i++) s += d[i] & 0xFF;
        return (byte) s == d[d.length - 1];
    }

    /**
     * 35 71 report. Channel: {1|2, contact (0 none, 1 attached + output, 2 attached idle), level (0 = off)};
     * battery: {4, percent}; error: {0x55, code}. Null for anything else.
     */
    public static int[] parse(byte[] d) {
        if (d == null || d.length < 5 || d[0] != 0x35 || d[1] != 0x71 || !checksumOk(d)) return null;
        int t = d[2] & 0xFF;
        if ((t == Q_A || t == Q_B) && d.length == 9)
            return new int[]{t, d[3] & 0xFF, d[4] == 1 ? (d[5] & 0xFF) << 8 | (d[6] & 0xFF) : 0};
        if ((t == Q_BATTERY || t == R_ERROR) && d.length == 5) return new int[]{t, d[3] & 0xFF};
        return null;
    }
}
