package com.sneakersdance.dgtempo;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import java.io.File;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Foreground service that owns everything time-critical: the audio thread (mic or phone-audio capture),
 * the tempo tracker, the 100 ms BLE frame loop and the device links. Keeps running while the user is in
 * other apps or the screen is off.
 */
@SuppressLint("MissingPermission")
public final class BeatService extends Service implements BleDevice.Listener, androidx.lifecycle.LifecycleOwner {
    // CameraX needs a LifecycleOwner; the service is one (RESUMED while running)
    private final androidx.lifecycle.LifecycleRegistry lifecycle = new androidx.lifecycle.LifecycleRegistry(this);
    @Override public androidx.lifecycle.Lifecycle getLifecycle() { return lifecycle; }
    public static final String ACTION_START = "com.sneakersdance.dgtempo.START";
    public static final String ACTION_STOP_OUTPUT = "com.sneakersdance.dgtempo.STOP_OUTPUT";
    public static final String ACTION_QUIT = "com.sneakersdance.dgtempo.QUIT";
    public static final String ACTION_PHONE_AUDIO = "com.sneakersdance.dgtempo.PHONE_AUDIO";
    public static final String ACTION_MIC = "com.sneakersdance.dgtempo.MIC";
    public static final String EXTRA_CODE = "code", EXTRA_DATA = "data";
    private static final String CHANNEL = "dgtempo";
    private static final int NOTIF_ID = 1;
    private static final int SAMPLE_RATE = 48000;

    public interface UiListener {
        void onState();
        void onLog(String line);
        void onDevices();
    }

    public static final class Found {
        public final BluetoothDevice device; public final String name, kind; public int rssi;
        public Found(BluetoothDevice d, String name, String kind, int rssi) { device = d; this.name = name; this.kind = kind; this.rssi = rssi; }
    }

