package com.sneakersdance.dgtempo;

import android.content.SharedPreferences;

/** One remembered PawPrints button: the user's name for it, its light colour and its calibration. */
public final class PawCfg {
    public final String addr;
    public volatile String nick = "";
    public int num = 1;                              // Button 1, 2, 3 ...
    public volatile int color = PawProtocol.CYAN;
    /** Raw D0 acceleration (1 s peak) at rest and while dancing; -1 = not calibrated, use the defaults. */
    public volatile double rest = -1, dance = -1;
    public boolean known = false;                    // has connected at least once: listed and saved

    PawCfg(String addr) { this.addr = addr; }

    static String simAddr() { return "sim-paw"; }
    /** The simulated buttons: three, so Multiple Choice Trivia can be played with "buttons" on the emulator. */
    static String simAddr(int i) { return i <= 1 ? simAddr() : "sim-paw" + i; }
    public boolean sim() { return addr.startsWith("sim-"); }
    public boolean calibrated() { return rest >= 0 && dance >= 0; }

    /** "Left wrist", or "Button 2" until it has a name. */
    public String title(android.content.Context c) {
        String n = nick.trim();
        if (!n.isEmpty()) return n;
        if (sim()) return c.getString(R.string.paw_sim_name) + (num > 1000 ? " " + (num - 999) : "");
        return Lang.str(c, R.string.paw_default_name, num);
    }

    private static String key(String addr, String k) { return "paw_" + addr + "_" + k; }

    void load(SharedPreferences p) {
        nick = p.getString(key(addr, "nick"), ""); num = p.getInt(key(addr, "num"), 1);
        color = p.getInt(key(addr, "color"), PawProtocol.CYAN);
        rest = p.getFloat(key(addr, "rest"), -1); dance = p.getFloat(key(addr, "dance"), -1);
        known = true;
    }

    void save(SharedPreferences.Editor e) {
        e.putString(key(addr, "nick"), nick).putInt(key(addr, "num"), num).putInt(key(addr, "color"), color)
                .putFloat(key(addr, "rest"), (float) rest).putFloat(key(addr, "dance"), (float) dance);
    }

    static void remove(SharedPreferences p, SharedPreferences.Editor e, String addr) {
        for (String k : p.getAll().keySet()) if (k.startsWith("paw_" + addr + "_")) e.remove(k);
    }
}
