package com.sneakersdance.dgtempo;

import android.bluetooth.BluetoothDevice;

/**
 * A PawPrints button as a movement sensor. It never outputs anything: the frame methods are empty and the
 * service keeps buttons apart from the boxes it drives, so a button can neither arm nor stop a session.
 */
public final class PawDevice extends BleDevice {
    public final PawCfg paw;
    final ButtonRule.Meter meter = new ButtonRule.Meter();
    private int lastSeq = -1;
    public volatile long missed = 0;
    /** Simulated button only: how hard it "moves", 0..1, set from its row in the device list. */
    public volatile double simLevel = 0;
    /** Called with (address, time) when a reading rises above this button's dance level: one spike for hit detection. */
    volatile java.util.function.BiConsumer<String, Double> onSpike;
    private final HitDetector.Edge edge = new HitDetector.Edge();
    private java.util.concurrent.ScheduledExecutorService simTicker;

    PawDevice(PawCfg paw, BluetoothDevice device, Listener l) {
        super(cfgFor(paw), device, l);
        this.paw = paw;
    }

    private static DeviceCfg cfgFor(PawCfg p) {
        DeviceCfg c = new DeviceCfg("pawprints", p.addr);
        c.num = p.num;
        return c;
    }

    @Override protected boolean wantsBond() { return false; }       // the protocol documents no pairing
    @Override protected boolean isFrame(byte[] d) { return false; }  // nothing may be dropped: there are only commands
    @Override public int cap() { return 0; }
    @Override public int targetStrength(double x, int offset, Settings.ChannelCfg c) { return 0; }
    @Override public void sendFrame(int sa, int sb, boolean setStrength, int[] fa, int[] ia, int[] fb, int[] ib) {}
    @Override protected void sendOff() { enqueue(PawProtocol.noTrigger(paw.color)); }   // stop the 100 ms reports
    @Override public boolean strengthChangeAllowed() { return false; }

    @Override
    protected void afterConnect() {
        lastSeq = -1; missed = 0; meter.clear(); edge.reset();
        // The button disconnects unless a 0x50 follows the connect at once: "no trigger" first, then raw readings.
        enqueue(PawProtocol.noTrigger(paw.color));
        enqueue(PawProtocol.rawMode(paw.color));
        enqueue(PawProtocol.light(paw.color));
        if (sim()) startSim();
    }

    @Override protected void onLinkDown() { stopSim(); meter.clear(); }

    @Override
    protected void onNotify(byte[] data) {
        if (data == null || data.length == 0) return;
        int bat = PawProtocol.parseBattery(data);
        if (bat >= 0) { if (bat != battery) { battery = bat; listener.onInfo(this); } return; }
        PawProtocol.Reading r = PawProtocol.parseRaw(data);
        if (r == null) return;
        missed += PawProtocol.missed(lastSeq, r.seq);
        lastSeq = r.seq;
        double now = System.nanoTime() / 1e9;
        meter.add(now, r.accel);                                // the button state is ignored: a press does nothing
        double level = paw.dance >= 0 ? paw.dance : ButtonRule.DEFAULT_DANCE;
        java.util.function.BiConsumer<String, Double> s = onSpike;
        if (edge.step(r.accel, level) && s != null) s.accept(address(), now);
    }

    /** Flash the shoulder lights for a few seconds, to see which button is which. */
    public void find() {
        enqueue(PawProtocol.flash(paw.color, PawProtocol.WHITE));
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (connected) enqueue(PawProtocol.light(paw.color));
        }, 4000);
    }

    /** New colour: main indicator (keeps raw mode on) and shoulder lights. */
    public void applyColor() {
        if (!connected) return;
        enqueue(PawProtocol.rawMode(paw.color));
        enqueue(PawProtocol.light(paw.color));
    }

    /** 0..1 movement score of this button with its calibration. */
    public double score() { return ButtonRule.score(meter.peak(), paw.rest, paw.dance); }

    // ---- simulated button: readings every 100 ms around the calibrated (or default) levels
    @Override protected byte[] simReply(byte[] w) {
        if (w.length >= 1 && (w[0] & 0xFF) == 0x50) return new byte[]{0x51, w[1], 0x03, 100};
        return null;
    }

    private void startSim() {
        stopSim();
        java.util.Random rng = new java.util.Random();
        int[] seq = {0};
        simTicker = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        simTicker.scheduleAtFixedRate(() -> {
            if (!connected) return;
            double rest = paw.rest >= 0 ? paw.rest : ButtonRule.DEFAULT_REST, dance = paw.dance >= 0 ? paw.dance : ButtonRule.DEFAULT_DANCE;
            double a = rest * rng.nextDouble() + simLevel * (dance - rest) * (0.6 + 0.6 * rng.nextDouble());
            int v = (int) Math.max(0, Math.min(255, Math.round(a)));
            seq[0] = (seq[0] + 1) & 0xFF;
            onNotify(new byte[]{(byte) 0xD0, (byte) paw.color, (byte) seq[0], 0, (byte) v, 0, 0, 0, 0});
        }, 100, 100, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void stopSim() { if (simTicker != null) { simTicker.shutdownNow(); simTicker = null; } }
}
