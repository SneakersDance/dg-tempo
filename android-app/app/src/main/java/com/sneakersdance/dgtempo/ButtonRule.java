package com.sneakersdance.dgtempo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * "At least N of the chosen buttons are moving" (docs/dg-tempo/pawprints.md). Pure: unit-tested.
 * A lost button is ignored and the rest are judged; with no button left the game pauses (no shock, no hold).
 */
final class ButtonRule {
    private ButtonRule() {}

    /** A button counts as live while its last reading is at most this old. */
    static final double FRESH_S = 0.5;
    /** Readings per second: the peak of the last second is what a button scores. */
    static final int WINDOW = 10;
    /** Until a button is calibrated: raw D0 acceleration at rest and while dancing. To be measured on real buttons. */
    static final double DEFAULT_REST = 5, DEFAULT_DANCE = 60;

    /** Movement of one button: the peak of the last second, so the still moment at the top of a swing still counts. */
    static final class Meter {
        private final double[] v = new double[WINDOW];
        private int n = 0, pos = 0;
        volatile double lastAt = -1;
        volatile int raw = 0;

        synchronized void add(double now, int accel) {
            v[pos] = accel; pos = (pos + 1) % WINDOW; if (n < WINDOW) n++;
            lastAt = now; raw = accel;
        }
        synchronized double peak() {
            double p = 0;
            for (int i = 0; i < n; i++) p = Math.max(p, v[i]);
            return p;
        }
        synchronized void clear() { n = 0; pos = 0; lastAt = -1; raw = 0; }
    }

    /** 0..1: how far the peak is from the button's rest level towards its dance level. */
    static double score(double peak, double rest, double dance) {
        if (rest < 0) rest = DEFAULT_REST;
        if (dance < 0) dance = DEFAULT_DANCE;
        if (dance <= rest) dance = rest + 1;
        return Math.max(0, Math.min(1, (peak - rest) / (dance - rest)));
    }

    /** One chosen button, as the rule sees it. */
    static final class Input {
        final String id; final boolean connected; final double lastAt, score;
        Input(String id, boolean connected, double lastAt, double score) {
            this.id = id; this.connected = connected; this.lastAt = lastAt; this.score = score;
        }
    }

    static final class Result {
        int chosen, live, need;
        /** The need-th highest score among the live buttons: with N = all, the weakest limb. */
        double amount;
        boolean moving;
        /** Nothing to judge (no chosen button is live): the game holds still, it never shocks for this. */
        boolean paused;
        final List<String> lost = new ArrayList<>();
    }

    /** @param needN at least this many must move; 0 or more than the chosen count = all of them */
    static Result judge(List<Input> chosen, int needN, double threshold, double now) {
        Result r = new Result();
        r.chosen = chosen.size();
        List<Double> live = new ArrayList<>();
        for (Input in : chosen) {
            boolean fresh = in.connected && in.lastAt >= 0 && now - in.lastAt <= FRESH_S;
            if (fresh) live.add(in.score); else r.lost.add(in.id);
        }
        r.live = live.size();
        int want = needN <= 0 || needN > r.chosen ? r.chosen : needN;
        r.need = Math.min(want, r.live);
        if (r.live == 0 || r.need == 0) { r.paused = true; return r; }
        live.sort((a, b) -> Double.compare(b, a));
        r.amount = live.get(r.need - 1);
        r.moving = r.amount >= threshold;
        return r;
    }

    /** p in 0..1, nearest-rank; NaN for no values. */
    static double percentile(double[] xs, double p) {
        if (xs == null || xs.length == 0) return Double.NaN;
        double[] s = xs.clone();
        Arrays.sort(s);
        int i = (int) Math.ceil(p * s.length) - 1;
        return s[Math.max(0, Math.min(s.length - 1, i))];
    }

    /** Calibration result for one button: {rest, dance}, from the 1 s peaks recorded while still and while dancing. */
    static double[] calibrate(double[] stillPeaks, double[] dancePeaks) {
        double rest = percentile(stillPeaks, 0.9), dance = percentile(dancePeaks, 0.75);
        if (Double.isNaN(rest)) rest = DEFAULT_REST;
        if (Double.isNaN(dance)) dance = DEFAULT_DANCE;
        return new double[]{rest, dance};
    }

    /** The dance level is barely above rest: the button probably is not attached to a moving limb. */
    static boolean hardlyMoved(double rest, double dance) { return dance < rest * 1.2 + 3; }
}
