package com.sneakersdance.dgtempo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** The gestures that come with the app, the ones made on this phone, and the maker. Names: R.array.gestures, in this order. */
final class GestureLib {
    /** Closer than this and the judge would take one for the other, so it counts as a duplicate. Also the default tolerance. */
    static final double SAME = 30;
    static final int MAX_MINE = 60;

    static final Gesture[] BUILT_IN = {
            //                        lean   left: arm fore thigh shin   right: arm fore thigh shin
            new Gesture("hands_up", 0,   0,   170, 175, 8, 4,            170, 175, 8, 4),
            new Gesture("t_pose", 0,     0,   90, 90, 6, 3,              90, 90, 6, 3),
            new Gesture("hips", 0,       0,   45, -45, 10, 6,            45, -45, 10, 6),
            new Gesture("star", 0,       0,   130, 130, 32, 32,          130, 130, 32, 32),
            new Gesture("cactus", 0,     0,   90, 180, 8, 4,             90, 180, 8, 4),
            new Gesture("one_up", 0,     0,   172, 176, 6, 3,            8, 4, 6, 3),
            new Gesture("crossed", 0,    0,   12, -88, 8, 4,             12, -88, 8, 4),
            new Gesture("side_bend", 0,  24,  45, -45, 10, 8,            -165, -150, 10, 8),

            new Gesture("model", 1,      -6,  138, -110, 14, 10,         45, -45, 4, 0),
            new Gesture("behind_head", 1, 0,  120, -100, 10, 6,          120, -100, 10, 6),
            new Gesture("hip_pop", 1,    -12, 45, -45, 2, 0,             10, 5, 28, 20),
            new Gesture("kiss", 1,       4,   14, 8, 6, 3,               75, -125, 10, 6),
            new Gesture("come_here", 1,  -4,  72, 165, 8, 4,             45, -45, 8, 4),
            new Gesture("heart", 1,      0,   145, -145, 8, 4,           145, -145, 8, 4),
            new Gesture("showgirl", 1,   0,   158, -165, 4, 2,           92, 98, -14, -18),
            new Gesture("hug", 1,        0,   16, -150, 5, 2,            16, -150, 5, 2),
            new Gesture("disco", 1,      4,   -22, -28, 22, 14,          140, 140, 12, 8),

            new Gesture("tree", 2,       0,   160, -172, 56, -62,        160, -172, 0, 0),
            new Gesture("flamingo", 2,   0,   90, 90, 12, 95,            90, 90, 0, 0),
            new Gesture("sumo", 2,       0,   42, 12, 70, -4,            42, 12, 70, -4),
            new Gesture("side_kick", 2,  -10, 92, 92, 62, 62,            45, -45, 0, 0),
            new Gesture("lunge", 2,      0,   45, -45, 66, 0,            45, -45, 44, 44),
            new Gesture("warrior", 2,    0,   90, 90, 66, 0,             90, 90, 44, 44),
            new Gesture("archer", 2,     0,   90, 90, 18, 14,            88, -92, 18, 14),

            // kneeling: the shins are drawn to one side so it reads as kneeling; the judge looks at the height, not at them
            new Gesture("kneel", 3,      0,   10, 5, 8, 84,              10, 5, 8, -84),
            new Gesture("kneel_back", 3, 0,   25, -55, 8, 84,            25, -55, 8, -84),
            new Gesture("present", 3,    0,   120, -100, 14, 84,         120, -100, 14, -84),
            new Gesture("heels", 3,      0,   25, 12, 68, -92,           25, 12, 68, -92),
            new Gesture("heels_back", 3, 0,   25, -55, 68, -92,          25, -55, 68, -92),
            new Gesture("kneel_out", 3,  0,   90, 90, 8, 84,             90, 90, 8, -84),
            new Gesture("kneel_up", 3,   0,   170, 175, 8, 84,           170, 175, 8, -84),
            new Gesture("all_fours", 3,  67,  4, 2, 4, -88,              4, 2, 4, 88),
            new Gesture("puppy", 3,      0,   20, 168, 68, -92,          20, 168, 68, -92),
            new Gesture("squat_head", 3, 0,   120, -100, 70, -4,         120, -100, 70, -4),
    };

    private GestureLib() {}

    static List<Gesture> all(String mine) {
        List<Gesture> l = new ArrayList<>(Arrays.asList(BUILT_IN));
        for (String s : mine.split(";")) { Gesture g = Gesture.parse(s); if (g != null) l.add(g); }
        return l;
    }

