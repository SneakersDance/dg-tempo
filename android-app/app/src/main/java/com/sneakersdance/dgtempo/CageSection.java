package com.sneakersdance.dgtempo;

import java.util.ArrayList;
import java.util.List;

/**
 * The "When outside the cage" section: which controls it shows, in order, as a plain list (no Android views), so
 * the Chalk Cage tab and each device's Control page draw the same settings from the same prefs, and CageTest can
 * assert they are there. These controls have been lost in UI refactors more than once: keep them in this list.
 */
public final class CageSection {
    private CageSection() {}

    public static final int MODE = 0, WARN = 1, LENGTH = 2, DEVICE = 3, SHOCK_OUT = 4, LEVEL = 5, MAX_HINT = 6, VIB_IN = 7, VIB_OUT = 8, NO_DEVICE = 9;

    /** One control: what it is, the pref it edits ("" for headers / hints), and its box (null = shared). */
    public static final class Item {
        public final int type; public final String key; public final DeviceCfg dev;
        Item(int type, String key, DeviceCfg dev) { this.type = type; this.key = key; this.dev = dev; }
        @Override public String toString() { return type + ":" + key; }
    }

    /** Shock-mode choices in the order shown, the default first. */
    public static final int[] MODES = {CageLogic.SHOCK_WHILE_OUTSIDE, CageLogic.SHOCK_FULL, CageLogic.SHOCK_STOP_EARLY, CageLogic.SHOCK_UNTIL_RETURN};
    public static int modeIndex(int mode) { for (int i = 0; i < MODES.length; i++) if (MODES[i] == mode) return i; return 0; }

    /** A Coyote / YokoNex MAX still this low gets a "raise it on the Control page" hint (new boxes start at 2). */
    public static boolean maxLow(DeviceCfg d) { return Settings.estim(d.kind) && d.a.max <= DeviceCfg.defaults(d.kind).max; }

    /** The whole section for the Chalk Cage tab: the shared rules, then one block per paired box. */
    public static List<Item> outside(Settings s, List<DeviceCfg> boxes) {
        List<Item> out = new ArrayList<>();
        out.add(new Item(MODE, "cageShockMode", null));
        out.add(new Item(WARN, "cageWarnS", null));
        if (CageLogic.fixedLength(s.cageShockMode)) out.add(new Item(LENGTH, "cageShockS", null));
        if (boxes.isEmpty()) out.add(new Item(NO_DEVICE, "", null));
        for (DeviceCfg d : boxes) {
            out.add(new Item(DEVICE, "", d));
            out.addAll(forDevice(d));
        }
        return out;
    }

    /** The per-box part: also shown in that box's Control page ("When it fires"). */
    public static List<Item> forDevice(DeviceCfg d) {
        List<Item> out = new ArrayList<>();
        if (Settings.estim(d.kind)) {
            out.add(new Item(SHOCK_OUT, d.key(DeviceCfg.K_SHOCK_OUT), d));
            if (d.cageShockOut) out.add(new Item(LEVEL, d.key(DeviceCfg.K_CAGE_LEVEL), d));
            if (maxLow(d)) out.add(new Item(MAX_HINT, "", d));
        } else {
            out.add(new Item(VIB_IN, d.key(DeviceCfg.K_VIB_IN), d));
            out.add(new Item(VIB_OUT, d.key(DeviceCfg.K_VIB_OUT), d));
        }
        return out;
    }

    /** The pref keys a list of items edits. */
    public static List<String> keys(List<Item> items) {
        List<String> k = new ArrayList<>();
        for (Item i : items) if (!i.key.isEmpty()) k.add(i.key);
        return k;
    }
}
