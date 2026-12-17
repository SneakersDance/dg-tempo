package com.sneakersdance.dgtempo;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.Context;
import android.os.Build;

import java.util.ArrayDeque;

/**
 * One device over GATT (DG-Lab by default; other makes override the UUIDs). Writes go through a queue (Android allows one outstanding GATT op);
 * frames are written without response for lowest latency. Subclasses implement the per-device frames.
 */
@SuppressLint("MissingPermission")
public abstract class BleDevice {
    public interface Listener {
        void onLog(String msg);
        void onConnected(BleDevice d);
        void onDisconnected(BleDevice d);
        /** Something shown in the device list changed (battery). */
        default void onInfo(BleDevice d) {}
        /** Every retry failed: the box is busy, off, or the phone has no Bluetooth connection left to give. */
        default void onConnectFailed(BleDevice d) {}
    }

    public final String kind;
    public final BluetoothDevice device;
    public String name = "";
    protected final Listener listener;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic wChar, nChar, battChar;
    private int writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private boolean writing = false;
    public volatile boolean connected = false;
    public volatile int battery = -1;
    public volatile int actualA = 0, actualB = 0;
    public volatile int strength = -1;       // last channel-A strength we commanded (-1 = force a write)
    public volatile int strengthB = -1;      // last channel-B strength we commanded
    public volatile long frames = 0, dropped = 0;
    /** Link lost (or never up) and Android is waiting in the background for the device to advertise again. */
    public volatile boolean waiting = false;

    /** Link was up since the last onDisconnected: only then does losing it matter to the session. */
    public volatile boolean wasUp = false;

    /** This box's own name, strength and feel. Replaced when the settings are reset. */
    public volatile DeviceCfg cfg;
    public final String label;

    // ---- live output of this box, written by the frame loop, read by the UI
    public static final int HIST_SLOTS = 120;                // 3 s of 25 ms slots, 0..1 of the cap
    public final float[] hist = new float[HIST_SLOTS];
    public volatile float strengthNorm = 0;
    public volatile int slotNow = 0;
    public volatile double testUntil = 0;                    // end of a test pulse on this box
    // random level per channel, drawn one pulse ahead so the preview can show it
    final double[] randX = {-1, -1}, nextRandAt = {0, 0};

    protected BleDevice(DeviceCfg cfg, BluetoothDevice device, Listener listener) {
        this.kind = cfg.kind; this.cfg = cfg; this.label = cfg.label(); this.device = device; this.listener = listener;
    }

    public void useSettings(Settings s, DeviceCfg c) { settings = s; cfg = c; }

    void record(int histPos, int level, int cap, int[] inten) {
        float sn = cap <= 0 ? 0 : Math.min(1f, level / (float) cap);
        for (int j = 0; j < 4; j++) hist[(histPos + j) % HIST_SLOTS] = sn * inten[j] / 100f;
        strengthNorm = sn; slotNow = inten[3];
    }

    public String address() { return cfg.addr; }
    /** No box behind it: everything runs as usual, but the frames end here. */
    public boolean sim() { return device == null; }
    /** What a real box would answer to this write, null = nothing. */
    protected byte[] simReply(byte[] written) { return null; }

    public abstract int cap();
    /** Strength for one channel given the 0..1 tempo/random position and that channel's dials. */
    public abstract int targetStrength(double x, int offset, Settings.ChannelCfg c);
    /** One 100 ms frame: per-slot frequency + intensity for A and B. */
    public abstract void sendFrame(int sa, int sb, boolean setStrength, int[] fa, int[] ia, int[] fb, int[] ib);
    protected abstract void afterConnect();
    protected abstract void onNotify(byte[] data);
    public boolean strengthChangeAllowed() { return true; }
    protected java.util.UUID serviceUuid() { return Protocol.SERVICE; }
    protected java.util.UUID writeUuid() { return Protocol.CHAR_WRITE; }
    protected java.util.UUID notifyUuid() { return Protocol.CHAR_NOTIFY; }
    protected boolean wantsBond() { return true; }
    /** Output frames: the ones that may be dropped when the write queue backs up. */
    protected boolean isFrame(byte[] d) { return (d[0] & 0xFF) == 0xB0; }
    /** Last write before we close the link on purpose: output to zero. */
    protected void sendOff() {
        sendFrame(0, 0, true, new int[]{10, 10, 10, 10}, new int[4], new int[]{10, 10, 10, 10}, new int[4]);
    }
    protected void onLinkDown() {}

