package com.sneakersdance.dgtempo;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The Multiple Choice Trivia tab (docs fix-plans/5-trivia-mode.md): the question card with A / B / C, timer, score,
 * reward, the flashing WRONG ANSWER! / TIME'S UP! banner, filming, the Configs section, the Test buttons screen and
 * My questions. The rules are in TriviaGame (run by BeatService); this only draws them and passes taps on.
 */
final class TriviaPage {
    private static final int C_TEXT = 0xFFE8EEF8, C_MUTED = 0xFF8B97AB, C_GO = 0xFF4DFF88, C_DANGER = 0xFFFF3B5C, C_WARN = 0xFFFFB300, C_CARD = 0xFF151A24;
    /** On-screen letter colours, the same as the button lights: A red, B green, C blue. */
    static final int[] LETTER_ARGB = {0xFFFF5252, 0xFF69F0AE, 0xFF448AFF};

    private final MainActivity a;
    private final LinearLayout root;
    private TextView inputLine, noBoxLine;
    /** The views one game screen shows: the page's, and full screen's while it is open. refresh() fills both. */
    private static final class Ui {
        TextView meta, question, timerText, status, explanation, score, reward, banner, shocking;
        ProgressBar timerBar;
        final Button[] answers = new Button[3];
        Button startStop, rec, flip;
        View camRow;                                          // the page's REC / FLIP row (full screen has them in its bar)
        boolean compact;                                      // full screen over the camera: empty lines take no room
    }
    private Ui page, full;
    private FrameLayout fullRoot;
    private LinearLayout simRow;
    private FrameLayout camSlot, camBox;
    private PreviewView camView;
    private TextView recDot;
    private TriviaCamera camera;
    private int endedSeen = -1;
    private File recFile;
    /** A recording asked for and starting (the camera may still be binding), and whether the game asked for it. */
    private boolean recPending, recByGame;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());

    TriviaPage(MainActivity a, LinearLayout root) { this.a = a; this.root = root; }

    private BeatService svc() { return a.svc; }
    private String s(int res) { return a.getString(res); }

    /** The tab was opened: fetch what changed in the question bank. */
    void opened() {
        BeatService svc = svc();
        if (svc == null) return;
        new Thread(() -> { TriviaBank b = svc.triviaBank(); b.sync(); a.runOnUiThread(() -> { if (svc() != null && svc().triviaMode()) build(); }); }).start();
    }

    /** Another tab: full screen closes, the camera goes off (a recording ends and is offered for review). */
    void hidden() { exitFull(); stopCamera(); }

    // ---- building ----------------------------------------------------------------------------------------

    void build() {
        BeatService svc = svc();
        if (svc == null) return;
        Settings st = svc.settings;
        root.removeAllViews();
        TextView title = new TextView(a);
        title.setText(R.string.tr_name); title.setTextColor(C_TEXT); title.setTextSize(18); title.setTypeface(null, Typeface.BOLD);
        root.addView(title);
        a.hint(root, R.string.tr_hint);
        inputLine = line(13, C_WARN); noBoxLine = line(13, C_MUTED);
        page = new Ui();

        // film the player
        a.addSwitch(root, R.string.tr_film, R.string.tr_film_hint, st.triviaFilm, v -> {
            st.triviaFilm = v; a.changed();
            if (v) startCamera(); else stopCamera();
            camSlot.setVisibility(v ? View.VISIBLE : View.GONE);
            refresh();
        });
        if (camBox == null) {                                 // made once: rebuilding the page must not cut a recording
            camBox = new FrameLayout(a);
            camBox.setBackgroundColor(Color.BLACK);
            camView = new PreviewView(a);
            // A TextureView: the picture moves between the page and full screen without the camera restarting.
            camView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
            camView.setScaleType(PreviewView.ScaleType.FIT_CENTER);
            camBox.addView(camView, new FrameLayout.LayoutParams(-1, -1));
            recDot = new TextView(a);
            recDot.setTextColor(C_DANGER); recDot.setTextSize(14); recDot.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            recDot.setBackgroundColor(0xAA000000); recDot.setPadding(a.dp(6), a.dp(6), a.dp(6), a.dp(6));
            recDot.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            recDot.setVisibility(View.GONE);
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            dl.setMargins(a.dp(10), a.dp(10), a.dp(10), a.dp(10));
            camBox.addView(recDot, dl);
        }
        camSlot = new FrameLayout(a);
        root.addView(camSlot, new LinearLayout.LayoutParams(-1, a.dp(300)));   // the 9:16 picture, tall enough to see
        if (full == null) moveCamera(camSlot);               // full screen keeps the picture while it is open
        camSlot.setVisibility(st.triviaFilm ? View.VISIBLE : View.GONE);
        if (st.triviaFilm && (camera == null || !camera.on())) startCamera();
        LinearLayout camRow = new LinearLayout(a);
        page.rec = barButton(camRow, R.string.rec_record, R.style.BtnGhost, 0);
        page.flip = barButton(camRow, R.string.cage_flip, R.style.BtnGhost, a.dp(8));
        page.rec.setTextColor(C_DANGER);
        page.rec.setOnClickListener(v -> recordToggle());
        page.flip.setOnClickListener(v -> flip());
        page.camRow = camRow;
        LinearLayout.LayoutParams crl = new LinearLayout.LayoutParams(-1, -2);
        crl.topMargin = a.dp(6);
        root.addView(camRow, crl);

        // the question card, with the banner over it
        FrameLayout stage = new FrameLayout(a);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));
        card.setBackgroundColor(C_CARD);
        stage.addView(card, new FrameLayout.LayoutParams(-1, -2));
        fillCard(page, card, 19, 17, 64);
        page.banner = banner(stage, a.dp(120));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = a.dp(8);
        root.addView(stage, sl);

        page.score = line(15, C_TEXT); page.reward = line(14, C_GO);
        page.startStop = new Button(a, null, 0, R.style.BtnAccent);
        page.startStop.setOnClickListener(v -> toggle());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, a.dp(56));
        bl.topMargin = a.dp(10);
        root.addView(page.startStop, bl);
        Button fs = a.ghostButton(R.string.tr_full);
        fs.setOnClickListener(v -> enterFull());
        root.addView(fs);
        simRow = new LinearLayout(a);
        sims = "";
        root.addView(simRow);

        buildConfigs(st);
        refresh();
    }

    /** Meta line, question, A / B / C, timer, shock line, result and explanation, into `card`. */
    private void fillCard(Ui u, LinearLayout card, int questionSp, int answerSp, int answerMinDp) {
        boolean compact = answerMinDp < 40;                       // full screen while filming: tight spacing
        u.compact = compact;
        u.meta = text(card, 12, C_MUTED);
        u.question = text(card, questionSp, C_TEXT);
        u.question.setTypeface(null, Typeface.BOLD);
        u.question.setPadding(0, a.dp(compact ? 2 : 4), 0, a.dp(compact ? 4 : 8));
        for (int i = 0; i < 3; i++) {
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setAllCaps(false); b.setTextSize(answerSp); b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setPadding(a.dp(compact ? 10 : 14), a.dp(compact ? 4 : 10), a.dp(compact ? 10 : 14), a.dp(compact ? 4 : 10));
            b.setMinHeight(a.dp(answerMinDp));
            final int letter = i;
            b.setOnClickListener(v -> { if (svc() != null) svc().triviaTap(letter); refresh(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = a.dp(compact ? 4 : 6);
            card.addView(b, lp);
            u.answers[i] = b;
        }
        u.timerBar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        u.timerBar.setMax(1000);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, a.dp(compact ? 5 : 8));
        tl.topMargin = a.dp(compact ? 6 : 10);
        card.addView(u.timerBar, tl);
        u.timerText = text(card, 15, C_TEXT);
        u.timerText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        u.shocking = text(card, 18, C_DANGER);
        u.shocking.setTypeface(null, Typeface.BOLD);
        u.status = text(card, 15, C_TEXT);
        u.explanation = text(card, 13, C_MUTED);
        if (compact) {
            u.meta.setVisibility(View.GONE);                      // topic and number: not needed over the picture
            u.explanation.setMaxLines(2);
            u.explanation.setEllipsize(android.text.TextUtils.TruncateAt.END);
            u.question.setMaxLines(3);
        }
    }

    /** The flashing WRONG ANSWER! / TIME'S UP! banner, centred over `over`. */
    private TextView banner(FrameLayout over, int heightPx) {
        TextView t = new TextView(a);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Color.WHITE); t.setTextSize(34); t.setTypeface(null, Typeface.BOLD);
        t.setBackgroundColor(0xE6D50000);
        t.setVisibility(View.GONE);
        over.addView(t, new FrameLayout.LayoutParams(-1, heightPx, Gravity.CENTER));
        return t;
    }

    /** An equal-width button in a row, as in the Chalk Cage full-screen bar. */
    private Button barButton(LinearLayout row, int textRes, int style, int startMarginPx) {
        Button b = new Button(a, null, 0, style);
        b.setText(textRes);
        b.setTextSize(12); b.setMaxLines(2);
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(b, 8, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(48), 1);
        lp.setMarginStart(startMarginPx);
        row.setBaselineAligned(false);   // else a two-line label ("EXIT FULL SCREEN") drops below the one-line ones
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(b, lp);
        return b;
    }

    /** The camera picture (with its REC dot) into `parent`, filling it. */
    private void moveCamera(ViewGroup parent) {
        if (camBox.getParent() == parent) return;
        if (camBox.getParent() != null) ((ViewGroup) camBox.getParent()).removeView(camBox);
        parent.addView(camBox, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    // ---- full screen: the questions over the camera picture (or just the questions, big, when not filming) ------

    boolean inFull() { return full != null; }

    void enterFull() {
        BeatService svc = svc();
        if (svc == null || full != null) return;
        boolean film = svc.settings.triviaFilm;
        full = new Ui();
        fullRoot = new FrameLayout(a);
        fullRoot.setBackgroundColor(film ? Color.BLACK : 0xFF0A0C12);
        fullRoot.setKeepScreenOn(true);
        fullRoot.setClickable(true);                          // nothing under it takes taps
        if (film) {
            moveCamera(fullRoot);
            if (camera == null || !camera.on()) startCamera();
        }
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(a.dp(12), a.dp(20), a.dp(12), a.dp(12));
        fullRoot.addView(col, new FrameLayout.LayoutParams(-1, -1));
        full.score = text(col, 15, C_TEXT); full.reward = text(col, 14, C_GO);
        for (TextView t : new TextView[]{full.score, full.reward}) { t.setShadowLayer(4, 0, 0, Color.BLACK); t.setTypeface(null, Typeface.BOLD); }
        // Filming: the card sits at the bottom, over the lower part of the picture. Not filming: right under the score,
        // so it does not jump as the result lines come and go.
        if (film) col.addView(new View(a), new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(a.dp(film ? 10 : 12), a.dp(film ? 6 : 10), a.dp(film ? 10 : 12), a.dp(film ? 6 : 10));
        card.setBackgroundColor(film ? 0x99000000 : C_CARD);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = a.dp(12);
        col.addView(card, cl);
        if (film) fillCard(full, card, 15, 13, 34);           // compact: the picture (the player, the PawPrints) stays in view
        else fillCard(full, card, 24, 22, 96);                // big tap targets
        if (!film) col.addView(new View(a), new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout bar = new LinearLayout(a);
        bar.setPadding(a.dp(6), a.dp(6), a.dp(6), a.dp(6));
        bar.setBackgroundColor(0xCC0A0C12);
        full.startStop = barButton(bar, R.string.tr_start, R.style.BtnAccent, 0);
        full.startStop.setOnClickListener(v -> toggle());
        full.rec = barButton(bar, R.string.rec_record, R.style.BtnGhost, a.dp(6));
        full.rec.setTextColor(C_DANGER);
        full.rec.setOnClickListener(v -> recordToggle());
        full.flip = barButton(bar, R.string.cage_flip, R.style.BtnGhost, a.dp(6));
        full.flip.setOnClickListener(v -> flip());
        Button exit = barButton(bar, R.string.cage_exit_full, R.style.BtnGhost, a.dp(6));
        exit.setOnClickListener(v -> exitFull());
        LinearLayout.LayoutParams barl = new LinearLayout.LayoutParams(-1, -2);
        barl.topMargin = a.dp(8);
        col.addView(bar, barl);
        full.banner = banner(fullRoot, a.dp(140));
        a.screenRoot().addView(fullRoot, new FrameLayout.LayoutParams(-1, -1));
        a.immersive(true);
        refresh();
    }

    void exitFull() {
        if (full == null) return;
        full = null;
        if (camSlot != null) moveCamera(camSlot);              // a recording carries on in the page
        a.screenRoot().removeView(fullRoot);
        fullRoot = null;
        a.immersive(false);
        refresh();
    }

    /** Back: closes full screen first. */
    boolean back() { if (full == null) return false; exitFull(); return true; }

    /** In the mini window the full-screen view steps aside for it. */
    void pip(boolean inPip) { if (fullRoot != null) fullRoot.setVisibility(inPip ? View.GONE : View.VISIBLE); }

    private TextView line(int sp, int color) { return text(root, sp, color); }

    private TextView text(LinearLayout p, int sp, int color) {
        TextView t = new TextView(a);
        t.setTextSize(sp); t.setTextColor(color);
        t.setPadding(0, a.dp(3), 0, a.dp(3));
        p.addView(t);
        return t;
    }

    /** Configs: every setting of the plan's table, the boxes' own switches, Test buttons and My questions. */
    private void buildConfigs(Settings st) {
        BeatService svc = svc();
        a.subTitle(root, R.string.tr_configs);
        a.addSeek(root, R.string.tr_delay, R.string.tr_delay_hint, R.string.end_sooner, R.string.end_later, TriviaGame.DELAY_MIN, TriviaGame.DELAY_MAX, st.triviaDelayS,
                v -> v + " s", v -> { st.triviaDelayS = v; a.changed(); });
        a.addSeek(root, R.string.tr_shock_len, 0, R.string.end_short, R.string.end_long, TriviaGame.SHOCK_MIN, TriviaGame.SHOCK_MAX, st.triviaShockS,
                v -> v + " s", v -> { st.triviaShockS = v; a.changed(); });
        a.addSeek(root, R.string.tr_answer_time, R.string.tr_answer_time_hint, R.string.end_short, R.string.end_long, TriviaGame.ANSWER_MIN, TriviaGame.ANSWER_MAX, st.triviaAnswerS,
                v -> v + " s", v -> { st.triviaAnswerS = v; a.changed(); });
        a.addSwitch(root, R.string.tr_read, st.triviaRead, v -> { st.triviaRead = v; a.changed(); });
        a.addSeek(root, R.string.tr_reward, R.string.tr_reward_hint, R.string.end_short, R.string.end_long, TriviaGame.REWARD_MIN, TriviaGame.REWARD_MAX, st.triviaRewardS,
                v -> v == 0 ? s(R.string.off) : v + " s", v -> { st.triviaRewardS = v; a.changed(); });
        a.subTitle(root, R.string.tr_topics);
        Set<String> topics = st.triviaTopicSet();
        int[] names = {R.string.tr_topic_science, R.string.tr_topic_technology, R.string.tr_topic_engineering, R.string.tr_topic_math, R.string.tr_topic_mine};
        for (int i = 0; i < TriviaStore.PLAY_TOPICS.length; i++) {
            String t = TriviaStore.PLAY_TOPICS[i];
            a.addSwitch(root, names[i], topics.contains(t), v -> {
                Set<String> now = st.triviaTopicSet();
                if (v) now.add(t); else now.remove(t);
                st.triviaTopics = String.join(",", now); a.changed();
            });
        }
        String[] diffs = {TriviaStore.ANY, "easy", "medium", "hard"};
        int cur = 0;
        for (int i = 0; i < diffs.length; i++) if (diffs[i].equals(st.triviaDifficulty)) cur = i;
        a.addChoice(root, R.string.tr_difficulty, new int[]{R.string.tr_diff_any, R.string.tr_diff_easy, R.string.tr_diff_medium, R.string.tr_diff_hard}, cur,
                v -> { st.triviaDifficulty = diffs[v]; a.changed(); });
        a.addSwitch(root, R.string.tr_tap_too, R.string.tr_tap_too_hint, st.triviaTapToo, v -> { st.triviaTapToo = v; a.changed(); });

        // each box: shock on a wrong answer (Coyote / YokoNex, at MAX or a lower level) or vibrate as the reward (Opossum)
        a.subTitle(root, R.string.tr_boxes);
        List<DeviceCfg> boxes = st.known();
        if (boxes.isEmpty()) a.hint(root, R.string.tr_no_box_known);
        for (DeviceCfg d : boxes) {
            TextView t = new TextView(a);
            t.setText(d.title()); t.setTextColor(MainActivity.color(d.kind)); t.setTextSize(14); t.setTypeface(null, Typeface.BOLD);
            t.setPadding(0, a.dp(12), 0, 0);
            root.addView(t);
            if (Settings.estim(d.kind)) {
                a.addSwitch(root, R.string.tr_box_shock, d.triviaShock, v -> { d.triviaShock = v; a.changed(); build(); });
                if (d.triviaShock)
                    a.addSeek(root, R.string.tr_box_level, 0, R.string.end_gentle, R.string.end_hard, 0, d.scale(), Math.max(0, d.triviaLevel),
                            v -> v == 0 ? Lang.str(a, R.string.cage_max_n, CageOutputs.maxLevel(d.a)) : String.valueOf(Math.min(v, CageOutputs.maxLevel(d.a))),
                            v -> { d.triviaLevel = v == 0 ? -1 : v; a.changed(); }, MainActivity.power(d.kind));
                if (CageSection.maxLow(d)) {
                    TextView m = new TextView(a);
                    m.setText(Lang.str(a, R.string.cage_max_low, CageOutputs.maxLevel(d.a)));
                    m.setTextColor(C_WARN); m.setTextSize(12);
                    root.addView(m);
                }
            } else {
                a.addSwitch(root, R.string.tr_box_reward, d.triviaReward, v -> { d.triviaReward = v; a.changed(); });
                TextView m = new TextView(a);
                m.setText(Lang.str(a, R.string.tr_box_reward_level, d.a.manual));
                m.setTextColor(C_MUTED); m.setTextSize(12);
                root.addView(m);
            }
        }
        a.subTitle(root, R.string.tr_more);
        Button test = a.ghostButton(R.string.tr_test_buttons);
        test.setOnClickListener(v -> showTestButtons());
        root.addView(test);
        Button mine = a.ghostButton(R.string.tr_my_questions);
        mine.setOnClickListener(v -> showMyQuestions());
        root.addView(mine);
        if (svc != null) {
            TriviaBank b = svc.triviaBank();
            TextView n = new TextView(a);
            n.setText(Lang.str(a, R.string.tr_bank_count, b.all().size(), b.ownCount()) + (b.pending() > 0 ? "  ·  " + Lang.str(a, R.string.tr_pending, b.pending()) : ""));
            n.setTextColor(C_MUTED); n.setTextSize(12); n.setPadding(0, a.dp(6), 0, 0);
            root.addView(n);
        }
    }

    // ---- live state (10x a second from onState) ------------------------------------------------------------

    void refresh() {
        BeatService svc = svc();
        if (svc == null || page == null) return;
        double now = System.nanoTime() / 1e9;
        TriviaGame g = svc.trivia;
        int phase, chosen, right, answered, streak; TriviaGame.Round r; boolean revealed, flash, bannerOn, timedOut;
        double tLeft, cLeft, sLeft, rLeft, rEarned, answerS;
        synchronized (svc.triviaLock) {
            phase = g.phase(); r = g.round(); chosen = g.chosen(); revealed = g.revealed(); timedOut = g.timedOut();
            right = g.right(); answered = g.answered(); streak = g.streak();
            tLeft = g.timerLeft(now); cLeft = g.countdownLeft(now); sLeft = g.shockLeft(now); rLeft = g.rewardLeft(); rEarned = g.rewardEarned();
            flash = g.flashOn(now); bannerOn = g.banner(); answerS = g.answerS();
        }
        boolean running = phase != TriviaGame.IDLE && phase != TriviaGame.DONE;
        List<String> order = svc.connectedPawOrder();
        boolean buttons = ButtonLetters.buttons(order);
        String[] map = svc.triviaLetterAddrs();
        if (!buttons) inputLine.setText(R.string.tr_need_buttons);
        else {
            StringBuilder b = new StringBuilder(s(R.string.tr_buttons_are));
            for (int i = 0; i < 3; i++) b.append(i == 0 ? " " : " · ").append(ButtonLetters.name(i)).append(" = ").append(pawName(map[i]));
            inputLine.setText(b);
        }
        inputLine.setTextColor(buttons ? C_MUTED : C_WARN);
        boolean anyShockBox = false;
        for (BleDevice d : svc.connected()) if (Settings.estim(d.kind)) anyShockBox = true;
        noBoxLine.setVisibility(anyShockBox ? View.GONE : View.VISIBLE);
        noBoxLine.setText(R.string.tr_no_shock_box);

        boolean film = svc.settings.triviaFilm, busy = recBusy();
        TriviaFilm.Controls ctl = TriviaFilm.controls(film, busy);
        boolean lit = now - svc.triviaLitAt < 0.6, noTaps = !svc.triviaTapsCount();
        for (Ui u : new Ui[]{page, full}) {
            if (u == null) continue;
            if (r == null) {
                u.meta.setText("");
                u.question.setText(phase == TriviaGame.DONE ? R.string.tr_bank_done : R.string.tr_press_start);
                for (int i = 0; i < 3; i++) { u.answers[i].setText(ButtonLetters.name(i) + "   —"); styleAnswer(u, i, false, false, false, false); }
            } else {
                u.meta.setText(topicName(r.q.topic) + " · " + diffName(r.q.difficulty) + " · " + Lang.str(a, R.string.tr_question_n, g.asked()));
                u.question.setText(r.q.question);
                for (int i = 0; i < 3; i++) {
                    u.answers[i].setText(ButtonLetters.name(i) + "   " + r.answer(i));
                    styleAnswer(u, i, revealed && i == r.correctLetter, revealed && i == chosen && i != r.correctLetter, chosen == i || (lit && svc.triviaLitLetter == i), noTaps);
                }
            }
            boolean timer = phase == TriviaGame.ANSWERING || phase == TriviaGame.READING;
            u.timerBar.setVisibility(timer ? View.VISIBLE : u.compact ? View.GONE : View.INVISIBLE);
            u.timerBar.setProgress((int) Math.round(1000 * tLeft / Math.max(1, answerS)));
            u.timerText.setText(phase == TriviaGame.READING ? s(R.string.tr_reading)
                    : phase == TriviaGame.ANSWERING ? String.format(Locale.ROOT, "⏱ %.1f s", tLeft)
                    : phase == TriviaGame.COUNTDOWN ? Lang.str(a, R.string.tr_shock_in, (int) Math.ceil(cLeft)) : "");
            u.timerText.setTextColor(phase == TriviaGame.COUNTDOWN ? C_DANGER : tLeft < 2 && phase == TriviaGame.ANSWERING ? C_WARN : C_TEXT);
            u.shocking.setVisibility(phase == TriviaGame.SHOCKING ? View.VISIBLE : View.GONE);
            u.shocking.setText(Lang.str(a, R.string.tr_shocking, (int) Math.ceil(sLeft)));
            if (phase == TriviaGame.CORRECT) { u.status.setText(R.string.tr_correct); u.status.setTextColor(C_GO); }
            else if (revealed && r != null) { u.status.setText(timedOut ? s(R.string.tr_timeup_told) : Lang.str(a, R.string.tr_right_was, ButtonLetters.name(r.correctLetter) + ": " + r.answer(r.correctLetter))); u.status.setTextColor(C_DANGER); }
            else u.status.setText("");
            u.explanation.setText(revealed && r != null && r.q.explanation != null ? r.q.explanation : "");
            if (u.compact) for (TextView t : new TextView[]{u.timerText, u.status, u.explanation})
                t.setVisibility(t.getText().length() == 0 ? View.GONE : View.VISIBLE);
            u.banner.setText(timedOut ? R.string.tr_banner_timeup : R.string.tr_banner_wrong);
            u.banner.setVisibility(bannerOn && flash ? View.VISIBLE : View.GONE);
            u.score.setText(Lang.str(a, R.string.tr_score, right, answered, streak));
            u.reward.setText(Lang.str(a, R.string.tr_reward_line, clock(rLeft), clock(rEarned)));
            u.startStop.setText(running ? R.string.tr_stop : R.string.tr_start);
            u.startStop.setBackgroundResource(running ? R.drawable.bg_btn_ghost : R.drawable.bg_btn_accent);
            u.startStop.setTextColor(running ? C_DANGER : 0xFF0A0C12);
            u.rec.setVisibility(ctl.record ? View.VISIBLE : View.GONE);
            u.rec.setText(ctl.recordStops ? R.string.tr_rec_stop : R.string.rec_record);   // "■ REC": not mixed up with the game's Stop
            u.flip.setVisibility(ctl.flip ? View.VISIBLE : View.GONE);
            if (u.camRow != null) u.camRow.setVisibility(ctl.record || ctl.flip ? View.VISIBLE : View.GONE);
        }
        updateRecDot();
        refreshSimRow(svc, map);
        if (svc.triviaEnded != endedSeen) {
            boolean first = endedSeen < 0;
            endedSeen = svc.triviaEnded;
            if (!first) ended(right, answered, g.bestStreak(), rEarned);
        }
    }

    private String sims = "";

    /** Simulated buttons: press them from here, to play with "buttons" on the emulator. */
    private void refreshSimRow(BeatService svc, String[] map) {
        StringBuilder key = new StringBuilder();
        for (PawDevice d : svc.paws.values()) if (d.sim() && d.connected) key.append(d.address()).append(',');
        for (String m : map) key.append(m).append(';');
        if (key.toString().equals(sims)) return;
        sims = key.toString();
        simRow.removeAllViews();
        for (PawDevice d : svc.paws.values()) {
            if (!d.sim() || !d.connected) continue;
            int letter = -1;
            for (int i = 0; i < 3; i++) if (d.address().equals(map[i])) letter = i;
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setAllCaps(false); b.setTextSize(12);
            b.setText(s(R.string.paw_sim_press) + (letter >= 0 ? " " + ButtonLetters.name(letter) : "") + "\n" + d.paw.title(a));
            b.setOnClickListener(v -> d.simPress());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(56), 1);
            lp.topMargin = a.dp(6); lp.setMarginEnd(a.dp(4));
            simRow.addView(b, lp);
        }
    }

    private void styleAnswer(Ui u, int i, boolean right, boolean wrong, boolean lit, boolean noTaps) {
        Button b = u.answers[i];
        int col = LETTER_ARGB[i];
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(a.dp(10));
        bg.setStroke(a.dp(lit || right || wrong ? 3 : 2), right ? C_GO : wrong ? C_DANGER : col);
        bg.setColor(right ? 0x5539FF7A : wrong ? 0x66FF3B5C : lit ? (col & 0x00FFFFFF) | 0x55000000 : 0x22000000 | (col & 0x00FFFFFF));
        b.setBackground(bg);
        b.setTextColor(C_TEXT);
        b.setAlpha(noTaps && !lit && !right && !wrong ? 0.85f : 1f);
    }

    static String clock(double s) {
        int t = (int) Math.ceil(Math.max(0, s));
        return t / 60 + ":" + String.format(Locale.ROOT, "%02d", t % 60);
    }

    private String pawName(String addr) {
        if (addr == null) return "—";
        PawCfg c = svc().settings.findPaw(addr);
        return c == null ? addr : c.title(a);
    }

    private String topicName(String t) {
        switch (t) {
            case "science": return s(R.string.tr_topic_science);
            case "technology": return s(R.string.tr_topic_technology);
            case "engineering": return s(R.string.tr_topic_engineering);
            case "math": return s(R.string.tr_topic_math);
            default: return s(R.string.tr_topic_other);
        }
    }

    private String diffName(String d) {
        return "easy".equals(d) ? s(R.string.tr_diff_easy) : "hard".equals(d) ? s(R.string.tr_diff_hard) : s(R.string.tr_diff_medium);
    }

    // ---- start / stop, filming, the summary ----------------------------------------------------------------

    private void toggle() {
        BeatService svc = svc();
        if (svc == null) return;
        boolean running;
        synchronized (svc.triviaLock) { running = svc.trivia.running(); }
        if (running) { svc.stopTrivia("user (trivia)"); refresh(); return; }
        List<TriviaGame.Q> pool = TriviaStore.pool(svc.triviaBank().all(), svc.settings.triviaTopicSet(), svc.settings.triviaDifficulty);
        if (pool.isEmpty()) { Toast.makeText(a, R.string.tr_no_questions, Toast.LENGTH_LONG).show(); return; }
        svc.startTrivia();
        if (TriviaFilm.autoRecord(svc.settings.triviaFilm, recBusy())) startRecording(true);
        refresh();
    }

    private void ended(int right, int answered, int best, double earned) {
        if (recByGame && recPending) cancelPending();
        if (camera != null && TriviaFilm.stopAtGameEnd(camera.recording(), recByGame)) camera.stopRecording();
        if (answered == 0) return;
        new AlertDialog.Builder(a).setTitle(R.string.tr_summary_title)
                .setMessage(Lang.str(a, R.string.tr_summary, right, answered, best, clock(earned)))
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void startCamera() {
        if (ContextCompat.checkSelfPermission(a, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(a, new String[]{Manifest.permission.CAMERA}, MainActivity.REQ_TRIVIA_CAMERA);
            return;
        }
        if (camera == null) camera = new TriviaCamera(a, a);
        if (svc() != null) camera.setFront(svc().settings.triviaFront);
        camera.start(camView);
    }

    private void stopCamera() {
        cancelPending();
        h.removeCallbacks(snap);
        if (camera != null) camera.stop();
        if (recDot != null) recDot.setVisibility(View.GONE);
    }

    /** Recording, or about to. */
    private boolean recBusy() { return recPending || (camera != null && camera.recording()); }

    /** The ● REC / ■ STOP button, on the page and in full screen. */
    private void recordToggle() {
        if (recBusy()) {
            if (recPending) cancelPending();
            else camera.stopRecording();                      // done() offers it for review
        } else startRecording(false);
        refresh();
    }

    /** FLIP CAMERA: front (selfie) or back, remembered. A running recording ends first, as in Chalk Cage. */
    private void flip() {
        BeatService svc = svc();
        if (svc == null) return;
        if (TriviaFilm.flip(recBusy()) == TriviaFilm.Flip.STOP_THEN_REBIND) {
            if (recPending) cancelPending();
            else camera.stopRecording();
        }
        svc.settings.triviaFront = !svc.settings.triviaFront;
        a.changed();
        if (camera != null) camera.setFront(svc.settings.triviaFront);   // while a recording is being written: once it is
        refresh();
    }

    private void cancelPending() {
        h.removeCallbacks(recStart);
        recPending = false; recByGame = false;
    }

    private void startRecording(boolean byGame) {
        if (camera == null || !camera.on()) startCamera();
        if (camera == null || recBusy()) return;
        File dir = new File(a.getFilesDir(), "recordings");
        if (!dir.isDirectory() && !dir.mkdirs()) { Toast.makeText(a, R.string.rec_failed, Toast.LENGTH_LONG).show(); return; }
        if (dir.getUsableSpace() < 200L * 1024 * 1024) { Toast.makeText(a, R.string.rec_no_space, Toast.LENGTH_LONG).show(); return; }
        recPending = true; recByGame = byGame;
        // the camera may still be binding: give it a moment
        h.postDelayed(recStart, 600);
        h.removeCallbacks(snap);
        h.postDelayed(snap, 700);
    }

    private final Runnable recStart = new Runnable() {
        @Override public void run() {
            recPending = false;
            if (camera == null || !camera.on()) { recByGame = false; refresh(); return; }
            android.content.SharedPreferences p = RecordController.prefs(a);
            boolean mic = p.getBoolean("mic", true) && ContextCompat.checkSelfPermission(a, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            camera.recorder.watermark = p.getBoolean("mark", true);
            recFile = new File(new File(a.getFilesDir(), "recordings"),
                    "trivia-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new java.util.Date()) + ".mp4");
            camera.record(recFile, mic, (f, ms, err) -> {
                recByGame = false;
                updateRecDot();
                refresh();
                if (f == null) { Toast.makeText(a, s(R.string.rec_failed) + (err != null ? " (" + err + ")" : ""), Toast.LENGTH_LONG).show(); return; }
                RecordController.review(a, f, ms, TempoCategory.TRIVIA);
            });
            refresh();
        }
    };

    /** "● REC 1:23" over the picture while recording (the same read-out as Chalk Cage). */
    private void updateRecDot() {
        if (recDot == null) return;
        boolean rec = camera != null && camera.recording();
        recDot.setVisibility(rec ? View.VISIBLE : View.GONE);
        if (!rec) return;
        long t = (System.currentTimeMillis() - camera.recorder.startedAt) / 1000;
        recDot.setText(String.format(Locale.ROOT, "● REC %d:%02d", t / 60, t % 60));
    }

    private final Bitmap[] buffers = new Bitmap[3];
    private int next = 0;

    /** About 7 times a second while filming: the game drawn into a frame-sized picture for the video. */
    private final Runnable snap = new Runnable() {
        @Override public void run() {
            if (camera == null || !camera.recording()) { if (camera != null && camera.on()) h.postDelayed(this, 300); return; }
            try { camera.overlay = drawOverlay(); } catch (RuntimeException | OutOfMemoryError e) { android.util.Log.w("Trivia", "overlay", e); }
            updateRecDot();
            h.postDelayed(this, 140);
        }
    };

    /** The recording's overlay size: 9:16 like the video (ChalkRecorder), stretched over the whole frame. */
    static final int OVERLAY_W = 720, OVERLAY_H = 1280;

    /**
     * Question, answers, result, countdown, flashing banner, shock, score and reward for the recording, kept small:
     * the video is about the player and the PawPrints they press, so the game is a slim card along the bottom and
     * two short lines in the top-left corner (the watermark has the top-right).
     */
    private Bitmap drawOverlay() {
        BeatService svc = svc();
        if (svc == null) return null;
        int w = OVERLAY_W, hh = OVERLAY_H;
        Bitmap b = buffers[next];
        if (b == null || b.getWidth() != w || b.getHeight() != hh) buffers[next] = b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        next = (next + 1) % buffers.length;
        b.eraseColor(Color.TRANSPARENT);
        Canvas c = new Canvas(b);
        double now = System.nanoTime() / 1e9;
        TriviaGame g = svc.trivia;
        float pad = 16, m = 14;                                  // inner padding, margin from the frame's edges
        synchronized (svc.triviaLock) {
            TriviaGame.Round r = g.round();
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG); tp.setColor(Color.WHITE); tp.setShadowLayer(3, 0, 0, Color.BLACK);
            tp.setTextSize(20); tp.setFakeBoldText(true);
            c.drawText(Lang.str(a, R.string.tr_score, g.right(), g.answered(), g.streak()), m + 4, 40, tp);
            tp.setColor(C_GO);
            c.drawText(Lang.str(a, R.string.tr_reward_line, clock(g.rewardLeft()), clock(g.rewardEarned())), m + 4, 66, tp);
            if (r != null) {
                int tw = Math.round(w - 2 * m - 2 * pad);
                tp.setColor(Color.WHITE); tp.setTextSize(22);
                StaticLayout ql = StaticLayout.Builder.obtain(r.q.question, 0, r.q.question.length(), tp, tw)
                        .setMaxLines(3).setEllipsize(android.text.TextUtils.TruncateAt.END).build();
                tp.setTextSize(19);
                StaticLayout[] al = new StaticLayout[3];
                for (int i = 0; i < 3; i++) {
                    boolean right = g.revealed() && i == r.correctLetter, wrong = g.revealed() && i == g.chosen() && !right;
                    String t = ButtonLetters.name(i) + "  " + r.answer(i) + (right ? "  ✓" : wrong ? "  ✗" : "");
                    TextPaint ap = new TextPaint(tp);
                    ap.setColor(right ? C_GO : wrong ? C_DANGER : LETTER_ARGB[i]);
                    al[i] = StaticLayout.Builder.obtain(t, 0, t.length(), ap, tw)
                            .setMaxLines(1).setEllipsize(android.text.TextUtils.TruncateAt.END).build();
                }
                float line = 26;                                 // the status line under the answers
                float cardH = pad + ql.getHeight() + 6 + al[0].getHeight() * 3 + 4 * 2 + 6 + line + pad;
                float top = hh - m - cardH;
                Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG); bg.setColor(0x99000000);
                c.drawRoundRect(m, top, w - m, hh - m, 18, 18, bg);
                float x = m + pad, y = top + pad;
                c.save(); c.translate(x, y); ql.draw(c); c.restore();
                y += ql.getHeight() + 6;
                for (int i = 0; i < 3; i++) { c.save(); c.translate(x, y); al[i].draw(c); c.restore(); y += al[i].getHeight() + 4; }
                tp.setTextSize(21); tp.setColor(Color.WHITE);
                String st = g.phase() == TriviaGame.ANSWERING ? String.format(Locale.ROOT, "⏱ %.1f s", g.timerLeft(now))
                        : g.phase() == TriviaGame.COUNTDOWN ? Lang.str(a, R.string.tr_shock_in, (int) Math.ceil(g.countdownLeft(now)))
                        : g.phase() == TriviaGame.SHOCKING ? Lang.str(a, R.string.tr_shocking, (int) Math.ceil(g.shockLeft(now)))
                        : g.phase() == TriviaGame.CORRECT ? s(R.string.tr_correct) : "";
                if (g.phase() == TriviaGame.SHOCKING || g.phase() == TriviaGame.COUNTDOWN) tp.setColor(C_DANGER);
                if (g.phase() == TriviaGame.CORRECT) tp.setColor(C_GO);
                c.drawText(st, x, y + 2 + line - 6, tp);
            }
            if (g.banner() && g.flashOn(now)) {                  // a thin strip, above the card, off the player's middle
                Paint red = new Paint(); red.setColor(0xD9D50000);
                float bt = hh * 0.60f, bh = 64;
                c.drawRect(0, bt, w, bt + bh, red);
                TextPaint bp = new TextPaint(Paint.ANTI_ALIAS_FLAG); bp.setColor(Color.WHITE); bp.setTextSize(40); bp.setFakeBoldText(true);
                bp.setTextAlign(Paint.Align.CENTER);
                c.drawText(s(g.timedOut() ? R.string.tr_banner_timeup : R.string.tr_banner_wrong), w / 2f, bt + bh / 2f + 14, bp);
            }
        }
        return b;
    }

    // ---- Test buttons: which button is A, B and C ------------------------------------------------------------

    private void showTestButtons() {
        BeatService svc = svc();
        if (svc == null) return;
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8));
        TextView info = new TextView(a);
        info.setTextColor(C_MUTED); info.setTextSize(13);
        info.setText(R.string.tr_test_hint);
        body.addView(info);
        LinearLayout tiles = new LinearLayout(a);
        TextView[] tile = new TextView[3];
        for (int i = 0; i < 3; i++) {
            TextView t = new TextView(a);
            t.setGravity(Gravity.CENTER); t.setTextSize(13); t.setTextColor(C_TEXT);
            t.setPadding(a.dp(4), a.dp(8), a.dp(4), a.dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(110), 1);
            lp.setMarginEnd(i < 2 ? a.dp(6) : 0); lp.topMargin = a.dp(8);
            tiles.addView(t, lp);
            tile[i] = t;
        }
        body.addView(tiles);
        TextView said = new TextView(a);
        said.setTextColor(C_TEXT); said.setTextSize(15); said.setPadding(0, a.dp(8), 0, a.dp(4));
        body.addView(said);
        int[] setting = {-1};
        int[] litLetter = {-1};
        Runnable draw = () -> {
            String[] map = svc.triviaLetterAddrs();
            boolean enough = svc.triviaButtons();
            for (int i = 0; i < 3; i++) {
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setCornerRadius(a.dp(10));
                bg.setStroke(a.dp(setting[0] == i ? 4 : 2), setting[0] == i ? Color.WHITE : LETTER_ARGB[i]);
                bg.setColor(litLetter[0] == i ? LETTER_ARGB[i] : (LETTER_ARGB[i] & 0x00FFFFFF) | 0x33000000);
                tile[i].setBackground(bg);
                android.text.SpannableString big = new android.text.SpannableString(ButtonLetters.name(i) + "\n" + (enough ? pawName(map[i]) : "—"));
                big.setSpan(new android.text.style.RelativeSizeSpan(2.6f), 0, 1, 0);
                tile[i].setText(big);
            }
            if (!enough) said.setText(R.string.tr_need_buttons);
        };
        draw.run();
        // Flash / Set / Swap / Reset
        LinearLayout flash = row(body), set = row(body), swap = row(body);
        for (int i = 0; i < 3; i++) {
            final int L = i;
            Button f = small(flash, Lang.str(a, R.string.tr_flash, String.valueOf(ButtonLetters.name(i))));
            f.setOnClickListener(v -> { String ad = svc.triviaLetterAddrs()[L]; if (ad != null) svc.findPaw(ad); });
            Button st = small(set, Lang.str(a, R.string.tr_set, String.valueOf(ButtonLetters.name(i))));
            st.setOnClickListener(v -> { setting[0] = L; said.setText(Lang.str(a, R.string.tr_set_press, String.valueOf(ButtonLetters.name(L)))); draw.run(); });
        }
        int[][] pairs = {{0, 1}, {1, 2}, {0, 2}};
        for (int[] pr : pairs) {
            Button sw = small(swap, Lang.str(a, R.string.tr_swap, ButtonLetters.name(pr[0]) + " ↔ " + ButtonLetters.name(pr[1])));
            sw.setOnClickListener(v -> { ButtonLetters l = svc.triviaLetters(); l.swap(pr[0], pr[1], svc.connectedPawOrder()); svc.saveTriviaLetters(l); draw.run(); });
        }
        Button reset = a.ghostButton(R.string.tr_reset_letters);
        reset.setOnClickListener(v -> { ButtonLetters l = svc.triviaLetters(); l.reset(); svc.saveTriviaLetters(l); setting[0] = -1; draw.run(); });
        body.addView(reset);
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.addView(body);
        svc.applyTriviaLights();
        svc.pressWatch = (addr, letter) -> {
            if (setting[0] >= 0) {
                ButtonLetters l = svc.triviaLetters();
                l.assign(setting[0], addr, svc.connectedPawOrder());
                svc.saveTriviaLetters(l);
                said.setText(Lang.str(a, R.string.tr_now_is, String.valueOf(ButtonLetters.name(setting[0])), pawName(addr)));
                svc.announce(String.valueOf(ButtonLetters.name(setting[0])));
                setting[0] = -1;
            } else if (letter < 0) {
                said.setText(Lang.str(a, R.string.tr_not_used, pawName(addr)));
            } else {
                litLetter[0] = letter;
                said.setText(Lang.str(a, R.string.tr_pressed, String.valueOf(ButtonLetters.name(letter)), pawName(addr)));
                svc.announce(String.valueOf(ButtonLetters.name(letter)));
                h.postDelayed(() -> { litLetter[0] = -1; draw.run(); }, 700);
            }
            draw.run();
            return true;                                   // testing: never an answer in a game
        };
        new AlertDialog.Builder(a).setTitle(R.string.tr_test_buttons).setView(sv)
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(d -> { svc.pressWatch = null; build(); }).show();
    }

    private LinearLayout row(LinearLayout p) {
        LinearLayout r = new LinearLayout(a);
        p.addView(r);
        return r;
    }

    private Button small(LinearLayout r, String text) {
        Button b = new Button(a, null, 0, R.style.BtnGhost);
        b.setAllCaps(false); b.setTextSize(12); b.setText(text);
        b.setMinWidth(0); b.setMinimumWidth(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(44), 1);
        lp.topMargin = a.dp(6); lp.setMarginEnd(a.dp(4));
        r.addView(b, lp);
        return b;
    }

    // ---- My questions ------------------------------------------------------------------------------------------

    private AlertDialog listDlg;

    private void showMyQuestions() {
        BeatService svc = svc();
        if (svc == null) return;
        TriviaBank bank = svc.triviaBank();
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8));
        if (!new Account(a).signedIn()) {
            TextView n = new TextView(a); n.setText(R.string.tr_sign_in_to_sync); n.setTextColor(C_WARN); n.setTextSize(13);
            body.addView(n);
        }
        Button add = a.ghostButton(R.string.tr_new_question);
        body.addView(add);
        List<JSONObject> mine = bank.mine();
        if (mine.isEmpty()) a.hint(body, R.string.tr_none_yet);
        for (JSONObject o : mine) {
            TextView t = new TextView(a);
            t.setText("• " + o.optString("question") + (o.optString("id").startsWith(TriviaStore.LOCAL) ? "  ⏳" : ""));
            t.setTextColor(C_TEXT); t.setTextSize(14); t.setPadding(0, a.dp(8), 0, a.dp(8));
            t.setOnClickListener(v -> editQuestion(o));
            body.addView(t);
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.addView(body);
        listDlg = new AlertDialog.Builder(a).setTitle(R.string.tr_my_questions).setView(sv).setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(d -> build()).show();
        add.setOnClickListener(v -> {
            if (bank.ownCount() >= TriviaStore.MAX_OWN) { Toast.makeText(a, R.string.tr_err_limit, Toast.LENGTH_LONG).show(); return; }
            editQuestion(null);
        });
    }

    /** Create (o == null) or edit / delete one own question. Saved on the phone at once, sent to the account after. */
    private void editQuestion(JSONObject o) {
        BeatService svc = svc();
        TriviaBank bank = svc.triviaBank();
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8));
        EditText q = edit(body, R.string.tr_f_question, TriviaStore.MAX_QUESTION, o == null ? "" : o.optString("question"), false);
        RadioGroup correct = new RadioGroup(a);
        EditText[] ch = new EditText[3];
        JSONArray oc = o == null ? null : o.optJSONArray("choices");
        a.hint(body, R.string.tr_f_answers);
        for (int i = 0; i < 3; i++) {
            ch[i] = edit(body, 0, TriviaStore.MAX_ANSWER, oc == null ? "" : oc.optString(i), true);
            ch[i].setHint(Lang.str(a, R.string.tr_f_answer, String.valueOf(ButtonLetters.name(i))));
        }
        a.hint(body, R.string.tr_f_correct);
        correct.setOrientation(RadioGroup.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            RadioButton rb = new RadioButton(a);
            rb.setText(String.valueOf(ButtonLetters.name(i))); rb.setTextColor(C_TEXT); rb.setId(2000 + i);
            correct.addView(rb);
        }
        correct.check(2000 + (o == null ? 0 : o.optInt("correct", 0)));
        body.addView(correct);
        String[] topics = TriviaStore.TOPICS;
        int[] tNames = {R.string.tr_topic_science, R.string.tr_topic_technology, R.string.tr_topic_engineering, R.string.tr_topic_math, R.string.tr_topic_other};
        Spinner topic = spinner(body, R.string.tr_f_topic, tNames, indexOf(topics, o == null ? "other" : o.optString("topic", "other")));
        String[] diffs = TriviaStore.DIFFICULTIES;
        Spinner diff = spinner(body, R.string.tr_f_difficulty, new int[]{R.string.tr_diff_easy, R.string.tr_diff_medium, R.string.tr_diff_hard},
                indexOf(diffs, o == null ? "medium" : o.optString("difficulty", "medium")));
        EditText ex = edit(body, R.string.tr_f_explanation, TriviaStore.MAX_EXPLANATION, o == null || o.isNull("explanation") ? "" : o.optString("explanation"), false);
        TextView err = new TextView(a);
        err.setTextColor(C_DANGER); err.setTextSize(13);
        body.addView(err);
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.addView(body);
        AlertDialog.Builder bd = new AlertDialog.Builder(a).setTitle(o == null ? R.string.tr_new_question : R.string.tr_edit_question).setView(sv)
                .setPositiveButton(R.string.acct_save, null).setNegativeButton(R.string.up_cancel, null);
        if (o != null) bd.setNeutralButton(R.string.tr_delete, (d, w) -> new AlertDialog.Builder(a).setMessage(R.string.tr_delete_confirm)
                .setPositiveButton(R.string.tr_delete, (d2, w2) -> { bank.delete(o.optString("id")); syncThenRefresh(); })
                .setNegativeButton(R.string.up_cancel, null).show());
        AlertDialog dlg = bd.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String[] answers = {ch[0].getText().toString(), ch[1].getText().toString(), ch[2].getText().toString()};
            String bad = TriviaStore.invalid(q.getText().toString(), answers, ex.getText().toString());
            if (bad != null) {
                err.setText("question".equals(bad) ? R.string.tr_err_question : "choices".equals(bad) ? R.string.tr_err_choices : R.string.tr_err_explanation);
                return;
            }
            String loc = o == null ? bank.locale() : o.optString("locale", bank.locale());
            JSONObject b = TriviaStore.body(loc, topics[topic.getSelectedItemPosition()], diffs[diff.getSelectedItemPosition()], q.getText().toString(), answers,
                    correct.getCheckedRadioButtonId() - 2000, ex.getText().toString());
            if (o == null) bank.create(b); else bank.update(o.optString("id"), b);
            dlg.dismiss();
            syncThenRefresh();
        });
    }

    /** After an edit: send it (or leave it queued offline), fetch changes, then redraw the list. */
    private void syncThenRefresh() {
        BeatService svc = svc();
        if (listDlg != null) listDlg.dismiss();
        new Thread(() -> {
            TriviaBank b = svc.triviaBank();
            boolean ok = b.sync();
            a.runOnUiThread(() -> {
                if (!ok && new Account(a).signedIn()) Toast.makeText(a, R.string.tr_saved_offline, Toast.LENGTH_LONG).show();
                showMyQuestions();
            });
        }).start();
    }

    private static int indexOf(String[] a, String v) { for (int i = 0; i < a.length; i++) if (a[i].equals(v)) return i; return 0; }

    private EditText edit(LinearLayout p, int labelRes, int max, String value, boolean single) {
        if (labelRes != 0) a.hint(p, labelRes);
        EditText e = new EditText(a);
        e.setTextColor(C_TEXT); e.setText(value);
        e.setSingleLine(single);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});
        p.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private Spinner spinner(LinearLayout p, int labelRes, int[] names, int sel) {
        a.hint(p, labelRes);
        String[] n = new String[names.length];
        for (int i = 0; i < n.length; i++) n[i] = s(names[i]);
        Spinner sp = new Spinner(a);
        android.widget.ArrayAdapter<String> ad = new android.widget.ArrayAdapter<>(a, android.R.layout.simple_spinner_item, n);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(sel);
        p.addView(sp);
        return sp;
    }
}
