package com.sneakersdance.dgtempo;

import android.bluetooth.BluetoothDevice;

/**
 * A PawPrints button as a movement sensor, and (Multiple Choice Trivia) as an answer button. It never outputs anything: the frame methods are empty and the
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
    /** Called with (address, time) on each press of the button (PawPress: released -> pressed, 300 ms debounce). */
    volatile java.util.function.BiConsumer<String, Double> onPress;
    private final PawPress press = new PawPress();
    /** Simulated button: readings left that report the button down ("Press" in the device list). */
    private volatile int simDown = 0;
    /** Lights in this colour instead of the button's own (Trivia letters A red, B green, C blue); -1 = its own. */
    private volatile int lightOverride = -1;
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
        lastSeq = -1; missed = 0; meter.clear(); edge.reset(); press.reset();
        // The button disconnects unless a 0x50 follows the connect at once: "no trigger" first, then raw readings.
        enqueue(PawProtocol.noTrigger(paw.color));
        enqueue(PawProtocol.rawMode(lightColor()));
        enqueue(PawProtocol.light(lightColor()));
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
        meter.add(now, r.accel);
        java.util.function.BiConsumer<String, Double> p = onPress;
        if (press.step(r.button, now) && p != null) p.accept(address(), now);     // only Trivia listens to presses
        double level = paw.dance >= 0 ? paw.dance : ButtonRule.DEFAULT_DANCE;
        java.util.function.BiConsumer<String, Double> s = onSpike;
        if (edge.step(r.accel, level) && s != null) s.accept(address(), now);
    }

    /** Flash the shoulder lights for a few seconds, to see which button is which. */
    public void find() {
        enqueue(PawProtocol.flash(lightColor(), PawProtocol.WHITE));
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (connected) enqueue(PawProtocol.light(lightColor()));
        }, 4000);
    }

    private int lightColor() { int o = lightOverride; return o >= 0 ? o : paw.color; }

    /** Trivia: light in this letter colour (-1 = back to the button's own colour). Raw mode stays on. */
    public void setLightOverride(int color) {
        if (lightOverride == color) return;
        lightOverride = color;
        applyColor();
    }

    /** New colour: main indicator (keeps raw mode on) and shoulder lights. */
    public void applyColor() {
        if (!connected) return;
        enqueue(PawProtocol.rawMode(lightColor()));
        enqueue(PawProtocol.light(lightColor()));
    }

    /** Simulated button: hold it down for two readings (200 ms), like a short press. */
    public void simPress() { if (sim()) simDown = 2; }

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
            int btn = simDown > 0 ? 1 : 0;
            if (simDown > 0) simDown--;
            onNotify(new byte[]{(byte) 0xD0, (byte) paw.color, (byte) seq[0], (byte) btn, (byte) v, 0, 0, 0, 0});
        }, 100, 100, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void stopSim() { if (simTicker != null) { simTicker.shutdownNow(); simTicker = null; } }
}
