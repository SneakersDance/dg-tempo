package com.sneakersdance.dgtempo;

import android.content.SharedPreferences;

/**
 * Everything the app remembers about ONE box, keyed by its Bluetooth address: its name, its own strength and its own
 * feel. When it fires is not here: those rules are shared by all boxes of a family (see Settings).
 */
public final class DeviceCfg {
    public final String addr, kind;
    public String btName = "";          // advertised name (the same for every box of a model)
    public volatile String nick = "";   // the user's name for it
    public int num = 1;                 // 1, 2, 3 ... within its kind
    public boolean known = false;       // has connected at least once: listed and saved
    public final Settings.ChannelCfg a, b;
    public volatile boolean link = true, second = true, enabled = true;
    public volatile boolean follow = true;                    // strength follows the tempo
    public volatile int cageLevel = -1, danceLevel = -1;      // Chalk Cage: -1 = this box's MAX / same as cageLevel

    public DeviceCfg(String kind, String addr) {
        this.kind = kind; this.addr = addr;
        a = defaults(kind); b = defaults(kind);
    }

    /** E-stim always starts at the bottom of the scale: a new box never inherits the level of another one. */
    static Settings.ChannelCfg defaults(String kind) {
        if ("opossum".equals(kind)) return new Settings.ChannelCfg(200, 200, 200, 3000, "BEAT", false);
        return new Settings.ChannelCfg(1, 2, 0, 150, "yokonex".equals(kind) ? Waveforms.SIMPLE_ID : "PULSATING", true);
    }

    /** Effective dials of a channel (0 = A, 1 = B). Linked: B uses A's dials. */
    public Settings.ChannelCfg chan(int ch) { return ch == 0 || link ? a : b; }
    public void setLinked(boolean v) { link = v; if (v) b.copyFrom(a); }
    /** Longest pulse of the active channels. */
    public int burstMs() { return second ? Math.max(a.burstMs, chan(1).burstMs) : a.burstMs; }
    public int scale() { return "yokonex".equals(kind) ? YokonexProtocol.MAX_LEVEL : 200; }

    public static String kindName(String kind) { return "coyote".equals(kind) ? "Coyote" : "yokonex".equals(kind) ? "YokoNex" : "pawprints".equals(kind) ? "PawPrints" : "Opossum"; }
    public String label() { return kindName(kind) + " " + (sim() ? "SIM" : num); }
    /** "C1", "Y2", "O1": for tight spots. */
    public String tag() { return kindName(kind).charAt(0) + (sim() ? "-SIM" : String.valueOf(num)); }
    public String title() { return nick.trim().isEmpty() ? label() : label() + " · " + nick.trim(); }

    /** Take over how another box of the same kind feels. Strength stays as it is. */
    public void copyFeel(DeviceCfg o) {
        for (int ch = 0; ch < 2; ch++) {
            Settings.ChannelCfg to = ch == 0 ? a : b, from = o.chan(ch);
            to.intensity = from.intensity; to.freq = from.freq; to.burstMs = from.burstMs; to.wave = from.wave;
            to.continuous = from.continuous; to.pulseUs = from.pulseUs; to.gyroWave = from.gyroWave;
        }
    }

    /** Level in Chalk Cage mode, never above the channel's MAX. */
    public int cageStrength(Settings.ChannelCfg c, boolean danceOnly) {
        if ("opossum".equals(kind)) return follow ? c.max : c.manual;
        int lvl = danceOnly && danceLevel >= 0 ? danceLevel : cageLevel;
        return Math.max(0, Math.min(c.max, lvl < 0 ? c.max : lvl));
    }

    private static String key(String addr, String k) { return "dev_" + addr + "_" + k; }

    void load(SharedPreferences p) {
        btName = p.getString(key(addr, "bt"), ""); nick = p.getString(key(addr, "nick"), ""); num = p.getInt(key(addr, "num"), 1);
        link = p.getBoolean(key(addr, "link"), true); second = p.getBoolean(key(addr, "second"), true);
        enabled = p.getBoolean(key(addr, "enabled"), true); follow = p.getBoolean(key(addr, "follow"), true);
        cageLevel = p.getInt(key(addr, "cage"), -1); danceLevel = p.getInt(key(addr, "dance"), -1);
        a.load(p, "_" + addr + "_A", a); b.load(p, "_" + addr + "_B", a);
        known = true;
    }

    void save(SharedPreferences.Editor e) {
        e.putString(key(addr, "kind"), kind).putString(key(addr, "bt"), btName).putString(key(addr, "nick"), nick).putInt(key(addr, "num"), num)
                .putBoolean(key(addr, "link"), link).putBoolean(key(addr, "second"), second)
                .putBoolean(key(addr, "enabled"), enabled).putBoolean(key(addr, "follow"), follow)
                .putInt(key(addr, "cage"), cageLevel).putInt(key(addr, "dance"), danceLevel);
        a.save(e, "_" + addr + "_A"); b.save(e, "_" + addr + "_B");
    }

    /** Address of the simulated box of a kind. */
    static String simAddr(String kind) { return "sim-" + kind; }
    /** Not a real box: nothing is sent, nothing is remembered. */
    public boolean sim() { return addr.startsWith("sim-"); }

    static String kindOf(SharedPreferences p, String addr) { return p.getString(key(addr, "kind"), ""); }
}
