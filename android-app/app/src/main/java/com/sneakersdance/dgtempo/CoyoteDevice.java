package com.sneakersdance.dgtempo;

import android.bluetooth.BluetoothDevice;

/** Coyote 3.0 pulse host (47L121000): B0 waveform frames, BF soft cap, B1 strength replies. */
public final class CoyoteDevice extends BleDevice {
    private int seq = 0;
    private volatile int pendingSeq = -1;
    private volatile long pendingSince = 0;
    private int capWrittenA = -1, capWrittenB = -1;

    public CoyoteDevice(DeviceCfg c, BluetoothDevice d, Listener l) { super(c, d, l); }

    @Override public int cap() { return capWrittenA < 0 ? 0 : capWrittenA; }

    @Override
    protected void afterConnect() { writeCap(); }

    @Override protected byte[] simReply(byte[] d) {
        return (d[0] & 0xFF) == 0xB0 && (d[1] & 0x0F) != 0 ? new byte[]{(byte) 0xB1, (byte) ((d[1] & 0xFF) >> 4), d[2], d[3]} : null;
    }

    private static int capB(DeviceCfg c) { return c.second ? c.chan(1).max : 0; }

    /** BF soft caps (A and B separately); rewritten on every (re)connect and whenever a max changes. */
    public void writeCap() {
        DeviceCfg c = cfg;
        int capA = c.a.max, capB = capB(c);
        enqueue(Protocol.buildBF(capA, capB, Settings.FREQ_BALANCE, Settings.FREQ_BALANCE, Settings.INTENSITY_BALANCE, Settings.INTENSITY_BALANCE));
        capWrittenA = capA; capWrittenB = capB;
        listener.onLog(label + ": soft cap A=" + capA + " B=" + capB);
    }

    @Override
    protected void onNotify(byte[] data) {
        int[] p = Protocol.parseB1(data);
        if (p == null) return;
        if (p[0] != 0 && p[0] == pendingSeq) {
            pendingSeq = -1;
            // the box's own word on what it is running: differs from what we asked = clamped by a cap or refused
            if (p[1] != strength || p[2] != strengthB)
                listener.onLog(label + " REPORTS A=" + p[1] + " B=" + p[2] + " (asked A=" + strength + " B=" + strengthB + ", caps A=" + capWrittenA + " B=" + capWrittenB + ")");
            else listener.onLog(label + " confirms A=" + p[1] + " B=" + p[2]);
        }
        if (p[0] == 0 && (p[1] != actualA || p[2] != actualB)) listener.onLog(label + " wheel: A=" + p[1] + " B=" + p[2]);
        actualA = p[1]; actualB = p[2];
    }

    @Override
    public boolean strengthChangeAllowed() {
        if (pendingSeq < 0) return true;
        if (System.nanoTime() - pendingSince > 500_000_000L) { pendingSeq = -1; return true; }
        return false;
    }

    @Override
    public int targetStrength(double x, int offset, Settings.ChannelCfg c) {
        int v = (cfg.follow || c.randomLevel) ? (int) Math.round(c.min + x * (c.max - c.min)) : c.min;
        v += offset;
        return Math.max(0, Math.min(c.max, v));
    }

    @Override
    public void sendFrame(int sa, int sb, boolean setStrength, int[] fa, int[] ia, int[] fb, int[] ib) {
        if (!connected) return;
        DeviceCfg c = cfg;
        if (capWrittenA != c.a.max || capWrittenB != capB(c)) writeCap();
        int sq = 0, mode = 0;
        if (setStrength) {
            seq = seq % 15 + 1;
            sq = seq; mode = 0b1111;
            pendingSeq = sq; pendingSince = System.nanoTime();
            this.strength = sa; this.strengthB = sb;
        }
        enqueue(Protocol.buildB0(sq, mode, sa, c.second ? sb : 0, fa, ia, fb, ib));
    }
}
