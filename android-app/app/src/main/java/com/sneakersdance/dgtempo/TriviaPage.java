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
    private TextView inputLine, noBoxLine, meta, question, timerText, status, explanation, score, reward, banner, shocking;
    private ProgressBar timerBar;
    private final Button[] answers = new Button[3];
    private Button startStop;
    private LinearLayout simRow;
    private FrameLayout camBox;
    private PreviewView camView;
    private TriviaCamera camera;
    private int endedSeen = -1;
    private File recFile;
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

    /** Another tab: the camera goes off (a recording ends and is offered for review). */
    void hidden() { stopCamera(); }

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

        // film the player
        a.addSwitch(root, R.string.tr_film, R.string.tr_film_hint, st.triviaFilm, v -> {
            st.triviaFilm = v; a.changed();
            if (v) startCamera(); else stopCamera();
            camBox.setVisibility(v ? View.VISIBLE : View.GONE);
        });
        if (camBox == null) {                                 // made once: rebuilding the page must not cut a recording
            camBox = new FrameLayout(a);
            camBox.setBackgroundColor(Color.BLACK);
            camView = new PreviewView(a);
            camView.setScaleType(PreviewView.ScaleType.FIT_CENTER);
            camBox.addView(camView, new FrameLayout.LayoutParams(-1, -1));
        }
        if (camBox.getParent() != null) ((ViewGroup) camBox.getParent()).removeView(camBox);
        root.addView(camBox, new LinearLayout.LayoutParams(-1, a.dp(220)));
        camBox.setVisibility(st.triviaFilm ? View.VISIBLE : View.GONE);
        if (st.triviaFilm && (camera == null || !camera.on())) startCamera();

        // the question card, with the banner over it
        FrameLayout stage = new FrameLayout(a);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));
        card.setBackgroundColor(C_CARD);
        stage.addView(card, new FrameLayout.LayoutParams(-1, -2));
        meta = text(card, 12, C_MUTED);
        question = text(card, 19, C_TEXT);
        question.setTypeface(null, Typeface.BOLD);
        question.setPadding(0, a.dp(4), 0, a.dp(8));
        for (int i = 0; i < 3; i++) {
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setAllCaps(false); b.setTextSize(17); b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10));
            b.setMinHeight(a.dp(64));
            final int letter = i;
            b.setOnClickListener(v -> { if (svc() != null) svc().triviaTap(letter); refresh(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = a.dp(6);
            card.addView(b, lp);
            answers[i] = b;
        }
        timerBar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        timerBar.setMax(1000);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, a.dp(8));
        tl.topMargin = a.dp(10);
        card.addView(timerBar, tl);
        timerText = text(card, 15, C_TEXT);
        timerText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        shocking = text(card, 18, C_DANGER);
        shocking.setTypeface(null, Typeface.BOLD);
        status = text(card, 15, C_TEXT);
        explanation = text(card, 13, C_MUTED);
        banner = new TextView(a);
        banner.setGravity(Gravity.CENTER);
        banner.setTextColor(Color.WHITE); banner.setTextSize(34); banner.setTypeface(null, Typeface.BOLD);
        banner.setBackgroundColor(0xE6D50000);
        banner.setVisibility(View.GONE);
        stage.addView(banner, new FrameLayout.LayoutParams(-1, a.dp(120), Gravity.CENTER));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = a.dp(8);
        root.addView(stage, sl);

        score = line(15, C_TEXT); reward = line(14, C_GO);
        startStop = new Button(a, null, 0, R.style.BtnAccent);
        startStop.setOnClickListener(v -> toggle());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, a.dp(56));
        bl.topMargin = a.dp(10);
        root.addView(startStop, bl);
        simRow = new LinearLayout(a);
        root.addView(simRow);

        buildConfigs(st);
        refresh();
    }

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
        if (svc == null || question == null) return;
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

        if (r == null) {
            meta.setText("");
            question.setText(phase == TriviaGame.DONE ? R.string.tr_bank_done : R.string.tr_press_start);
            for (int i = 0; i < 3; i++) { answers[i].setText(ButtonLetters.name(i) + "   —"); styleAnswer(i, false, false, false, false); }
        } else {
            meta.setText(topicName(r.q.topic) + " · " + diffName(r.q.difficulty) + " · " + Lang.str(a, R.string.tr_question_n, g.asked()));
            question.setText(r.q.question);
            boolean lit = now - svc.triviaLitAt < 0.6;
            for (int i = 0; i < 3; i++) {
                answers[i].setText(ButtonLetters.name(i) + "   " + r.answer(i));
                styleAnswer(i, revealed && i == r.correctLetter, revealed && i == chosen && i != r.correctLetter, chosen == i || (lit && svc.triviaLitLetter == i), !svc.triviaTapsCount());
            }
        }
        boolean timer = phase == TriviaGame.ANSWERING || phase == TriviaGame.READING;
        timerBar.setVisibility(timer ? View.VISIBLE : View.INVISIBLE);
        timerBar.setProgress((int) Math.round(1000 * tLeft / Math.max(1, answerS)));
        timerText.setText(phase == TriviaGame.READING ? s(R.string.tr_reading)
                : phase == TriviaGame.ANSWERING ? String.format(Locale.ROOT, "⏱ %.1f s", tLeft)
                : phase == TriviaGame.COUNTDOWN ? Lang.str(a, R.string.tr_shock_in, (int) Math.ceil(cLeft)) : "");
        timerText.setTextColor(phase == TriviaGame.COUNTDOWN ? C_DANGER : tLeft < 2 && phase == TriviaGame.ANSWERING ? C_WARN : C_TEXT);
        shocking.setVisibility(phase == TriviaGame.SHOCKING ? View.VISIBLE : View.GONE);
        shocking.setText(Lang.str(a, R.string.tr_shocking, (int) Math.ceil(sLeft)));
        if (phase == TriviaGame.CORRECT) { status.setText(R.string.tr_correct); status.setTextColor(C_GO); }
        else if (revealed && r != null) { status.setText(timedOut ? s(R.string.tr_timeup_told) : Lang.str(a, R.string.tr_right_was, ButtonLetters.name(r.correctLetter) + ": " + r.answer(r.correctLetter))); status.setTextColor(C_DANGER); }
        else status.setText("");
        explanation.setText(revealed && r != null && r.q.explanation != null ? r.q.explanation : "");
        banner.setText(timedOut ? R.string.tr_banner_timeup : R.string.tr_banner_wrong);
        banner.setVisibility(bannerOn && flash ? View.VISIBLE : View.GONE);
        score.setText(Lang.str(a, R.string.tr_score, right, answered, streak));
        reward.setText(Lang.str(a, R.string.tr_reward_line, clock(rLeft), clock(rEarned)));
        startStop.setText(running ? R.string.tr_stop : R.string.tr_start);
        startStop.setBackgroundResource(running ? R.drawable.bg_btn_ghost : R.drawable.bg_btn_accent);
        startStop.setTextColor(running ? C_DANGER : 0xFF0A0C12);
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

    private void styleAnswer(int i, boolean right, boolean wrong, boolean lit, boolean noTaps) {
        Button b = answers[i];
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
        if (svc.settings.triviaFilm) startRecording();
        refresh();
    }

    private void ended(int right, int answered, int best, double earned) {
        if (camera != null && camera.recording()) camera.stopRecording();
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
        camera.start(camView);
    }

    private void stopCamera() {
        h.removeCallbacks(snap);
        if (camera != null) camera.stop();
    }

    private void startRecording() {
        if (camera == null || !camera.on()) startCamera();
        if (camera == null) return;
        File dir = new File(a.getFilesDir(), "recordings");
        if (!dir.isDirectory() && !dir.mkdirs()) { Toast.makeText(a, R.string.rec_failed, Toast.LENGTH_LONG).show(); return; }
        if (dir.getUsableSpace() < 200L * 1024 * 1024) { Toast.makeText(a, R.string.rec_no_space, Toast.LENGTH_LONG).show(); return; }
        android.content.SharedPreferences p = RecordController.prefs(a);
        boolean mic = p.getBoolean("mic", true) && ContextCompat.checkSelfPermission(a, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        camera.recorder.watermark = p.getBoolean("mark", true);
        recFile = new File(dir, "trivia-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new java.util.Date()) + ".mp4");
        // the camera may still be binding: give it a moment
        h.postDelayed(() -> camera.record(recFile, mic, (f, ms, err) -> {
            h.removeCallbacks(snap);
            if (f == null) { Toast.makeText(a, s(R.string.rec_failed) + (err != null ? " (" + err + ")" : ""), Toast.LENGTH_LONG).show(); return; }
            RecordController.review(a, f, ms, TempoCategory.TRIVIA);
        }), 600);
        h.postDelayed(snap, 700);
    }

    private final Bitmap[] buffers = new Bitmap[3];
    private int next = 0;

    /** About 7 times a second while filming: the game drawn into a frame-sized picture for the video. */
    private final Runnable snap = new Runnable() {
        @Override public void run() {
            if (camera == null || !camera.recording()) { if (camera != null && camera.on()) h.postDelayed(this, 300); return; }
            try { camera.overlay = drawOverlay(); } catch (RuntimeException | OutOfMemoryError e) { android.util.Log.w("Trivia", "overlay", e); }
            h.postDelayed(this, 140);
        }
    };

    /** Question, answers, result, countdown, flashing banner, shock, score and reward, in a 720 x 960 picture. */
    private Bitmap drawOverlay() {
        BeatService svc = svc();
        if (svc == null) return null;
        int w = 720, hh = 960;
        Bitmap b = buffers[next];
        if (b == null) buffers[next] = b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        next = (next + 1) % buffers.length;
        b.eraseColor(Color.TRANSPARENT);
        Canvas c = new Canvas(b);
        double now = System.nanoTime() / 1e9;
        TriviaGame g = svc.trivia;
        synchronized (svc.triviaLock) {
            TriviaGame.Round r = g.round();
            Paint bg = new Paint(); bg.setColor(0xB0000000);
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG); tp.setColor(Color.WHITE); tp.setShadowLayer(3, 0, 0, Color.BLACK);
            tp.setTextSize(26); tp.setFakeBoldText(true);
            c.drawText(Lang.str(a, R.string.tr_score, g.right(), g.answered(), g.streak()), 24, 44, tp);
            tp.setColor(C_GO);
            c.drawText(Lang.str(a, R.string.tr_reward_line, clock(g.rewardLeft()), clock(g.rewardEarned())), 24, 80, tp);
            if (r != null) {
                float top = hh * 0.52f;
                c.drawRect(0, top, w, hh, bg);
                tp.setColor(Color.WHITE); tp.setTextSize(30);
                StaticLayout ql = StaticLayout.Builder.obtain(r.q.question, 0, r.q.question.length(), tp, w - 48).setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(4).build();
                c.save(); c.translate(24, top + 16); ql.draw(c); c.restore();
                float y = top + 32 + ql.getHeight();
                tp.setTextSize(28);
                for (int i = 0; i < 3; i++) {
                    boolean right = g.revealed() && i == r.correctLetter, wrong = g.revealed() && i == g.chosen() && !right;
                    tp.setColor(right ? C_GO : wrong ? C_DANGER : LETTER_ARGB[i]);
                    String t = ButtonLetters.name(i) + "  " + r.answer(i) + (right ? "  ✓" : wrong ? "  ✗" : "");
                    StaticLayout al = StaticLayout.Builder.obtain(t, 0, t.length(), tp, w - 48).setMaxLines(2).build();
                    c.save(); c.translate(24, y); al.draw(c); c.restore();
                    y += al.getHeight() + 10;
                }
                tp.setTextSize(30); tp.setColor(Color.WHITE);
                String line = g.phase() == TriviaGame.ANSWERING ? String.format(Locale.ROOT, "⏱ %.1f s", g.timerLeft(now))
                        : g.phase() == TriviaGame.COUNTDOWN ? Lang.str(a, R.string.tr_shock_in, (int) Math.ceil(g.countdownLeft(now)))
                        : g.phase() == TriviaGame.SHOCKING ? Lang.str(a, R.string.tr_shocking, (int) Math.ceil(g.shockLeft(now)))
                        : g.phase() == TriviaGame.CORRECT ? s(R.string.tr_correct) : "";
                if (g.phase() == TriviaGame.SHOCKING || g.phase() == TriviaGame.COUNTDOWN) tp.setColor(C_DANGER);
                if (g.phase() == TriviaGame.CORRECT) tp.setColor(C_GO);
                c.drawText(line, 24, Math.min(hh - 24, y + 30), tp);
            }
            if (g.banner() && g.flashOn(now)) {
                Paint red = new Paint(); red.setColor(0xE6D50000);
                c.drawRect(0, hh * 0.22f, w, hh * 0.36f, red);
                TextPaint bp = new TextPaint(Paint.ANTI_ALIAS_FLAG); bp.setColor(Color.WHITE); bp.setTextSize(64); bp.setFakeBoldText(true);
                bp.setTextAlign(Paint.Align.CENTER);
                c.drawText(s(g.timedOut() ? R.string.tr_banner_timeup : R.string.tr_banner_wrong), w / 2f, hh * 0.31f, bp);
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
