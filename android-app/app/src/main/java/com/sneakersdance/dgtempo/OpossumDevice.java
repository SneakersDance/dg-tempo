package com.sneakersdance.dgtempo;

import android.bluetooth.BluetoothDevice;

/** Opossum 负鼠 vibration controller (47L127000): same B0 frame shape, B3 intensity, B2 display. */
public final class OpossumDevice extends BleDevice {
    public OpossumDevice(DeviceCfg c, BluetoothDevice d, Listener l) { super(c, d, l); }

    @Override public int cap() {
        DeviceCfg c = cfg;
        return c.follow ? c.a.max : 200;
    }

    @Override protected void afterConnect() {}
    @Override protected byte[] simReply(byte[] d) {
        return (d[0] & 0xFF) == 0xB3 ? new byte[]{d[0], d[1], (d[2] & 0xFF) == 0xFF ? (byte) actualB : d[2]} : null;
    }

    @Override
    protected void onNotify(byte[] data) {
        int[] p = Protocol.parseOpossumB3(data);
        if (p == null) return;
        if ((p[0] != actualA || p[1] != actualB) && p[0] != strength) listener.onLog(label + " button: A=" + p[0] + " B=" + p[1]);
        actualA = p[0]; actualB = p[1];
    }

    @Override
    public int targetStrength(double x, int offset, Settings.ChannelCfg c) {
        int v = cfg.follow ? (int) Math.round(c.min + x * (c.max - c.min)) : c.manual;
        return Math.max(0, Math.min(200, v));
    }

    @Override
    public void sendFrame(int sa, int sb, boolean setStrength, int[] fa, int[] ia, int[] fb, int[] ib) {
        if (!connected) return;
        boolean both = cfg.second;
        if (setStrength || (both && actualB != sb && sb > 0)) {
            enqueue(Protocol.buildOpossumB3(sa, both ? sb : 0xFF));
            enqueue(Protocol.buildOpossumB2(sa, both ? sb : actualB));
            this.strength = sa; this.strengthB = sb;
            if (both) actualB = sb;
        }
        enqueue(Protocol.buildOpossumB0(ia, ib));
    }
}
