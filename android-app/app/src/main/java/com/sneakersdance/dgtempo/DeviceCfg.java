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
    // Chalk Cage, outside the cage (docs: fix-plans/3-chalk-cage-outside). Decided in CageOutputs.
    public volatile boolean cageShockOut = true;              // e-stim: shock while outside (at cageLevel, default MAX)
    public volatile boolean cageVibIn = true, cageVibOut = false;   // Opossum: vibrate inside / outside the cage
    // Multiple Choice Trivia (docs: fix-plans/5-trivia-mode). Decided in TriviaOutputs.
    public volatile boolean triviaShock = true;               // e-stim: shock on a wrong answer / time up
    public volatile int triviaLevel = -1;                     // e-stim: -1 = the channel's in-app MAX (never above it)
    public volatile boolean triviaReward = true;              // Opossum: vibrate as the reward for right answers
    public static final String K_TRIVIA_SHOCK = "trShock", K_TRIVIA_LEVEL = "trLevel", K_TRIVIA_REWARD = "trReward";
    /** Per-box pref names (stored as dev_<addr>_<name>). */
    public static final String K_CAGE_LEVEL = "cage", K_DANCE_LEVEL = "dance", K_SHOCK_OUT = "cageShock", K_VIB_IN = "vibIn", K_VIB_OUT = "vibOut";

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

    static String key(String addr, String k) { return "dev_" + addr + "_" + k; }
    String key(String k) { return key(addr, k); }

    void load(SharedPreferences p) {
        btName = p.getString(key(addr, "bt"), ""); nick = p.getString(key(addr, "nick"), ""); num = p.getInt(key(addr, "num"), 1);
        link = p.getBoolean(key(addr, "link"), true); second = p.getBoolean(key(addr, "second"), true);
        enabled = p.getBoolean(key(addr, "enabled"), true); follow = p.getBoolean(key(addr, "follow"), true);
        cageLevel = p.getInt(key(addr, K_CAGE_LEVEL), -1); danceLevel = p.getInt(key(addr, K_DANCE_LEVEL), -1);
        cageShockOut = p.getBoolean(key(addr, K_SHOCK_OUT), true);
        cageVibIn = p.getBoolean(key(addr, K_VIB_IN), true); cageVibOut = p.getBoolean(key(addr, K_VIB_OUT), false);
        triviaShock = p.getBoolean(key(addr, K_TRIVIA_SHOCK), true); triviaLevel = p.getInt(key(addr, K_TRIVIA_LEVEL), -1);
        triviaReward = p.getBoolean(key(addr, K_TRIVIA_REWARD), true);
        a.load(p, "_" + addr + "_A", a); b.load(p, "_" + addr + "_B", a);
        known = true;
    }

    void save(SharedPreferences.Editor e) {
        e.putString(key(addr, "kind"), kind).putString(key(addr, "bt"), btName).putString(key(addr, "nick"), nick).putInt(key(addr, "num"), num)
                .putBoolean(key(addr, "link"), link).putBoolean(key(addr, "second"), second)
                .putBoolean(key(addr, "enabled"), enabled).putBoolean(key(addr, "follow"), follow)
                .putInt(key(addr, K_CAGE_LEVEL), cageLevel).putInt(key(addr, K_DANCE_LEVEL), danceLevel)
                .putBoolean(key(addr, K_SHOCK_OUT), cageShockOut).putBoolean(key(addr, K_VIB_IN), cageVibIn).putBoolean(key(addr, K_VIB_OUT), cageVibOut);
        e.putBoolean(key(addr, K_TRIVIA_SHOCK), triviaShock).putInt(key(addr, K_TRIVIA_LEVEL), triviaLevel).putBoolean(key(addr, K_TRIVIA_REWARD), triviaReward);
        a.save(e, "_" + addr + "_A"); b.save(e, "_" + addr + "_B");
    }

    /** Address of the simulated box of a kind. */
    static String simAddr(String kind) { return "sim-" + kind; }
    /** Not a real box: nothing is sent, nothing is remembered. */
    public boolean sim() { return addr.startsWith("sim-"); }

    static String kindOf(SharedPreferences p, String addr) { return p.getString(key(addr, "kind"), ""); }
}
