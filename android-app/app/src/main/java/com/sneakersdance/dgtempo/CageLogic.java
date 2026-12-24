package com.sneakersdance.dgtempo;

/**
 * Chalk Cage game rules, pure and unit-tested. Fed ~10x per second with what the camera saw;
 * decides warning / shock / vibration and which announcements to make.
 */
public final class CageLogic {
    public static final int IDLE = 0, INSIDE = 1, WARNING = 2, SHOCK = 3;
    /**
     * FULL: fixed length every time, coming back does not end it. STOP_EARLY: fixed length, ends on return.
     * UNTIL_RETURN: at least the fixed length, and longer while still outside.
     * WHILE_OUTSIDE (default): no length at all, shocks from the end of the warning until back inside, then stops at once.
     */
    public static final int SHOCK_FULL = 0, SHOCK_STOP_EARLY = 1, SHOCK_UNTIL_RETURN = 2, SHOCK_WHILE_OUTSIDE = 3;
    /** Warning (grace period) range in seconds; stored values outside it are clamped. */
    public static final int WARN_MIN_S = 0, WARN_MAX_S = 10, WARN_DEFAULT_S = 3;
    public static int clampWarn(double s) { return (int) Math.max(WARN_MIN_S, Math.min(WARN_MAX_S, Math.round(s))); }
    /** Modes with a fixed shock length (the length slider only matters for these). */
    public static boolean fixedLength(int mode) { return mode != SHOCK_WHILE_OUTSIDE; }
    public static final int VIB_OFF = 0, VIB_ALWAYS = 1, VIB_INSIDE = 2, VIB_OUTSIDE = 3;

    public static final class Config {
        public double warnS = WARN_DEFAULT_S, shockS = 30;
        public int shockMode = SHOCK_WHILE_OUTSIDE;
        public int vibMode = VIB_INSIDE;           // only fills Out.vib; devices go by CageOutputs (per-box switches)
        public double outsideShare = 0.20;       // body share outside the box that counts as outside
        public double minArea = 0.02;            // mask area share below which nobody is detected
        public boolean notDetectedIsOutside = true;
        public boolean paused = false;
        public boolean locked = false;           // box drawn and locked: the game is live
        public boolean dance = false;            // dance mode: standing still gets shocked
        public double danceGraceS = 3;           // seconds of stillness before the shock
        public double danceMoveMin = 0.15;       // silhouette motion share that counts as moving
        public boolean follow = false;           // follow-the-video: pose must match the playing video
        public double followGraceS = 2;          // seconds off-pose before the shock
        public double followMaxErr = 35;         // mean limb angle error (degrees) still counted as matching
    }

    public static final class Out {
        public int state = IDLE;
        public boolean shock, vib, inside, detected;
        public boolean returnedDuringShock;      // back inside while the punishment still runs
        public boolean danceShock;               // dance / follow: shocking until the player moves / matches again
        public boolean followShock;              // follow-the-video: off-pose too long
        public double stillS;                    // how long the player has been still
        public double offS;                      // how long the pose has been off the video
        public double followErr = Double.NaN;    // the error that was judged this step
        public double warnLeft, shockLeft;
        public String announce;                  // "outside" / "returned" / null
    }

    private int state = IDLE;
    private double warnStart = 0, shockUntil = 0;
    private final boolean[] ring = new boolean[10];   // last ~1 s of outside/inside votes
    private int ringN = 0, ringPos = 0;
    private boolean wasOutside = false;
    private boolean returnedInShock = false;
    private double stillSince = -1; private boolean danceOn = false;
    private double offSince = -1; private boolean followOn = false;

    public void reset() { state = IDLE; ringN = ringPos = 0; wasOutside = false; returnedInShock = false; stillSince = -1; danceOn = false; offSince = -1; followOn = false; }

    /**
     * @param area    person mask area as share of the frame (0..1)
     * @param outside share of the person mask outside the box (0..1), meaningless when area is tiny
     */
    public Out step(double now, Config c, boolean armed, double area, double outside) { return step(now, c, armed, area, outside, 1.0); }

    /** @param motion share of the body silhouette that changed since the last frame (0 = frozen, ~0.3+ = dancing) */
    public Out step(double now, Config c, boolean armed, double area, double outside, double motion) { return step(now, c, armed, area, outside, motion, Double.NaN); }

