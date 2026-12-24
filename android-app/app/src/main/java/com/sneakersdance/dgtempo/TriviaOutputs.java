package com.sneakersdance.dgtempo;

/**
 * Multiple Choice Trivia: what each box does right now, pure and unit-tested (TriviaGameTest). BeatService asks this,
 * and only this, whether a box is on in trivia mode and at what level, so the tests cover the real decision path.
 *
 * Coyote / YokoNex: on while the game shocks (wrong answer / time up), the session is live and the box's
 * "Shock on wrong answer" switch is on; level = the box's trivia level (-1 = the channel's in-app MAX), never above MAX.
 * Opossum: on while reward time is left and its "Vibrate as a reward" switch is on, at its manual level.
 */
public final class TriviaOutputs {
    private TriviaOutputs() {}

    public static boolean on(DeviceCfg d, boolean live, boolean shock, boolean reward) {
        if (!live) return false;
        return Settings.estim(d.kind) ? shock && d.triviaShock : reward && d.triviaReward;
    }

    /** E-stim: the box's trivia level, -1 = MAX; never above the channel's in-app MAX. Opossum: its manual level. */
    public static int level(DeviceCfg d, Settings.ChannelCfg c) {
        if (!Settings.estim(d.kind)) return Math.max(0, Math.min(200, c.manual));
        int max = CageOutputs.maxLevel(c);
        return Math.max(0, Math.min(max, d.triviaLevel < 0 ? max : d.triviaLevel));
    }

    public static CageOutputs.Box box(DeviceCfg d, boolean live, boolean shock, boolean reward) {
        CageOutputs.Box b = new CageOutputs.Box();
        b.on = on(d, live, shock, reward);
        if (b.on) for (int ch = 0; ch < 2; ch++) b.level[ch] = level(d, d.chan(ch));
        return b;
    }
}
