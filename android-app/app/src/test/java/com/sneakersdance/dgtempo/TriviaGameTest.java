package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Multiple Choice Trivia rules (docs fix-plans/5-trivia-mode.md): TriviaGame, the per-box outputs (TriviaOutputs)
 * and the question bank's pure parts (TriviaStore). Times in seconds.
 */
public class TriviaGameTest {

    private static TriviaGame.Q q(String id, int correct) {
        return new TriviaGame.Q(id, "science", "easy", "en", "Question " + id, new String[]{"zero", "one", "two"}, correct, "because");
    }

    /** A source of n questions, in order. */
    private static TriviaGame.Source source(int n) {
        int[] i = {0};
        return () -> i[0] < n ? q("q" + i[0]++, 1) : null;
    }

    private static TriviaGame game(TriviaGame.Config c, int n) {
        TriviaGame g = new TriviaGame(new Random(7));
        g.start(0, c, source(n));
        return g;
    }

    private static int wrong(TriviaGame g) { return (g.round().correctLetter + 1) % 3; }

    private static boolean has(List<TriviaGame.Event> evs, int type) { for (TriviaGame.Event e : evs) if (e.type == type) return true; return false; }

    // ---- defaults

    @Test public void defaultsAreTheOwnersDecisions() {
        TriviaGame.Config c = new TriviaGame.Config();
        assertEquals(5, c.answerS, 0); assertEquals(3, c.delayS, 0); assertEquals(3, c.shockS, 0); assertEquals(30, c.rewardS, 0);
        assertTrue(c.readAloud);
        Settings s = new Settings();
        assertEquals(3, s.triviaDelayS); assertEquals(3, s.triviaShockS); assertEquals(5, s.triviaAnswerS); assertEquals(30, s.triviaRewardS);
        assertTrue(s.triviaRead); assertFalse(s.triviaTapToo);
        assertEquals(new HashSet<>(Arrays.asList("science", "technology", "engineering", "math", "mine")), s.triviaTopicSet());
        DeviceCfg coy = new DeviceCfg("coyote", "c"), opo = new DeviceCfg("opossum", "o");
        assertTrue(coy.triviaShock); assertEquals(-1, coy.triviaLevel); assertTrue(opo.triviaReward);
    }

    @Test public void settingsAreClampedToTheirRanges() {
        Settings s = new Settings();
        s.triviaDelayS = 99; s.triviaShockS = 0; s.triviaAnswerS = 1; s.triviaRewardS = 1000;
        TriviaGame.Config c = s.triviaConfig();
        assertEquals(10, c.delayS, 0); assertEquals(1, c.shockS, 0); assertEquals(3, c.answerS, 0); assertEquals(300, c.rewardS, 0);
        s.triviaDelayS = -4;
        assertEquals(0, s.triviaConfig().delayS, 0);
    }

    // ---- reading and the answer timer

    @Test public void timerStartsOnlyAfterTheReading() {
        TriviaGame g = game(new TriviaGame.Config(), 3);
        assertTrue(has(g.drain(), TriviaGame.EV_READ));
        assertEquals(TriviaGame.READING, g.phase());
        g.step(20);                                          // a long reading: no time runs out
        assertEquals(TriviaGame.READING, g.phase());
        assertEquals(5, g.timerLeft(20), 1e-9);
        g.readingDone(20);
        assertEquals(TriviaGame.ANSWERING, g.phase());
        g.step(24.9);
        assertEquals(TriviaGame.ANSWERING, g.phase());       // 5 s default
        assertEquals(0.1, g.timerLeft(24.9), 1e-6);
        g.step(25.0);
        assertEquals(TriviaGame.TIMEUP, g.phase());
    }