    /** @param followErr limb-angle error against the video pose (degrees), NaN = nothing to judge (no video / no pose) */
    public Out step(double now, Config c, boolean armed, double area, double outside, double motion, double followErr) {
        Out o = new Out();
        o.followErr = followErr;
        o.detected = area >= c.minArea;
        boolean rawOutside = o.detected ? outside >= c.outsideShare : c.notDetectedIsOutside;
        ring[ringPos] = rawOutside; ringPos = (ringPos + 1) % ring.length; if (ringN < ring.length) ringN++;
        int votes = 0; for (int i = 0; i < ringN; i++) if (ring[i]) votes++;
        boolean isOutside = ringN >= 3 && votes * 2 > ringN;     // majority of the last second
        o.inside = !isOutside;

        if (!armed || !c.locked || c.paused) {
            if (state != IDLE && !isOutside && wasOutside) o.announce = "returned";
            state = IDLE; wasOutside = false; stillSince = -1; danceOn = false; offSince = -1; followOn = false;
            o.state = IDLE; o.shock = false; o.vib = false;
            return o;
        }
        // dance rule: detected, inside the box, and the silhouette has not changed for danceGraceS
        if (c.dance && o.detected && !isOutside) {
            if (motion >= c.danceMoveMin) { stillSince = -1; danceOn = false; }
            else {
                if (stillSince < 0) stillSince = now;
                o.stillS = now - stillSince;
                if (o.stillS >= c.danceGraceS) {
                    if (!danceOn) { danceOn = true; if (o.announce == null) o.announce = "move"; }
                }
            }
        } else { stillSince = -1; danceOn = false; }
        // follow rule: detected, inside, and the pose has been off the video's pose for followGraceS.
        // No judgement (NaN: video paused, dancer not visible in the clip, player's limbs unsure) never shocks.
        if (c.follow && o.detected && !isOutside) {
            if (Double.isNaN(followErr) || followErr <= c.followMaxErr) { offSince = -1; followOn = false; }
            else {
                if (offSince < 0) offSince = now;
                o.offS = now - offSince;
                if (o.offS >= c.followGraceS && !followOn) { followOn = true; if (o.announce == null) o.announce = "move"; }
            }
        } else { offSince = -1; followOn = false; }
        o.followShock = followOn;
        o.danceShock = danceOn || followOn;

        switch (state) {
            case IDLE:
            case INSIDE:
                if (isOutside) {
                    state = WARNING; warnStart = now; o.announce = "outside";
                    if (c.warnS <= 0) { state = SHOCK; shockUntil = now + c.shockS; returnedInShock = false; }   // no warning: shock at once
                }
                else state = INSIDE;
                break;
            case WARNING:
                if (!isOutside) { state = INSIDE; o.announce = "returned"; }
                else if (now - warnStart >= c.warnS) { state = SHOCK; shockUntil = now + c.shockS; returnedInShock = false; }
                break;
            case SHOCK:
                if (!isOutside && wasOutside && !returnedInShock) { returnedInShock = true; o.announce = "returned"; }   // acknowledge at once
                if (isOutside) returnedInShock = false;
                boolean over = now >= shockUntil;
                if (c.shockMode == SHOCK_STOP_EARLY && !isOutside) over = true;
                if (c.shockMode == SHOCK_UNTIL_RETURN && isOutside) over = false;
                if (c.shockMode == SHOCK_WHILE_OUTSIDE) over = !isOutside;      // no time cap, no minimum
                if (over) {
                    if (isOutside) { state = WARNING; warnStart = now; o.announce = "outside"; }
                    else { state = INSIDE; if (!returnedInShock) o.announce = "returned"; }
                    returnedInShock = false;
                }
                break;
        }
        if (state != SHOCK && state != WARNING && wasOutside && !isOutside && o.announce == null) o.announce = "returned";
        wasOutside = isOutside;

        o.state = state;
        o.shock = state == SHOCK;
        o.returnedDuringShock = state == SHOCK && !isOutside;
        o.warnLeft = state == WARNING ? Math.max(0, c.warnS - (now - warnStart)) : 0;
        o.shockLeft = state == SHOCK && fixedLength(c.shockMode) ? Math.max(0, shockUntil - now) : 0;
        switch (c.vibMode) {
            case VIB_ALWAYS: o.vib = true; break;
            case VIB_INSIDE: o.vib = !isOutside; break;
            case VIB_OUTSIDE: o.vib = isOutside; break;
            default: o.vib = false;
        }
        return o;
    }
}
