package com.sneakersdance.dgtempo;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** User settings, persisted. All strength values are device units (DG-Lab 0-200, YokoNex 0-276). */
public final class Settings {
    /**
     * Output-shaping dials of ONE channel (Coyote A/B electrodes, Opossum A/B motors). Trigger logic
     * (sensitivity, rate, tempo range, timer, any-music) stays per device and drives both channels.
     */
    public static final class ChannelCfg {
        public int min, max;            // strength at slow tempo / at fast tempo (+ hard cap for the Coyote)
        public int manual;              // Opossum: fixed strength when not following tempo
        public int intensity = 100;     // waveform intensity 0-100
        public int freq = 30;           // Coyote simple-pulse frequency byte 10-240; YokoNex: Hz 1-100
        public int pulseUs = 50;        // YokoNex: pulse width 0-100 us
        public int burstMs;             // pulse length
        public String wave;             // waveform id (SIMPLE or a library id)
        public boolean continuous = false;
        public boolean randomLevel = false;
        public String gyroWave = "";    // waveform used in gyro mode; "" = same as the music waveform
        public String waveFor(boolean gyro) { return gyro && !gyroWave.isEmpty() ? gyroWave : wave; }

        ChannelCfg(int min, int max, int manual, int burstMs, String wave, boolean randomLevel) {
            this.min = min; this.max = max; this.manual = manual; this.burstMs = burstMs; this.wave = wave; this.randomLevel = randomLevel;
        }
        void copyFrom(ChannelCfg o) {
            min = o.min; max = o.max; manual = o.manual; intensity = o.intensity; freq = o.freq; burstMs = o.burstMs;
            wave = o.wave; continuous = o.continuous; randomLevel = o.randomLevel; pulseUs = o.pulseUs; gyroWave = o.gyroWave;
        }
        void load(SharedPreferences p, String sfx, ChannelCfg fallback) {
            min = p.getInt("coyoteMin" + sfx, fallback.min); max = p.getInt("coyoteMax" + sfx, fallback.max);
            manual = p.getInt("manual" + sfx, fallback.manual); intensity = p.getInt("intensity" + sfx, fallback.intensity);
            freq = p.getInt("freq" + sfx, fallback.freq); burstMs = p.getInt("burstMs" + sfx, fallback.burstMs);
            wave = p.getString("wave" + sfx, fallback.wave); continuous = p.getBoolean("continuous" + sfx, fallback.continuous);
            randomLevel = p.getBoolean("randomLevel" + sfx, fallback.randomLevel);
            pulseUs = p.getInt("pulseUs" + sfx, fallback.pulseUs);
            gyroWave = p.getString("gyroWave" + sfx, fallback.gyroWave);
        }
        void save(SharedPreferences.Editor e, String sfx) {
            e.putInt("coyoteMin" + sfx, min).putInt("coyoteMax" + sfx, max).putInt("manual" + sfx, manual)
             .putInt("intensity" + sfx, intensity).putInt("freq" + sfx, freq).putInt("burstMs" + sfx, burstMs)
             .putString("wave" + sfx, wave).putBoolean("continuous" + sfx, continuous).putBoolean("randomLevel" + sfx, randomLevel)
             .putString("gyroWave" + sfx, gyroWave).putInt("pulseUs" + sfx, pulseUs);
        }
    }

    // ---- the boxes this phone knows, each with its own strength and feel, by Bluetooth address
    private final java.util.LinkedHashMap<String, DeviceCfg> devs = new java.util.LinkedHashMap<>();

    /** Boxes that have connected at least once, by kind and number. */
    public List<DeviceCfg> known() {
        List<DeviceCfg> out = new ArrayList<>();
        synchronized (devs) { for (DeviceCfg d : devs.values()) if (d.known) out.add(d); }
        out.sort(Comparator.comparingInt((DeviceCfg d) -> KINDS.indexOf(d.kind)).thenComparingInt(d -> d.num));
        return out;
    }
    public static final List<String> KINDS = java.util.Arrays.asList("coyote", "yokonex", "opossum");

