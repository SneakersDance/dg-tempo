package com.sneakersdance.dgtempo;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Multiple Choice Trivia (有罚竞猜) game rules, pure and unit-tested (TriviaGameTest), like CageLogic.
 * Plan: docs/fix-plans/5-trivia-mode.md in the website repo.
 *
 * Fed with the time, presses (letter 0..2 = A..C), "reading done" and Stop. Gives what to show and say, whether the
 * e-stim boxes shock now (they shock at the in-app MAX, see TriviaOutputs) and the Opossum reward time.
 *
 * One question: READING (read aloud; a press is accepted and stops the reading) → ANSWERING (the answer timer runs,
 * starting only after the reading) → CORRECT (pause) or, wrong: COUNTDOWN (delay, siren + flashing "WRONG ANSWER!")
 * → SHOCKING (shock length) → AFTER (pause) → next question. The timer running out: TIMEUP ("Time's up. Shock
 * coming." is said) → COUNTDOWN → SHOCKING. The first press locks the answer. No questions left: DONE.
 */
public final class TriviaGame {
    public static final int IDLE = 0, READING = 1, ANSWERING = 2, CORRECT = 3, TIMEUP = 4, COUNTDOWN = 5, SHOCKING = 6, AFTER = 7, DONE = 8;

    /** Ranges and defaults (owner decisions, 2026-12-24). */
    public static final int DELAY_MIN = 0, DELAY_MAX = 10, DELAY_DEFAULT = 3;
    public static final int SHOCK_MIN = 1, SHOCK_MAX = 30, SHOCK_DEFAULT = 3;
    public static final int ANSWER_MIN = 3, ANSWER_MAX = 60, ANSWER_DEFAULT = 5;
    public static final int REWARD_MIN = 0, REWARD_MAX = 300, REWARD_DEFAULT = 30;

    public static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    public static final class Config {
        public double answerS = ANSWER_DEFAULT;     // time to answer, after the reading
        public double delayS = DELAY_DEFAULT;       // wrong answer -> shock
        public double shockS = SHOCK_DEFAULT;
        public double rewardS = REWARD_DEFAULT;     // Opossum vibration per right answer, 0 = off
        public boolean readAloud = true;
        public double pauseS = 1.5;                 // after a right answer / after the shock, before the next question
        public double timeUpSayS = 2.0;             // "Time's up. Shock coming." before the countdown
        /** Reading never takes longer than this before the timer starts anyway (a speech engine that never says done). */
        public double readMaxS = 45;
    }

    /** One question as stored. choices are in the stored order; correct indexes them. */
    public static final class Q {
        public final String id, topic, difficulty, locale, question, explanation;
        public final String[] choices;
        public final int correct;
        public Q(String id, String topic, String difficulty, String locale, String question, String[] choices, int correct, String explanation) {
            this.id = id; this.topic = topic; this.difficulty = difficulty; this.locale = locale; this.question = question;
            this.choices = choices; this.correct = correct; this.explanation = explanation;
        }
    }

    /** Where the questions come from: the next one not asked yet, or null when the chosen ones are used up. */
    public interface Source { Q next(); }

    /** A question as asked: its answers in shuffled order. order[letter] = index into q.choices. */
    public static final class Round {
        public final Q q;
        public final int[] order;
        public final int correctLetter;
        Round(Q q, int[] order) {
            this.q = q; this.order = order;
            int c = 0;
            for (int i = 0; i < 3; i++) if (order[i] == q.correct) c = i;
            correctLetter = c;
        }
        public String answer(int letter) { return q.choices[order[letter]]; }
    }

    /** Shuffles the three answers; the right answer keeps its text, whatever letter it lands on. */
    public static Round shuffle(Q q, Random rng) {
        int[] o = {0, 1, 2};
        for (int i = 2; i > 0; i--) { int j = rng.nextInt(i + 1); int t = o[i]; o[i] = o[j]; o[j] = t; }
        return new Round(q, o);
    }

    // ---- events for the service (sounds, speech, log) -----------------------------------------------------
    public static final int EV_READ = 1, EV_STOP_READING = 2, EV_CORRECT = 3, EV_WRONG = 4, EV_TIMEUP = 5, EV_COUNT = 6,
            EV_SHOCK_START = 7, EV_SHOCK_END = 8, EV_QUESTION = 9, EV_DONE = 10, EV_STOPPED = 11;

    public static final class Event {
        public final int type, n;
        Event(int type, int n) { this.type = type; this.n = n; }
        @Override public String toString() { return type + (n != 0 ? ":" + n : ""); }
    }

    private final Random rng;
    private Config cfg = new Config();
    private Source source;
    private int phase = IDLE;
    private double phaseAt, until;          // when this phase began / ends (answer timer, countdown, shock, pause)
    private Round round;
    private int chosen = -1;                // letter pressed, -1 = none (time ran out)
    private boolean timedOut;
    private int right, answered, streak, bestStreak, asked;
    private double rewardLeft, rewardEarned, lastStep = Double.NaN;
    private int lastCount = -1;
    private final List<Event> events = new ArrayList<>();

    public TriviaGame(Random rng) { this.rng = rng; }

    // ---- input ------------------------------------------------------------------------------------------

    /** A new game. Score and reward start from zero. */
    public void start(double now, Config c, Source s) {
        cfg = c; source = s;
        right = answered = streak = bestStreak = asked = 0;
        rewardLeft = rewardEarned = 0;
        lastStep = now;
        events.clear();
        nextQuestion(now);
    }

    /** Settings changed during a game: used from the next phase change on (a running timer keeps its end). */
    public void config(Config c) { if (c != null) cfg = c; }

    /** The speech engine finished reading the question and answers: the answer timer starts now. */
    public void readingDone(double now) {
        if (phase != READING) return;
        startAnswering(now);
    }

    /**
     * A press (button or screen tap) for letter 0..2. Counts only while the question is being read or waits for an
     * answer, and only the first one. @return true if it was taken as the answer
     */
    public boolean press(double now, int letter) {
        if (letter < 0 || letter > 2 || round == null || chosen >= 0) return false;
        if (phase != READING && phase != ANSWERING) return false;
        if (phase == READING) emit(EV_STOP_READING, 0);
        chosen = letter;
        answered++;
        if (letter == round.correctLetter) {
            right++; streak++; bestStreak = Math.max(bestStreak, streak);
            if (cfg.rewardS > 0) { rewardLeft += cfg.rewardS; rewardEarned += cfg.rewardS; }
            emit(EV_CORRECT, 0);
            enter(CORRECT, now, now + cfg.pauseS);
        } else {
            streak = 0;
            emit(EV_WRONG, 0);
            startCountdown(now);
        }
        return true;
    }

    /**
     * The way of answering changed under a waiting question (a button dropped, so the screen takes over): the answer
     * timer starts again in full, so the drop never turns into a wrong answer.
     */
    public void inputChanged(double now) {
        if (phase == ANSWERING) until = now + cfg.answerS;
    }

    /** Stop: no shock from here on, a pending countdown is cancelled, the reward ends. */
    public void stop(double now) {
        if (phase == IDLE || phase == DONE) return;
        boolean wasReading = phase == READING;
        if (wasReading) emit(EV_STOP_READING, 0);
        if (phase == SHOCKING) emit(EV_SHOCK_END, 0);
        rewardLeft = 0;
        enter(IDLE, now, 0);
        emit(EV_STOPPED, 0);
    }

    /** Advance the clock: the answer timer, the countdown, the shock, the pauses and the reward time. */
    public void step(double now) {
        if (!Double.isNaN(lastStep) && now > lastStep && rewardLeft > 0 && phase != IDLE)
            rewardLeft = Math.max(0, rewardLeft - (now - lastStep));
        lastStep = now;
        switch (phase) {
            case READING:
                if (now - phaseAt >= cfg.readMaxS) startAnswering(now);
                break;
            case ANSWERING:
                if (now >= until) {
                    timedOut = true; answered++; streak = 0;
                    emit(EV_TIMEUP, 0);
                    enter(TIMEUP, now, now + cfg.timeUpSayS);
                }
                break;
            case TIMEUP:
                if (now >= until) startCountdown(now);
                break;
            case COUNTDOWN:
                count(now);
                if (now >= until) startShock(now);
                break;
            case SHOCKING:
                if (now >= until) { emit(EV_SHOCK_END, 0); enter(AFTER, now, now + cfg.pauseS); }
                break;
            case CORRECT:
            case AFTER:
                if (now >= until) nextQuestion(now);
                break;
            default: break;
        }
    }

    // ---- transitions ------------------------------------------------------------------------------------

    private void nextQuestion(double now) {
        Q q = source == null ? null : source.next();
        chosen = -1; timedOut = false; lastCount = -1;
        if (q == null) { round = null; rewardLeft = 0; enter(DONE, now, 0); emit(EV_DONE, 0); return; }
        round = shuffle(q, rng);
        asked++;
        emit(EV_QUESTION, asked);
        if (cfg.readAloud) { enter(READING, now, 0); emit(EV_READ, 0); }
        else startAnswering(now);
    }

    private void startAnswering(double now) { enter(ANSWERING, now, now + cfg.answerS); }

    private void startCountdown(double now) {
        if (cfg.delayS <= 0) { startShock(now); return; }
        enter(COUNTDOWN, now, now + cfg.delayS);
        lastCount = -1;
        count(now);
    }

    /** Says each whole second left: 3, 2, 1 (with a beep; longer delays beep only above 3). */
    private void count(double now) {
        int k = (int) Math.ceil(until - now - 1e-9);
        if (k >= 1 && k != lastCount) { lastCount = k; emit(EV_COUNT, k); }
    }

    private void startShock(double now) {
        enter(SHOCKING, now, now + cfg.shockS);
        emit(EV_SHOCK_START, 0);
    }

    private void enter(int p, double now, double end) { phase = p; phaseAt = now; until = end; }

    private void emit(int type, int n) { events.add(new Event(type, n)); }

    // ---- output -----------------------------------------------------------------------------------------

    /** Events since the last call, oldest first. */
    public List<Event> drain() {
        List<Event> out = new ArrayList<>(events);
        events.clear();
        return out;
    }

    public int phase() { return phase; }
    public boolean running() { return phase != IDLE && phase != DONE; }
    public Round round() { return round; }
    /** Letter pressed for this question, -1 = none yet / time ran out. */
    public int chosen() { return chosen; }
    public boolean timedOut() { return timedOut; }
    /** The question has been answered (or the time ran out): show which answer was right. */
    public boolean revealed() { return phase == CORRECT || phase == TIMEUP || phase == COUNTDOWN || phase == SHOCKING || phase == AFTER; }
    public boolean correct() { return round != null && chosen == round.correctLetter; }

    /** E-stim: shocking now (the boxes still go by the session being live and their own switch). */
    public boolean shock() { return phase == SHOCKING; }
    /** Opossum: reward vibration time left. */
    public boolean reward() { return rewardLeft > 0 && phase != IDLE && phase != DONE; }
    public double rewardLeft() { return rewardLeft; }
    public double rewardEarned() { return rewardEarned; }

    /** Seconds left on the answer timer (full before the reading ends), the countdown or the shock. */
    public double timerLeft(double now) { return phase == ANSWERING ? Math.max(0, until - now) : phase == READING ? cfg.answerS : 0; }
    public double countdownLeft(double now) { return phase == COUNTDOWN ? Math.max(0, until - now) : phase == TIMEUP ? cfg.delayS : 0; }
    public double shockLeft(double now) { return phase == SHOCKING ? Math.max(0, until - now) : 0; }
    public double answerS() { return cfg.answerS; }

    /** "WRONG ANSWER!" / "TIME'S UP!" banner: shown through the warning and the countdown. */
    public boolean banner() { return phase == TIMEUP || phase == COUNTDOWN || (phase == SHOCKING && cfg.delayS <= 0); }
    /** The banner flashes about 3 times a second. */
    public boolean flashOn(double now) { return banner() && ((long) Math.floor((now - phaseAt) * 6)) % 2 == 0; }

    public int right() { return right; }
    public int answered() { return answered; }
    public int streak() { return streak; }
    public int bestStreak() { return bestStreak; }
    public int asked() { return asked; }
}