    private volatile Settings settings;
    private Context ctx;
    private int retries = 0;
    private volatile boolean userDisconnect = false;

    public void connect(Context ctx, Settings s) { connect(ctx, s, false); }

    /** auto = true: no timeout, Android connects whenever the device shows up (remembered device, power cycle). */
    public void connect(Context ctx, Settings s, boolean auto) {
        this.ctx = ctx;
        settings = s;
        userDisconnect = false;
        if (sim()) { up(": simulated, nothing is sent"); return; }
        waiting = auto;
        listener.onLog(label + (auto ? ": waiting for " : ": connecting ") + device.getAddress()
                + (device.getBondState() == BluetoothDevice.BOND_BONDED ? " (paired)" : ""));
        gatt = device.connectGatt(ctx, auto, callback, BluetoothDevice.TRANSPORT_LE);
    }

    private void up(String how) {
        retries = 0;
        waiting = false;
        connected = true;
        wasUp = true;
        bondIfWanted();
        strength = -1;
        afterConnect();
        listener.onLog(label + how);
        listener.onConnected(this);
    }

    public boolean bonded() { return !sim() && device.getBondState() == BluetoothDevice.BOND_BONDED; }

    /** Ask Android to pair (Just Works). A paired device keeps our identity key and still recognises this
     *  phone after its Bluetooth address rotates - without that, DG-Lab boxes only accept the last address
     *  they saw and must be reset before every new session. */
    private void bondIfWanted() {
        if (sim() || settings == null || !settings.bleBond || !wantsBond()) return;
        int st = device.getBondState();
        if (st != BluetoothDevice.BOND_NONE) return;
        boolean ok = false;
        try { ok = device.createBond(); } catch (Exception ignored) {}
        listener.onLog(label + (ok ? ": pairing with the phone ..." : ": pairing request rejected"));
    }

    static String gattStatus(int st) {
        switch (st) {
            case 0: return "ok";
            case 8: return "8 connection timeout";
            case 19: return "19 remote closed the link";
            case 22: return "22 local closed the link";
            case 34: return "34 LMP timeout";
            case 62: return "62 failed to establish (device busy / not advertising?)";
            case 133: return "133 GATT error (scan running, or device already connected elsewhere)";
            case 147: return "147 connection failed to establish";
            default: return String.valueOf(st);
        }
    }

    public void disconnect() {
        userDisconnect = true;
        waiting = false;
        if (sim()) {
            if (connected) sendOff();
            connected = false;
            onLinkDown();
            listener.onDisconnected(this);
            return;
        }
        BluetoothGatt g = gatt;
        if (g == null) return;
        if (!connected) {                                  // pending / background connect: just drop it
            gatt = null;
            try { g.disconnect(); } catch (Exception ignored) {}
            try { g.close(); } catch (Exception ignored) {}
            listener.onDisconnected(this);
            return;
        }
        if (connected) {
            try { sendOff(); } catch (Exception ignored) {}
        }
        connected = false;
        new Thread(() -> {
            try { Thread.sleep(150); } catch (InterruptedException ignored) {}
            try { g.disconnect(); } catch (Exception ignored) {}
        }).start();
    }

    /** Queue a write. Old waveform frames are dropped if the queue backs up (keeps latency bounded). */
    protected void enqueue(byte[] data) {
        if (sim()) {
            frames++;
            byte[] r = simReply(data);
            if (r != null) onNotify(r);
            return;
        }
        synchronized (queue) {
            if (queue.size() >= 6) {
                queue.removeIf(this::isFrame);
                dropped++;
            }
            queue.addLast(data);
        }
        writeNext();
    }

