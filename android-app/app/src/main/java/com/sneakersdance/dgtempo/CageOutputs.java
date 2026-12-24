package com.sneakersdance.dgtempo;

/**
 * Chalk Cage: what each box does right now, pure and unit-tested (CageTest). BeatService asks this, and only this,
 * whether a box is on in cage mode and at what level, so the tests cover the real decision path.
 *
 * Defaults (owner decisions, docs fix-plans/3-chalk-cage-outside):
 * inside the cage Coyote / YokoNex are off (unless a dance / follow / gesture rule fires) and the Opossum vibrates;
 * outside, after the warning, Coyote / YokoNex shock continuously at the channel's in-app MAX until the player is back
 * inside, and the Opossum is off. Not armed, box not locked, or paused: everything off.
 *
 * Other game modes (e.g. trivia) can reuse {@link #shockLevel} / {@link #maxLevel} for "shock at the box's MAX".
 */
public final class CageOutputs {
    private CageOutputs() {}

    /** One box's output for this step. Levels are per channel (A, B), in device units, never above that channel's MAX. */
    public static final class Box {
        public boolean on;
        public final int[] level = new int[2];
        public int level(int ch) { return level[ch == 0 ? 0 : 1]; }
    }

    /** The rules' settings from the user's settings. @param followReady a video's poses are loaded (follow-the-video can judge) */
    public static CageLogic.Config config(Settings s, boolean followReady) {
        CageLogic.Config c = new CageLogic.Config();
        c.warnS = CageLogic.clampWarn(s.cageWarnS); c.shockS = s.cageShockS; c.shockMode = s.cageShockMode;
        c.outsideShare = s.cageOutsidePct / 100.0; c.minArea = s.cageMinAreaPct / 100.0;
        c.notDetectedIsOutside = s.cageNotDetOut; c.paused = s.cagePaused; c.locked = s.cageLocked;
        c.dance = s.cageDance; c.danceGraceS = s.cageDanceGraceS; c.danceMoveMin = s.cageDanceMovePct / 100.0;
        c.follow = s.cageFollow && followReady; c.followGraceS = s.cageFollowGraceS; c.followMaxErr = s.cageFollowDeg;
        if (s.cageGest) { c.follow = true; c.followGraceS = 0; c.followMaxErr = 90; }
        return c;
    }

    /** The game is live: armed, box locked, not paused (CageLogic reports IDLE otherwise). */
    public static boolean live(CageLogic.Out o) { return o != null && o.state != CageLogic.IDLE; }

    /** Is the player outside (the ~1 s majority vote), while the game is live? */
    public static boolean outside(CageLogic.Out o) { return live(o) && !o.inside; }

    /** E-stim: shocking because the player is outside (after the warning) and this box shocks outside. */
    public static boolean outsideShock(DeviceCfg d, CageLogic.Out o) { return live(o) && o.shock && d.cageShockOut; }

    /** Is this box on now? */
    public static boolean on(DeviceCfg d, CageLogic.Out o) {
        if (!live(o)) return false;
        if (Settings.estim(d.kind)) return outsideShock(d, o) || o.danceShock;
        return o.inside ? d.cageVibIn : d.cageVibOut;
    }

    /** The channel's in-app MAX (the Control page dial), never the device's physical maximum. */
    public static int maxLevel(Settings.ChannelCfg c) { return Math.max(0, c.max); }

    /** E-stim level outside the cage: the box's chosen level (-1 = MAX), never above the channel's MAX. */
    public static int shockLevel(DeviceCfg d, Settings.ChannelCfg c) { return d.cageStrength(c, false); }

    /** Level of one channel while the box is on (for the Opossum its vibration strength). */
    public static int level(DeviceCfg d, Settings.ChannelCfg c, CageLogic.Out o) {
        if (!Settings.estim(d.kind)) return d.cageStrength(c, false);
        boolean danceOnly = o != null && o.danceShock && !outsideShock(d, o);
        return d.cageStrength(c, danceOnly);
    }

    /** Everything about one box for this step. */
    public static Box box(DeviceCfg d, CageLogic.Out o) {
        Box b = new Box();
        b.on = on(d, o);
        if (b.on) for (int ch = 0; ch < 2; ch++) b.level[ch] = level(d, d.chan(ch), o);
        return b;
    }
}
