package com.sneakersdance.dgtempo;

import android.bluetooth.BluetoothDevice;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * YokoNex (役次元) e-stim box, gen 1 and gen 2. Triggers are the Coyote's; levels (0-276), frequency (Hz) and pulse
 * width (µs) are its own. The box has no soft cap and no documented timeout, so both live here: every write is
 * clamped to the channel's MAX dial, and output falls to 0 when frames stop.
 */
public final class YokonexDevice extends BleDevice {
    private static final double GEN1_GUARD_S = 1.0;      // wait this long for a gen 2 firmware reply before any gen 1 frame
    private volatile boolean gen1;
    private volatile double connectedAt = 0;
    private volatile Settings cfg;
    private volatile YokonexPacer pacer = new YokonexPacer();
    private ScheduledExecutorService ticker;
    private final int[] contact = {-1, -1};
    private int lastError = -1;

    public YokonexDevice(BluetoothDevice d, Listener l, String name) {
        super("yokonex", "YokoNex", d, l);
        this.name = name;
        gen1 = YokonexProtocol.isGen1Name(name);
    }

    @Override protected UUID serviceUuid() { return YokonexProtocol.SERVICE; }
    @Override protected UUID writeUuid() { return YokonexProtocol.CHAR_WRITE; }
    @Override protected UUID notifyUuid() { return YokonexProtocol.CHAR_NOTIFY; }
    @Override protected boolean wantsBond() { return false; }            // the protocol documents no pairing
    @Override protected boolean isFrame(byte[] d) { return d[0] == 0x35 && d[1] == 0x11; }
    @Override public int cap() { return cfg == null ? 0 : cfg.chan("yokonex", 0).max; }

    @Override
    protected synchronized void afterConnect(Settings s) {
        cfg = s;
        strengthB = -1;
        contact[0] = contact[1] = -1; lastError = -1;
        connectedAt = System.nanoTime() / 1e9;
        enqueue(YokonexProtocol.queryVersion());
        if (!gen1) write(0, 0);                          // the box may still be holding a level from before a link loss
        enqueue(YokonexProtocol.query(YokonexProtocol.Q_BATTERY));
        enqueue(YokonexProtocol.query(YokonexProtocol.Q_A));
        enqueue(YokonexProtocol.query(YokonexProtocol.Q_B));
        listener.onLog("YokoNex: using the gen " + (gen1 ? 1 : 2) + " protocol (name \"" + name + "\")");
        stopTicker();
        YokonexPacer p = pacer = new YokonexPacer();
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "dgtempo-yokonex");
            t.setPriority(Thread.MAX_PRIORITY);
            return t;
        });
        ticker.scheduleAtFixedRate(() -> {
            try {
                double now = System.nanoTime() / 1e9;
                if (!connected || (gen1 && now - connectedAt < GEN1_GUARD_S)) return;
                int[] l = p.next(now);
                if (l != null) write(l[0], l[1]);
            } catch (Exception e) { listener.onLog("YokoNex: " + e); }
        }, 0, 25, TimeUnit.MILLISECONDS);
    }

    private synchronized void stopTicker() { if (ticker != null) { ticker.shutdownNow(); ticker = null; } }

    @Override protected void onLinkDown() { stopTicker(); actualA = actualB = 0; }

    @Override
    protected void sendOff() {
        stopTicker();                                    // nothing may follow the OFF
        if (gen1 && System.nanoTime() / 1e9 - connectedAt < GEN1_GUARD_S) return;      // nothing was sent yet
        write(0, 0);
        // the box may ignore a command within 100 ms of the previous one: say it again before the link closes (150 ms)
        new Thread(() -> {
            try { Thread.sleep(110); } catch (InterruptedException ignored) {}
            write(0, 0);
        }).start();
    }

    /** The only place that writes levels. Clamps to the live MAX dials. */
    private void write(int la, int lb) {
        Settings s = cfg;
        Settings.ChannelCfg a = s.chan("yokonex", 0), b = s.chan("yokonex", 1);
        la = Math.min(la, a.max);
        lb = s.ykChannelB ? Math.min(lb, b.max) : 0;
        if (!gen1) enqueue(YokonexProtocol.gen2(la, a.freq, a.pulseUs, lb, b.freq, b.pulseUs));
        else if (la == lb && (la == 0 || a.freq == b.freq && a.pulseUs == b.pulseUs)) enqueue(YokonexProtocol.gen1(3, la, a.freq, a.pulseUs));
        else {
            enqueue(YokonexProtocol.gen1(1, la, a.freq, a.pulseUs));
            enqueue(YokonexProtocol.gen1(2, lb, b.freq, b.pulseUs));
        }
    }

    @Override
    protected void onNotify(byte[] data) {
        if (YokonexProtocol.isVersionReply(data)) {
            if (gen1) { gen1 = false; listener.onLog("YokoNex: box answers as gen 2 - switched protocol"); }
            return;
        }
        int[] p = YokonexProtocol.parse(data);
        if (p == null) return;
        if (p[0] == YokonexProtocol.Q_BATTERY) {
            if (battery != p[1]) { battery = p[1]; listener.onInfo(this); }
        } else if (p[0] == YokonexProtocol.R_ERROR) {
            if (lastError != p[1]) listener.onLog("YokoNex: box REJECTED a command (error " + p[1] + ")");
            lastError = p[1];
        } else {
            int ch = p[0] - 1, on = p[1] == 0 ? 0 : 1;
            if (ch == 0) actualA = p[2]; else actualB = p[2];
            if (contact[ch] != on) listener.onLog("YokoNex: electrodes " + (ch == 0 ? "A" : "B") + (on == 1 ? " attached" : " NOT attached"));
            contact[ch] = on;
        }
    }

    @Override
    public int targetStrength(double x, int offset, Settings s, Settings.ChannelCfg c) {
        int v = (s.autoStrength || c.randomLevel) ? (int) Math.round(c.min + x * (c.max - c.min)) : c.min;
        return Math.max(0, Math.min(c.max, v));
    }

    @Override
    public void sendFrame(int sa, int sb, boolean setStrength, int[] fa, int[] ia, int[] fb, int[] ib, Settings s) {
        if (!connected) return;
        cfg = s;
        if (setStrength) { strength = sa; strengthB = sb; }
        int[] la = new int[4], lb = new int[4];
        for (int i = 0; i < 4; i++) { la[i] = Math.round(sa * ia[i] / 100f); lb[i] = Math.round(sb * ib[i] / 100f); }
        pacer.frame(System.nanoTime() / 1e9, la, lb);
    }
}
