package com.sneakersdance.dgtempo;

import java.util.Arrays;
import java.util.Locale;

/**
 * One pose to copy, as nine angles in degrees: lean, then upper arm, forearm, thigh and shin of the player's left side,
 * then the same on the right. Limb angles are measured from straight down: positive = away from the body, 180 = up,
 * negative = across the body. Lean is positive towards the player's left.
 */
final class Gesture {
    static final int BASIC = 0, PLAYFUL = 1, HARD = 2, KINDS = 3;
    static final float[] STANDING = {0, 10, 5, 5, 2, 10, 5, 5, 2};
    private static final float ASPECT = 1f;
    /** A single limb may be this much further off than the average before the pose fails. */
    private static final double WORST = 1.7;

    final String id;
    final int kind;
    final float[] angles;
    /** 33 landmarks like the camera's (unmirrored picture, so the player's left is on the right). */
    final float[] lm;
    private final float[] feat;

    Gesture(String id, int kind, float... angles) {
        this.id = id; this.kind = kind; this.angles = angles;
        lm = landmarks(angles);
        feat = PoseMatch.features(lm, ASPECT);
    }

    boolean mine() { return id.matches("m\\d+"); }

    // ---- judging ------------------------------------------------------------------------------------

    private static final float[] STANDING_FEAT = PoseMatch.features(landmarks(STANDING), ASPECT);

    /**
     * How far the player is off, in degrees; NaN when too much of the body is hidden. Both arms always count, legs only
     * where the pose does something with them. A plain average over the body would let "just standing" pass for a hand
     * on the hip, so the worst limb counts too. Either side round is fine: nobody is punished for mixing up left and right.
     */
    double off(float[] live) { 
        double a = score(live, false), b = score(live, true);
        return Double.isNaN(a) ? b : Double.isNaN(b) ? a : Math.min(a, b);
    }

    private double score(float[] live, boolean mirror) {
        float[] d = PoseMatch.segmentErrors(live, feat, mirror);
        double sum = 0, worst = 0; int n = 0, want = 0;
        for (int i = 0; i < PoseMatch.N_FEAT; i++) {
            int mine = mirror ? (i + 4) % PoseMatch.N_FEAT : i;
            if (!counts(mine)) continue;
            want++;
            if (Float.isNaN(d[i])) continue;
            sum += d[i]; worst = Math.max(worst, d[i]); n++;
        }
        return n * 4 < want * 3 ? Double.NaN : Math.max(sum / n, worst / WORST);
    }

    private boolean counts(int seg) {
        if (seg % 4 < 2) return true;
        double d = Math.abs(feat[seg] - STANDING_FEAT[seg]) % 360;
        return Math.min(d, 360 - d) > 18;
    }

    /** How different two poses are for the judge; below the tolerance they would count as the same one. */
    double distance(Gesture o) { return Math.max(off(o.feat), o.off(feat)); }
    double fromStanding() { return off(STANDING_FEAT); }

    // ---- figure -------------------------------------------------------------------------------------

    private static final float TORSO = .30f, SHOULDER = .085f, HIP = .055f, UPPER = .17f, FORE = .19f, THIGH = .24f, SHIN = .23f, NECK = .11f;
    static final float HEAD = .055f;

    static float[] landmarks(float[] a) {
        float[] p = new float[PoseMatch.N_LM * 3];
        double l = Math.toRadians(a[0]), ux = Math.sin(l), uy = -Math.cos(l);          // hips to neck
        double nx = ux * TORSO, ny = uy * TORSO;
        put(p, 0, nx + ux * NECK, ny + uy * NECK);
        for (int s = 0; s < 2; s++) {
            int k = s == 0 ? 1 : -1, r = s;                  // left is +x; right-hand landmarks are the left ones plus one
            double sx = nx - uy * SHOULDER * k, sy = ny + ux * SHOULDER * k, hx = -uy * HIP * k, hy = ux * HIP * k;
            limb(p, PoseMatch.L_SHOULDER + r, PoseMatch.L_ELBOW + r, PoseMatch.L_WRIST + r, sx, sy, k, a[1 + 4 * s], UPPER, a[2 + 4 * s], FORE);
            limb(p, PoseMatch.L_HIP + r, PoseMatch.L_KNEE + r, PoseMatch.L_ANKLE + r, hx, hy, k, a[3 + 4 * s], THIGH, a[4 + 4 * s], SHIN);
        }
        // into a 0..1 square: feet on the ground, shrunk only if the pose is too big
        float x0 = 9, x1 = -9, y0 = 9, y1 = -9;
        for (int i = 0; i < PoseMatch.N_LM; i++) if (p[i * 3 + 2] > 0) {
            float m = i == 0 ? HEAD : .02f;
            x0 = Math.min(x0, p[i * 3] - m); x1 = Math.max(x1, p[i * 3] + m); y0 = Math.min(y0, p[i * 3 + 1] - m); y1 = Math.max(y1, p[i * 3 + 1] + m);
        }
        float scale = Math.min(.85f, .96f / Math.max(x1 - x0, y1 - y0));
        for (int i = 0; i < PoseMatch.N_LM; i++) if (p[i * 3 + 2] > 0) {
            p[i * 3] = .5f + (p[i * 3] - (x0 + x1) / 2) * scale; p[i * 3 + 1] = .98f + (p[i * 3 + 1] - y1) * scale;
        }
        return p;
    }

    private static void limb(float[] p, int i0, int i1, int i2, double x, double y, int k, float a1, float l1, float a2, float l2) {
        put(p, i0, x, y);
        x += k * Math.sin(Math.toRadians(a1)) * l1; y += Math.cos(Math.toRadians(a1)) * l1; put(p, i1, x, y);
        x += k * Math.sin(Math.toRadians(a2)) * l2; y += Math.cos(Math.toRadians(a2)) * l2; put(p, i2, x, y);
    }
    private static void put(float[] p, int i, double x, double y) { p[i * 3] = (float) x; p[i * 3 + 1] = (float) y; p[i * 3 + 2] = 1; }

    // ---- storage: "m7:1:0,135,-100,..." ----------------------------------------------------------------

    String save() {
        StringBuilder sb = new StringBuilder(id).append(':').append(kind).append(':');
        for (int i = 0; i < angles.length; i++) sb.append(i == 0 ? "" : ",").append(String.format(Locale.ROOT, "%.0f", angles[i]));
        return sb.toString();
    }

    /** Null when the text is damaged. */
    static Gesture parse(String s) {
        try {
            String[] p = s.split(":"), a = p[2].split(",");
            float[] v = new float[a.length];
            for (int i = 0; i < v.length; i++) v[i] = Float.parseFloat(a[i]);
            int k = Integer.parseInt(p[1]);
            return v.length == STANDING.length && p[0].matches("m\\d{1,6}") && k >= 0 && k < KINDS ? new Gesture(p[0], k, v) : null;
        } catch (RuntimeException e) { return null; }
    }

    @Override public String toString() { return id + Arrays.toString(angles); }
}
