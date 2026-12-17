package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class GestureTest {
    private static float[] feat(Gesture g) { return Gesture.features(g.lm, 1f); }
    private static float[] standing() { return Gesture.features(Gesture.landmarks(Gesture.STANDING), 1f); }
    private static Gesture get(String id) { for (Gesture g : GestureLib.BUILT_IN) if (g.id.equals(id)) return g; throw new AssertionError(id); }

    @Test public void builtInGesturesAreAllDifferentAndNoneIsJustStanding() {
        List<String> bad = new ArrayList<>();
        Gesture[] l = GestureLib.BUILT_IN;
        for (int i = 0; i < l.length; i++) {
            assertEquals(l[i].id, 0, l[i].off(feat(l[i])), 0.5);
            if (l[i].fromStanding() < GestureLib.SAME) bad.add(l[i].id + " ~ standing " + Math.round(l[i].fromStanding()));
            for (int k = 0; k < i; k++) if (l[i].distance(l[k]) < GestureLib.SAME) bad.add(l[i].id + " ~ " + l[k].id + " " + Math.round(l[i].distance(l[k])));
        }
        assertEquals(Collections.emptyList(), bad);
    }

    @Test public void eitherSideRoundPassesAndASloppyCopyPassesToo() {
        Gesture g = get("one_up");
        float[] a = g.angles, m = {-a[0], a[5], a[6], a[7], a[8], a[1], a[2], a[3], a[4]};
        assertEquals(0, g.off(Gesture.features(Gesture.landmarks(m), 1f)), 0.5);
        Random r = new Random(1);
        for (Gesture x : GestureLib.BUILT_IN) {
            float[] s = x.angles.clone();
            for (int i = 1; i < 9; i++) s[i] += r.nextFloat() * 40 - 20;
            assertTrue(x.id, x.off(Gesture.features(Gesture.landmarks(s), 1f)) < GestureLib.SAME);
        }
    }

    @Test public void madeGesturesNeverRepeat() {
        Random r = new Random(7);
        List<Gesture> all = GestureLib.all("");
        int[] made = new int[Gesture.KINDS];
        for (int i = 0; i < 40; i++) { Gesture g = GestureLib.make(i % Gesture.KINDS, all, r); if (g != null) { made[i % Gesture.KINDS]++; all.add(g); } }
        for (int n : made) assertTrue("made " + Arrays.toString(made), n >= 5);
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < all.size(); i++) {
            assertTrue(ids.add(all.get(i).id));
            for (int k = 0; k < i; k++) assertTrue(all.get(i) + " ~ " + all.get(k), all.get(i).distance(all.get(k)) >= GestureLib.SAME);
        }
        // and they survive being stored
        List<Gesture> back = GestureLib.all(GestureLib.saveMine(all));
        assertEquals(all.toString(), back.toString());
        assertEquals(GestureLib.BUILT_IN.length, GestureLib.all("junk;m1:9:1,2;m2:0:a,b;:;m3").size());
    }

    /** Limit 3 s, pause 2 s, shock 5 s. */
    private static void run(GestureGame g, double from, double to, boolean inside, List<Gesture> l, float[] live, boolean dancing) {
        for (int i = (int) Math.round(from * 10); i < Math.round(to * 10); i++) g.step(i / 10.0, true, inside, l, live, 30, 3, 2, 5, 3, dancing ? GestureGame.DANCE : GestureGame.TIMED);
    }
    private static GestureGame game() { return new GestureGame(new Random(1)); }
    private static final List<Gesture> ONE = Collections.singletonList(get("t_pose"));

    @Test public void missingAGestureShocksForTheSetTimeAndEveryFurtherMissAddsToIt() {
        GestureGame g = game();
        run(g, 0, 7.9, true, ONE, standing(), false);                  // 3 s, plus 5 s to get in place after arming
        assertEquals(0, g.shockLeft, 0);
        run(g, 7.9, 8.3, true, ONE, standing(), false);
        assertEquals(1, g.missed); assertEquals(5, g.shockLeft, .4); assertEquals(2, g.shown);
        run(g, 8.3, 11.4, true, ONE, standing(), false);               // the next one missed too: about 2 s were left, 5 more
        assertEquals(2, g.missed); assertEquals(7, g.shockLeft, .6);
        run(g, 11.4, 400, true, ONE, standing(), false);
        assertTrue("" + g.shockLeft, g.shockLeft <= GestureGame.MAX_SHOCK_S && g.shockLeft > 50);
    }

    @Test public void doingTheNextGestureLetsTheShockRunOut() {
        GestureGame g = game();
        run(g, 0, 8.3, true, ONE, standing(), false);
        double left = g.shockLeft;
        run(g, 8.3, 9.3, true, ONE, feat(ONE.get(0)), false);
        assertTrue(g.recognised()); assertEquals(1, g.done);
        assertEquals(left - 1, g.shockLeft, .15);                       // no shortcut, but nothing added
        run(g, 9.3, 20, true, ONE, feat(ONE.get(0)), false);
        assertEquals(0, g.shockLeft, 0); assertEquals(1, g.missed); assertTrue(g.done >= 4);
    }

    @Test public void whileDancingTheGestureStaysUntilRecognisedAndIsNeverAMiss() {
        GestureGame g = game();
        run(g, 0, 60, true, ONE, standing(), true);
        assertEquals(1, g.shown); assertEquals(0, g.missed); assertEquals(0, g.shockLeft, 0); assertEquals(0, g.left, 0);
        run(g, 60, 60.2, true, ONE, feat(ONE.get(0)), true);
        assertEquals("one lucky picture is not enough", 0, g.done);
        run(g, 60.2, 60.5, true, ONE, feat(ONE.get(0)), true);
        assertEquals(1, g.done);
        run(g, 60.5, 63, true, ONE, standing(), true);
        assertEquals(2, g.shown);
        run(g, 63, 64, true, ONE, standing(), false);                   // dance mode switched off: a fresh limit, no instant miss
        assertEquals(0, g.missed); assertTrue(g.left > 1.5);
    }

    private static void fix(GestureGame g, double from, double to, float[] live) {
        for (int i = (int) Math.round(from * 10); i < Math.round(to * 10); i++) g.step(i / 10.0, true, true, ONE, live, 30, 3, 2, 5, 3, GestureGame.UNTIL_RIGHT);
    }

    @Test public void untilRightShocksOnlyWhileWrongAndWantsTheHold() {
        GestureGame g = game();
        fix(g, 0, 8.5, standing());
        assertFalse(g.shocking());                                       // time to get into it, then a second of grace
        fix(g, 8.5, 12, standing());
        assertTrue(g.shocking()); assertEquals(0, g.shockLeft, 0);
        fix(g, 12, 12.2, feat(ONE.get(0)));
        assertFalse("right again: the shock ends at once", g.shocking());
        fix(g, 12.2, 14, feat(ONE.get(0)));
        assertEquals(0, g.done);
        fix(g, 14, 15.3, feat(ONE.get(0)));
        assertEquals(1, g.done); assertTrue(g.recognised());
        g = game();
        fix(g, 0, 19, standing());                                       // cannot do it: the next one comes
        assertEquals(2, g.shown); assertFalse(g.shocking());
    }

    @Test public void whatTheCameraCannotSeeIsNeverPunished() {
        GestureGame g = game();
        run(g, 0, 10.5, true, ONE, null, false);
        assertEquals(2, g.shown); assertEquals(0, g.missed);
    }

    @Test public void outsideTheBoxAllClocksStopAndDisarmingClearsThem() {
        GestureGame g = game();
        run(g, 0, 8.3, true, ONE, standing(), false);
        double left = g.left, shock = g.shockLeft;
        run(g, 8.3, 30, false, ONE, standing(), false);
        assertEquals(left, g.left, 0); assertEquals(shock, g.shockLeft, 0);
        g.step(30, false, true, ONE, standing(), 30, 3, 2, 5, 3, GestureGame.TIMED);
        assertNull(g.now()); assertEquals(0, g.shockLeft, 0);
    }

    @Test public void neverTheSameGestureTwiceInARow() {
        List<Gesture> two = Arrays.asList(get("t_pose"), get("hips"));
        GestureGame g = game();
        String was = ""; int shown = 0;
        for (double t = 0; t < 200; t += .1) {
            g.step(t, true, true, two, standing(), 30, 3, 2, 5, 3, GestureGame.TIMED);
            if (g.shown != shown) { assertNotEquals(was, g.now().id); was = g.now().id; shown = g.shown; }
        }
        assertTrue(shown > 20);
    }

    @Test public void handsUpSwipesOncePerRaise() {
        float[] up = get("hands_up").lm, down = Gesture.landmarks(Gesture.STANDING);
        HandsUp h = new HandsUp();
        int n = 0; double t = 0;
        for (; t < .5; t += .1) if (h.step(t, up)) n++;
        assertEquals(0, n);                                                    // too short: a dance move
        for (; t < 5; t += .1) if (h.step(t, up)) n++;
        assertEquals(1, n);                                                    // kept up: still one
        for (; t < 5.3; t += .1) h.step(t, null);                              // lost for a moment, then back up: not a new raise
        for (; t < 7; t += .1) if (h.step(t, up)) n++;
        assertEquals(1, n);
        for (; t < 8; t += .1) h.step(t, down);
        for (; t < 9; t += .1) if (h.step(t, up)) n++;
        assertEquals(2, n);
    }

    @Test public void kneelingIsJudgedByHeight() {
        Gesture kneel = get("kneel"), heels = get("heels");
        for (String id : new String[]{"kneel", "kneel_back", "present", "kneel_out", "kneel_up"}) assertTrue(id, get(id).kneels && !get(id).onHeels);
        assertTrue(heels.onHeels && get("heels_back").onHeels);
        for (Gesture g : GestureLib.BUILT_IN) if (g.kind != Gesture.DISCIPLINE) assertFalse(g.id, g.kneels);
        assertTrue("standing is not kneeling", kneel.off(standing()) > 45);
        assertTrue("squatting is not kneeling", kneel.off(feat(get("sumo"))) > 45);
        assertTrue(kneel.off(feat(heels)) > 45); assertTrue(heels.off(feat(kneel)) > 45);
        Gesture fours = get("all_fours");
        assertTrue(fours.onFours && !fours.onHeels && !kneel.onFours && get("puppy").onHeels);
        assertTrue(kneel.off(feat(fours)) > 45); assertTrue(fours.off(feat(kneel)) > 45); assertTrue(fours.off(standing()) > 45);
        // facing the other way is as good
        assertTrue(fours.off(Gesture.features(Gesture.landmarks(new float[]{-67, 4, 2, 4, 88, 4, 2, 4, -88}), 1f)) < 5);
        // seen straight from the front: thighs down, ankles hidden right behind the knees, at about the same height
        float[] lm = kneel.lm.clone();
        for (int k : new int[]{PoseMatch.L_KNEE, PoseMatch.R_KNEE}) { int a = (k + 2) * 3; lm[a] = lm[k * 3] + .01f; lm[a + 1] = lm[k * 3 + 1] - .02f; }
        assertTrue(kneel.off(Gesture.features(lm, 1f)) < 5);
        lm[PoseMatch.L_ANKLE * 3 + 2] = 0;
        assertTrue("feet out of sight: not judged", Double.isNaN(kneel.off(Gesture.features(lm, 1f))));
    }

    @Test public void onlyBothHandsAboveTheHeadCount() {
        assertTrue(HandsUp.up(get("hands_up").lm)); assertTrue(HandsUp.up(get("tree").lm));
        for (String id : new String[]{"one_up", "t_pose", "hips", "behind_head", "kiss", "hug", "showgirl"}) assertFalse(id, HandsUp.up(get(id).lm));
        assertFalse(HandsUp.up(null));
    }

    @Test public void theSwipeNeverStartsOnTheMiniWindow() {
        int w = 1080, h = 2400, pw = 600, ph = 340;
        for (int l = 0; l <= w - pw; l += 40) for (int t = 0; t <= h - ph; t += 40) {
            float[] s = SwipeService.track(w, h, l, t, l + pw, t + ph);
            assertFalse(l + "," + t, s[0] >= l && s[0] <= l + pw && s[1] >= t && s[1] <= t + ph);
            assertTrue(s[1] - s[2] > h * .4);
        }
        assertEquals(486, SwipeService.track(w, h, -999, -999, -999, -999)[0], 1);
    }
}