    private void writeNext() {
        byte[] d;
        BluetoothGatt g = gatt;
        synchronized (queue) {
            if (writing || g == null || wChar == null) return;
            d = queue.pollFirst();
            if (d == null) return;
            writing = true;
        }
        boolean ok;
        if (Build.VERSION.SDK_INT >= 33) {
            ok = g.writeCharacteristic(wChar, d, writeType) == BluetoothStatusCodes.SUCCESS;
        } else {
            wChar.setWriteType(writeType);
            wChar.setValue(d);
            ok = g.writeCharacteristic(wChar);
        }
        if (!ok) {
            synchronized (queue) { writing = false; }
            listener.onLog(label + ": write rejected");
        }
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
                g.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                boolean was = connected;
                connected = false;
                onLinkDown();
                synchronized (queue) { queue.clear(); writing = false; }
                try { g.close(); } catch (Exception ignored) {}
                gatt = null; wChar = null;
                listener.onLog(label + ": disconnected (" + gattStatus(status) + ")");
                if (!userDisconnect && (was || waiting) && ctx != null) {
                    // link dropped (device switched off, out of range): keep the device and wait for it in the background
                    listener.onDisconnected(BleDevice.this);
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                        if (!userDisconnect && gatt == null) connect(ctx, settings, true);
                    }, 500);
                    return;
                }
                if (!was && !userDisconnect && retries < 3) {
                    retries++;
                    listener.onLog(label + ": retrying connect " + retries + "/3 ...");
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                        if (!userDisconnect && gatt == null)
                            gatt = device.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE);
                    }, 1200);
                    return;
                }
                listener.onDisconnected(BleDevice.this);
                if (!was && !userDisconnect) listener.onConnectFailed(BleDevice.this);
                if (!was && status != 0) listener.onLog(label + ": connect failed - power-cycle the box, make sure nothing else (app / laptop) holds it, then tap CONNECT");
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService svc = g.getService(serviceUuid());
            if (svc == null) {
                listener.onLog(label + ": service " + serviceUuid().toString().substring(4, 8) + " not found");
                g.disconnect();
                return;
            }
            wChar = svc.getCharacteristic(writeUuid());
            nChar = svc.getCharacteristic(notifyUuid());
            BluetoothGattService bs = g.getService(Protocol.BATTERY_SERVICE);
            battChar = bs == null ? null : bs.getCharacteristic(Protocol.CHAR_BATTERY);
            if (wChar == null || nChar == null) {
                listener.onLog(label + ": characteristics missing");
                g.disconnect();
                return;
            }
            boolean noRsp = (wChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0;
            writeType = noRsp ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
            g.setCharacteristicNotification(nChar, true);
            BluetoothGattDescriptor cccd = nChar.getDescriptor(Protocol.CCCD);
            if (cccd != null) {
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                } else {
                    cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    g.writeDescriptor(cccd);
                }
            } else {
                readBatteryOrFinish(g);
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            readBatteryOrFinish(g);
        }

        private void readBatteryOrFinish(BluetoothGatt g) {
            if (battChar != null && g.readCharacteristic(battChar)) return;
            finishConnect();
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value, int status) {
            if (value != null && value.length > 0) battery = value[0] & 0xFF;
            finishConnect();
        }

        @Override @SuppressWarnings("deprecation")
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (Build.VERSION.SDK_INT < 33) onCharacteristicRead(g, c, c.getValue(), status);
        }

        private void finishConnect() {
            up(": connected, battery " + (battery < 0 ? "?" : battery + "%")
                    + (writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE ? ", write-no-rsp" : ", write-rsp"));
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            synchronized (queue) { writing = false; }
            frames++;
            writeNext();
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            onNotify(value);
        }

        @Override @SuppressWarnings("deprecation")
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT < 33) onNotify(c.getValue());
        }
    };
}