    @Test public void readingOffStartsTheTimerAtOnce() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false;
        TriviaGame g = game(c, 3);
        assertFalse(has(g.drain(), TriviaGame.EV_READ));
        assertEquals(TriviaGame.ANSWERING, g.phase());
        g.step(5);
        assertEquals(TriviaGame.TIMEUP, g.phase());
    }

    @Test public void aPressDuringTheReadingCountsAndStopsIt() {
        TriviaGame g = game(new TriviaGame.Config(), 3);
        g.drain();
        assertTrue(g.press(1, g.round().correctLetter));
        List<TriviaGame.Event> evs = g.drain();
        assertTrue(has(evs, TriviaGame.EV_STOP_READING));
        assertTrue(has(evs, TriviaGame.EV_CORRECT));
        assertEquals(TriviaGame.CORRECT, g.phase());
    }

    // ---- right answer

    @Test public void rightAnswerSaysCorrectNoShockThenNextQuestion() {
        TriviaGame g = game(new TriviaGame.Config(), 3);
        g.readingDone(0);
        g.drain();
        assertTrue(g.press(1, g.round().correctLetter));
        assertTrue(has(g.drain(), TriviaGame.EV_CORRECT));
        assertEquals(1, g.right()); assertEquals(1, g.answered()); assertEquals(1, g.streak());
        for (double t = 1; t < 2.4; t += 0.1) { g.step(t); assertFalse(g.shock()); }
        g.step(2.6);                                         // 1.5 s pause
        assertEquals(TriviaGame.READING, g.phase());
        assertEquals(2, g.asked());
    }

    @Test public void rewardsAddUpAndTheTotalIsKept() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false;
        TriviaGame g = game(c, 5);
        g.press(0, g.round().correctLetter);
        assertTrue(g.reward());
        assertEquals(30, g.rewardLeft(), 1e-9); assertEquals(30, g.rewardEarned(), 1e-9);
        g.step(10);                                          // 10 s used, next question shown
        assertEquals(20, g.rewardLeft(), 1e-9);
        assertTrue(g.press(10, g.round().correctLetter));    // still vibrating: 30 s more on top
        assertEquals(50, g.rewardLeft(), 1e-9); assertEquals(60, g.rewardEarned(), 1e-9);
        g.step(11.5);
        g.press(11.6, wrong(g));                             // a wrong answer does not take reward away
        g.step(12);
        assertEquals(48, g.rewardLeft(), 1e-6);
        assertEquals(60, g.rewardEarned(), 1e-9);
        g.stop(12.1);                                        // Stop ends it
        assertEquals(0, g.rewardLeft(), 0); assertFalse(g.reward());
        assertEquals(60, g.rewardEarned(), 1e-9);
    }

    @Test public void rewardRunsOutAndOffMeansNone() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false; c.rewardS = 2;
        TriviaGame g = game(c, 5);
        g.press(0, g.round().correctLetter);
        g.step(1); assertTrue(g.reward());
        g.step(2.01); assertFalse(g.reward());
        c.rewardS = 0;
        TriviaGame h = game(c, 5);
        h.press(0, h.round().correctLetter);
        assertFalse(h.reward()); assertEquals(0, h.rewardEarned(), 0);
    }

    // ---- wrong answer, time up

    @Test public void wrongAnswerSirenFlashCountdownThenShockAtMaxThenNext() {
        TriviaGame g = game(new TriviaGame.Config(), 3);
        g.readingDone(0);
        g.drain();
        assertTrue(g.press(1, wrong(g)));
        List<TriviaGame.Event> evs = g.drain();
        assertTrue(has(evs, TriviaGame.EV_WRONG));                     // the siren
        assertEquals(TriviaGame.COUNTDOWN, g.phase());
        assertTrue(g.banner()); assertFalse(g.timedOut());              // "WRONG ANSWER!"
        assertTrue(g.flashOn(1.0)); assertFalse(g.flashOn(1.2)); assertTrue(g.flashOn(1.34));   // ~3 flashes a second
        assertTrue(has(evs, TriviaGame.EV_COUNT));
        assertEquals(0, g.streak());
        List<Integer> counts = new ArrayList<>();
        for (TriviaGame.Event e : evs) if (e.type == TriviaGame.EV_COUNT) counts.add(e.n);
        for (double t = 1.1; t < 4.0; t += 0.1) {
            g.step(t);
            assertFalse("no shock during the countdown at " + t, g.shock());
            for (TriviaGame.Event e : g.drain()) if (e.type == TriviaGame.EV_COUNT) counts.add(e.n);
        }
        assertEquals(Arrays.asList(3, 2, 1), counts);                    // "3, 2, 1"
        g.step(4.0);
        assertTrue(g.shock());
        assertEquals(TriviaGame.SHOCKING, g.phase());
        g.step(6.9); assertTrue(g.shock());                              // 3 s shock
        g.step(7.0); assertFalse(g.shock());
        assertEquals(TriviaGame.AFTER, g.phase());
        g.step(8.5);
        assertEquals(TriviaGame.READING, g.phase());
        assertEquals(2, g.asked());
    }

    @Test public void delayZeroShocksAtOnce() {
        TriviaGame.Config c = new TriviaGame.Config(); c.delayS = 0; c.readAloud = false;
        TriviaGame g = game(c, 3);
        g.press(2, wrong(g));
        assertTrue(g.shock());
        assertFalse(has(g.drain(), TriviaGame.EV_COUNT));
    }

    @Test public void delayTenWaitsTenSeconds() {
        TriviaGame.Config c = new TriviaGame.Config(); c.delayS = 10; c.readAloud = false;
        TriviaGame g = game(c, 3);
        g.press(0, wrong(g));
        g.step(9.95); assertFalse(g.shock());
        g.step(10.0); assertTrue(g.shock());
    }

    @Test public void timeUpIsToldThenCountdownAndShock() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false;
        TriviaGame g = game(c, 3);
        g.drain();
        g.step(5);
        assertTrue(has(g.drain(), TriviaGame.EV_TIMEUP));               // "Time's up. Shock coming."
        assertEquals(TriviaGame.TIMEUP, g.phase());
        assertTrue(g.timedOut()); assertTrue(g.banner());               // "TIME'S UP!"
        assertEquals(1, g.answered()); assertEquals(0, g.right());
        assertFalse(g.press(5.5, g.round().correctLetter));            // too late
        g.step(6.9); assertEquals(TriviaGame.TIMEUP, g.phase());
        g.step(7.0); assertEquals(TriviaGame.COUNTDOWN, g.phase());    // after the 2 s announcement
        g.step(9.9); assertFalse(g.shock());
        g.step(10.0); assertTrue(g.shock());
        g.step(13.0); assertFalse(g.shock());
    }

    @Test public void onlyTheFirstPressCounts() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false;
        TriviaGame g = game(c, 3);
        int w = wrong(g);
        assertTrue(g.press(1, w));
        assertFalse(g.press(1.1, g.round().correctLetter));            // locked
        assertEquals(w, g.chosen()); assertEquals(0, g.right()); assertEquals(1, g.answered());
        g.step(2); assertFalse(g.press(2, g.round().correctLetter));   // during the countdown
        g.step(4); assertTrue(g.shock());
        assertFalse(g.press(4.5, g.round().correctLetter));            // during the shock
        assertEquals(0, g.right());
        assertFalse(g.press(4.6, 5));                                  // not a letter
    }

    // ---- Stop

    @Test public void stopDuringTheCountdownMeansNoShock() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false;
        TriviaGame g = game(c, 3);
        g.press(0, wrong(g));
        g.step(1.5);
        g.stop(1.6);
        for (double t = 1.7; t < 10; t += 0.5) { g.step(t); assertFalse(g.shock()); }
        assertEquals(TriviaGame.IDLE, g.phase());
        assertFalse(g.running());
    }

    @Test public void stopDuringTheShockEndsItAtOnce() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false; c.delayS = 0; c.shockS = 30;
        TriviaGame g = game(c, 3);
        g.press(0, wrong(g));
        assertTrue(g.shock());
        g.stop(0.5);
        assertFalse(g.shock());
        assertTrue(has(g.drain(), TriviaGame.EV_SHOCK_END));
    }

    // ---- input change, end of bank

    @Test public void aButtonDropMidQuestionIsNotAWrongAnswer() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false;
        TriviaGame g = game(c, 3);
        g.step(4);
        g.inputChanged(4);                                   // dropped: screen takes over, full time again
        g.step(8.9);
        assertEquals(TriviaGame.ANSWERING, g.phase());
        assertEquals(0, g.answered());
        g.press(8.95, g.round().correctLetter);
        assertEquals(1, g.right());
    }

    @Test public void theGameEndsWhenTheQuestionsAreUsedUp() {
        TriviaGame.Config c = new TriviaGame.Config(); c.readAloud = false;
        TriviaGame g = game(c, 1);
        g.press(0, g.round().correctLetter);
        g.step(2);
        assertEquals(TriviaGame.DONE, g.phase());
        assertTrue(has(g.drain(), TriviaGame.EV_DONE));
        assertFalse(g.reward());
    }

    // ---- shuffling, no repeats

    @Test public void shufflingKeepsTheRightAnswer() {
        Random rng = new Random(1);
        Set<Integer> letters = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            TriviaGame.Q x = new TriviaGame.Q("x", "math", "easy", "en", "2+2?", new String[]{"3", "4", "5"}, 1, null);
            TriviaGame.Round r = TriviaGame.shuffle(x, rng);
            assertEquals("4", r.answer(r.correctLetter));
            Set<String> all = new HashSet<>(Arrays.asList(r.answer(0), r.answer(1), r.answer(2)));
            assertEquals(new HashSet<>(Arrays.asList("3", "4", "5")), all);
            letters.add(r.correctLetter);
        }
        assertEquals("the right answer lands on every letter", 3, letters.size());
    }

    @Test public void noRepeatsUntilThePoolIsUsedUp() {
        List<TriviaGame.Q> pool = new ArrayList<>();
        for (int i = 0; i < 20; i++) pool.add(q("p" + i, 0));
        Set<String> seen = new HashSet<>();
        Random rng = new Random(3);
        for (int i = 0; i < 20; i++) {
            TriviaGame.Q x = TriviaStore.next(pool, seen, rng);
            assertNotNull(x);
            assertTrue("repeat " + x.id, seen.add(x.id));
        }
        assertNull(TriviaStore.next(pool, seen, rng));
    }

    // ---- per box (TriviaOutputs)

    @Test public void eStimShocksAtTheInAppMaxNeverAbove() {
        DeviceCfg coy = new DeviceCfg("coyote", "c"), yk = new DeviceCfg("yokonex", "y");
        coy.a.max = 37; yk.a.max = 150;
        assertTrue(TriviaOutputs.on(coy, true, true, false));
        assertEquals(37, TriviaOutputs.level(coy, coy.a));            // MAX by default, not the box's 200
        assertEquals(150, TriviaOutputs.level(yk, yk.a));
        coy.triviaLevel = 20; assertEquals(20, TriviaOutputs.level(coy, coy.a));
        coy.triviaLevel = 180; assertEquals(37, TriviaOutputs.level(coy, coy.a));   // never above MAX
        coy.setLinked(false); coy.b.max = 12; coy.triviaLevel = -1;
        CageOutputs.Box b = TriviaOutputs.box(coy, true, true, false);
        assertTrue(b.on); assertEquals(37, b.level(0)); assertEquals(12, b.level(1));
    }

    @Test public void shockSwitchOffNeverShocks() {
        DeviceCfg coy = new DeviceCfg("coyote", "c");
        coy.triviaShock = false;
        assertFalse(TriviaOutputs.on(coy, true, true, true));
        assertFalse(TriviaOutputs.box(coy, true, true, true).on);
    }

    @Test public void onlyWhileLiveAndOnlyWhenShocking() {
        DeviceCfg coy = new DeviceCfg("coyote", "c");
        assertFalse(TriviaOutputs.on(coy, false, true, true));       // session not live
        assertFalse(TriviaOutputs.on(coy, true, false, true));       // reward time is not shock time
    }

    @Test public void opossumVibratesForTheRewardAtItsManualLevel() {
        DeviceCfg o = new DeviceCfg("opossum", "o");
        o.a.manual = 120;
        assertTrue(TriviaOutputs.on(o, true, false, true));
        assertFalse(TriviaOutputs.on(o, true, true, false));         // never on for a shock
        assertEquals(120, TriviaOutputs.level(o, o.a));
        o.triviaReward = false;
        assertFalse(TriviaOutputs.on(o, true, false, true));
    }

    // ---- the bank (TriviaStore)

    private static JSONObject api(String id, String owner, String topic, boolean deleted) throws Exception {
        return new JSONObject().put("id", id).put("owner", owner).put("locale", "en").put("topic", topic).put("difficulty", "easy")
                .put("question", "Q " + id).put("choices", new JSONArray(Arrays.asList("a", "b", "c"))).put("correct", 2)
                .put("explanation", JSONObject.NULL).put("updatedAt", "2026-12-24T00:00:00Z").put("deleted", deleted);
    }

    @Test public void parsesTheApiFormat() throws Exception {
        TriviaGame.Q x = TriviaStore.parse(api("1", "builtin", "math", false));
        assertEquals("1", x.id); assertEquals(2, x.correct); assertEquals("c", x.choices[2]); assertNull(x.explanation);
        assertNull(TriviaStore.parse(api("2", "me", "math", true)));
        assertNull(TriviaStore.parse(api("3", "me", "math", false).put("correct", 3)));
    }

    @Test public void syncMergesChangesAndDeletions() throws Exception {
        List<JSONObject> local = new ArrayList<>(Arrays.asList(api("a", "builtin", "math", false), api("b", "me", "other", false)));
        JSONArray in = new JSONArray().put(api("b", "me", "science", false)).put(api("a", "builtin", "math", true)).put(api("c", "me", "math", false));
        List<JSONObject> out = TriviaStore.merge(local, in);
        assertEquals(2, out.size());
        assertEquals("b", out.get(0).optString("id")); assertEquals("science", out.get(0).optString("topic"));
        assertEquals("c", out.get(1).optString("id"));
        List<JSONObject> withBundled = new ArrayList<>(out);
        withBundled.add(api("bundled-sci-001-en", "builtin", "science", false));
        assertEquals(2, TriviaStore.dropBundled(withBundled).size());
    }

    @Test public void poolFollowsTopicsAndDifficulty() throws Exception {
        List<JSONObject> all = Arrays.asList(api("a", "builtin", "math", false), api("b", "me", "other", false), api("c", "builtin", "science", false));
        assertEquals(1, TriviaStore.pool(all, new HashSet<>(Arrays.asList("math")), "any").size());
        assertEquals(2, TriviaStore.pool(all, new HashSet<>(Arrays.asList("math", "mine")), "any").size());
        assertEquals(0, TriviaStore.pool(all, new HashSet<>(Arrays.asList("math", "science")), "hard").size());
        assertEquals(2, TriviaStore.pool(all, new HashSet<>(Arrays.asList("math", "science")), "easy").size());
    }

    @Test public void offlineQueueFoldsEdits() throws Exception {
        List<TriviaStore.Op> q = new ArrayList<>();
        TriviaStore.queueCreate(q, "local-1", new JSONObject().put("question", "x"));
        TriviaStore.queueUpdate(q, "local-1", new JSONObject().put("question", "y"));
        assertEquals(1, q.size()); assertEquals("y", q.get(0).body.optString("question"));
        TriviaStore.queueDelete(q, "local-1");                        // never sent: just gone
        assertTrue(q.isEmpty());
        TriviaStore.queueUpdate(q, "srv-9", new JSONObject().put("question", "z"));
        TriviaStore.queueDelete(q, "srv-9");
        assertEquals(1, q.size()); assertEquals("delete", q.get(0).type);
    }

    @Test public void limitsMatchTheServer() {
        String[] ok = {"a", "b", "c"};
        assertNull(TriviaStore.invalid("Why?", ok, null));
        assertEquals("question", TriviaStore.invalid(" ", ok, null));
        assertEquals("question", TriviaStore.invalid(new String(new char[301]).replace('\0', 'x'), ok, null));
        assertEquals("choices", TriviaStore.invalid("Why?", new String[]{"a", "A", "c"}, null));
        assertEquals("choices", TriviaStore.invalid("Why?", new String[]{"a", "", "c"}, null));
        assertEquals("choices", TriviaStore.invalid("Why?", new String[]{"a", new String(new char[121]).replace('\0', 'x'), "c"}, null));
        assertEquals("explanation", TriviaStore.invalid("Why?", ok, new String(new char[301]).replace('\0', 'x')));
        assertEquals("zh", TriviaStore.locale("zh-CN")); assertEquals("zh-Hant", TriviaStore.locale("zh-TW"));
        assertEquals("zh-Hant", TriviaStore.locale("zh-HK")); assertEquals("ja", TriviaStore.locale("ja"));
        assertEquals("id", TriviaStore.locale("in")); assertEquals("fil", TriviaStore.locale("fil"));
        assertEquals("en", TriviaStore.locale("nl")); assertEquals("en", TriviaStore.locale(null));
        for (String l : TriviaStore.LOCALES) assertEquals(l, TriviaStore.locale(l));
        assertEquals(27, TriviaStore.LOCALES.length);
    }

    @Test public void readTextHasTheAnswersInShuffledOrder() {
        TriviaGame.Q x = new TriviaGame.Q("x", "math", "easy", "en", "2+2?", new String[]{"3", "4", "5"}, 1, null);
        TriviaGame.Round r = TriviaGame.shuffle(x, new Random(5));
        String t = BeatService.readText(r);
        assertTrue(t, t.startsWith("2+2?. A: " + r.answer(0) + ". B: " + r.answer(1) + ". C: " + r.answer(2)));
        assertTrue(BeatService.readEstimateS(r) > 1);
    }

    /** The bundled set parses, has both languages and every topic. */
    @Test public void bundledQuestionsAreUsable() throws Exception {
        String text = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("src/main/assets/trivia/builtin.json")), "UTF-8");
        JSONArray a = new JSONObject(text).getJSONArray("questions");
        Set<String> topics = new HashSet<>(), locales = new HashSet<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            assertNotNull(o.optString("id"), TriviaStore.parse(o));
            assertTrue(o.optString("id").startsWith(TriviaStore.BUNDLED));
            assertNull(TriviaStore.invalid(o.getString("question"), new String[]{o.getJSONArray("choices").getString(0), o.getJSONArray("choices").getString(1), o.getJSONArray("choices").getString(2)}, o.optString("explanation", null)));
            topics.add(o.getString("topic")); locales.add(o.getString("locale"));
        }
        assertEquals(80, a.length());
        assertEquals(new HashSet<>(Arrays.asList("science", "technology", "engineering", "math")), topics);
        assertEquals(new HashSet<>(Arrays.asList("en", "zh")), locales);
    }
}