    public final class LocalBinder extends Binder { public BeatService get() { return BeatService.this; } }
    private final IBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());

    public Settings settings;
    public final TempoTracker tracker = new TempoTracker();
    public final OnsetDetector detector = new OnsetDetector(SAMPLE_RATE);
    private volatile UiListener ui;
    public final ArrayDeque<String> logLines = new ArrayDeque<>();

    // state visible to the UI
    public volatile boolean armed = false;
    public volatile boolean audioRunning = false;
    public volatile String audioSource = "none";      // "mic" | "phone" | "none"
    /** The microphone is the chosen source; it is open only while the music game runs (see syncMic). */
    public volatile boolean micChosen = true;
    public volatile boolean muted = false;             // input muted: detector fed silence, nothing fires
    public MotionSensors motionSensors;                // gyro mode input
    public volatile double tiltF = 0, moveF = 0;       // normalised 0..1 factors (gyro mode)
    public final double[] driveNow = {0, 0};           // per device drive 0..1 (coyote, opossum), smoothed
    private final double[] driveSmooth = {0, 0};
    public boolean gyroMode() { return settings.mode == 1; }
    public boolean cageMode() { return settings.mode == 2; }

    // ---- Chalk Cage -----------------------------------------------------------------------------
    public CageDetector cage;
    public final CageLogic cageLogic = new CageLogic();
    public volatile CageLogic.Out cageOut = new CageLogic.Out();
    public volatile double cageArea = 0, cageOutsideShare = 1, cageMotion = 0; public volatile float cageCx = -1, cageCy = -1;
    private android.media.MediaPlayer voice;             // bundled announcement clips for en / zh / ja
    private android.speech.tts.TextToSpeech tts;          // the phone's speech engine, for the other languages
    private volatile boolean ttsReady;
    private static final long SAY_AFTER_BEEP_MS = 250;
    private android.media.ToneGenerator tone;

    public void startCage() {
        if (cage == null) cage = new CageDetector(this, this);
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { log("cage: camera permission not granted"); return; }
        startForegroundCompat(projection != null);          // re-declare types incl. camera
        cage.box = new android.graphics.RectF(settings.cageL, settings.cageT, settings.cageR, settings.cageB);
        cage.listener = (area, share, cx, cy, motion) -> { cageArea = area; cageOutsideShare = share; cageCx = cx; cageCy = cy; cageMotion = motion; };
        cage.onBound = () -> log("cage: " + cage.sizes);
        cage.setZoom(settings.cageZoomX10 / 10f);
        cage.debugMask = settings.cageDebug;
        cage.poseOn = wantPose();
        if (!cage.running) cage.start(settings.cageFront);
        if (settings.cageFollow) loadVideoPoses(false);
        if (tone == null) try { tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 90); } catch (Exception ignored) {}
        cageLogic.reset();
        log("Chalk Cage: camera on (" + (settings.cageFront ? "front" : "back") + ")");
    }

    public void stopCage() {
        if (cage != null) cage.stop();
        cageLogic.reset();
        cageOut = new CageLogic.Out();
    }

    public void setCageBox(float l, float t, float r, float b) {
        settings.cageL = l; settings.cageT = t; settings.cageR = r; settings.cageB = b;
        settings.save(this);
        if (cage != null) cage.box = new android.graphics.RectF(l, t, r, b);
    }

    // ---- Multiple Choice Trivia (mode 3): docs fix-plans/5-trivia-mode.md --------------------------------
    public boolean triviaMode() { return settings.mode == 3; }
    /** Game rules (TriviaGame); every access holds triviaLock (the tick thread, Bluetooth presses and the screen). */
    public final TriviaGame trivia = new TriviaGame(new java.util.Random());
    public final Object triviaLock = new Object();
    private TriviaBank triviaBank;
    private List<TriviaGame.Q> triviaPool = new ArrayList<>();
    private boolean triviaArmedSeen = false, triviaWasButtons = false;
    private double triviaReadFallbackAt = 0;
    private int triviaReadFor = -1;                       // the question number being read (utterance ids)
    /** Last press for the screen: which letter lit up, when (System.nanoTime() s), and from which button. */
    public volatile int triviaLitLetter = -1; public volatile double triviaLitAt = 0; public volatile String triviaLastPressAddr = "";
    public volatile double triviaLastPressAt = 0;
    /** The game ended (Stop or no questions left): the screen shows the summary once per change. */
    public volatile int triviaEnded = 0;
    /** The Test buttons screen: gets every press first; return true to keep it from the game. */
    public interface PressWatch { boolean onPress(String addr, int letter); }
    public volatile PressWatch pressWatch;
    private android.media.MediaPlayer triviaVoice, triviaSiren;

    public synchronized TriviaBank triviaBank() {
        if (triviaBank == null) triviaBank = new TriviaBank(this);
        triviaBank.use(TriviaStore.locale(Lang.tag(this)));
        return triviaBank;
    }

    /** Signed in, out or as someone else: drop the old account's own questions from both language copies. */
    public synchronized void resetTriviaAccount() {
        TriviaBank b = triviaBank();
        for (String loc : TriviaStore.LOCALES) { b.use(loc); b.resetSync(); }
        b.use(TriviaStore.locale(Lang.tag(this)));
    }

    public ButtonLetters triviaLetters() { return ButtonLetters.load(settings.triviaLetters); }
    public void saveTriviaLetters(ButtonLetters l) { settings.triviaLetters = l.save(); settings.save(this); applyTriviaLights(); postDevices(); }

    /** Connected buttons in the order of the device list (by number; simulated ones last). */
    public List<String> connectedPawOrder() {
        List<String> out = new ArrayList<>();
        Map<String, PawDevice> m = paws;
        for (PawCfg c : settings.knownPaws()) { PawDevice d = m.get(c.addr); if (d != null && d.connected) out.add(c.addr); }
        for (PawDevice d : m.values()) if (d.connected && !out.contains(d.address())) out.add(d.address());
        return out;
    }

    /** Three or more buttons: they answer. Fewer: the screen does. */
    public boolean triviaButtons() { return ButtonLetters.buttons(connectedPawOrder()); }
    /** Screen taps count: fewer than three buttons, or "Also allow tapping on screen". */
    public boolean triviaTapsCount() { return !triviaButtons() || settings.triviaTapToo; }

    /** Address of each letter now (null where none). */
    public String[] triviaLetterAddrs() { return triviaLetters().resolve(connectedPawOrder()); }

    /** Buttons light in their letter colour while Trivia is the mode; otherwise in their own. */
    void applyTriviaLights() {
        List<String> order = connectedPawOrder();
        String[] map = triviaMode() && ButtonLetters.buttons(order) ? triviaLetters().resolve(order) : new String[3];
        for (PawDevice d : paws.values()) {
            int col = -1;
            for (int i = 0; i < 3; i++) if (d.address().equals(map[i])) col = ButtonLetters.COLORS[i];
            d.setLightOverride(col);
        }
    }

    private void onPawPress(String addr, double t) {
        main.post(() -> {
            List<String> order = connectedPawOrder();
            int letter = triviaLetters().letterOf(addr, order);
            triviaLastPressAddr = addr; triviaLastPressAt = t;
            PressWatch w = pressWatch;
            if (w != null && w.onPress(addr, letter)) return;
            if (!triviaMode() || letter < 0) return;
            triviaAnswer(letter, t);
        });
    }

    /** An on-screen A / B / C. Ignored while three buttons answer, unless "Also allow tapping on screen". */
    public void triviaTap(int letter) {
        if (!triviaTapsCount()) return;
        triviaAnswer(letter, System.nanoTime() / 1e9);
    }

    private void triviaAnswer(int letter, double t) {
        boolean took;
        synchronized (triviaLock) { took = trivia.press(t, letter); }
        triviaLitLetter = letter; triviaLitAt = System.nanoTime() / 1e9;
        if (took) { log("trivia: answer " + ButtonLetters.name(letter)); triviaEvents(); }
    }

    /** Start a game: arms the session if a box is connected (the usual gates apply), then the first question. */
    public void startTrivia() {
        if (!triviaMode()) setMode(3);
        TriviaBank bank = triviaBank();
        triviaPool = TriviaStore.pool(bank.all(), settings.triviaTopicSet(), settings.triviaDifficulty);
        if (triviaPool.isEmpty()) { log("trivia: no questions in the chosen topics"); return; }
        boolean left = false;
        for (TriviaGame.Q q : triviaPool) if (!bank.seen(q.id)) { left = true; break; }
        if (!left) bank.forget(triviaPool);                          // all asked before: start over
        startSpeech();
        if (tone == null) try { tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 90); } catch (Exception ignored) {}
        if (!armed && devices.values().stream().anyMatch(d -> d.connected)) arm();
        final List<TriviaGame.Q> pool = triviaPool;
        final java.util.Random rng = new java.util.Random();
        TriviaGame.Source src = () -> {
            TriviaGame.Q q = TriviaStore.next(pool, bank.seenSet(), rng);
            if (q != null) bank.markSeen(q.id);
            return q;
        };
        synchronized (triviaLock) {
            trivia.start(System.nanoTime() / 1e9, settings.triviaConfig(), src);
            triviaArmedSeen = armed;
            triviaWasButtons = triviaButtons();
        }
        log("trivia: game started, " + pool.size() + " questions (" + settings.triviaTopics + ", " + settings.triviaDifficulty + ")");
        applyTriviaLights();
        triviaEvents();
    }

    /** Stop: cancels a countdown, ends a shock and the reward at once, and stops the session. */
    public void stopTrivia(String why) {
        synchronized (triviaLock) { trivia.stop(System.nanoTime() / 1e9); }
        stopOutput(why);
        triviaEvents();
    }

    private void triviaTick(double now) {
        boolean buttons = triviaButtons();
        synchronized (triviaLock) {
            if (trivia.running()) {
                if (armed) triviaArmedSeen = true;
                else if (triviaArmedSeen) { trivia.stop(now); log("trivia: stopped with the session"); }
                trivia.config(settings.triviaConfig());
                if (buttons != triviaWasButtons) trivia.inputChanged(now);          // a button dropped / came back: no wrong answer for it
                if (trivia.phase() == TriviaGame.READING && triviaReadFallbackAt > 0 && now >= triviaReadFallbackAt) { triviaReadFallbackAt = 0; trivia.readingDone(now); }
                trivia.step(now);
            }
        }
        if (buttons != triviaWasButtons) { triviaWasButtons = buttons; main.post(this::applyTriviaLights); }
        if (tickCount % 10 == 0) main.post(this::applyTriviaLights);
        triviaEvents();
    }

    /** Sounds, speech and log for what the game just did. */
    private void triviaEvents() {
        List<TriviaGame.Event> evs;
        TriviaGame.Round r;
        int asked;
        synchronized (triviaLock) { evs = trivia.drain(); r = trivia.round(); asked = trivia.asked(); }
        if (evs.isEmpty()) return;
        main.post(() -> {
            for (TriviaGame.Event e : evs) {
                switch (e.type) {
                    case TriviaGame.EV_QUESTION: if (r != null) log("trivia: question " + e.n + " (" + r.q.topic + ", " + r.q.difficulty + ")"); break;
                    case TriviaGame.EV_READ: if (r != null) readQuestion(r, asked, 0); break;
                    case TriviaGame.EV_STOP_READING: triviaReadFor = -1; triviaReadFallbackAt = 0; try { if (tts != null) tts.stop(); } catch (Exception ignored) {} break;
                    case TriviaGame.EV_CORRECT: triviaClip("correct"); break;
                    case TriviaGame.EV_WRONG:
                        triviaSiren();
                        if (settings.triviaDelayS <= 0) triviaClip("wrong");
                        break;
                    case TriviaGame.EV_TIMEUP: triviaClip("timeup"); break;
                    case TriviaGame.EV_COUNT:
                        try { if (tone != null) tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 150); } catch (Exception ignored) {}
                        if (e.n <= 3) triviaClip(String.valueOf(e.n));
                        break;
                    case TriviaGame.EV_SHOCK_START: log("trivia: shock " + settings.triviaShockS + " s at MAX"); break;
                    case TriviaGame.EV_SHOCK_END: log("trivia: shock over"); break;
                    case TriviaGame.EV_DONE:
                        log("trivia: all chosen questions asked");
                        stopOutput("trivia: game over");
                        triviaEnded++;
                        break;
                    case TriviaGame.EV_STOPPED: log("trivia: stopped"); triviaEnded++; break;
                    default: break;
                }
            }
            UiListener l = ui; if (l != null) l.onState();
        });
    }

    /** "zh" clips for the Chinese app languages, English for the others (owner decision: en / zh for now). */
    private String triviaClipLang() { return Lang.tag(this).startsWith("zh") ? "zh" : "en"; }

    private void triviaClip(String what) {
        int res = getResources().getIdentifier("say_" + what + "_" + triviaClipLang(), "raw", getPackageName());
        if (res == 0) return;
        try {
            if (triviaVoice != null) { triviaVoice.release(); triviaVoice = null; }
            triviaVoice = speechPlayer(res);
            if (triviaVoice != null) triviaVoice.start();
        } catch (Exception e) { log("voice: " + e.getMessage()); }
    }

    private void triviaSiren() {
        try {
            if (triviaSiren != null) { triviaSiren.release(); triviaSiren = null; }
            triviaSiren = speechPlayer(R.raw.siren);
            if (triviaSiren != null) triviaSiren.start();
        } catch (Exception e) { log("siren: " + e.getMessage()); }
    }

    private android.media.MediaPlayer speechPlayer(int res) {
        android.media.MediaPlayer mp = android.media.MediaPlayer.create(this, res, new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build(), 0);
        if (mp == null) return null;
        mp.setVolume(1f, 1f);
        mp.setOnCompletionListener(p -> { p.release(); if (triviaVoice == p) triviaVoice = null; if (triviaSiren == p) triviaSiren = null; });
        return mp;
    }

    /** What is read aloud: the question, then "A: … B: … C: …". */
    static String readText(TriviaGame.Round r) {
        boolean zh = TriviaStore.cjk(r.q.locale);
        StringBuilder b = new StringBuilder(r.q.question.trim());
        for (int i = 0; i < 3; i++) b.append(zh ? "。 " : ". ").append(ButtonLetters.name(i)).append(zh ? "： " : ": ").append(r.answer(i));
        return b.append(zh ? "。" : ".").toString();
    }

    /** If the speech engine can't say when it is done: a rough reading time from the text length. */
    static double readEstimateS(TriviaGame.Round r) {
        String t = readText(r);
        return 1.0 + t.length() / (TriviaStore.cjk(r.q.locale) ? 4.5 : 14.0);
    }

    /** Reads the question over the speaker in its own language; the answer timer starts when the engine is done. */
    private void readQuestion(TriviaGame.Round r, int n, int tries) {
        synchronized (triviaLock) { if (trivia.phase() != TriviaGame.READING || trivia.asked() != n) return; }
        triviaReadFor = n;
        android.speech.tts.TextToSpeech t = tts;
        if ((t == null || !ttsReady) && tries < 10) { startSpeech(); main.postDelayed(() -> readQuestion(r, n, tries + 1), 300); return; }
        boolean ok = false;
        if (t != null && ttsReady) {
            try {
                java.util.Locale l = TriviaStore.ttsLocale(r.q.locale);
                if (t.isLanguageAvailable(l) >= android.speech.tts.TextToSpeech.LANG_AVAILABLE && t.setLanguage(l) >= android.speech.tts.TextToSpeech.LANG_AVAILABLE) {
                    t.setAudioAttributes(new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());
                    t.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                        @Override public void onStart(String id) {}
                        @Override public void onDone(String id) { readDone(id); }
                        @Override public void onError(String id) { readDone(id); }
                    });
                    ok = t.speak(readText(r), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "trivia-q-" + n) == android.speech.tts.TextToSpeech.SUCCESS;
                }
            } catch (Exception e) { log("voice: " + e.getMessage()); }
        }
        // no voice for the language, or the engine failed: give about the time it takes to read it on screen
        triviaReadFallbackAt = System.nanoTime() / 1e9 + (ok ? readEstimateS(r) * 2 + 5 : readEstimateS(r));
        if (!ok) log("trivia: no voice for " + r.q.locale + ", reading time estimated");
    }

    private void readDone(String id) {
        if (id == null || !id.equals("trivia-q-" + triviaReadFor)) return;
        synchronized (triviaLock) { trivia.readingDone(System.nanoTime() / 1e9); }
        triviaReadFallbackAt = 0;
        triviaEvents();
    }

    /** The on-screen line for an e-stim box while trivia runs. */
    public String triviaNote(Context ui) {
        double now = System.nanoTime() / 1e9;
        synchronized (triviaLock) {
            switch (trivia.phase()) {
                case TriviaGame.SHOCKING: return String.format(java.util.Locale.ROOT, "⚡%.0fs", Math.ceil(trivia.shockLeft(now)));
                case TriviaGame.COUNTDOWN: return String.format(java.util.Locale.ROOT, "⚠%.0fs", Math.ceil(trivia.countdownLeft(now)));
                case TriviaGame.ANSWERING: return String.format(java.util.Locale.ROOT, "⏱%.0fs", Math.ceil(trivia.timerLeft(now)));
                case TriviaGame.IDLE: case TriviaGame.DONE: return ui.getString(R.string.tr_idle);
                default: return trivia.right() + "/" + trivia.answered();
            }
        }
    }

    private boolean triviaShockNow() { synchronized (triviaLock) { return trivia.shock(); } }
    private boolean triviaRewardNow() { synchronized (triviaLock) { return trivia.reward(); } }

    private PowerManager.WakeLock screenLock;

    /** Chalk Cage: hold the screen on from the service too (belt and braces with the window flag). */
    @SuppressWarnings("deprecation")
    public void setScreenHold(boolean on) {
        try {
            if (on) {
                if (screenLock == null) {
                    PowerManager pm = getSystemService(PowerManager.class);
                    screenLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE, "dgtempo:cage-screen");
                }
                if (!screenLock.isHeld()) { screenLock.acquire(); log("screen: kept on for Chalk Cage"); }
            } else if (screenLock != null && screenLock.isHeld()) {
                screenLock.release();
                log("screen: normal timeout again");
            }
        } catch (Exception e) {
            log("screen hold: " + e.getMessage());
        }
    }

    public void setCageZoom(int x10) { settings.cageZoomX10 = x10; settings.save(this); if (cage != null) cage.setZoom(x10 / 10f); }

    public void setCageFront(boolean f) { settings.cageFront = f; settings.save(this); if (cage != null) cage.setFront(f); }

    /**
     * Beep, then the announcement at full media volume. English, Mandarin and Japanese are bundled clips; other
     * languages use the phone's own speech engine, and the English clip if it has no voice for them.
     */
    private void say(String what) {
        spoken = Lang.str(this, "outside".equals(what) ? R.string.say_outside : "returned".equals(what) ? R.string.say_returned : R.string.say_move);
        spokenN++;
        if (!settings.cageVoice) return;
        try { if (tone != null) tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 200); } catch (Exception ignored) {}
        String tag = Lang.tag(this), clip = clipFor(tag);
        if (clip == null && ttsReady && ttsHasVoice(tag)) {
            int line = "outside".equals(what) ? R.string.say_outside : "returned".equals(what) ? R.string.say_returned : R.string.say_move;
            String text = Lang.str(this, line);
            main.postDelayed(() -> { if (tts != null) tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, what); }, SAY_AFTER_BEEP_MS);
            return;
        }
        if (clip == null) prepareSpeech();       // language changed since start: have the engine ready for the next one
        int res = getResources().getIdentifier("say_" + what + "_" + (clip == null ? "en" : clip), "raw", getPackageName());
        if (res == 0) return;
        main.postDelayed(() -> {
            try {
                if (voice != null) { voice.release(); voice = null; }
                voice = android.media.MediaPlayer.create(this, res, new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)   // ducks music, audible over it
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build(), 0);
                if (voice == null) return;
                voice.setVolume(1f, 1f);
                voice.setOnCompletionListener(mp -> { mp.release(); if (voice == mp) voice = null; });
                voice.start();
            } catch (Exception e) {
                log("voice: " + e.getMessage());
            }
        }, SAY_AFTER_BEEP_MS);
    }

    private volatile String spoken = ""; private volatile int spokenN = 0;     // latest announcement, for the second screen to repeat

    /** Spoken prompt from the screen (button calibration): beep, then the words if the phone has a voice for them. */
    public void announce(String text) {
        try { if (tone != null) tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 200); } catch (Exception ignored) {}
        main.postDelayed(() -> speak(text), SAY_AFTER_BEEP_MS);
    }

    /** Says something there is no clip for; silent when the phone has no voice for the language. */
    private void speak(String text) {
        spoken = text; spokenN++;
        if (!settings.cageVoice) return;
        startSpeech();
        if (ttsReady && ttsHasVoice(Lang.tag(this))) tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "gesture");
    }

    /** Suffix of the bundled clips for a language, null if it has none. Cantonese is not Mandarin, so zh-HK has none. */
    static String clipFor(String tag) {
        switch (tag) {
            case "en": return "en";
            case "zh-CN": case "zh-TW": return "zh";
            case "ja": return "ja";
            default: return null;
        }
    }

    /** Start the speech engine if the app language needs it: it takes a moment, so not on the first announcement. */
    private void prepareSpeech() {
        if (clipFor(Lang.tag(this)) == null) startSpeech();
    }

    private void startSpeech() {
        if (tts != null) return;
        tts = new android.speech.tts.TextToSpeech(this, status -> {
            ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS;
            if (!ttsReady) log("voice: no speech engine, using the English clips");
        });
    }

    private boolean ttsHasVoice(String tag) {
        try {
            // "yue" is what some engines call Cantonese; others list it as zh-HK
            for (String t : "zh-HK".equals(tag) ? new String[]{"yue-HK", "zh-HK"} : new String[]{tag}) {
                java.util.Locale l = java.util.Locale.forLanguageTag(t);
                int need = l.getCountry().isEmpty() ? android.speech.tts.TextToSpeech.LANG_AVAILABLE : android.speech.tts.TextToSpeech.LANG_COUNTRY_AVAILABLE;
                if (tts.isLanguageAvailable(l) < need || tts.setLanguage(l) < need) continue;
                tts.setAudioAttributes(new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());
                return true;
            }
        } catch (Exception e) {
            log("voice: " + e.getMessage());
        }
        return false;
    }

    private CageLogic.Config cageConfig() { return CageOutputs.config(settings, poseRef != null); }

    // ---- follow-the-video: reference choreography + live comparison
    public volatile PoseTrack poseRef;
    public volatile int poseAnalysisPct = -1;             // -1 idle, 0..99 running, 100 done
    public volatile String poseStatus = "";
    public volatile double followErr = Double.NaN;        // smoothed live error (degrees)
    public volatile float[] refPose, livePose;            // skeletons for the overlay (video frame at the playback position / camera)
    public volatile float refAspect = 1f, liveAspect = 1f;
    public volatile float[] segErr;                       // per-limb error against the best nearby video frame (degrees)
    public volatile java.util.function.LongSupplier videoPos;   // set by the activity: playback ms, -1 when not playing
    private PoseAnalyzer analyser;
    private String poseRefUri = "";

    private double liveFollowError(double now) {
        if (!settings.cageFollow || poseRef == null || cage == null) { refPose = null; livePose = null; segErr = null; return Double.NaN; }
        java.util.function.LongSupplier vp = videoPos;
        long pos = vp == null ? -1 : vp.getAsLong();
        float[] lm = cage.pose;
        int ri = pos < 0 ? -1 : poseRef.nearest(pos);
        refPose = ri < 0 ? null : poseRef.lms.get(ri); refAspect = poseRef.aspect;
        boolean liveOk = lm != null && now - cage.poseAt / 1e9 <= 0.6;
        livePose = liveOk ? lm : null; liveAspect = cage.poseAspect;
        if (pos < 0 || !liveOk) { segErr = null; return Double.NaN; }
        float[] lf = PoseMatch.features(lm, cage.poseAspect);
        segErr = ri < 0 ? null : PoseMatch.segmentErrors(lf, poseRef.feats.get(ri), settings.cageFollowMirror);
        return poseRef.bestError(lf, pos, 500, settings.cageFollowMirror);
    }

    /** Stable identity of the picked file: name + size + modified time (the same clip picked again is a cache hit). */
    private String videoKey(android.net.Uri u) {
        String name = u.getLastPathSegment(); long size = -1, mod = -1;
        try (android.database.Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i);
                i = c.getColumnIndex(android.provider.OpenableColumns.SIZE); if (i >= 0) size = c.getLong(i);
                i = c.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED); if (i >= 0) mod = c.getLong(i);
            }
        } catch (Exception ignored) {}
        return "v" + Integer.toHexString((name + "|" + size + "|" + mod).hashCode());
    }

    private File videoDir() { File d = new File(getFilesDir(), "video"); d.mkdirs(); return d; }

    /**
     * Make the chosen video ours: copy it into the app once (keyed by name/size/date), load its choreography from the
     * file next to it, or analyse it once and save. Everything runs on a worker thread; nothing leaves the phone.
     */
    public void loadVideoPoses(boolean force) {
        String uri = settings.cageVideoUri;
        if (uri.isEmpty()) { poseRef = null; poseRefUri = ""; poseStatus = ""; return; }
        if (!force && uri.equals(poseRefUri) && (poseRef != null || poseAnalysisPct >= 0 && poseAnalysisPct < 100)) return;
        if (analyser != null) analyser.cancelled = true;
        poseRef = null; poseRefUri = uri;
        poseAnalysisPct = 0; poseStatus = "preparing";
        new Thread(() -> {
            try {
                android.net.Uri u = android.net.Uri.parse(uri);
                File dir = videoDir();
                String key = videoKey(u);
                File local = new File(dir, key + ".mp4"), poses = new File(dir, key + ".pose");
                if (!local.exists() || local.length() == 0) {
                    log("follow: copying the video into the app ...");
                    File tmp = new File(dir, key + ".part");
                    try (java.io.InputStream in = getContentResolver().openInputStream(u); java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
                        if (in == null) throw new java.io.IOException("cannot open the video");
                        byte[] buf = new byte[1 << 16]; int n; while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    if (!tmp.renameTo(local)) throw new java.io.IOException("cannot store the copy");
                    log(String.format(java.util.Locale.ROOT, "follow: video stored (%d MB)", local.length() >> 20));
                }
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) if (!f.getName().startsWith(key)) f.delete();   // keep one video + its poses
                if (!local.getAbsolutePath().equals(settings.cageVideoLocal)) { settings.cageVideoLocal = local.getAbsolutePath(); settings.save(this); }
                UiListener l0 = ui; if (l0 != null) main.post(l0::onDevices);
                if (!force && poses.exists()) {
                    try {
                        PoseTrack t = PoseTrack.load(poses);
                        poseRef = t; poseAnalysisPct = 100; poseStatus = "ready";
                        log(String.format(java.util.Locale.ROOT, "follow: choreography loaded (%d poses, %d judged)", t.size(), t.judged()));
                        return;
                    } catch (Exception e) { log("follow: saved poses unreadable, re-analysing"); }
                }
                analyseVideo(android.net.Uri.fromFile(local), poses);
            } catch (Exception e) {
                poseAnalysisPct = -1; poseStatus = "error: " + e.getMessage();
                log("follow: FAILED - " + e.getMessage());
            }
        }, "video-prep").start();
    }

    private void analyseVideo(android.net.Uri src, File poses) {
        poseAnalysisPct = 0; poseStatus = "analysing";
        log("follow: analysing the video (runs once, nothing leaves the phone) ...");
        PoseAnalyzer a = new PoseAnalyzer();
        analyser = a;
        a.run(this, src, new PoseAnalyzer.Progress() {
            int lastLogged = -10;
            @Override public void onProgress(int pct, int frames, int judged) {
                poseAnalysisPct = pct;
                if (pct - lastLogged >= 10) { lastLogged = pct; log(String.format(java.util.Locale.ROOT, "follow: %d%% (%d poses, %d judged)", pct, frames, judged)); }
            }
            @Override public void onDone(PoseTrack t, String err) {
                if (a.cancelled) return;
                if (t == null) { poseAnalysisPct = -1; poseStatus = "error: " + err; log("follow: FAILED - " + err); return; }
                try { t.save(poses); } catch (Exception e) { log("follow: could not save the poses: " + e.getMessage()); }
                poseRef = t; poseAnalysisPct = 100; poseStatus = "ready";
                log(String.format(java.util.Locale.ROOT, "follow: ready - %d poses over %d s, %d with a visible dancer", t.size(), t.durationMs / 1000, t.judged()));
                UiListener l = ui; if (l != null) main.post(l::onDevices);
            }
        });
    }

    private void cageTick(double now) {
        boolean camOk = cage != null && cage.running;
        if (cage != null) cage.poseOn = wantPose();
        cameraTick();
        double e = settings.cageGest ? gestureTick(now, camOk) : liveFollowError(now);
        followErr = settings.cageGest ? e : Double.isNaN(e) ? Double.NaN : Double.isNaN(followErr) ? e : followErr + (e - followErr) * 0.35;   // ~0.3 s smoothing
        CageLogic.Config cc = cageConfig();
        double motion = cageMotion;
        if (settings.pawCage && settings.cageDance) {
            ButtonRule.Result r = pawRule;
            cc.danceMoveMin = settings.pawSensPct / 100.0;
            motion = r.paused ? 1.0 : r.amount;                    // no live button: never a dance shock
        }
        CageLogic.Out o = cageLogic.step(now, cc, live() && camOk, camOk ? cageArea : 0, cageOutsideShare, motion, followErr);
        cageOut = o;
        if (o.announce != null) {
            log("cage: " + o.announce);
            if (!settings.cageGest || !o.followShock || !"move".equals(o.announce)) say(o.announce);       // a missed gesture has its own words
        }
    }

    // ---- follow the gestures ------------------------------------------------

    final GestureGame gestures = new GestureGame(new java.util.Random());
    private java.util.List<Gesture> gestChosen = new java.util.ArrayList<>();
    private String gestChosenFor = "";
    private boolean wantPose() { return settings.cageFollow || settings.cageGest; }

    /** The player's landmarks if the camera saw them just now, else null. */
    private float[] freshPose(double now) {
        CageDetector c = cage;
        float[] lm = c == null ? null : c.pose;
        return lm != null && now - c.poseAt / 1e9 <= 0.6 ? lm : null;
    }

    /** @return 180 while a missed gesture is being punished, else NaN: CageLogic turns it into the shock */
    private double gestureTick(double now, boolean camOk) {
        String key = settings.gestPicked + "|" + settings.gestMine;
        if (!key.equals(gestChosenFor)) { gestChosen = GestureLib.chosen(settings.gestMine, settings.gestPicked); gestChosenFor = key; }
        float[] lm = freshPose(now);
        int before = gestures.shown, skippedBefore = gestures.skipped;
        boolean shocked = gestures.shocking();
        boolean on = live() && !testArmed && camOk && settings.cageLocked && !settings.cagePaused;
        gestures.skipAfterS = settings.gestSkipS;
        gestures.step(now, on, cageOut.detected && cageOut.inside && cageOut.state != CageLogic.SHOCK && cageOut.state != CageLogic.WARNING, gestChosen,
                lm == null ? null : Gesture.features(lm, cage.poseAspect), settings.gestDeg, settings.gestLimitS, settings.gestPauseS, settings.gestShockS, settings.gestHoldS,
                settings.cageDance ? GestureGame.DANCE : settings.gestRule);
        if (gestures.skipped != skippedBefore) {                         // shocked a minute on one gesture: it was skipped
            log("gesture: too hard, skipped after " + settings.gestSkipS + " s of shock");
            speak(Lang.localized(this).getString(R.string.gest_skipped) + " " + gestureName(Lang.localized(this), gestures.now()));
        } else if (gestures.now() != null && (gestures.shown != before || !shocked && gestures.shocking())) sayGesture(!shocked && gestures.shockLeft > 0);
        return gestures.shocking() ? 180 : Double.NaN;
    }

    String gestureName(Context ui, Gesture g) {
        if (g.mine()) return Lang.str(ui, R.string.gest_name, Integer.parseInt(g.id.substring(1)));
        String[] names = ui.getResources().getStringArray(R.array.gestures);
        for (int i = 0; i < names.length; i++) if (GestureLib.BUILT_IN[i].id.equals(g.id)) return names[i];
        return g.id;
    }

    /** What to do about a missed gesture: while dancing the same one stays, otherwise the next one counts too. */
    private int gestWarn() { return settings.cageDance ? R.string.gest_dance : R.string.gest_warn; }

    /** @param warn the shock starts now: say once how to keep it from growing */
    private void sayGesture(boolean warn) {
        Context ui = Lang.localized(this);
        speak((warn ? ui.getString(gestWarn()) + " " : "") + gestureName(ui, gestures.now()));
    }

    /** What the player has to know right now, worded the same on the phone and on the second screen. tone: 0 plain, 1 good, 2 careful, 3 bad, 4 hint. */
    static final class CageLine {
        final String text; final int tone;
        CageLine(String text, int tone) { this.text = text; this.tone = tone; }
    }

    CageLine cageLine(Context ui) {
        CageLogic.Out o = cageOut;
        Settings s = settings;
        if (cage == null || !cage.running) return new CageLine(ui.getString(R.string.cage_st_nocam), 0);
        if (s.cagePaused) return new CageLine(ui.getString(R.string.cage_st_paused), 3);
        if (!s.cageLocked) return new CageLine(ui.getString(R.string.cage_st_draw), 4);
        if (o.state == CageLogic.SHOCK)
            return new CageLine((CageLogic.fixedLength(s.cageShockMode) ? Lang.str(ui, R.string.cage_st_shock, o.shockLeft) : ui.getString(R.string.cage_st_shock_out)) + (o.returnedDuringShock ? "  " + ui.getString(R.string.cage_st_back) : ""), o.returnedDuringShock ? 1 : 3);
        if (o.state == CageLogic.WARNING) return new CageLine(Lang.str(ui, R.string.cage_st_warn, o.warnLeft), 2);
        if (s.cageGest && gestures.shockLeft > 0)
            return new CageLine(Lang.str(ui, R.string.cage_st_shock, Math.ceil(gestures.shockLeft)) + "\n" + ui.getString(gestWarn()), 3);
        if (s.cageGest && gestures.shocking()) return new CageLine(ui.getString(R.string.gest_fail), 3);
        if (o.followShock) return new CageLine(ui.getString(R.string.cage_st_follow_shock), 3);
        if (o.danceShock) return new CageLine(ui.getString(R.string.cage_st_dance_shock), 3);
        if (!o.detected) return new CageLine(ui.getString(R.string.cage_st_none), 0);
        if (s.cageDance && o.stillS > 0.5) return new CageLine(Lang.str(ui, R.string.cage_st_still, o.stillS, s.cageDanceGraceS), 2);
        if (s.cageDance && s.cageGest && o.inside && gestures.now() != null) return new CageLine(ui.getString(R.string.gest_dance), 1);
        return new CageLine(ui.getString(o.inside ? R.string.cage_st_inside : R.string.cage_st_outside), o.inside ? 1 : 3);
    }

    private String cageJson(Context ui) {
        CageLine l = cageLine(ui);
        StringBuilder sb = new StringBuilder(",\"cage\":{\"text\":").append(MirrorServer.quote(l.text)).append(",\"tone\":").append(l.tone);
        Gesture g = settings.cageGest ? gestures.now() : null;
        if (g != null) {
            int pct = PoseMatch.matchPct(gestures.off);
            sb.append(",\"gesture\":{\"name\":").append(MirrorServer.quote(gestureName(ui, g))).append(",\"left\":").append((int) Math.ceil(gestures.left))
                    .append(",\"held\":").append(String.format(java.util.Locale.ROOT, "%.2f", gestures.share()))
                    .append(",\"ok\":").append(gestures.right).append(",\"recognised\":").append(gestures.recognised()).append(",\"match\":").append(pct).append(",\"done\":").append(gestures.done).append(",\"figure\":[");
            float[][] lines = GestureFigure.lines(g.lm);
            for (int i = 0; i < lines.length; i++) {
                sb.append(i == 0 ? "[" : ",[");
                for (int k = 0; k < lines[i].length; k++) sb.append(k == 0 ? "" : ",").append(String.format(java.util.Locale.ROOT, "%.3f", lines[i][k]));
                sb.append(']');
            }
            sb.append("]}");
        }
        java.util.List<PawChip> chips = pawChips(ui);
        if (!chips.isEmpty()) {
            sb.append(",\"paws\":[");
            String[] said = {ui.getString(R.string.paw_moving), ui.getString(R.string.paw_still), ui.getString(R.string.paw_lost)};
            for (int i = 0; i < chips.size(); i++) {
                PawChip p = chips.get(i);
                sb.append(i == 0 ? "{" : ",{").append("\"n\":").append(MirrorServer.quote(p.name))
                        .append(",\"c\":\"").append(String.format(java.util.Locale.ROOT, "#%06X", p.color & 0xFFFFFF)).append('"')
                        .append(",\"s\":").append(p.state).append(",\"t\":").append(MirrorServer.quote(said[p.state]))
                        .append(",\"v\":").append(String.format(java.util.Locale.ROOT, "%.2f", p.score)).append('}');
            }
            sb.append(']');
        }
        return sb.append('}').toString();
    }

    /** Switch input mode: 0 = music, 1 = gyro. Sensors run only in gyro mode. */
    public void setMode(int mode) {
        settings.mode = mode;
        settings.save(this);
        ensureSensors();
        if (mode == 2) startCage(); else { stopCage(); if (mode != 3) setScreenHold(false); }
        if (mode != 3) { boolean was; synchronized (triviaLock) { was = trivia.running(); trivia.stop(System.nanoTime() / 1e9); } if (was) triviaEvents(); }
        applyTriviaLights();
        syncMic();
        log(mode == 1 ? "gyro mode: tilt + movement drive the output" : mode == 2 ? "Chalk Cage mode" : mode == 3 ? "Multiple Choice Trivia mode" : "music mode");
        UiListener l = ui;
        if (l != null) main.post(l::onDevices);
    }

    /** Gyro factors + per-device drives from the current sensor state. */
    private void motionTick() {
        MotionSensors m = motionSensors;
        if (m == null || !m.running) { tiltF = moveF = 0; driveNow[0] = driveNow[1] = 0; return; }
        tiltF = MotionMap.tiltFactor(m.tiltDeg, settings.tiltDeadDeg, settings.tiltMaxDeg);
        moveF = MotionMap.moveFactor(m.accel, settings.moveFullX10 / 10.0, m.gyro, settings.gyroFullX10 / 10.0);
        if (settings.pawGyro) { ButtonRule.Result r = pawRule; moveF = r.paused ? 0 : r.amount; }     // no live button: no movement drive
        String[] kinds = {"coyote", "opossum"};
        for (int i = 0; i < 2; i++) {
            double d = MotionMap.drive(tiltF, settings.tiltRel(kinds[i]), moveF, settings.moveRel(kinds[i]));
            if (i == 1 && settings.vibGyroConst == 1) d = 1;          // Opossum: constantly on
            if (i == 1 && settings.vibGyroConst == 2) d = 0;          // Opossum: constantly off
            driveSmooth[i] += (d - driveSmooth[i]) * 0.25;        // ~0.4 s smoothing at 10 Hz
            driveNow[i] = driveSmooth[i];
        }
    }

    public double drive(String kind) { return driveNow[Settings.estim(kind) ? 0 : 1]; }

    // ---- music mode: movement delays the Coyote ----------------------------------------------
    public volatile double holdS = 0;                  // seconds of (near-)continuous movement accumulated
    public volatile double maxShockUntil = 0;          // forced max shock window end
    private double lastMoveAt = -1, lastDelayTick = 0;
    public volatile String delayNote = "";
    private double delayLimit = 0;                    // limit of the current hold (fixed, or drawn per hold when random)

    private double drawDelayLimit() {
        int max = Math.max(1, settings.moveDelayMaxS);
        return settings.moveDelayRandom ? 1 + rng.nextInt(max) : max;
    }

    public boolean needSensors() { return gyroMode() || settings.moveDelayOn || settings.dipMode != 0; }

    // ---- music mode: phone dips (going down) as downbeat -------------------------------------
    private final ArrayDeque<Double> recentDips = new ArrayDeque<>();
    public volatile double lastDipAt = -1;

    private void onDip(double t) {
        if (gyroMode() || settings.dipMode == 0) return;
        lastDipAt = t;
        if (settings.dipMode == 1) tracker.addEvidence(t, 1.5);          // a body dip votes strongly for that beat as "1"
        else synchronized (recentDips) {
            recentDips.addLast(t);
            while (recentDips.size() > 32) recentDips.pollFirst();
        }
    }

    public void setDipMode(int mode) {
        settings.dipMode = mode;
        settings.save(this);
        ensureSensors();
        log(mode == 0 ? "dips off" : mode == 1 ? "dips vote for the downbeat" : "dips fire the selected devices");
    }

    /** Start or stop the motion sensors according to what the current settings need. */
    private void ensureSensors() {
        if (needSensors()) {
            if (motionSensors == null) { motionSensors = new MotionSensors(this); }
            motionSensors.dipListener = t -> { if (!settings.pawHit) onDip(t); };
            motionSensors.dipThreshold = settings.dipThrX10 / 10.0;
            if (!motionSensors.running && !motionSensors.start()) log("gyro: no accelerometer on this phone");
        } else if (motionSensors != null) {
            motionSensors.stop();
        }
    }

    private boolean dipFires(String kind) {
        return !gyroMode() && settings.dipMode == 2 && (Settings.estim(kind) ? settings.dipCoyote : settings.dipOpossum);
    }

    public void setMoveDelay(boolean on) {
        settings.moveDelayOn = on;
        settings.save(this);
        ensureSensors();
        if (on) log("movement delay ON: keep moving to hold the Coyote off (max " + settings.moveDelayMaxS + " s)");
        holdS = 0; maxShockUntil = 0; delayNote = "";
    }

    /** Is the Coyote currently held off by movement? (music mode only) */
    /** Live readout for the music-tab Coyote section: sensors, movement vs threshold, hold clock. */
    public String moveDelayReadout(Context ui) {
        boolean run = settings.pawMove || motionSensors != null && motionSensors.running;
        if (!settings.moveDelayOn) return "";
        if (!run) return Lang.str(ui, R.string.md_sensors_off);
        double limitShown = settings.moveDelayRandom && !settings.moveDelayShowLimit ? -1 : Math.max(1, delayLimit);
        if (!musicOn) return Lang.str(ui, R.string.md_wait, moveF * 100);
        String hold = String.format(java.util.Locale.ROOT, limitShown < 0 ? "%.1f" : "%.1f/%.0f", holdS, limitShown);
        return Lang.str(ui, R.string.md_run, moveF * 100, settings.moveDelayNeedPct,
                Lang.str(ui, moveF >= settings.moveDelayNeedPct / 100.0 ? R.string.md_moving : R.string.md_still), hold)
                + (!armed ? " · " + Lang.str(ui, R.string.md_arm) : coyoteHeld() ? " · " + Lang.str(ui, R.string.md_held) : "");
    }

    public boolean coyoteHeld() {
        if (gyroMode() || !settings.moveDelayOn || !armed) return false;
        double now = System.nanoTime() / 1e9;
        if (now < maxShockUntil) return false;
        return holdS > 0 && holdS < Math.max(1, delayLimit);
    }

    private void moveDelayTick(double now) {
        boolean btn = settings.pawMove;
        if (gyroMode() || !settings.moveDelayOn || !btn && (motionSensors == null || !motionSensors.running)) { holdS = 0; delayNote = ""; return; }
        double dt = lastDelayTick == 0 ? 0 : Math.min(0.5, now - lastDelayTick);
        lastDelayTick = now;
        ButtonRule.Result br = pawRule;
        if (btn && br.paused && armed && musicOn) {             // no live button: hold everything as it is (no shock, no clock)
            if (lastMoveAt > 0) lastMoveAt = now;
            delayNote = "⏸ buttons lost";
            return;
        }
        double mf = btn ? br.amount : MotionMap.moveFactor(motionSensors.accel, settings.moveFullX10 / 10.0, motionSensors.gyro, settings.gyroFullX10 / 10.0);
        moveF = mf;
        boolean moving = btn ? br.moving : mf >= settings.moveDelayNeedPct / 100.0;
        if (moving) lastMoveAt = now;
        if (!musicOn) {                                   // music mode rule: no music -> nothing, not even this game
            if (now < maxShockUntil) { maxShockUntil = 0; log("movement delay: music stopped -> MAX shock cut"); }
            holdS = 0; lastMoveAt = -1; delayNote = settings.moveDelayOn && armed ? "waiting for music" : "";
            return;
        }
        if (now < maxShockUntil) { delayNote = String.format(java.util.Locale.ROOT, "⚡MAX %.0fs", maxShockUntil - now); return; }
        if (!armed) { holdS = 0; delayNote = ""; return; }
        boolean recent = lastMoveAt > 0 && now - lastMoveAt < 1.0;      // 1 s grace: a short pause does not reset
        if (recent) {
            if (holdS == 0) { delayLimit = drawDelayLimit(); log(String.format(java.util.Locale.ROOT, "movement hold started (limit %.0f s%s)", delayLimit, settings.moveDelayRandom ? ", random" : "")); }
            holdS += dt;
            if (holdS >= delayLimit) {
                if (settings.moveDelayFinal) {
                    maxShockUntil = now + settings.moveDelayShockS;
                    log("movement delay: " + settings.moveDelayMaxS + " s reached -> MAX shock for " + settings.moveDelayShockS + " s");
                } else {
                    log("movement delay: " + settings.moveDelayMaxS + " s reached -> shocks resume");
                }
                holdS = 0; lastMoveAt = -1;
                delayNote = "";
                return;
            }
            delayNote = (settings.moveDelayRandom && !settings.moveDelayShowLimit
                    ? String.format(java.util.Locale.ROOT, "⏸⏳ %.0fs", holdS)                                  // random + hidden: elapsed only
                    : String.format(java.util.Locale.ROOT, "⏸⏳ %.0f/%.0fs", holdS, delayLimit));               // ⏸ = Coyote paused by movement
        } else {
            if (holdS > 0) log("movement stopped: Coyote released");
            holdS = 0; delayNote = "";
        }
    }

    public void setMuted(boolean m) {
        muted = m;
        if (m) synchronized (tracker) { tracker.reset(); }
        log(m ? "input MUTED - beat detection paused" : "input unmuted");
        UiListener l = ui;
        if (l != null) main.post(l::onDevices);
    }
    public volatile int offset = 0;
    public volatile long bursts = 0;
    public volatile int lateTicks = 0;
    public volatile boolean scanning = false;
    public volatile double lastFlash = 0;
    public final Map<String, Found> found = new LinkedHashMap<>();       // by address
    /** Linked boxes (connected, connecting or waited for) by address. Copy-on-write: the frame loop walks it while boxes come and go. */
    public volatile Map<String, BleDevice> devices = java.util.Collections.emptyMap();
    /** Label of the last box that could not be connected, for the hint on the Connect page ("" = none). */
    public volatile String connectFailed = "";

    /** PawPrints buttons by address. Kept apart from `devices`: a button never outputs, arms or stops anything. */
    public volatile Map<String, PawDevice> paws = java.util.Collections.emptyMap();

    private synchronized void setPaw(String addr, PawDevice d) {
        Map<String, PawDevice> m = new LinkedHashMap<>(paws);
        if (d == null) m.remove(addr); else m.put(addr, d);
        paws = m;
    }

    /** The button rule as of the last tick (docs/dg-tempo/pawprints.md). */
    public volatile ButtonRule.Result pawRule = new ButtonRule.Result();
    private String pawLostLogged = "";
    private double pawAlarmAt = 0;

    /** Is a feature of the current mode sensing movement with the buttons? */
    public boolean pawsInUse() {
        if (gyroMode()) return settings.pawGyro;
        if (cageMode()) return settings.pawCage && settings.cageDance;
        return settings.pawMove && settings.moveDelayOn || settings.pawHit && settings.dipMode != 0;
    }

    // ---- body hits: at least N chosen buttons spike together, in place of the phone's dip
    private final HitDetector hits = new HitDetector();
    public volatile long pawHits = 0;

    private void onPawSpike(String addr, double t) {
        if (!settings.pawHit || settings.dipMode == 0 || gyroMode() || cageMode()) return;
        ButtonRule.Result r = pawRule;
        if (r.paused) return;                                  // nothing to judge: no hits, as no shocks
        java.util.Set<String> chosen;
        synchronized (settings.pawChosen) { chosen = new java.util.HashSet<>(settings.pawChosen); }
        if (hits.spike(addr, t, chosen, r.need)) { pawHits++; onDip(t); }
    }

    /** One chosen button as the cage screen, the recording and the second screen show it. */
    public static final class PawChip {
        public final String name; public final int color, state; public final double score;
        public static final int MOVING = 0, STILL = 1, LOST = 2;
        PawChip(String name, int color, int state, double score) { this.name = name; this.color = color; this.state = state; this.score = score; }
    }

    /** Chips for the chosen buttons, while Chalk Cage dance mode judges with them; empty otherwise. */
    public java.util.List<PawChip> pawChips(Context ui) {
        java.util.List<PawChip> out = new java.util.ArrayList<>();
        if (!cageMode() || !settings.pawCage || !settings.cageDance) return out;
        ButtonRule.Result r = pawRule;
        double thr = settings.pawSensPct / 100.0;
        for (PawCfg c : settings.knownPaws()) {
            if (!settings.pawChosen.contains(c.addr)) continue;
            PawDevice d = paws.get(c.addr);
            double sc = d == null ? 0 : d.score();
            int st = r.lost.contains(c.addr) || d == null ? PawChip.LOST : sc >= thr ? PawChip.MOVING : PawChip.STILL;
            out.add(new PawChip(c.title(ui), PawProtocol.argb(c.color), st, sc));
        }
        return out;
    }

    private ButtonRule.Result judgeButtons(double now) {
        java.util.List<ButtonRule.Input> in = new java.util.ArrayList<>();
        java.util.List<String> chosen;
        synchronized (settings.pawChosen) { chosen = new java.util.ArrayList<>(settings.pawChosen); }
        for (String addr : chosen) {
            PawCfg c = settings.findPaw(addr);
            if (c == null) continue;
            PawDevice d = paws.get(addr);
            in.add(new ButtonRule.Input(addr, d != null && d.connected, d == null ? -1 : d.meter.lastAt, d == null ? 0 : d.score()));
        }
        ButtonRule.Result r = ButtonRule.judge(in, settings.pawNeed, settings.pawSensPct / 100.0, now);
        pawRule = r;
        if (pawsInUse()) {
            StringBuilder lost = new StringBuilder();
            for (String a : r.lost) { PawCfg c = settings.findPaw(a); lost.append(lost.length() == 0 ? "" : ", ").append(c == null ? a : c.title(this)); }
            String key = lost + "|" + r.live;
            if (!key.equals(pawLostLogged)) {
                pawLostLogged = key;
                if (r.chosen == 0) log("buttons: none chosen - movement is not judged");
                else if (r.paused) log("buttons: " + lost + " lost - nothing to judge, the game holds (no shock)");
                else if (lost.length() > 0) log("buttons: " + lost + " lost - judging " + r.live);
                else log("buttons: all " + r.live + " live");
            }
            if (r.paused && armed && now - pawAlarmAt >= 2) {          // alarm until a button is back
                pawAlarmAt = now;
                try { if (tone != null) tone.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 300); } catch (Exception ignored) {}
            }
        } else pawLostLogged = "";
        return r;
    }

    private synchronized void setDevice(String addr, BleDevice d) {
        Map<String, BleDevice> m = new LinkedHashMap<>(devices);
        if (d == null) m.remove(addr); else m.put(addr, d);
        devices = m;
    }

    /** Connected boxes in the order of their profiles: C1, C2, Y1, O1 ... */
    public java.util.List<BleDevice> connected() {
        java.util.List<BleDevice> out = new java.util.ArrayList<>();
        for (BleDevice d : devices.values()) if (d.connected) out.add(d);
        out.sort(java.util.Comparator.comparingInt((BleDevice d) -> Settings.KINDS.indexOf(d.kind)).thenComparingInt(d -> d.cfg.num));
        return out;
    }
    /** Armed for real, not just for the length of a test pulse. */
    private boolean live() {
        boolean before = testArmed;                        // read on both sides of `armed`: another thread may be switching the pair
        return armed && !before && !testArmed;
    }
    private final Map<String, String> seenAll = new LinkedHashMap<>();

    private AudioRecord record;
    private Thread audioThread;
    private MediaProjection projection;
    private MediaProjection.Callback projectionCb;
    /** Set when the system ended the phone-audio capture; the activity re-asks for the share on its next resume. */
    public volatile boolean phoneAudioLost = false;
    private android.hardware.display.VirtualDisplay vDisplay;
    private android.media.ImageReader imageReader;
    private android.os.HandlerThread motionThread;
    private byte[] prevLuma;
    private long lastMotionFrameNs = 0;
    public final MotionDetector motion = new MotionDetector();
    private final ArrayDeque<Double> recentMotion = new ArrayDeque<>();
    public volatile double lastMotionAt = -1;
    public volatile boolean motionRunning = false;
    private volatile android.graphics.Rect selfRect = null;     // our own PiP window on screen (masked out)
    private volatile boolean selfFullscreen = false;            // our app fills the screen: nothing to watch
    private int screenW = 0, screenH = 0;

    /** Activity reports where it is: fullscreen (pause motion), a PiP rect (mask it), or null (not visible). */
    public void setSelfWindow(boolean fullscreen, android.graphics.Rect pipRect) {
        selfFullscreen = fullscreen;
        selfRect = pipRect;
        // Screen-movement capture costs CPU, so it only runs while the mini window is showing
        // (that is when the user is watching a video) and is torn down the moment it closes.
        boolean inPip = pipRect != null;
        if (inPip && settings.screenMotion && projection != null && !motionRunning) main.post(this::startMotion);
        if (!inPip && motionRunning) main.post(this::stopMotion);
    }
    private static final int MOTION_W = 80, MOTION_H = 80;
    private ScheduledExecutorService sched;
    private double nextTick = 0;
    private int tickCount = 0;
    private volatile double armedAt = 0;               // anchor for continuous-mode waveforms
    /** When the session was armed, on the System.nanoTime() clock in seconds (the STOP bar shows the time since). */
    public double armedSince() { return armedAt; }
    private volatile double lastCoyoteFire = 0;        // last frame in which the Coyote actually output something
    private volatile double coyoteForceUntil = 0;      // forced burst train: end time
    private volatile double coyoteForceFrom = 0;       // forced burst train: start time
    private volatile int coyoteForceCount = 0;         // pulses in the train
    private volatile boolean coyoteForceMax = false;   // train at max strength
    // timer engine state
    private double winStart = 0, winMaxBpm = 0, debtSince = 0, lastTimerTick = 0;
    private int owed = 0;
    private double nextRandomAt = 0;
    private int randLoUsed = -1, randHiUsed = -1;
    private final java.util.Random rng = new java.util.Random();
    public volatile String timerNote = "";
    /** Time-based redraw, independent of beats / bursts / tempo: a fresh level every pulse length + 0.25 s (0.5..3 s). */
    private void randLevelTick(double now) {
        for (BleDevice d : devices.values()) {
            if (!d.connected || !Settings.estim(d.kind)) continue;
            for (int ch = 0; ch < 2; ch++) {
                Settings.ChannelCfg c = d.cfg.chan(ch);
                if (!c.randomLevel) { d.nextRandAt[ch] = 0; continue; }
                if (ch == 1 && d.cfg.link) { d.randX[1] = d.randX[0]; continue; }
                if (now >= d.nextRandAt[ch]) {
                    d.randX[ch] = drawLevelX(d.randX[ch]);
                    d.nextRandAt[ch] = now + Math.max(0.5, Math.min(3.0, c.burstMs / 1000.0 + 0.25));
                }
            }
        }
    }

    /**
     * Spread over the whole base..max range, leaning low: 85% of draws are u^1.8 (median ~40% of the way up,
     * but reaching everywhere), 15% are uniform in the top quarter so the high side keeps showing up.
     * Never repeats within 8% of the previous level so consecutive pulses feel different.
     */
    private double drawLevelX(double last) {
        for (int i = 0; i < 6; i++) {
            double x = rng.nextDouble() < 0.15 ? 0.75 + 0.25 * rng.nextDouble() : Math.pow(rng.nextDouble(), 1.8);
            if (last < 0 || Math.abs(x - last) > 0.08) return x;
        }
        return rng.nextDouble();
    }

    private double randLevelX(BleDevice d, int channel) {
        int ch = d.cfg.link ? 0 : channel;
        if (d.randX[ch] < 0) d.randX[ch] = drawLevelX(-1);
        return d.randX[ch];
    }

    private static boolean estimReady(BleDevice d) { return Settings.estim(d.kind) && d.connected && d.cfg.enabled; }

    /** Queue a train of `count` Coyote / YokoNex pulses, spaced by pulse length + 250 ms. */
    private void forceCoyote(int count, boolean atMax, String why) {
        double now = System.nanoTime() / 1e9;
        double blen = 0;                                   // the train lasts as long as the slowest e-stim box needs
        for (BleDevice d : devices.values()) if (estimReady(d)) blen = Math.max(blen, d.cfg.a.burstMs / 1000.0);
        coyoteForceCount = count;
        coyoteForceMax = atMax;
        coyoteForceFrom = now + Protocol.FRAME_S;
        coyoteForceUntil = coyoteForceFrom + count * (blen + 0.25);
        lastCoyoteFire = now;
        log("Coyote timer: " + why + " -> " + count + " pulse(s)" + (atMax ? " at MAX" : ""));
    }

    /** Timer engine (Coyote): every-X-at-peak with accumulation, or random interval. */
    private void timerTick(double now) {
        boolean ready = settings.coyoteTimerMode != 0 && live() && devices.values().stream().anyMatch(BeatService::estimReady);
        if (!ready) { winStart = 0; winMaxBpm = 0; owed = 0; nextRandomAt = 0; timerNote = ""; return; }
        boolean sound = timerGate(now);                     // timers run only while music / media plays
        double dt = lastTimerTick == 0 ? 0 : Math.min(0.5, now - lastTimerTick);
        lastTimerTick = now;
        if (!sound) {
            // no music: the timer is frozen - nothing counts, nothing is owed, nothing can fire
            if (nextRandomAt > 0) nextRandomAt += dt;
            if (winStart > 0) winStart += dt;
            owed = 0; winMaxBpm = 0;
            timerNote = "waiting for music";
            return;
        }
        if (settings.timerPauseOnMove && coyoteHeld()) {
            // movement hold: the timer stands still until the player stops (nothing can fire meanwhile)
            if (nextRandomAt > 0) nextRandomAt += dt;
            if (winStart > 0) winStart += dt;
            if (debtSince > 0) debtSince += dt;
            timerNote = "⏸ held";
            return;
        }
        if (settings.coyoteTimerMode == 2) {
            int lo = Math.min(settings.coyoteRandMinS, settings.coyoteRandMaxS), hi = Math.max(settings.coyoteRandMinS, settings.coyoteRandMaxS);
            if (nextRandomAt == 0 || lo != randLoUsed || hi != randHiUsed) {   // first time, or the range was changed: redraw
                nextRandomAt = now + lo + rng.nextDouble() * (hi - lo);
                randLoUsed = lo; randHiUsed = hi;
                log(String.format(java.util.Locale.ROOT, "Coyote random timer: next in %.0f s (%d-%d)", nextRandomAt - now, lo, hi));
            }
            timerNote = String.format(java.util.Locale.ROOT, "rnd %.0fs%s", Math.max(0, nextRandomAt - now), sound ? "" : " (waiting for music)");
            if (now >= nextRandomAt && sound && now >= coyoteForceUntil) {
                forceCoyote(1, false, "random interval");
                nextRandomAt = now + lo + rng.nextDouble() * (hi - lo);
                log(String.format(java.util.Locale.ROOT, "Coyote random timer: next in %.0f s", nextRandomAt - now));
            }
            return;
        }
        // mode 1: sliding window of X s, fire at the highest BPM seen in the window
        double x = Math.max(1, settings.coyoteMaxWaitS);
        if (winStart == 0) winStart = now;
        boolean locked = tracker.locked();
        double bpm = locked ? tracker.bpm() : 0;
        if (locked && bpm > winMaxBpm) winMaxBpm = bpm;
        if (now - winStart >= x) {                    // one more pulse owed per elapsed window (cap 3)
            if (owed == 0) debtSince = now;
            owed = Math.min(3, owed + 1);
            winStart = now;
        }
        timerNote = String.format(java.util.Locale.ROOT, "win %.0f/%.0fs owed %d peak %.0f", now - winStart, x, owed, winMaxBpm);
        if (owed <= 0 || !sound || now < coyoteForceUntil) return;
        // "visible highest point": the tempo is at the window's high (within 1 BPM). If no such moment shows up
        // for a whole extra window, fire anyway so "every X seconds" still roughly holds.
        boolean atPeak = !locked || (winMaxBpm > 0 && bpm >= winMaxBpm - 1.0);   // no beat lock: nothing to wait for, fire on schedule
        boolean overdue = now - debtSince >= x;
        if (!atPeak && !overdue) return;              // waiting for the high point: debt keeps accumulating
        String why = (atPeak ? "at peak " + Math.round(winMaxBpm) + " BPM" : "no peak seen, overdue") + ", " + owed + " owed";
        if (owed >= 3) forceCoyote(3, true, why); else forceCoyote(owed, false, why);
        owed = 0; winStart = now;
        winMaxBpm = locked ? bpm : 0;                 // next "high" must beat the current tempo (or any tempo if unlocked)
    }
    private PowerManager.WakeLock wakeLock;
    private BluetoothLeScanner scanner;
    private boolean wasLocked = false, wasBarKnown = false;
    private double silentSince = -1;
    private boolean silentWarned = false;
    private String lastNotifText = "";
    private boolean foregroundStarted = false;
    private boolean lastFgProjection = false;

    // ---- lifecycle ---------------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        lifecycle.setCurrentState(androidx.lifecycle.Lifecycle.State.RESUMED);
        settings = Settings.load(this);
        applySensitivity();
        main.post(this::ensureSensors);
        main.post(this::prepareSpeech);
        main.post(this::startMediaWatch);
        android.content.IntentFilter bf = new android.content.IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(bondRx, bf, Context.RECEIVER_EXPORTED); else registerReceiver(bondRx, bf);
        if (settings.mode == 2) main.post(this::startCage);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "DG Tempo", NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP_OUTPUT.equals(action)) {
            stopOutput("notification");
        } else if (ACTION_QUIT.equals(action)) {
            quit();
        } else if (ACTION_PHONE_AUDIO.equals(action)) {
            micChosen = false;
            startForegroundCompat(true);
            startPhoneAudio(intent.getIntExtra(EXTRA_CODE, 0), intent.getParcelableExtra(EXTRA_DATA));
            syncForeground();                 // capture refused: no notification left behind
        } else if (ACTION_MIC.equals(action)) {
            stopAudio();
            stopProjection();                 // ends the screen/audio capture session (status-bar chip goes away)
            if (foregroundStarted) startForegroundCompat(false);   // drop the media-projection type
            micChosen = true;
            syncMic();
            syncForeground();
            postDevices();
        } else {
            // (re)start from the activity: never drop the media-projection type while a capture is running,
            // otherwise Android 14+ kills the phone-audio capture every time the screen is recreated
            if (foregroundStarted) startForegroundCompat(projection != null);   // refresh the types (e.g. mic just granted)
            syncForeground();
            syncMic();                        // the mic opens only once the music game starts
            boolean first = sched == null;
            startScheduler();
            if (first) main.postDelayed(() -> restoreRemembered(true), 800);   // last session's devices: wait for them in the background
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    /** App swiped away from recents = exit: stop output, end screen capture, disconnect, stop. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        log("app closed: stopping everything");
        quit();
        super.onTaskRemoved(rootIntent);
    }
    public void setUi(UiListener l) { ui = l; }

    @Override
    public void onDestroy() {
        try { unregisterReceiver(bondRx); } catch (Exception ignored) {}
        quitInternal();
        if (mirrorExec != null) { mirrorExec.shutdown(); mirrorExec = null; }
        lifecycle.setCurrentState(androidx.lifecycle.Lifecycle.State.DESTROYED);
        if (voice != null) { try { voice.release(); } catch (Exception ignored) {} voice = null; }
        if (tts != null) { tts.shutdown(); tts = null; }
        super.onDestroy();
    }

    private void startForegroundCompat(boolean withProjection) {
        Notification n = buildNotification();
        int types = 0;
        if (Build.VERSION.SDK_INT >= 29) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        if (Build.VERSION.SDK_INT >= 30
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;   // claiming it without the permission throws
        if (withProjection && Build.VERSION.SDK_INT >= 29) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        if (settings != null && settings.mode == 2 && Build.VERSION.SDK_INT >= 30
                && checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, types);
            else startForeground(NOTIF_ID, n);
            if (foregroundStarted && withProjection != lastFgProjection) log("foreground types updated (projection " + (withProjection ? "on" : "off") + ")");
            lastFgProjection = withProjection;
            foregroundStarted = true;
        } catch (Exception e) {
            log("foreground service: " + e.getMessage());
            // Never fall back to the untyped call on 29+: it claims every type in the manifest (camera
            // included) and crashes without the camera permission. Connected device needs no runtime permission.
            // On 34+ it needs CHANGE_NETWORK_STATE (manifest, granted at install) or a Bluetooth permission.
            if (!foregroundStarted) {
                try {
                    if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
                    else startForeground(NOTIF_ID, n);
                    foregroundStarted = true;
                } catch (Exception e2) {
                    log("foreground service fallback: " + e2.getMessage());   // never crash the app over the notification
                }
            }
        }
    }

    private String notifText() {
        if (!armed) return Lang.str(this, R.string.notif_stopped) + " · " + (gyroMode() ? "gyro" : audioLabel());
        StringBuilder sb = new StringBuilder();
        if (cageMode()) sb.append("cage: ").append(cageNote(Lang.localized(this)));
        else if (triviaMode()) sb.append("trivia: ").append(triviaNote(Lang.localized(this)));
        else if (gyroMode()) sb.append(String.format(java.util.Locale.ROOT, "tilt %.0f° move %.0f%%", motionSensors == null ? 0 : motionSensors.tiltDeg, moveF * 100));
        else sb.append(tracker.locked() ? String.format(java.util.Locale.ROOT, "%.0f BPM ●", tracker.bpm()) : "… BPM");
        for (BleDevice d : connected())
            sb.append("  ").append(d.cfg.tag()).append(':').append(Math.max(0, d.strength))
              .append(d.cfg.second && !d.cfg.link ? "/" + Math.max(0, d.strengthB) : "");
        if (!gyroMode() && !cageMode() && !triviaMode()) sb.append("  ").append(audioLabel()).append(String.format(java.util.Locale.ROOT, " %.0f dB", detector.levelDb));
        return sb.toString();
    }

    private String audioLabel() {
        return "phone".equals(audioSource) ? "phone audio" : "mic".equals(audioSource) ? "mic" : micWaiting() ? "mic off" : "no audio";
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pOpen = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, BeatService.class).setAction(ACTION_STOP_OUTPUT);
        PendingIntent pStop = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_IMMUTABLE);
        lastNotifText = notifText();
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(Lang.str(this, audioRunning ? R.string.notif_title : R.string.app_name))
                .setContentText(lastNotifText)
                .setContentIntent(pOpen)
                .addAction(0, Lang.str(this, R.string.notif_stop), pStop)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .build();
    }

    private void updateNotification() {
        if (!foregroundStarted) return;
        if (notifText().equals(lastNotifText)) return;
        getSystemService(NotificationManager.class).notify(NOTIF_ID, buildNotification());
    }

    /**
     * The notification (a foreground service) and the wake lock only while something runs: armed, a
     * phone-audio capture or the second screen. Idle, there is no "Stopped" notification; the app starts
     * the service with startService and it promotes itself here (always from the app's own screen).
     */
    private final Object fgLock = new Object();
    void syncForeground() {
        synchronized (fgLock) {
            boolean need = armed || projection != null || mirrorOn();
            if (need) { if (!foregroundStarted) startForegroundCompat(projection != null); acquireWakeLock(); }
            else if (!need && foregroundStarted) {
                foregroundStarted = false;
                try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Exception ignored) {}
                if (wakeLock != null) { wakeLock.release(); wakeLock = null; }
            }
        }
    }

    private void acquireWakeLock() {
        if (wakeLock != null) return;
        PowerManager pm = getSystemService(PowerManager.class);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dgtempo:beat");
        wakeLock.acquire();
    }

    public void quit() {
        quitInternal();
        foregroundStarted = false;            // nothing may post the notification again after this
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Exception ignored) {}
        stopSelf();
    }

    private void quitInternal() {
        armed = false;
        setMirror(false);
        for (BleDevice d : devices.values()) d.disconnect();
        for (PawDevice d : paws.values()) d.disconnect();
        stopScan();
        if (sched != null) { sched.shutdownNow(); sched = null; }
        if (motionSensors != null) motionSensors.stop();
        stopCage();
        setScreenHold(false);
        stopAudio();
        stopProjection();
        if (wakeLock != null) { wakeLock.release(); wakeLock = null; }
    }

    // ---- logging / UI ----------------------------------------------------------------------

    public void log(String msg) {
        synchronized (logLines) {
            logLines.addLast(msg);
            while (logLines.size() > 400) logLines.pollFirst();
        }
        UiListener l = ui;
        if (l != null) main.post(() -> l.onLog(msg));
    }

    private void postDevices() {
        UiListener l = ui;
        if (l != null) main.post(l::onDevices);
    }

    // ---- audio: microphone or phone playback capture ------------------------------------------

    /**
     * Open the microphone only while the music game runs: armed in music mode, not for a test pulse, and only
     * when the mic (not phone audio) is the chosen source. Closed again on Stop, on another mode and on quit,
     * so Android's "using the microphone" indicator shows only during a game.
     */
    private void syncMic() { synchronized (micLock) { syncMicLocked(); } }
    private final Object micLock = new Object();
    private void syncMicLocked() {
        boolean want = micChosen && armed && !testArmed && settings.mode == 0 && projection == null;
        if (want && !audioRunning) { startMic(); updateNotification(); }
        else if (!want && "mic".equals(audioSource)) { stopAudio(); log("mic closed"); postDevices(); updateNotification(); }
    }

    /** Mic chosen but closed until the music game starts (for the source line on the screen). */
    public boolean micWaiting() { return micChosen && !"mic".equals(audioSource) && projection == null; }

    private void startMic() {
        if (audioRunning) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            log("mic: permission not granted");
            return;
        }
        AudioManager am = getSystemService(AudioManager.class);
        boolean unprocessed = "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        int source = unprocessed ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION;
        AudioRecord rec;
        try {
            rec = new AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes());
        } catch (Exception e) {
            log("mic: " + e.getMessage());
            return;
        }
        String fx = "";
        try {
            int sid = rec.getAudioSessionId();
            if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                android.media.audiofx.NoiseSuppressor ns = android.media.audiofx.NoiseSuppressor.create(sid);
                if (ns != null) { ns.setEnabled(false); fx += " NS-off"; }
            }
            if (android.media.audiofx.AutomaticGainControl.isAvailable()) {
                android.media.audiofx.AutomaticGainControl agc = android.media.audiofx.AutomaticGainControl.create(sid);
                if (agc != null) { agc.setEnabled(false); fx += " AGC-off"; }
            }
        } catch (Exception ignored) {}
        runAudio(rec, "mic", "mic: " + (unprocessed ? "UNPROCESSED" : "VOICE_RECOGNITION") + " @48k" + fx);
    }

    /** Capture what the phone itself is playing (videos, music apps). Android 10+, needs the projection consent. */
    private void startPhoneAudio(int code, Intent data) {
        if (Build.VERSION.SDK_INT < 29) { log("phone audio needs Android 10+"); fallback(); return; }
        if (data == null || code == 0) { log("phone audio: not allowed"); fallback(); return; }
        stopAudio();
        stopProjection();
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        try {
            projection = mpm.getMediaProjection(code, data);
        } catch (Exception e) {
            log("phone audio: " + e.getMessage());
            fallback();
            return;
        }
        if (projection == null) { log("phone audio: projection denied"); fallback(); return; }
        final MediaProjection mine = projection;
        projectionCb = new MediaProjection.Callback() {
            @Override public void onStop() {
                // stop() on a previous projection delivers its callback asynchronously, after a new capture
                // may already be running: only react if this is still the live projection.
                if (projection != mine) return;
                projection = null;
                projectionCb = null;
                stopAudio();
                // Android 15 QPR1+ ends every screen projection (and with it this audio capture) when the phone
                // locks. The activity keeps the screen awake while phone audio runs and re-asks for the share
                // the next time it is opened; this flag drives that.
                phoneAudioLost = true;
                String why = Build.VERSION.SDK_INT >= 35 ? " (Android 15 ends capture when the phone locks or the status-bar chip is tapped)" : "";
                if (settings.micFallback) {
                    log("phone audio capture stopped" + why + " - switching to microphone (fallback is ON)");
                    micChosen = true;
                    syncMic();
                } else {
                    log("phone audio capture stopped" + why + " - NOT listening now; open the app to share again");
                    stopOutput("phone audio stopped");
                }
                syncForeground();
                postDevices();
            }
        };
        projection.registerCallback(projectionCb, main);
        AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build();
        AudioRecord rec;
        try {
            rec = new AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(cfg)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                    .setBufferSizeInBytes(bufferBytes())
                    .build();
        } catch (Exception e) {
            log("phone audio: " + e.getMessage());
            stopProjection();
            fallback();
            return;
        }
        runAudio(rec, "phone", "phone audio capture @48k (apps that block capture, e.g. DRM video, stay silent)");
        if (settings.screenMotion) log("screen movement: will start when the mini window opens");
    }

    // ---- screen motion (tiny virtual display of the shared screen, frame differencing) ----------

    public void setScreenMotion(boolean on) {
        settings.screenMotion = on;
        settings.save(this);
        if (on && projection != null && selfRect != null && !motionRunning) startMotion();
        if (!on) stopMotion();
    }

    private void startMotion() {
        if (Build.VERSION.SDK_INT < 29 || projection == null || motionRunning) return;
        try {
            motionThread = new android.os.HandlerThread("dgtempo-motion", android.os.Process.THREAD_PRIORITY_DISPLAY);
            motionThread.start();
            Handler h = new Handler(motionThread.getLooper());
            imageReader = android.media.ImageReader.newInstance(MOTION_W, MOTION_H, android.graphics.PixelFormat.RGBA_8888, 2);
            imageReader.setOnImageAvailableListener(this::onMotionFrame, h);
            int dpi = getResources().getDisplayMetrics().densityDpi;
            vDisplay = projection.createVirtualDisplay("dgtempo-motion", MOTION_W, MOTION_H, dpi,
                    android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.getSurface(), null, h);
            prevLuma = null;
            motionRunning = true;
            log("screen movement: on while mini window is showing (" + MOTION_W + "x" + MOTION_H + " @ <=30 fps)");
        } catch (Exception e) {
            log("screen motion failed: " + e.getMessage());
            stopMotion();
        }
    }

    private void stopMotion() {
        if (motionRunning) log("screen movement: off (mini window closed)");
        motionRunning = false;
        try { if (vDisplay != null) vDisplay.release(); } catch (Exception ignored) {}
        try { if (imageReader != null) imageReader.close(); } catch (Exception ignored) {}
        if (motionThread != null) motionThread.quitSafely();
        vDisplay = null; imageReader = null; motionThread = null; prevLuma = null;
    }

    private void onMotionFrame(android.media.ImageReader reader) {
        android.media.Image img = null;
        try {
            img = reader.acquireLatestImage();
            if (img == null) return;
            long ns = System.nanoTime();
            if (ns - lastMotionFrameNs < 33_000_000L) return;      // <= 30 fps is plenty
            lastMotionFrameNs = ns;
            if (selfFullscreen) { prevLuma = null; return; }       // the shared screen is showing this app: ignore
            if (screenW == 0) {
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Rect b = getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
                    screenW = b.width(); screenH = b.height();
                } else {
                    android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                    screenW = dm.widthPixels; screenH = dm.heightPixels;
                }
            }
            android.graphics.Rect sr = selfRect;
            int mx0 = -1, my0 = -1, mx1 = -1, my1 = -1;              // masked block (our PiP window) in grid cells
            if (sr != null && screenW > 0) {
                mx0 = Math.max(0, sr.left * MOTION_W / screenW - 2); mx1 = Math.min(MOTION_W, sr.right * MOTION_W / screenW + 2);
                my0 = Math.max(0, sr.top * MOTION_H / screenH - 2);  my1 = Math.min(MOTION_H, sr.bottom * MOTION_H / screenH + 2);
            }
            android.media.Image.Plane pl = img.getPlanes()[0];
            java.nio.ByteBuffer buf = pl.getBuffer();
            int ps = pl.getPixelStride(), rs = pl.getRowStride();
            int w = img.getWidth(), hgt = img.getHeight();
            byte[] luma = new byte[w * hgt];
            long diff = 0; int counted = 0;
            for (int y = 0; y < hgt; y++) {
                int row = y * rs;
                boolean yMasked = y >= my0 && y < my1;
                for (int x = 0; x < w; x++) {
                    int o = row + x * ps;
                    int r = buf.get(o) & 0xFF, g = buf.get(o + 1) & 0xFF, b = buf.get(o + 2) & 0xFF;
                    int yv = (r + (g << 1) + b) >> 2;
                    luma[y * w + x] = (byte) yv;
                    if (yMasked && x >= mx0 && x < mx1) continue;    // our own window: not motion
                    if (prevLuma != null) { diff += Math.abs(yv - (prevLuma[y * w + x] & 0xFF)); counted++; }
                }
            }
            boolean had = prevLuma != null;
            prevLuma = luma;
            if (!had || counted == 0) return;
            double m = diff / (double) counted;
            double t = ns / 1e9;
            if (motion.feed(t, m)) {
                lastMotionAt = t;
                synchronized (recentMotion) {
                    recentMotion.addLast(t);
                    while (recentMotion.size() > 32) recentMotion.pollFirst();
                }
                tracker.addEvidence(t, 1.0);                          // a dance move on the grid votes for that beat as "1"
            }
        } catch (Exception e) {
            log("motion frame: " + e.getMessage());
        } finally {
            if (img != null) img.close();
        }
    }

    /** Motion onsets per second over the last 5 s. */
    public double motionRate() {
        double now = System.nanoTime() / 1e9;
        int n = 0;
        synchronized (recentMotion) { for (double t : recentMotion) if (now - t < 5) n++; }
        return n / 5.0;
    }

    /** Recent screen-motion onset for this device (within its pulse length)? */
    private boolean motionActive(BleDevice d, double now) {
        return settings.motionFires(d.kind) && motionRunning && lastMotionAt > 0
                && now - lastMotionAt < d.cfg.burstMs() / 1000.0 + 0.2;
    }

    /** Phone audio unavailable: mic only if the user allowed it, otherwise stay silent and stop output. */
    private void fallback() {
        if (settings.micFallback) { micChosen = true; syncMic(); postDevices(); return; }
        if (!audioRunning) { stopOutput("no audio source"); postDevices(); }
        log("mic fallback is OFF - not listening. Tap MICROPHONE to use the mic on purpose.");
    }

    private int bufferBytes() {
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        return Math.max(minBuf, OnsetDetector.HOP * 2 * 4);
    }

    private void runAudio(AudioRecord rec, String source, String msg) {
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) { log(source + ": init failed"); rec.release(); return; }
        record = rec;
        rec.startRecording();
        audioRunning = true;
        audioSource = source;
        detector.lastAudio = System.nanoTime() / 1e9;   // a fresh start is not "no audio for 2 s"
        silentSince = -1; silentWarned = false;
        synchronized (tracker) { tracker.reset(); }
        log(msg);
        audioThread = new Thread(this::audioLoop, "dgtempo-audio");
        audioThread.setPriority(Thread.MAX_PRIORITY);
        audioThread.start();
        postDevices();
    }

    private void audioLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioRecord rec = record;
        short[] buf = new short[OnsetDetector.HOP];
        while (audioRunning && rec == record) {
            int n = rec.read(buf, 0, buf.length, AudioRecord.READ_BLOCKING);
            if (n <= 0) { try { Thread.sleep(5); } catch (InterruptedException e) { return; } continue; }
            double t = System.nanoTime() / 1e9;
            if (muted) java.util.Arrays.fill(buf, 0, n, (short) 0);      // keep the clock running, hear nothing
            OnsetDetector.Onset o = detector.feed(buf, n, t);
            if (o != null) {
                onsetCount++;
                lastOnsetAt = t;
                synchronized (recentOnsets) {
                    recentOnsets.addLast(t);
                    while (recentOnsets.size() > 32) recentOnsets.pollFirst();
                }
                tracker.addOnset(o.t, o.weight);
                noteTransitions();
            }
        }
    }

    private void stopAudio() {
        audioRunning = false;
        AudioRecord rec = record;
        record = null;
        if (rec != null) {
            try { rec.stop(); } catch (Exception ignored) {}
            rec.release();
        }
        audioSource = "none";
    }

    private void stopProjection() {
        stopMotion();
        MediaProjection p = projection;
        MediaProjection.Callback cb = projectionCb;
        projection = null;
        projectionCb = null;
        if (p != null) {
            if (cb != null) try { p.unregisterCallback(cb); } catch (Exception ignored) {}
            try { p.stop(); } catch (Exception ignored) {}
            log("phone audio capture stopped");
        }
        syncForeground();
    }

    /** 0..1 how close this device is to firing (1 = firing now). Used by the picture-in-picture readout. */
    public double readiness(BleDevice d) {
        String kind = d.kind;
        if (!armed) return 0;
        if (deviceActive(d)) return 1;
        if (gyroMode()) return Math.min(0.99, drive(kind));
        if (triviaMode()) { double now = System.nanoTime() / 1e9; synchronized (triviaLock) { return trivia.phase() == TriviaGame.COUNTDOWN ? Math.min(0.99, 1 - trivia.countdownLeft(now) / Math.max(1, settings.triviaDelayS)) : 0; } }
        if (cageMode()) return cageOut.state == CageLogic.WARNING ? Math.min(0.99, 1 - cageOut.warnLeft / Math.max(1, settings.cageWarnS)) : 0;
        if (Settings.estim(kind) && settings.coyoteTimerMode == 2 && nextRandomAt > 0) {
            double lo = Math.min(settings.coyoteRandMinS, settings.coyoteRandMaxS), hi = Math.max(settings.coyoteRandMinS, settings.coyoteRandMaxS);
            double span = Math.max(1, hi), left = Math.max(0, nextRandomAt - System.nanoTime() / 1e9);
            return Math.min(0.99, 1 - left / span);                       // bar fills as the random moment approaches
        }
        if (Settings.estim(kind) && settings.coyoteTimerMode == 1) return Math.min(0.99, owed / 3.0 + 0.2 * Math.min(1, (System.nanoTime() / 1e9 - winStart) / Math.max(1, settings.coyoteMaxWaitS)));
        if (!musicOn) return 0;
        if ("opossum".equals(kind) && settings.vibAnyMusic) return 0.5;
        int lvl = settings.sens(kind);
        double c = tracker.confidence / Settings.confMin(lvl);
        double h = tracker.hits / (double) Settings.lockHits(lvl);
        double r = Math.min(1, Math.min(c, h));
        if (tracker.locked() && !settings.bpmAllowed(kind, tracker.bpm())) r = Math.min(r, 0.99);
        return Math.min(0.99, r);
    }

    /** Strength the NEXT pulse of this device would use right now (tempo-mapped, or max for a 3-owed timer train). */
    public int nextLevel(BleDevice d, int ch) {
        if (!d.connected) return 0;
        boolean coy = Settings.estim(d.kind);
        Settings.ChannelCfg c = d.cfg.chan(ch);
        double x;
        if (gyroMode()) x = drive(d.kind);
        else if (cageMode()) return CageOutputs.level(d.cfg, c, cageOut);
        else if (triviaMode()) return TriviaOutputs.level(d.cfg, c);
        else if (coy && settings.coyoteTimerMode == 1 && owed >= 3) x = 1;
        else if (coy && c.randomLevel) x = randLevelX(d, ch);
        else if (tracker.locked()) x = Math.max(0, Math.min(1, (tracker.bpm() - settings.bpmLo) / Math.max(1.0, settings.bpmHi - settings.bpmLo)));
        else x = 0;
        return d.targetStrength(x, "coyote".equals(d.kind) ? offset : 0, c);
    }

    // ---- what the mini window and the second screen show ---------------------------------------------

    /** BPM, tilt or cage state, whichever drives the boxes now. */
    String liveHeadline(Context ui) {
        if (cageMode()) return cageNote(ui);
        if (triviaMode()) return triviaNote(ui);
        MotionSensors m = motionSensors;
        if (gyroMode()) return String.format(java.util.Locale.ROOT, "%.0f°", m != null && m.running ? m.tiltDeg : 0);
        return tracker.locked() ? String.format(java.util.Locale.ROOT, "%.0f", tracker.bpm()) : tracker.bpm() > 0 ? String.format(java.util.Locale.ROOT, "~%.0f", tracker.bpm()) : "—";
    }

    java.util.List<LiveRow> liveRows(Context ui) {
        java.util.List<LiveRow> rows = new java.util.ArrayList<>();
        for (BleDevice d : connected()) {
            DeviceCfg c = d.cfg;
            // left: just the cap. In the bar: while firing, the A/B level being sent; otherwise the level the NEXT pulse would have and why we wait
            boolean vib = "opossum".equals(d.kind);
            double ready = c.enabled ? readiness(d) : 0;
            String note = !c.enabled ? ui.getString(R.string.off) : ready >= 1
                    ? String.format(java.util.Locale.ROOT, "A %d  B %d", Math.max(0, d.strength), c.second ? Math.max(0, d.strengthB) : vib ? d.actualB : 0)
                    : LiveRow.waiting(nextLevel(d, 0), c.second ? nextLevel(d, 1) : -1, readinessNote(ui, d));
            rows.add(new LiveRow(c.tag(), c.title(), d.kind, ready, note, String.valueOf(vib && !c.follow ? c.a.manual : c.a.max)));
        }
        return rows;
    }

    private String liveJson() {
        Context ui = Lang.localized(this);
        StringBuilder sb = new StringBuilder("{\"bpm\":").append(MirrorServer.quote(liveHeadline(ui)))
                .append(",\"locked\":").append(tracker.locked()).append(",\"sound\":").append(detector.soundPresent()).append(",\"armed\":").append(armed)
                .append(",\"state\":").append(MirrorServer.quote(ui.getString(armed ? R.string.state_armed : R.string.state_stopped)))
                .append(",\"empty\":").append(MirrorServer.quote(ui.getString(R.string.state_no_device))).append(",\"rows\":[");
        String sep = "";
        for (LiveRow r : liveRows(ui)) { sb.append(sep).append(r.json()); sep = ","; }
        sb.append("],\"say\":").append(MirrorServer.quote(spoken)).append(",\"sayN\":").append(spokenN);
        if (cageMode()) sb.append(cageJson(ui));
        return sb.append('}').toString();
    }

    private ScheduledExecutorService mirrorExec;      // one thread for opening and closing, so a quick off-on keeps its order
    private java.util.concurrent.ScheduledFuture<?> mirrorWatch;
    private volatile MirrorServer mirror;
    private java.net.InetAddress mirrorAddr;
    /** Address for the second screen, null while it is off or the phone has no Wi-Fi / hotspot. */
    volatile String mirrorUrl;

    private volatile CameraShare camera;               // null while the second screen is off

    boolean cameraOn() { CameraShare c = camera; return c != null && c.on(); }
    int cameraViewers() { MirrorServer m = mirror; return m == null ? 0 : m.cameraViewers(); }
    CameraShare.Ask cameraAsking() { MirrorServer m = mirror; return m == null ? null : m.asking(); }
    void answerCamera(CameraShare.Ask a, boolean allow) {
        CameraShare c = camera;
        if (c != null) c.answer(a.id, allow);
        log("second screen " + a.number + ": camera " + (allow ? "allowed" : "refused"));
    }

    /** Off every time, like the second screen itself, which it switches on if needed. */
    void setCamera(boolean on) {
        if (on == cameraOn()) return;
        if (on) setMirror(true);
        camera.set(on);
        log("second screen: camera " + (on ? "on" : "off"));
    }

    /** Pictures are only made while an allowed screen is watching. */
    private void cameraTick() {
        CageDetector c = cage; MirrorServer m = mirror;
        if (c == null) return;
        c.boxColor = !settings.cageLocked ? 0xFF00E5FF : cageOut.state == CageLogic.SHOCK ? 0xFFFF2A4A : cageOut.state == CageLogic.WARNING ? 0xFFFFB300
                : !cageOut.detected ? 0xFF8B97AB : cageOut.inside ? 0xFF4DFF88 : 0xFFFF2A4A;
        c.picture = m != null && m.cameraViewers() > 0 ? m::picture : null;
    }

    boolean mirrorOn() { return mirrorWatch != null; }
    int mirrorViewers() { MirrorServer m = mirror; return m == null ? 0 : m.viewers(); }

    /** Never remembered: it starts off every time, with a new code. */
    void setMirror(boolean on) {
        if (on == mirrorOn()) return;
        if (on) {
            String code = MirrorServer.newCode();
            if (mirrorExec == null) mirrorExec = Executors.newSingleThreadScheduledExecutor();
            CameraShare share = camera = new CameraShare();
            mirrorWatch = mirrorExec.scheduleWithFixedDelay(() -> mirrorCheck(code, share), 0, 2, TimeUnit.SECONDS);
            log("second screen: on");
        } else {
            mirrorWatch.cancel(false);
            mirrorWatch = null;
            camera.set(false);
            camera = null;
            if (cage != null) cage.picture = null;
            mirrorExec.execute(this::mirrorClose);
            mirrorUrl = null;
            log("second screen: off");
        }
        syncForeground();
    }

    private void mirrorClose() { if (mirror != null) mirror.stop(); mirror = null; mirrorAddr = null; mirrorUrl = null; }

    /** Follows the phone from one network to the next (same code, new address). */
    private void mirrorCheck(String code, CameraShare share) {
        try {
            java.net.InetAddress a = MirrorServer.lanAddress();
            if (java.util.Objects.equals(a, mirrorAddr)) return;
            mirrorClose();
            if (a == null) return;
            MirrorServer m = new MirrorServer(code, mirrorPage(), share, this::liveJson);
            m.start(a, MirrorServer.PORT);
            mirror = m; mirrorAddr = a; mirrorUrl = m.url();
        } catch (java.io.IOException | RuntimeException e) { log("second screen: " + e.getMessage()); }
    }

    private String mirrorPage() throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = getResources().openRawResource(R.raw.mirror)) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        }
        Context ui = Lang.localized(this);
        boolean rtl = ui.getResources().getConfiguration().getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_RTL;
        return b.toString("UTF-8").replace("{{LANG}}", ui.getString(R.string.lang_tag)).replace("{{RTL}}", String.valueOf(rtl))
                .replace("{{SOUND}}", MirrorServer.quote(ui.getString(R.string.mirror_sound))).replace("{{CAM}}", "[" + MirrorServer.quote(ui.getString(R.string.cam_wait)) + "," + MirrorServer.quote(ui.getString(R.string.cam_no)) + "," + MirrorServer.quote(ui.getString(R.string.cam_nokey)) + "]")
                .replace("{{LOST}}", MirrorServer.quote(ui.getString(R.string.mirror_lost)));
    }

    public String cageNote(Context ui) {
        CageLogic.Out o = cageOut;
        if (settings.cagePaused) return ui.getString(R.string.hud_paused);
        if (!settings.cageLocked) return ui.getString(R.string.ov_draw);
        if (o.state == CageLogic.SHOCK) return CageLogic.fixedLength(settings.cageShockMode) ? String.format(java.util.Locale.ROOT, "⚡%.0fs", o.shockLeft) : "⚡";
        if (settings.cageGest && gestures.shockLeft > 0) return String.format(java.util.Locale.ROOT, "⚡%.0fs", Math.ceil(gestures.shockLeft));
        if (settings.cageGest && gestures.shocking()) return "⚡";
        if (o.danceShock) return "⚡ 💃";
        if (settings.cageDance && o.stillS > 0) return ui.getString(R.string.md_still) + String.format(java.util.Locale.ROOT, " %.0fs", o.stillS);
        if (o.state == CageLogic.WARNING) return String.format(java.util.Locale.ROOT, "⚠%.0fs", o.warnLeft);
        return ui.getString(!o.detected ? R.string.cage_st_none : o.inside ? R.string.ov_inside : R.string.ov_outside);
    }

    /** Short reason text for the PiP view. */
    public String readinessNote(Context ui, BleDevice d) {
        String kind = d.kind;
        if (!armed) return ui.getString(R.string.off);
        if (deviceActive(d)) return "▶";
        if (gyroMode()) return String.format(java.util.Locale.ROOT, "%.0f%%", drive(kind) * 100);
        if (cageMode()) return cageNote(ui);
        if (triviaMode()) return triviaNote(ui);
        if (Settings.estim(kind) && !delayNote.isEmpty() && musicOn) return delayNote;
        if (muted) return ui.getString(R.string.state_muted);
        if (!musicOn) return "quiet";
        if (Settings.estim(kind) && settings.coyoteTimerMode == 2 && nextRandomAt > 0)
            return String.format(java.util.Locale.ROOT, "⏱%.0fs", Math.max(0, nextRandomAt - System.nanoTime() / 1e9));
        if (Settings.estim(kind) && settings.coyoteTimerMode == 1)
            return "⏱" + owed + "/3";
        if ("opossum".equals(kind) && settings.vibAnyMusic) return ui.getString(R.string.any_sound);
        if (tracker.locked() && !settings.bpmAllowed(kind, tracker.bpm())) return settings.bpmMin(kind) + "-" + settings.bpmMax(kind);
        return "lock";
    }

    private void noteTransitions() {
        boolean l = tracker.locked(), b = tracker.barKnown();
        if (l != wasLocked) {
            wasLocked = l;
            log((l ? "LOCKED " : "UNLOCKED ") + String.format(java.util.Locale.ROOT, "%.1f BPM", tracker.bpm()));
        }
        if (b != wasBarKnown) {
            wasBarKnown = b;
            if (b) log("bar found: downbeat = beat " + (tracker.downbeatPhase() + 1) + " of 4");
        }
    }

    // ---- 100 ms frame loop -------------------------------------------------------------------

    private void startScheduler() {
        if (sched != null) return;
        sched = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "dgtempo-frames");
            t.setPriority(Thread.MAX_PRIORITY);
            return t;
        });
        nextTick = 0;
        sched.scheduleAtFixedRate(this::tick, 0, 100, TimeUnit.MILLISECONDS);
    }

    /** Where between its base and MAX this channel plays now (0..1), or -1 = silent. */
    private double tempoX(BleDevice d, int ch) {
        if (!deviceActive(d)) return -1;
        double now = System.nanoTime() / 1e9;
        boolean testing = now < d.testUntil, estim = Settings.estim(d.kind);
        if (gyroMode() && !testing) return drive(d.kind);
        if ((cageMode() || triviaMode()) && !testing) return 1;        // cage / trivia: absolute level set in the tick
        if (estim && now < maxShockUntil) return 1;                    // max shock window
        if (estim && coyoteForceMax && now < coyoteForceUntil) return 1;   // timer: 3 owed -> max
        if (estim && d.cfg.chan(ch).randomLevel) return randLevelX(d, ch); // random level per pulse
        if (!tracker.locked()) return 0;          // no beat (any-music mode / test pulse): use the "slow tempo" strength
        double x = (tracker.bpm() - settings.bpmLo) / Math.max(1.0, settings.bpmHi - settings.bpmLo);
        return Math.max(0, Math.min(1, x));
    }

    private void tick() {
        try {
            double now = System.nanoTime() / 1e9;
            if (nextTick == 0) nextTick = now;
            double tick = nextTick;
            nextTick += Protocol.FRAME_S;
            if (now - tick > 0.03) lateTicks++;
            if (now - tick > 0.3) { tick = now; nextTick = now + Protocol.FRAME_S; }
            tickCount++;

            if (armed && audioRunning && !gyroMode() && !cageMode() && !triviaMode() && now - detector.lastAudio > 2.0) stopOutput("no audio for 2 s");
            soundGateTick(now);
            judgeButtons(now);
            if (gyroMode()) motionTick(); else if (cageMode()) cageTick(now); else if (triviaMode()) triviaTick(now); else moveDelayTick(now);
            if (tracker.checkTimeout(now)) { wasLocked = false; log("UNLOCKED: beats stopped"); }
            else if (tickCount % 10 == 0) noteTransitions();
            if (audioRunning) {
                if (detector.levelDb < -85) {
                    if (silentSince < 0) silentSince = now;
                    else if (!silentWarned && now - silentSince > 3) {
                        silentWarned = true;
                        log("audio input is SILENT - " + ("phone".equals(audioSource)
                                ? "is anything playing? (DRM apps block capture)" : "mic muted by Android or very quiet room"));
                    }
                } else { silentSince = -1; silentWarned = false; }
            }

            boolean anyBurst = false;
            int[] silentF = {10, 10, 10, 10}, silentI = new int[4];
            if (!gyroMode() && !cageMode() && !triviaMode()) { timerTick(now); randLevelTick(now); } else { timerNote = ""; }
            for (BleDevice d : devices.values()) {
                if (!d.connected) continue;
                DeviceCfg dc = d.cfg;
                double testBurstUntil = d.testUntil;             // a test pulse plays on one box only
                boolean coy = Settings.estim(d.kind);           // Coyote or YokoNex: same triggers
                boolean en = dc.enabled;
                boolean active = deviceActive(d);
                boolean second = dc.second;
                int rate = settings.pulseRate(d.kind);
                int[] sa = new int[2];                       // strength per channel
                int[][] fq = new int[2][], in = new int[2][]; // slots per channel
                boolean anySet = false;
                for (int ch = 0; ch < 2; ch++) {
                    boolean chOn = en && (ch == 0 || second);
                    Settings.ChannelCfg c = dc.chan(ch);
                    double x = tempoX(d, ch);
                    int target = (x < 0 || !chOn) ? 0 : cageMode() && now >= testBurstUntil ? CageOutputs.level(dc, c, cageOut)
                            : triviaMode() && now >= testBurstUntil ? TriviaOutputs.level(dc, c)
                            : d.targetStrength(x, "coyote".equals(d.kind) ? offset : 0, c);
                    int prev = ch == 0 ? d.strength : d.strengthB;
                    if (target != prev && d.strengthChangeAllowed()) { anySet = true; }
                    sa[ch] = target;
                    // bursts for this channel (its own pulse length / waveform / mode)
                    String wid = c.waveFor(gyroMode());
                    Waveforms.Waveform w = coy ? Waveforms.find(Waveforms.COYOTE, wid, c.freq)
                                               : Waveforms.find(Waveforms.OPOSSUM, wid, c.freq);
                    boolean cont = c.continuous;
                    double blen = c.burstMs / 1000.0;
                    java.util.List<double[]> use;
                    if (cageMode() || triviaMode()) {
                        // cage / trivia: shock / vibration loop continuously while the rules say so
                        use = new java.util.ArrayList<>();
                        if (chOn && active && now >= testBurstUntil) use.add(new double[]{armedAt, Double.POSITIVE_INFINITY});
                        if (testBurstUntil > tick) use.add(new double[]{testBurstUntil - blen, testBurstUntil});
                        cont = true;
                    } else if (coy && !gyroMode() && now < maxShockUntil) {
                        // movement-delay max shock: pattern loops at max for the configured seconds
                        use = new java.util.ArrayList<>();
                        if (chOn && active) use.add(new double[]{maxShockUntil - settings.moveDelayShockS, maxShockUntil});
                        cont = true;
                    } else if (gyroMode()) {
                        // gyro: the pattern loops while the device is driven; strength carries tilt/movement
                        use = new java.util.ArrayList<>();
                        if (chOn && active && now >= testBurstUntil) use.add(new double[]{armedAt, Double.POSITIVE_INFINITY});
                        if (testBurstUntil > tick) use.add(new double[]{testBurstUntil - blen, testBurstUntil});
                        cont = true;
                    } else if (cont) {
                        use = new java.util.ArrayList<>();
                        if (active) use.add(new double[]{armedAt, Double.POSITIVE_INFINITY});
                        if (testBurstUntil > tick) use.add(new double[]{testBurstUntil - blen, testBurstUntil});
                    } else if (coy && tick < coyoteForceUntil) {
                        use = new java.util.ArrayList<>();
                        if (active) for (int k = 0; k < coyoteForceCount; k++) {
                            double st = coyoteForceFrom + k * (blen + 0.25);
                            if (st + blen > tick && st < tick + Protocol.FRAME_S) use.add(new double[]{st, st + blen});
                        }
                    } else if (!coy && settings.vibAnyMusic && "phone".equals(audioSource)) {
                        // any-music + phone audio: vibrate continuously while a media app is playing (silent passages included)
                        use = new java.util.ArrayList<>();
                        if (chOn && active && now >= testBurstUntil) use.add(new double[]{armedAt, Double.POSITIVE_INFINITY});
                        if (testBurstUntil > tick) use.add(new double[]{testBurstUntil - blen, testBurstUntil});
                        cont = true;
                    } else if (!coy && settings.vibAnyMusic) {
                        // any-music mode (mic): one vibration burst per detected kick, starting when it was heard
                        use = new java.util.ArrayList<>();
                        if (active) synchronized (recentOnsets) {
                            for (double ot : recentOnsets)
                                if (ot + blen > tick && ot < tick + Protocol.FRAME_S) use.add(new double[]{ot, ot + blen});
                        }
                        if (testBurstUntil > tick) use.add(new double[]{testBurstUntil - blen, testBurstUntil});
                    } else {
                        boolean beatActive = active && !(coy && settings.coyoteTimerMode != 0) && musicOn;
                        use = Scheduler.burstsIn(tracker, beatActive, tick, tick + Protocol.FRAME_S,
                                settings.latencyMs / 1000.0, blen, rate >= 1, testBurstUntil, Settings.subdiv(rate));
                    }
                    // screen movement: one burst per motion onset, on the devices that opted in
                    if (settings.motionFires(d.kind) && motionRunning && live() && musicOn) synchronized (recentMotion) {
                        for (double mt : recentMotion)
                            if (mt + blen > tick && mt < tick + Protocol.FRAME_S) use.add(new double[]{mt, mt + blen});
                    }
                    // phone dips: one burst per dip, on the devices that opted in
                    if (dipFires(d.kind) && live() && musicOn) synchronized (recentDips) {
                        for (double dt2 : recentDips)
                            if (dt2 + blen > tick && dt2 < tick + Protocol.FRAME_S) use.add(new double[]{dt2, dt2 + blen});
                    }
                    if (!use.isEmpty() && chOn) anyBurst = true;
                    Scheduler.Slots sl = chOn ? Scheduler.renderSlots(use, tick, w, c.intensity,
                            cont || Waveforms.SIMPLE_ID.equals(w.id)) : null;
                    fq[ch] = sl == null ? silentF : sl.freq;
                    in[ch] = sl == null ? silentI : sl.inten;
                }
                boolean set = anySet && d.strengthChangeAllowed();
                if (set) log(d.label + " strength -> A " + sa[0] + (second ? " B " + sa[1] : ""));
                int strengthA = set ? sa[0] : Math.max(0, d.strength);
                int strengthB = set ? sa[1] : Math.max(0, d.strengthB);
                d.sendFrame(strengthA, strengthB, set, fq[0], in[0], fq[1], in[1]);
                d.record(histPos, strengthA, coy ? dc.a.max : 200, in[0]);
                if (coy && (strengthA > 0 || strengthB > 0) && (in[0][0] + in[0][1] + in[0][2] + in[0][3] + in[1][0] + in[1][1] + in[1][2] + in[1][3]) > 0) lastCoyoteFire = now;
            }
            histPos = (histPos + 4) % BleDevice.HIST_SLOTS;
            if (anyBurst) {
                if (now - lastFlash > 0.15) bursts++;
                lastFlash = now;
            }
            if (testArmed && devices.values().stream().noneMatch(d -> now <= d.testUntil + 0.3)) { armed = false; testArmed = false; log("test pulse done (still STOPPED)"); }
            UiListener l = ui;
            if (l != null) main.post(l::onState);
            if (tickCount % 10 == 0) main.post(this::updateNotification);
        } catch (Exception e) {
            log("tick error: " + e);
        }
    }

    // ---- control -----------------------------------------------------------------------------

    public void arm() {
        if (devices.values().stream().noneMatch(d -> d.connected)) { log("nothing connected"); return; }
        testArmed = false;
        armed = true;
        armedAt = System.nanoTime() / 1e9;
        log(">> ARMED");
        syncForeground();
        syncMic();
        updateNotification();
    }

    public void stopOutput(String reason) {
        if (!armed) return;
        armed = false;
        boolean tr;
        synchronized (triviaLock) { tr = trivia.running(); trivia.stop(System.nanoTime() / 1e9); }   // Stop ends a trivia countdown / shock at once
        if (tr) triviaEvents();
        testArmed = false;
        for (BleDevice d : devices.values()) d.testUntil = 0;
        log("!! STOP: " + reason);
        syncMic();
        syncForeground();
    }

    public void toggleArm() { if (armed) stopOutput("user"); else arm(); }

    private volatile boolean testArmed = false;   // armed only for a test pulse; disarm again afterwards

    /** One pulse on one box, without music: finds out which box is which. The others stay as they are. */
    public void testPulse(BleDevice d) {
        if (d == null || !d.connected) { log("test pulse: not connected"); return; }
        if (!d.cfg.enabled) { log("test pulse: " + d.label + " has its pulses switched off"); return; }
        double now = System.nanoTime() / 1e9;
        d.testUntil = now + 2 * Protocol.FRAME_S + d.cfg.burstMs() / 1000.0;
        if (!armed) { testArmed = true; armed = true; armedAt = now; }
        log("test pulse: " + d.label);
    }

    public void settingsChanged() {
        settings.save(this);
        applySensitivity();
        if (motionSensors != null) motionSensors.dipThreshold = settings.dipThrX10 / 10.0;
        if (cage != null) cage.debugMask = settings.cageDebug;
    }

    private void applySensitivity() {
        applyMotionSensitivity();
        int eager = settings.eagerLevel();
        settings.sensitivityLevel = eager;
        settings.sensitivity = Settings.fluxK(eager);
        detector.sensitivity = Settings.fluxK(eager);
        detector.gateDb = Settings.gateDb(eager);
        tracker.confMin = Settings.confMin(eager);
        tracker.lockHits = Settings.lockHits(eager);
    }

    /** Is the beat solid enough for THIS device's sensitivity? (tracker itself runs at the eager level) */
    public boolean deviceActive(BleDevice d) {
        if (!armed) return false;
        String kind = d.kind;
        double now = System.nanoTime() / 1e9;
        if (now < d.testUntil) return true;                    // test pulse on this box
        if (!live()) return false;                             // ... and on no other
        if (gyroMode()) return drive(kind) >= 0.05;            // gyro: tilt/movement decide, music ignored
        if (cageMode()) return CageOutputs.on(d.cfg, cageOut);              // per-box switches: see CageOutputs / CageTest
        if (triviaMode()) return TriviaOutputs.on(d.cfg, true, triviaShockNow(), triviaRewardNow());   // live checked above; see TriviaOutputs
        if (Settings.estim(kind) && now < maxShockUntil && musicOn) return true;      // movement-delay max shock (music playing)
        if (Settings.estim(kind) && coyoteHeld()) return false;             // movement holds the Coyote off
        if (Settings.estim(kind) && now < coyoteForceUntil) return true;   // timer pulse train in progress
        if (Settings.estim(kind) && settings.coyoteTimerMode != 0) return false;   // timer mode: ONLY the timer fires the Coyote
        if (musicOn && motionActive(d, now)) return true;   // screen movement fires this device (while music plays)
        if (musicOn && dipFires(kind) && lastDipAt > 0 && now - lastDipAt < d.cfg.burstMs() / 1000.0 + 0.2) return true;   // a dip fires it
        if (!musicOn) return false;                            // needs >= 1 s of sound to start; stops at once when it ends
        if ("opossum".equals(kind) && settings.vibAnyMusic) return "phone".equals(audioSource) || musicPresent(now);   // phone audio: any playing media
        if (!tracker.locked()) return false;
        int lvl = settings.sens(kind);
        return tracker.confidence >= Settings.confMin(lvl) && tracker.hits >= Settings.lockHits(lvl)
                && settings.bpmAllowed(kind, tracker.bpm());
    }

    public volatile long onsetCount = 0;
    /** Delivery times of recent onsets (for the Opossum's any-music mode). */
    private final ArrayDeque<Double> recentOnsets = new ArrayDeque<>();
    public volatile double lastOnsetAt = -1;
    private static final double MUSIC_PRESENT_S = 2.0;

    public boolean musicPresent(double now) { return audioRunning && lastOnsetAt > 0 && now - lastOnsetAt < MUSIC_PRESENT_S; }

    // Sustained-sound gate: music-mode triggers may START only after >= 1 s of continuous sound above the
    // noise floor (a notification ping or a UI click must not fire anything); they STOP the instant sound stops.
    private double soundSince = -1;
    private static final double SOUND_SUSTAIN_S = 1.0;
    public volatile boolean musicOn = false;

    private double lockedSince = -1;
    private static final double LOCK_STABLE_S = 2.0;

    // ---- phone-audio mode: is any media app actually playing? (Android playback sessions, not the sound level)
    public volatile boolean mediaPlaying = false;
    private android.media.AudioManager.AudioPlaybackCallback playbackCb;

    private boolean isMedia(android.media.AudioPlaybackConfiguration c) {
        int u = c.getAudioAttributes().getUsage();
        return u == android.media.AudioAttributes.USAGE_MEDIA || u == android.media.AudioAttributes.USAGE_GAME
                || u == android.media.AudioAttributes.USAGE_UNKNOWN;          // our own voice clips use NAVIGATION_GUIDANCE
    }

    private void updateMedia(java.util.List<android.media.AudioPlaybackConfiguration> cfgs) {
        boolean any = false;
        for (android.media.AudioPlaybackConfiguration c : cfgs) if (isMedia(c)) { any = true; break; }
        if (any != mediaPlaying) { mediaPlaying = any; log(any ? "media: playing" : "media: stopped"); }
    }

    private void startMediaWatch() {
        AudioManager am = getSystemService(AudioManager.class);
        if (playbackCb == null) {
            playbackCb = new AudioManager.AudioPlaybackCallback() {
                @Override public void onPlaybackConfigChanged(java.util.List<android.media.AudioPlaybackConfiguration> configs) { updateMedia(configs); }
            };
            am.registerAudioPlaybackCallback(playbackCb, main);
        }
        updateMedia(am.getActivePlaybackConfigurations());
    }

    /** Gate for the timers: sustained sound (mic) or a playing media session (phone audio). A beat lock is NOT
     *  required - a loud room through the mic rarely locks, and the timer is exactly the trigger for that case. */
    public boolean timerGate(double now) { return musicOn; }

    private void soundGateTick(double now) {
        boolean present = "phone".equals(audioSource) ? mediaPlaying : detector.soundPresent();   // phone audio: a playing session counts even if silent
        if (present) { if (soundSince < 0) soundSince = now; }
        else soundSince = -1;
        musicOn = soundSince >= 0 && now - soundSince >= SOUND_SUSTAIN_S;
        if (tracker.locked()) { if (lockedSince < 0) lockedSince = now; } else lockedSince = -1;
    }

    /** Real music for the timers: sustained sound AND a beat lock that has held for 2 s (no momentary speech locks). */
    public boolean musicStable(double now) { return musicOn && lockedSince >= 0 && now - lockedSince >= LOCK_STABLE_S; }

    public volatile int histPos = 0;                 // write position of every box's output history

    public void applyMotionSensitivity() {
        motion.sensitivity = 3.0 - (settings.motionSens - 1) * 0.2;
        motion.gateDb = 10.0 - (settings.motionSens - 1) * 0.8;
    }

    /** Reset every setting to the defaults (caps are rewritten to the Coyote on the next frame). */
    public void resetSettings() {
        boolean wasGyro = gyroMode();
        stopOutput("settings reset");                       // before the dials change under a running box
        Settings fresh = settings.reset(this);
        for (BleDevice d : devices.values()) d.useSettings(fresh, fresh.device(d.kind, d.address(), d.name));
        for (PawDevice d : paws.values()) d.useSettings(fresh, d.cfg);
        settings = fresh;
        applySensitivity();
        if (wasGyro != gyroMode()) setMode(settings.mode);
        ensureSensors();
        log("all settings reset to defaults");
        UiListener l = ui;
        if (l != null) main.post(l::onDevices);
    }

    public void setDeviceEnabled(DeviceCfg c, boolean on) {
        c.enabled = on;
        settings.save(this);
        log(c.label() + " pulses " + (on ? "ON" : "OFF"));
        postDevices();
    }

    // ---- BLE scan / connect ------------------------------------------------------------------

    public void startScan() {
        if (scanning) return;
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
            log("scan: 'Nearby devices' permission not granted (Settings > Apps > DG Tempo > Permissions)");
            return;
        }
        if (Build.VERSION.SDK_INT < 31
                && checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            log("scan: location permission not granted (needed for BLE scan on Android 11 and older)");
            return;
        }
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null) { log("scan: no Bluetooth adapter"); return; }
        if (!ad.isEnabled()) { log("scan: Bluetooth is OFF - turn it on"); return; }
        scanner = ad.getBluetoothLeScanner();
        if (scanner == null) { log("scan: BLE scanner unavailable"); return; }
        found.clear();
        seenAll.clear();
        postDevices();
        ScanSettings.Builder sb = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
                .setLegacy(false)
                .setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED);
        try {
            scanner.startScan(null, sb.build(), scanCb);
        } catch (SecurityException e) {
            log("scan: permission error: " + e.getMessage());
            return;
        } catch (Exception e) {
            log("scan: " + e);
            return;
        }
        scanning = true;
        log("scanning 10 s ...");
        main.postDelayed(this::stopScan, 10_000);
    }

    public void stopScan() {
        if (!scanning) return;
        scanning = false;
        try { scanner.stopScan(scanCb); } catch (Exception ignored) {}
        log("scan done: " + found.size() + " supported device(s), " + seenAll.size() + " BLE devices in total");
        if (found.isEmpty()) {
            if (seenAll.isEmpty()) {
                log("saw NOTHING at all: check 'Nearby devices' permission and that Location is ON");
            } else {
                StringBuilder sb = new StringBuilder("others seen: ");
                int n = 0;
                for (Map.Entry<String, String> e : seenAll.entrySet()) {
                    if (n++ >= 12) { sb.append("..."); break; }
                    sb.append(e.getValue() == null ? "?" : e.getValue()).append(", ");
                }
                log(sb.toString());
            }
        }
        postDevices();
    }

    private static String scanError(int code) {
        switch (code) {
            case ScanCallback.SCAN_FAILED_ALREADY_STARTED: return "already started";
            case ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED: return "app registration failed (Bluetooth restricted for this user profile?)";
            case ScanCallback.SCAN_FAILED_INTERNAL_ERROR: return "internal error";
            case ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED: return "feature unsupported";
            case 5: return "out of hardware resources";
            case 6: return "scanning too frequently - wait 30 s";
            default: return "code " + code;
        }
    }

    private final ScanCallback scanCb = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult r) {
            ScanRecord rec = r.getScanRecord();
            String name = rec == null ? null : rec.getDeviceName();
            if (name == null) try { name = r.getDevice().getName(); } catch (SecurityException ignored) {}
            String addr = r.getDevice().getAddress();
            if (!seenAll.containsKey(addr) || (seenAll.get(addr) == null && name != null)) seenAll.put(addr, name);
            String kind = Protocol.deviceKind(name == null ? null : name.trim());
            if (kind == null && rec != null && rec.getServiceUuids() != null) {
                for (ParcelUuid u : rec.getServiceUuids())
                    if (Protocol.SERVICE.equals(u.getUuid())) { kind = "coyote"; break; }
                    else if (YokonexProtocol.SERVICE.equals(u.getUuid())) { kind = "yokonex"; break; }
            }
            if (kind == null) return;
            Found f = found.get(addr);
            if (f == null) {
                found.put(addr, new Found(r.getDevice(), name == null ? ("yokonex".equals(kind) ? "(no name, svc FF30)" : "(no name, svc 180C)") : name, kind, r.getRssi()));
                log("found " + kind + " " + (name == null ? addr : name) + " " + r.getRssi() + " dBm");
                postDevices();
            } else {
                f.rssi = r.getRssi();
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            log("scan FAILED: " + scanError(errorCode));
            postDevices();
        }
    };

    public void connect(String address) { connect(address, false); }

    public void connect(String address, boolean auto) {
        Found f = found.get(address);
        if (f != null && "pawprints-old".equals(f.kind)) { log("PawPrints V1.0 (" + address + "): update its firmware in the DG-LAB app first"); return; }
        if (f != null && "pawprints".equals(f.kind) || f == null && settings.findPaw(address) != null) { connectPaw(address, f, auto); return; }
        DeviceCfg c = settings.find(address);
        if (f == null && c == null) return;
        BluetoothDevice dev = f != null ? f.device : adapterDevice(address);
        if (dev == null) return;
        stopScan();                                   // connecting during a scan is the #1 cause of GATT 133
        if (!auto) connectFailed = "";
        BleDevice old = devices.get(address);
        if (old != null) old.disconnect();
        if (c == null) c = settings.device(f.kind, address, f.name);
        String name = f != null ? f.name : c.btName;
        BleDevice d = box(c, dev, name);
        setDevice(address, d);
        main.postDelayed(() -> { if (devices.get(address) == d) d.connect(this, settings, auto); }, 300);
        postDevices();
    }

    private void connectPaw(String address, Found f, boolean auto) {
        BluetoothDevice dev = f != null ? f.device : adapterDevice(address);
        if (dev == null) return;
        stopScan();
        PawDevice old = paws.get(address);
        if (old != null) old.disconnect();
        PawCfg c = settings.paw(address);
        PawDevice d = new PawDevice(c, dev, this);
        d.onSpike = this::onPawSpike;
        d.onPress = this::onPawPress;
        d.name = f != null ? f.name : PawProtocol.NAME;
        setPaw(address, d);
        long others = paws.values().stream().filter(x -> x.connected || x == d).count();
        if (others > 4 && !auto) log("buttons: " + others + " - some phones can't hold this many Bluetooth connections (with the Coyote too)");
        main.postDelayed(() -> { if (paws.get(address) == d) d.connect(this, settings, auto); }, 300);
        postDevices();
    }

    /** Flash a button's lights. */
    public void findPaw(String address) { PawDevice d = paws.get(address); if (d != null && d.connected) d.find(); }

    /** Forget a button: its name, colour and calibration. */
    public void forgetPaw(PawCfg c) {
        PawDevice d = paws.get(c.addr);
        if (d != null) { d.disconnect(); setPaw(c.addr, null); }
        settings.dropPaw(c.addr);
        settings.drop(this, c.addr);                               // removes the stored paw_<addr>_ keys
        log(c.title(this) + ": forgotten");
        postDevices();
    }

    public void savePaw(PawCfg c) {
        settings.save(this);
        PawDevice d = paws.get(c.addr);
        if (d != null) d.applyColor();
        postDevices();
    }

    private BleDevice box(DeviceCfg c, BluetoothDevice dev, String name) {
        BleDevice d = "coyote".equals(c.kind) ? new CoyoteDevice(c, dev, this)
                : "yokonex".equals(c.kind) ? new YokonexDevice(c, dev, this, name) : new OpossumDevice(c, dev, this);
        d.name = name;
        return d;
    }

    /** One simulated box of each kind, to try the app without hardware. Needs no Bluetooth; gone when the app ends. */
    public void simulate(boolean on) {
        for (String kind : Settings.KINDS) {
            String addr = DeviceCfg.simAddr(kind);
            if (!on) { disconnect(addr); continue; }
            if (devices.containsKey(addr)) continue;
            BleDevice d = box(settings.device(kind, addr, ""), null, "");
            setDevice(addr, d);
            d.connect(this, settings);
        }
        for (int i = 1; i <= 3; i++) {                              // three buttons: enough for Trivia's A, B, C
            String pa = PawCfg.simAddr(i);
            if (!on) { disconnect(pa); continue; }
            if (!paws.containsKey(pa)) {
                PawCfg c = settings.paw(pa);
                PawDevice d = new PawDevice(c, null, this);
                d.onSpike = this::onPawSpike;
                d.onPress = this::onPawPress;
                setPaw(pa, d);
                d.connect(this, settings);
            }
        }
    }
    public boolean simulating() { return devices.values().stream().anyMatch(BleDevice::sim) || paws.values().stream().anyMatch(BleDevice::sim); }

    private BluetoothDevice adapterDevice(String address) {
        try { return getSystemService(BluetoothManager.class).getAdapter().getRemoteDevice(address); }
        catch (Exception e) { log("bluetooth: " + e.getMessage()); return null; }
    }

    /** Put the last connected devices in the list (no scan needed) and wait for them in the background. */
    public void restoreRemembered(boolean autoConnect) {
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return;
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null || !ad.isEnabled()) return;
        for (DeviceCfg c : settings.known())
            if (autoConnect && !devices.containsKey(c.addr)) connect(c.addr, true);
        for (PawCfg c : settings.knownPaws())
            if (autoConnect && !c.sim() && !paws.containsKey(c.addr)) connectPaw(c.addr, null, true);
        postDevices();
    }

    /** Drop a remembered box: forget its profile and remove the Android pairing. */
    public void forget(DeviceCfg c) {
        String what = c.label(), addr = c.addr;
        BleDevice d = devices.get(addr);
        if (d != null) { d.disconnect(); setDevice(addr, null); }
        try {
            BluetoothDevice dev = adapterDevice(addr);
            if (dev != null && dev.getBondState() != BluetoothDevice.BOND_NONE) {
                Object r = BluetoothDevice.class.getMethod("removeBond").invoke(dev);
                log(what + ": pairing removed" + (Boolean.TRUE.equals(r) ? "" : " (if it is still listed under Android Bluetooth settings, forget it there)"));
            }
        } catch (Exception e) { log(what + ": could not remove the pairing here - forget it under Android Bluetooth settings"); }
        settings.drop(this, addr);
        log(what + ": forgotten");
        postDevices();
    }

    private final android.content.BroadcastReceiver bondRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            BluetoothDevice dev = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            int st = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
            if (dev == null) return;
            for (BleDevice d : devices.values()) if (d.address().equals(dev.getAddress())) {
                if (st == BluetoothDevice.BOND_BONDED) log(d.label + ": paired - it will recognise this phone after a power cycle");
                else if (st == BluetoothDevice.BOND_NONE) log(d.label + ": not paired (the box declined or the dialog was dismissed) - it may need its Bluetooth reset before the next session");
                postDevices();
            }
        }
    };

    public void disconnect(String address) {
        PawDevice p = paws.get(address);
        if (p != null) {
            boolean up = p.connected;
            p.disconnect();
            if (!up && paws.get(address) == p) {
                setPaw(address, null);
                if (!p.paw.known) settings.dropPaw(address);
                postDevices();
            }
            return;
        }
        BleDevice d = devices.get(address);
        if (d == null) return;
        boolean up = d.connected;
        d.disconnect();
        if (!up && devices.get(address) == d) {              // cancelled before the link was made
            setDevice(address, null);
            if (!d.cfg.known) settings.drop(address);
            postDevices();
        }
    }

    @Override public void onLog(String msg) { log(msg); }
    @Override public void onInfo(BleDevice d) { postDevices(); }

    private void pawConnected(PawDevice d) {
        if (!d.paw.known) {
            d.paw.known = true;
            settings.pawChosen.add(d.paw.addr);                     // a new button counts until it is unticked
            settings.save(this);
        }
        log(">> " + d.paw.title(this) + " (button) ready" + (d.paw.calibrated() ? "" : " - calibrate the buttons in Settings"));
        postDevices();
    }

    private void pawDisconnected(PawDevice d) {
        d.wasUp = false;
        if (paws.get(d.address()) == d && !d.waiting) {
            setPaw(d.address(), null);
            if (!d.paw.known || d.sim()) settings.dropPaw(d.address());
        }
        postDevices();                                          // a lost button never stops the session: the rule judges the rest
    }

    @Override
    public void onConnected(BleDevice d) {
        if (d instanceof PawDevice) { pawConnected((PawDevice) d); return; }
        armed = false;
        connectFailed = "";
        if (!d.cfg.known) { d.cfg.known = true; settings.save(this); }
        log(">> " + d.label + " ready. Press ARM.");
        postDevices();
        main.post(this::updateNotification);
    }

    @Override public void onConnectFailed(BleDevice d) {
        if (d instanceof PawDevice) { log(((PawDevice) d).paw.title(this) + ": could not connect - hold its button until the lights flash white and blue, then CONNECT"); postDevices(); return; }
        connectFailed = d.label; postDevices();
    }

    @Override
    public void onDisconnected(BleDevice d) {
        if (d instanceof PawDevice) { pawDisconnected((PawDevice) d); return; }
        boolean was = d.wasUp;
        d.wasUp = false;
        if (devices.get(d.address()) == d && !d.waiting) {
            setDevice(d.address(), null);
            if (!d.cfg.known || d.sim()) settings.drop(d.address());       // never got through: do not keep a number for it
        }
        if (was && armed) {                                     // a live box is gone: everything stops
            armed = false;
            testArmed = false;
            log("!! output stopped: " + d.label + " link lost" + (d.waiting ? " - waiting for it to come back" : ""));
        }
        postDevices();
        main.post(this::updateNotification);
    }
}