    static String saveMine(List<Gesture> all) {
        StringBuilder sb = new StringBuilder();
        for (Gesture g : all) if (g.mine()) sb.append(sb.length() == 0 ? "" : ";").append(g.save());
        return sb.toString();
    }

    static Set<String> ids(String picked) {
        Set<String> s = new LinkedHashSet<>(Arrays.asList(picked.split(",")));
        s.remove("");
        return s;
    }

    static List<Gesture> chosen(String mine, String picked) {
        Set<String> ids = ids(picked);
        List<Gesture> l = all(mine);
        l.removeIf(g -> !ids.contains(g.id));
        return l;
    }

    static String defaults() {
        StringBuilder sb = new StringBuilder();
        for (Gesture g : BUILT_IN) if (g.kind == Gesture.BASIC) sb.append(sb.length() == 0 ? "" : ",").append(g.id);
        return sb.toString();
    }

    /** A new pose of this kind that the judge can tell from every pose in the list (and from its mirror image); null if none turned up. */
    static Gesture make(int kind, List<Gesture> all, Random r) {
        int num = 1;
        for (Gesture g : all) if (g.mine()) num = Math.max(num, Integer.parseInt(g.id.substring(1)) + 1);
        for (int t = 0; t < 4000; t++) {
            Gesture g = new Gesture("m" + num, kind, draw(kind, r));
            if (!sane(g) || g.fromStanding() < SAME) continue;
            boolean fresh = true;
            for (Gesture o : all) if (g.distance(o) < SAME) { fresh = false; break; }
            if (fresh) return g;
        }
        return null;
    }

    /** {upper arm, forearm}: places a hand can comfortably go. The flirty ones touch the body, hips or hair. */
    private static final float[][] REACH = {{10, 5}, {45, 40}, {90, 90}, {135, 135}, {172, 175}, {90, 180}, {90, 0}, {60, 150}, {130, 60}, {40, 100}, {20, 70}, {-20, -25}},
            TOUCH = {{45, -45}, {120, -100}, {75, -125}, {16, -150}, {12, -88}, {70, -115}, {150, -150}, {85, -60}, {-15, -75}};

    private static float[] draw(int kind, Random r) {
        float[] a = new float[9];
        boolean twin = r.nextInt(3) == 0;
        for (int s = 0; s < 2; s++) {
            float[][] from = kind == Gesture.PLAYFUL && (s == 0 || r.nextBoolean()) || kind >= Gesture.HARD && r.nextInt(4) == 0 ? TOUCH : REACH;
            float[] h = from[r.nextInt(from.length)];
            a[1 + 4 * s] = h[0] + jitter(r, 14); a[2 + 4 * s] = h[1] + jitter(r, 14);
        }
        if (twin || kind == Gesture.DISCIPLINE && r.nextBoolean()) { a[5] = a[1]; a[6] = a[2]; }
        float[][] legs = kind == Gesture.BASIC ? new float[][]{{6, 3, 6, 3}, {18, 15, 18, 15}, {30, 28, 30, 28}}
                : kind == Gesture.PLAYFUL ? new float[][]{{6, 3, 6, 3}, {2, 0, 28, 20}, {4, 2, -14, -18}, {20, -8, 4, 0}}
                : kind == Gesture.DISCIPLINE ? new float[][]{{8, 84, 8, -84}, {68, -92, 68, -92}}
                : new float[][]{{66, 0, 44, 44}, {70, -4, 70, -4}, {56, -62, 0, 0}, {12, 95, 0, 0}, {60, 60, 0, 0}, {75, -15, 0, 0}};
        float[] l = legs[r.nextInt(legs.length)];
        a[3] = l[0]; a[4] = l[1]; a[7] = l[2]; a[8] = l[3];
        a[0] = kind == Gesture.PLAYFUL ? jitter(r, 12) : kind == Gesture.BASIC && r.nextInt(4) == 0 ? jitter(r, 22) : 0;
        if (r.nextBoolean()) for (int i = 1; i < 5; i++) { float x = a[i]; a[i] = a[i + 4]; a[i + 4] = x; }
        for (int i = 0; i < 9; i++) a[i] = Math.round(a[i]);
        return a;
    }
    private static float jitter(Random r, float by) { return (r.nextFloat() * 2 - 1) * by; }

    /** No hand or elbow through the head. */
    private static boolean sane(Gesture g) {
        for (int i : new int[]{PoseMatch.L_ELBOW, PoseMatch.R_ELBOW, PoseMatch.L_WRIST, PoseMatch.R_WRIST})
            if (Math.hypot(g.lm[i * 3] - g.lm[0], g.lm[i * 3 + 1] - g.lm[1]) < Gesture.HEAD * .6) return false;
        return true;
    }
}