    // ---- PawPrints buttons (docs/dg-tempo/pawprints.md): movement sensors, never outputs
    private final java.util.LinkedHashMap<String, PawCfg> paws = new java.util.LinkedHashMap<>();
    /** Buttons the rule judges, by address. A button is chosen when it first connects. */
    public final java.util.Set<String> pawChosen = java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<>());
    public int pawNeed = 0;                 // at least this many chosen buttons must move; 0 = all of them
    public int pawSensPct = 30;             // a button moves at this share of the way from its rest to its dance level
    public boolean pawCage = false;         // Chalk Cage dance mode: buttons instead of the camera's movement check
    public boolean pawMove = false;         // keep-moving game: buttons instead of the phone
    public boolean pawGyro = false;         // gyro mode: movement from the buttons (tilt still from the phone)
    public boolean pawHit = false;          // music mode dips: a "body hit" on the buttons instead of the phone going down

    /** Buttons that have connected at least once, by number. */
    public List<PawCfg> knownPaws() {
        List<PawCfg> out = new ArrayList<>();
        synchronized (paws) { for (PawCfg c : paws.values()) if (c.known) out.add(c); }
        out.sort(Comparator.comparingInt((PawCfg c) -> c.num));
        return out;
    }
    public PawCfg findPaw(String addr) { synchronized (paws) { return paws.get(addr); } }
    /** The profile of a button; one never seen before gets the lowest free number and the next free colour. */
    public PawCfg paw(String addr) {
        synchronized (paws) {
            PawCfg c = paws.get(addr);
            if (c != null) return c;
            c = new PawCfg(addr);
            java.util.Set<Integer> used = new java.util.HashSet<>();
            java.util.Set<Integer> colors = new java.util.HashSet<>();
            for (PawCfg o : paws.values()) { used.add(o.num); colors.add(o.color); }
            if (c.sim()) c.num = 1000;
            while (used.contains(c.num)) c.num++;
            for (int col : PawProtocol.COLORS) if (!colors.contains(col)) { c.color = col; break; }
            paws.put(addr, c);
            return c;
        }
    }
    public void dropPaw(String addr) { synchronized (paws) { paws.remove(addr); } pawChosen.remove(addr); }

    public DeviceCfg find(String addr) { synchronized (devs) { return devs.get(addr); } }

    /** The profile of a box; a box never seen before gets the lowest free number of its kind and fresh defaults. */
    public DeviceCfg device(String kind, String addr, String btName) {
        synchronized (devs) {
            DeviceCfg d = devs.get(addr);
            if (d == null || !d.kind.equals(kind)) {
                d = new DeviceCfg(kind, addr);
                java.util.Set<Integer> used = new java.util.HashSet<>();
                for (DeviceCfg o : devs.values()) if (o.kind.equals(kind) && !o.addr.equals(addr)) used.add(o.num);
                if (d.sim()) d.num = 1000;                     // listed last, and takes no number from a real box
                while (used.contains(d.num)) d.num++;
                devs.put(addr, d);
            }
            if (btName != null && !btName.isEmpty()) d.btName = btName;
            return d;
        }
    }
    public void drop(String addr) { synchronized (devs) { devs.remove(addr); } }
    /** Forget a box and delete what was stored about it. */
    public void drop(Context c, String addr) {
        drop(addr);
        SharedPreferences p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = p.edit();
        for (String k : p.getAll().keySet()) if (k.contains("_" + addr + "_")) e.remove(k);
        save(e);
        e.apply();
    }
    /** E-stim devices (Coyote, YokoNex) share every trigger setting; the Opossum has its own. */
    public static boolean estim(String kind) { return !"opossum".equals(kind); }

    // ---- input mode: 0 = music / ambient sound, 1 = gyroscope (tilt + movement), 2 = Chalk Cage, 3 = Multiple Choice Trivia
    public int mode = 0;
    public int tiltDeadDeg = 8, tiltMaxDeg = 60;          // tilt below dead = level (no tilt drive); at max = full
    public int moveFullX10 = 30;                            // linear acceleration (m/s^2 x10) that counts as full movement
    public int gyroFullX10 = 30;                            // rotation rate (rad/s x10) that counts as full movement
    // relations: MotionMap.IGNORE / MORE / LESS. Defaults: tilt -> both stronger; movement -> Coyote weaker, Opossum stronger
    public int coyoteTiltRel = MotionMap.MORE, coyoteMoveRel = MotionMap.LESS;
    public int vibTiltRel = MotionMap.MORE, vibMoveRel = MotionMap.MORE;
    public int vibGyroConst = 0;
    // music mode: movement (gyro) delays the Coyote. Keep moving -> no shock, up to moveDelayMaxS; then (optionally)
    // a max shock for moveDelayShockS seconds. Stopping resets the hold.
    public boolean moveDelayOn = false;
    public int moveDelayMaxS = 30;
    public boolean moveDelayFinal = true;
    public int moveDelayShockS = 3;
    public int moveDelayNeedPct = 25;
    public boolean moveDelayRandom = false;                 // each hold gets a random limit in 1..moveDelayMaxS
    public boolean moveDelayShowLimit = false;              // random: show the drawn limit to the jumper
    // music mode: phone "going down" (a dip / bounce) as downbeat. 0 off, 1 votes for the downbeat, 2 fires devices
    public int dipMode = 0;
    public int dipThrX10 = 15;                              // m/s^2 x10 downward that counts as a dip
    public boolean dipCoyote = true, dipOpossum = false;    // which devices fire on dips (mode 2)
    // ---- Chalk Cage (mode 2): camera box
    public float cageL = 0.2f, cageT = 0.1f, cageR = 0.8f, cageB = 0.9f;
    public boolean cageLocked = false, cageFront = false, cagePaused = false, cageVoice = true, cageNotDetOut = true;
    public int cageShockS = 30, cageWarnS = CageLogic.WARN_DEFAULT_S, cageShockMode = CageLogic.SHOCK_WHILE_OUTSIDE;
    // Opossum inside / outside and e-stim "shock when outside" are per box: DeviceCfg.cageVibIn / cageVibOut / cageShockOut.
    /** Chalk Cage settings version. 1 = shock while outside by default, per-box Opossum switches, warning 0-10 s. */
    static final int CAGE_VER = 1;
    public int cageOutsidePct = 20, cageMinAreaPct = 2;
    public int cageZoomX10 = 10;
    public boolean cageDebug = false;                       // show the detected body mask on the preview
    public boolean cageDance = false;                       // dance mode: still too long -> shock
    public boolean cageFollow = false, cageFollowMirror = true;   // follow-the-video mode
    public String cageVideoUri = "";
    public String cageVideoLocal = "";          // the chosen video copied into the app (survives moved / revoked originals)
    public int cageFollowDeg = 35, cageFollowGraceS = 2;
    public float cageVideoW = 0.45f, cageVideoX = 0.53f, cageVideoY = 0.08f;   // full-screen video pane: width + position as screen fractions
    public int cageDanceGraceS = 3, cageDanceMovePct = 15;
    public boolean cageGest = false;                        // follow-the-gestures (instead of follow-the-video)
    public String gestPicked = GestureLib.defaults(), gestMine = "";   // chosen ids; gestures made on this phone
    public int gestLimitS = 3, gestPauseS = 2, gestShockS = 5, gestHoldS = 3, gestRule = GestureGame.TIMED, gestSkipS = GestureGame.SKIP_AFTER_S, gestDeg = (int) GestureLib.SAME;
    // ---- Multiple Choice Trivia (mode 3): docs fix-plans/5-trivia-mode.md. Per box: DeviceCfg.triviaShock / triviaLevel / triviaReward.
    public int triviaDelayS = TriviaGame.DELAY_DEFAULT, triviaShockS = TriviaGame.SHOCK_DEFAULT, triviaAnswerS = TriviaGame.ANSWER_DEFAULT,
            triviaRewardS = TriviaGame.REWARD_DEFAULT;
    public boolean triviaRead = true, triviaTapToo = false, triviaFilm = false, triviaFront = true;   // triviaFront: the selfie camera films
    public String triviaTopics = "science,technology,engineering,math,mine", triviaDifficulty = TriviaStore.ANY;
    public String triviaLetters = "";                      // ButtonLetters.save(): which button is A, B, C
    public java.util.Set<String> triviaTopicSet() {
        java.util.Set<String> t = new java.util.LinkedHashSet<>();
        for (String x : triviaTopics.split(",")) if (!x.trim().isEmpty()) t.add(x.trim());
        return t;
    }
    public TriviaGame.Config triviaConfig() {
        TriviaGame.Config c = new TriviaGame.Config();
        c.delayS = TriviaGame.clamp(triviaDelayS, TriviaGame.DELAY_MIN, TriviaGame.DELAY_MAX);
        c.shockS = TriviaGame.clamp(triviaShockS, TriviaGame.SHOCK_MIN, TriviaGame.SHOCK_MAX);
        c.answerS = TriviaGame.clamp(triviaAnswerS, TriviaGame.ANSWER_MIN, TriviaGame.ANSWER_MAX);
        c.rewardS = TriviaGame.clamp(triviaRewardS, TriviaGame.REWARD_MIN, TriviaGame.REWARD_MAX);
        c.readAloud = triviaRead;
        return c;
    }
    public int tiltRel(String kind) { return estim(kind) ? coyoteTiltRel : vibTiltRel; }
    public int moveRel(String kind) { return estim(kind) ? coyoteMoveRel : vibMoveRel; }

    public double bpmLo = 90, bpmHi = 150;
    public int latencyMs = 100;        // fire this early
    public boolean everyBeat = true;
    public double sensitivity = 2.0;   // derived from sensitivityLevel
    public int sensitivityLevel = 5;   // derived: max of the two device levels; drives the shared detector
    public int pulseRate = 1;          // legacy (kept for old prefs); per-device rates below are used
    public int coyoteSens = 5;         // 1 strict .. 10 eager: how solid the beat must be before the Coyote fires
    public int vibSens = 7;            // same for the Opossum (usually higher: vibration is harmless)
    public int coyotePulseRate = 1;    // 0 once per bar, 1 every beat, 2 twice, 3 four times per beat
    public int vibPulseRate = 1;
    public boolean pip = true;
    public boolean micFallback = false;
    public boolean bleBond = true;              // pair with the devices so they recognise this phone after a power cycle
    public boolean screenMotion = false;        // phone-audio mode: also detect screen movement
    public int motionSens = 5;                  // 1 strict .. 10 eager
    public boolean motionCoyote = false, motionOpossum = true;   // which devices fire on screen movement
    public int coyoteMaxWaitS = 5;      // timer window X seconds
    public int coyoteTimerMode = 1;     // 0 off, 1 every X s at the BPM peak (accumulates up to 3), 2 random interval
    public int coyoteRandMinS = 10, coyoteRandMaxS = 60;
    public boolean timerPauseOnMove = true;                 // movement hold also freezes the Coyote timer
    public boolean vibAnyMusic = true;  // Opossum: vibrate on every detected kick, no beat lock needed (default)
    public int coyoteBpmMin = 60, coyoteBpmMax = 220;   // Coyote fires only while the locked tempo is inside this range
    public int vibBpmMin = 60, vibBpmMax = 220;         // same for the Opossum
    public static final int FREQ_BALANCE = 160, INTENSITY_BALANCE = 0;

    private static final String PREF = "dgtempo";

    /** Versions up to 1.0 with one box per kind kept its dials under fixed keys: hand them to that box. */
    private void migrate(SharedPreferences p, String kind, String addrKey, String nameKey, String sfxA, String sfxB,
                         String linkKey, String secondKey, String enabledKey, String followKey, String cageKey, String danceKey) {
        String addr = p.getString(addrKey, "");
        if (addr.isEmpty()) return;
        DeviceCfg d = device(kind, addr, p.getString(nameKey, ""));
        d.known = true;
        d.a.load(p, sfxA, d.a); d.b.load(p, sfxB, d.a);
        d.link = p.getBoolean(linkKey, true); d.second = p.getBoolean(secondKey, true);
        d.enabled = p.getBoolean(enabledKey, true); d.follow = p.getBoolean(followKey, true);
        d.cageLevel = p.getInt(cageKey, -1); d.danceLevel = p.getInt(danceKey, -1);
    }

    /**
     * Chalk Cage before version 1: the old default "full punishment" (30 s, then another warning) becomes "shock while
     * outside", once; members who picked stop-early or until-return keep it. The one shared Opossum choice
     * (off / always / inside / outside) becomes each Opossum's two switches.
     */
    void migrateCage1(SharedPreferences p) {
        if (cageShockMode == CageLogic.SHOCK_FULL) cageShockMode = CageLogic.SHOCK_WHILE_OUTSIDE;
        int vib = p.getInt("cageVib", CageLogic.VIB_INSIDE);
        synchronized (devs) {
            for (DeviceCfg d : devs.values()) if (!estim(d.kind)) {
                d.cageVibIn = vib == CageLogic.VIB_ALWAYS || vib == CageLogic.VIB_INSIDE;
                d.cageVibOut = vib == CageLogic.VIB_ALWAYS || vib == CageLogic.VIB_OUTSIDE;
            }
        }
    }

    /** Wipe everything back to the built-in defaults. */
    public Settings reset(Context c) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply();
        Settings s = fresh();
        s.save(c);
        return s;
    }

    /** Factory defaults, but the boxes stay known under their names and numbers (with default dials), and gestures made here are kept. */
    Settings fresh() {
        Settings s = new Settings();
        s.gestMine = gestMine;
        synchronized (paws) { s.paws.putAll(paws); }                // buttons keep their names, colours and calibration
        s.pawChosen.addAll(pawChosen);
        synchronized (devs) {
            for (DeviceCfg o : devs.values()) {
                DeviceCfg d = new DeviceCfg(o.kind, o.addr);
                d.btName = o.btName; d.nick = o.nick; d.num = o.num; d.known = o.known;
                s.devs.put(o.addr, d);
            }
        }
        return s;
    }

    public static Settings load(Context c) { return load(c.getSharedPreferences(PREF, Context.MODE_PRIVATE)); }

    static Settings load(SharedPreferences p) {
        Settings s = new Settings();
        if (p.contains("devs")) {
            for (String addr : p.getString("devs", "").split(",")) {
                if (addr.isEmpty()) continue;
                DeviceCfg d = new DeviceCfg(DeviceCfg.kindOf(p, addr), addr);
                d.load(p);
                s.devs.put(addr, d);
            }
        } else {
            s.migrate(p, "coyote", "coyoteAddr", "coyoteName", "_cA", "_cB", "coyoteLink", "channelB", "coyoteEnabled", "autoStrength", "cageShockLevel", "cageDanceLevel");
            s.migrate(p, "opossum", "opossumAddr", "opossumName", "_oA", "_oB", "vibLink", "vibBothMotors", "opossumEnabled", "vibFollowTempo", "", "");
            s.migrate(p, "yokonex", "ykAddr", "ykName", "_yA", "_yB", "ykLink", "ykChannelB", "ykEnabled", "autoStrength", "ykCageLevel", "ykDanceLevel");
        }
        for (String addr : p.getString("paws", "").split(",")) {
            if (addr.isEmpty()) continue;
            PawCfg c = new PawCfg(addr);
            c.load(p);
            s.paws.put(addr, c);
        }
        for (String addr : p.getString("pawChosen", "").split(",")) if (!addr.isEmpty()) s.pawChosen.add(addr);
        s.pawNeed = p.getInt("pawNeed", 0); s.pawSensPct = p.getInt("pawSensPct", 30);
        s.pawCage = p.getBoolean("pawCage", false); s.pawMove = p.getBoolean("pawMove", false); s.pawGyro = p.getBoolean("pawGyro", false); s.pawHit = p.getBoolean("pawHit", false);
        s.mode = p.getInt("mode", 0);
        s.tiltDeadDeg = p.getInt("tiltDeadDeg", s.tiltDeadDeg); s.tiltMaxDeg = p.getInt("tiltMaxDeg", s.tiltMaxDeg);
        s.moveFullX10 = p.getInt("moveFullX10", s.moveFullX10); s.gyroFullX10 = p.getInt("gyroFullX10", s.gyroFullX10);
        s.coyoteTiltRel = p.getInt("coyoteTiltRel", s.coyoteTiltRel); s.coyoteMoveRel = p.getInt("coyoteMoveRel", s.coyoteMoveRel);
        s.vibTiltRel = p.getInt("vibTiltRel", s.vibTiltRel); s.vibMoveRel = p.getInt("vibMoveRel", s.vibMoveRel);
        s.vibGyroConst = p.getInt("vibGyroConst", 0);
        s.moveDelayOn = p.getBoolean("moveDelayOn", false); s.moveDelayMaxS = p.getInt("moveDelayMaxS", 30);
        s.moveDelayFinal = p.getBoolean("moveDelayFinal", true); s.moveDelayShockS = p.getInt("moveDelayShockS", 3);
        s.moveDelayNeedPct = p.getInt("moveDelayNeedPct", 25);
        s.moveDelayRandom = p.getBoolean("moveDelayRandom", false);
        s.moveDelayShowLimit = p.getBoolean("moveDelayShowLimit", false);
        s.dipMode = p.getInt("dipMode", 0); s.dipThrX10 = p.getInt("dipThrX10", 15);
        s.dipCoyote = p.getBoolean("dipCoyote", true); s.dipOpossum = p.getBoolean("dipOpossum", false);
        s.cageL = p.getFloat("cageL", 0.2f); s.cageT = p.getFloat("cageT", 0.1f); s.cageR = p.getFloat("cageR", 0.8f); s.cageB = p.getFloat("cageB", 0.9f);
        s.cageLocked = p.getBoolean("cageLocked", false); s.cageFront = p.getBoolean("cageFront", false);
        s.cageVoice = p.getBoolean("cageVoice", true); s.cageNotDetOut = p.getBoolean("cageNotDetOut", true);
        s.cageShockS = p.getInt("cageShockS", 30); s.cageWarnS = CageLogic.clampWarn(p.getInt("cageWarnS", CageLogic.WARN_DEFAULT_S));
        s.cageShockMode = p.getInt("cageShockMode", CageLogic.SHOCK_WHILE_OUTSIDE);
        if (p.getInt("cageVer", 0) < 1) s.migrateCage1(p);
        s.cageOutsidePct = p.getInt("cageOutsidePct", 20); s.cageMinAreaPct = p.getInt("cageMinAreaPct", 2);
        s.cageZoomX10 = p.getInt("cageZoomX10", 10);
        s.cageDebug = p.getBoolean("cageDebug", false);
        s.cageDance = p.getBoolean("cageDance", false); s.cageDanceGraceS = p.getInt("cageDanceGraceS", 3);
        s.cageDanceMovePct = p.getInt("cageDanceMovePct", 15);
        s.cageFollow = p.getBoolean("cageFollow", false); s.cageFollowMirror = p.getBoolean("cageFollowMirror", true);
        s.cageVideoUri = p.getString("cageVideoUri", ""); s.cageVideoLocal = p.getString("cageVideoLocal", ""); s.cageFollowDeg = p.getInt("cageFollowDeg", 35); s.cageFollowGraceS = p.getInt("cageFollowGraceS", 2);
        s.cageGest = p.getBoolean("cageGest", false); s.gestPicked = p.getString("gestPicked", s.gestPicked); s.gestMine = p.getString("gestMine", "");
        s.gestLimitS = p.getInt("gestLimitS", s.gestLimitS); s.gestPauseS = p.getInt("gestPauseS", s.gestPauseS); s.gestShockS = p.getInt("gestShockS", s.gestShockS);
        s.gestHoldS = p.getInt("gestHoldS", s.gestHoldS); s.gestRule = p.getInt("gestRule", s.gestRule);
        s.gestSkipS = Math.max(GestureGame.SKIP_MIN_S, Math.min(GestureGame.SKIP_MAX_S, p.getInt("gestSkipS", s.gestSkipS))); s.gestDeg = p.getInt("gestDeg", s.gestDeg);
        s.triviaDelayS = TriviaGame.clamp(p.getInt("triviaDelayS", s.triviaDelayS), TriviaGame.DELAY_MIN, TriviaGame.DELAY_MAX);
        s.triviaShockS = TriviaGame.clamp(p.getInt("triviaShockS", s.triviaShockS), TriviaGame.SHOCK_MIN, TriviaGame.SHOCK_MAX);
        s.triviaAnswerS = TriviaGame.clamp(p.getInt("triviaAnswerS", s.triviaAnswerS), TriviaGame.ANSWER_MIN, TriviaGame.ANSWER_MAX);
        s.triviaRewardS = TriviaGame.clamp(p.getInt("triviaRewardS", s.triviaRewardS), TriviaGame.REWARD_MIN, TriviaGame.REWARD_MAX);
        s.triviaRead = p.getBoolean("triviaRead", true); s.triviaTapToo = p.getBoolean("triviaTapToo", false); s.triviaFilm = p.getBoolean("triviaFilm", false); s.triviaFront = p.getBoolean("triviaFront", true);
        s.triviaTopics = p.getString("triviaTopics", s.triviaTopics); s.triviaDifficulty = p.getString("triviaDifficulty", s.triviaDifficulty);
        s.triviaLetters = p.getString("triviaLetters", "");
        s.cageVideoW = p.getFloat("cageVideoW", 0.45f); s.cageVideoX = p.getFloat("cageVideoX", 0.53f); s.cageVideoY = p.getFloat("cageVideoY", 0.08f);

        s.bpmLo = p.getFloat("bpmLo", (float) s.bpmLo);
        s.bpmHi = p.getFloat("bpmHi", (float) s.bpmHi);
        s.latencyMs = p.getInt("latencyMs", s.latencyMs);
        s.everyBeat = p.getBoolean("everyBeat", s.everyBeat);
        s.sensitivity = p.getFloat("sensitivity", (float) s.sensitivity);
        s.sensitivityLevel = p.getInt("sensitivityLevel", 5);
        s.pulseRate = p.getInt("pulseRate", s.everyBeat ? 1 : 0);
        s.coyoteSens = p.getInt("coyoteSens", 5);
        s.vibSens = p.getInt("vibSens", 7);
        s.coyotePulseRate = p.getInt("coyotePulseRate", s.pulseRate);
        s.vibPulseRate = p.getInt("vibPulseRate", s.pulseRate);
        s.vibAnyMusic = p.getBoolean("vibAnyMusic", true);
        s.pip = p.getBoolean("pip", true);
        s.micFallback = p.getBoolean("micFallback", false);
        s.bleBond = p.getBoolean("bleBond", true);
        s.screenMotion = p.getBoolean("screenMotion", false);
        s.motionSens = p.getInt("motionSens", 5);
        s.motionCoyote = p.getBoolean("motionCoyote", false);
        s.motionOpossum = p.getBoolean("motionOpossum", true);
        s.coyoteMaxWaitS = p.getInt("coyoteMaxWaitS", s.coyoteMaxWaitS);
        s.coyoteTimerMode = p.getInt("coyoteTimerMode", s.coyoteTimerMode);
        s.coyoteRandMinS = p.getInt("coyoteRandMinS", 10);
        s.coyoteRandMaxS = p.getInt("coyoteRandMaxS", 60);
        s.timerPauseOnMove = p.getBoolean("timerPauseOnMove", true);
        s.coyoteBpmMin = p.getInt("coyoteBpmMin", 60); s.coyoteBpmMax = p.getInt("coyoteBpmMax", 220);
        s.vibBpmMin = p.getInt("vibBpmMin", 60); s.vibBpmMax = p.getInt("vibBpmMax", 220);
        return s;
    }

    public int bpmMin(String kind) { return estim(kind) ? coyoteBpmMin : vibBpmMin; }
    public int bpmMax(String kind) { return estim(kind) ? coyoteBpmMax : vibBpmMax; }
    /** Is this tempo inside the device's trigger range? (60 and 220 are the "any" ends) */
    public boolean bpmAllowed(String kind, double bpm) { return bpm >= bpmMin(kind) - 0.5 && bpm <= bpmMax(kind) + 0.5; }
    public boolean motionFires(String kind) { return screenMotion && (estim(kind) ? motionCoyote : motionOpossum); }
    public int sens(String kind) { return estim(kind) ? coyoteSens : vibSens; }
    public int pulseRate(String kind) { return estim(kind) ? coyotePulseRate : vibPulseRate; }
    /** Subdivisions per beat for a pulse rate value. */
    public static int subdiv(int rate) { return rate <= 1 ? 1 : rate == 2 ? 2 : 4; }
    /** The shared detector runs at the more eager of the two device levels. */
    public int eagerLevel() { return Math.max(coyoteSens, vibSens); }
    /** Onset flux threshold in std-devs: 3.0 (strict) .. 1.2 (eager). */
    public static double fluxK(int level) { return 3.0 - (level - 1) * 0.2; }
    /** Noise-floor gate in dB: 14 (strict) .. 4 (eager). */
    public static double gateDb(int level) { return 14.0 - (level - 1) * 1.1; }
    /** Periodicity confidence needed before this level fires: 0.45 (strict) .. 0.29 (eager); random clicks reach ~0.28. */
    public static double confMin(int level) { return 0.45 - (level - 1) * 0.0178; }
    /** Aligned beats needed before this level fires: 8 (strict) .. 4 (eager). */
    public static int lockHits(int level) { return 8 - (int) Math.round((level - 1) * 0.45); }


    public void save(Context c) {
        SharedPreferences.Editor e = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit();
        save(e);
        e.apply();
    }

    void save(SharedPreferences.Editor e) {
        StringBuilder list = new StringBuilder();
        for (DeviceCfg d : known()) if (!d.sim()) { d.save(e); list.append(list.length() == 0 ? "" : ",").append(d.addr); }
        e.putString("devs", list.toString());
        StringBuilder pl = new StringBuilder(), chosen = new StringBuilder();
        for (PawCfg c : knownPaws()) if (!c.sim()) { c.save(e); pl.append(pl.length() == 0 ? "" : ",").append(c.addr); }
        synchronized (pawChosen) { for (String a : pawChosen) if (!a.startsWith("sim-")) chosen.append(chosen.length() == 0 ? "" : ",").append(a); }
        e.putString("paws", pl.toString()).putString("pawChosen", chosen.toString())
                .putInt("pawNeed", pawNeed).putInt("pawSensPct", pawSensPct)
                .putBoolean("pawCage", pawCage).putBoolean("pawMove", pawMove).putBoolean("pawGyro", pawGyro).putBoolean("pawHit", pawHit);
        e
                .putInt("mode", mode).putInt("tiltDeadDeg", tiltDeadDeg).putInt("tiltMaxDeg", tiltMaxDeg)
                .putInt("moveFullX10", moveFullX10).putInt("gyroFullX10", gyroFullX10)
                .putInt("coyoteTiltRel", coyoteTiltRel).putInt("coyoteMoveRel", coyoteMoveRel)
                .putInt("vibTiltRel", vibTiltRel).putInt("vibMoveRel", vibMoveRel).putInt("vibGyroConst", vibGyroConst)
                .putBoolean("moveDelayOn", moveDelayOn).putInt("moveDelayMaxS", moveDelayMaxS)
                .putBoolean("moveDelayFinal", moveDelayFinal).putInt("moveDelayShockS", moveDelayShockS).putInt("moveDelayNeedPct", moveDelayNeedPct).putBoolean("moveDelayRandom", moveDelayRandom).putBoolean("moveDelayShowLimit", moveDelayShowLimit)
                .putInt("dipMode", dipMode).putInt("dipThrX10", dipThrX10).putBoolean("dipCoyote", dipCoyote).putBoolean("dipOpossum", dipOpossum)
                .putFloat("cageL", cageL).putFloat("cageT", cageT).putFloat("cageR", cageR).putFloat("cageB", cageB)
                .putBoolean("cageLocked", cageLocked).putBoolean("cageFront", cageFront).putBoolean("cageVoice", cageVoice).putBoolean("cageNotDetOut", cageNotDetOut)
                .putInt("cageShockS", cageShockS).putInt("cageWarnS", cageWarnS)
                .putInt("cageShockMode", cageShockMode).putInt("cageVer", CAGE_VER).putInt("cageOutsidePct", cageOutsidePct).putInt("cageMinAreaPct", cageMinAreaPct).putInt("cageZoomX10", cageZoomX10).putBoolean("cageDebug", cageDebug)
                .putBoolean("cageDance", cageDance).putInt("cageDanceGraceS", cageDanceGraceS).putInt("cageDanceMovePct", cageDanceMovePct)
                .putBoolean("cageGest", cageGest).putString("gestPicked", gestPicked).putString("gestMine", gestMine)
                .putInt("gestLimitS", gestLimitS).putInt("gestPauseS", gestPauseS).putInt("gestShockS", gestShockS).putInt("gestHoldS", gestHoldS).putInt("gestRule", gestRule).putInt("gestSkipS", gestSkipS).putInt("gestDeg", gestDeg)
                .putBoolean("cageFollow", cageFollow).putBoolean("cageFollowMirror", cageFollowMirror).putString("cageVideoUri", cageVideoUri).putString("cageVideoLocal", cageVideoLocal).putInt("cageFollowDeg", cageFollowDeg).putInt("cageFollowGraceS", cageFollowGraceS).putFloat("cageVideoW", cageVideoW).putFloat("cageVideoX", cageVideoX).putFloat("cageVideoY", cageVideoY)
                .putInt("triviaDelayS", triviaDelayS).putInt("triviaShockS", triviaShockS).putInt("triviaAnswerS", triviaAnswerS).putInt("triviaRewardS", triviaRewardS)
                .putBoolean("triviaRead", triviaRead).putBoolean("triviaTapToo", triviaTapToo).putBoolean("triviaFilm", triviaFilm).putBoolean("triviaFront", triviaFront)
                .putString("triviaTopics", triviaTopics).putString("triviaDifficulty", triviaDifficulty).putString("triviaLetters", triviaLetters)
                .putFloat("bpmLo", (float) bpmLo).putFloat("bpmHi", (float) bpmHi)
                .putInt("latencyMs", latencyMs).putBoolean("everyBeat", everyBeat)
                .putFloat("sensitivity", (float) sensitivity)
                .putInt("sensitivityLevel", sensitivityLevel).putInt("pulseRate", pulseRate)
                .putInt("coyoteSens", coyoteSens).putInt("vibSens", vibSens)
                .putInt("coyotePulseRate", coyotePulseRate).putInt("vibPulseRate", vibPulseRate)
                .putBoolean("vibAnyMusic", vibAnyMusic).putBoolean("pip", pip).putBoolean("micFallback", micFallback)
                .putBoolean("bleBond", bleBond)
                .putBoolean("screenMotion", screenMotion).putInt("motionSens", motionSens)
                .putBoolean("motionCoyote", motionCoyote).putBoolean("motionOpossum", motionOpossum).putInt("coyoteMaxWaitS", coyoteMaxWaitS).putInt("coyoteTimerMode", coyoteTimerMode)
                .putInt("coyoteRandMinS", coyoteRandMinS).putInt("coyoteRandMaxS", coyoteRandMaxS).putBoolean("timerPauseOnMove", timerPauseOnMove)
                .putInt("coyoteBpmMin", coyoteBpmMin).putInt("coyoteBpmMax", coyoteBpmMax)
                .putInt("vibBpmMin", vibBpmMin).putInt("vibBpmMax", vibBpmMax);
    }
}
