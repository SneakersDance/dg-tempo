package com.sneakersdance.dgtempo;

import java.util.List;
import java.util.Random;

/**
 * Follow-the-gestures, pure and unit-tested: shows one chosen gesture after another.
 * TIMED: do it within the limit or be shocked for the set time, and every further miss during the shock adds to it.
 * UNTIL_RIGHT: get into it within the limit and hold it; off the pose shocks until it is right again.
 * DANCE (dance mode is on too): as TIMED, but a missed gesture stays, with a fresh limit, until it is recognised.
 * Any rule: a gesture that has shocked the player for skipAfterS in all is too hard for them. It is skipped, its shock
 * ends, and it is not shown again until the game is re-armed.
 */
final class GestureGame {
    static final int TIMED = 0, UNTIL_RIGHT = 1, DANCE = 2;
    /** In the pose for this long = recognised. About three camera pictures, short enough to catch while dancing. */
    static final double RECOGNISE_S = 0.3;
    /** A body part the pose needs is out of sight for this long: move on, it could never be recognised. */
    static final double HIDDEN_S = 10;
    /** Extra time for the very first gesture, to get in place after arming. */
    static final double FIRST_S = 5;
    /** UNTIL_RIGHT: off the pose this long before the shock (one shaky picture does not count), and this long before giving up on it. */
    static final double GRACE_S = 1, GIVE_UP_S = 10;
    /** Missed gestures never add up to more than this. */
    static final double MAX_SHOCK_S = 60;
    /** Shocked this long in all while one gesture is shown: skip it. The default; the player sets skipAfterS. */
    static final int SKIP_AFTER_S = 60, SKIP_MIN_S = 10, SKIP_MAX_S = 300;
    double skipAfterS = SKIP_AFTER_S;

    private final Random rng;
    private Gesture now;
    private double last = -1, limit = 1, rest, rightFor, hiddenFor, offFor, need = RECOGNISE_S;
    /** Seconds the player has been shocked while this gesture was shown. */
    double zapped = 0;
    /** Gestures skipped as too hard since arming: not shown again. */
    private final java.util.Set<String> tooHard = new java.util.HashSet<>();
    int shown = 0, done = 0, missed = 0, skipped = 0;  // since arming
    double left = 0;                      // seconds left for this gesture
    double shockLeft = 0;                 // seconds of shock still to come
    private int rule = TIMED;
    boolean right = false;                // in the pose, or it was just recognised
    double off = Double.NaN;              // how far off right now, for display

    GestureGame(Random rng) { this.rng = rng; }

    Gesture now() { return now; }
    /** Recognised: the pause before the next gesture. */
    boolean recognised() { return now != null && rest > 0; }
    /** Time left as a share, for the bar. */
    double share() { return recognised() ? 1 : rightFor > 0 ? Math.min(1, rightFor / need) : Math.max(0, Math.min(1, left / limit)); }

    /** The player is being shocked for a gesture right now. */
    boolean shocking() { return shockLeft > 0 || offFor >= GRACE_S; }

    void reset() { now = null; shown = done = missed = skipped = 0; left = shockLeft = rest = rightFor = offFor = zapped = 0; off = Double.NaN; last = -1; right = false; tooHard.clear(); }

    private void next(List<Gesture> picked, double seconds) {
        List<Gesture> from = new java.util.ArrayList<>();
        for (Gesture g : picked) if (!tooHard.contains(g.id)) from.add(g);
        if (from.isEmpty()) { tooHard.clear(); from = picked; }         // every one was too hard: start over with all of them
        Gesture g;
        do g = from.get(rng.nextInt(from.size())); while (from.size() > 1 && now != null && g.id.equals(now.id));
        now = g; left = limit = Math.max(1, seconds); rest = rightFor = hiddenFor = offFor = zapped = 0; off = Double.NaN; right = false; shown++;
    }

    /**
     * @param on      armed, box locked, not paused
     * @param inside  seen, and where the player should be; otherwise the cage rule deals with them and all clocks here stand still
     * @param live    PoseMatch features of the player, null when no body is seen
     * @param rule    TIMED, UNTIL_RIGHT or DANCE
     * @param holdS   UNTIL_RIGHT: how long to hold each gesture
     */
    void step(double t, boolean on, boolean inside, List<Gesture> picked, float[] live, double tolerance, int limitS, int pauseS, int shockS, int holdS, int rule) {
        if (!on || picked.isEmpty()) { reset(); return; }
        double dt = last < 0 ? 0 : Math.max(0, Math.min(.3, t - last));
        last = t;
        boolean still = false;
        if (now != null) for (Gesture g : picked) if (g.id.equals(now.id)) { still = true; break; }
        if (!still) next(picked, limitS + (now == null ? FIRST_S : 0));
        if (rule != this.rule) { this.rule = rule; rightFor = offFor = 0; left = limit = Math.max(left, limitS); }      // switched mid-game: a fresh start
        need = rule == UNTIL_RIGHT ? Math.max(RECOGNISE_S, holdS) : RECOGNISE_S;
        if (!inside) { offFor = 0; right = rest > 0; off = Double.NaN; return; }
        if (shocking() && (zapped += dt) >= skipAfterS) {               // too hard for this player: move on and end its shock
            tooHard.add(now.id); skipped++; shockLeft = 0;
            next(picked, limitS);
            return;
        }
        shockLeft = Math.max(0, shockLeft - dt);
        if (rest > 0) {
            rest -= dt;
            if (rest <= 0) next(picked, limitS);
            return;
        }
        off = live == null ? Double.NaN : now.off(live);
        if (Double.isNaN(off)) {                                         // not seen well enough to judge: never a miss
            right = false; offFor = 0;
            if ((hiddenFor += dt) > HIDDEN_S) next(picked, limitS);
            return;
        }
        hiddenFor = 0;
        right = off <= tolerance;
        if (right) {
            offFor = 0;
            rightFor += dt;
            if (rightFor < need) return;
            done++;
            if (pauseS > 0) rest = pauseS; else next(picked, limitS);
            return;
        }
        if (rule != UNTIL_RIGHT) rightFor = 0;                           // a hold may be completed in parts, recognition may not
        left = Math.max(0, left - dt);
        if (left > 0) return;
        if (rule == UNTIL_RIGHT) {
            if ((offFor += dt) > GIVE_UP_S) { missed++; next(picked, limitS); }
            return;
        }
        missed++;
        shockLeft = Math.min(MAX_SHOCK_S, shockLeft + shockS);
        if (rule == DANCE) left = limit = Math.max(1, limitS); else next(picked, limitS);
    }
}
