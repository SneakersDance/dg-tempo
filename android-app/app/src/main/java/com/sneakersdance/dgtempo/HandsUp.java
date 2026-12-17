package com.sneakersdance.dgtempo;

/** Both hands held above the head = one swipe. The hands must come down again before the next one. Pure and unit-tested. */
final class HandsUp {
    static final double HOLD_S = 0.7, PAUSE_S = 1.2, DOWN_S = 0.3;
    private double upSince = -1, downSince = -1, firedAt = -99;
    private boolean ready = true;

    /** Both wrists higher than the head, and elbows higher than the shoulders (not just hands in front of the face). */
    static boolean up(float[] lm) {
        if (!sure(lm, 0, PoseMatch.L_SHOULDER, PoseMatch.R_SHOULDER, PoseMatch.L_ELBOW, PoseMatch.R_ELBOW, PoseMatch.L_WRIST, PoseMatch.R_WRIST)) return false;
        float shoulders = (y(lm, PoseMatch.L_SHOULDER) + y(lm, PoseMatch.R_SHOULDER)) / 2, head = shoulders - y(lm, 0);
        float top = y(lm, 0) - head * .5f;                  // about the crown: y grows downwards
        return head > 0 && y(lm, PoseMatch.L_WRIST) < top && y(lm, PoseMatch.R_WRIST) < top
                && y(lm, PoseMatch.L_ELBOW) < shoulders && y(lm, PoseMatch.R_ELBOW) < shoulders;
    }

    private static boolean down(float[] lm) {
        return sure(lm, 0, PoseMatch.L_WRIST, PoseMatch.R_WRIST) && y(lm, PoseMatch.L_WRIST) > y(lm, 0) && y(lm, PoseMatch.R_WRIST) > y(lm, 0);
    }

    private static boolean sure(float[] lm, int... at) {
        if (lm == null) return false;
        for (int i : at) if (lm[i * 3 + 2] < PoseMatch.MIN_CONF) return false;
        return true;
    }
    private static float y(float[] lm, int i) { return lm[i * 3 + 1]; }

    /** True once per raise. lm null = no body seen: that neither holds nor lowers the hands. */
    boolean step(double now, float[] lm) {
        if (down(lm)) { if (downSince < 0) downSince = now; if (now - downSince >= DOWN_S) ready = true; } else downSince = -1;
        if (!up(lm)) { upSince = -1; return false; }
        if (upSince < 0) upSince = now;
        if (!ready || now - upSince < HOLD_S || now - firedAt < PAUSE_S) return false;
        ready = false; firedAt = now;
        return true;
    }
}
