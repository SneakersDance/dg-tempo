package com.sneakersdance.dgtempo;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.Toast;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public final class MainActivity extends AppCompatActivity implements BeatService.UiListener {
    private static final int REQ_PERMS = 1, REQ_PROJECTION = 2;
    BeatService svc;
    private TriviaPage triviaPage;
    private LinearLayout pageTrivia;
    private Button tabTrivia;
    /** Pings the site while on screen or while the service drives a device (admin "Online now"). */
    private Presence presence;
    private TextView tvStatus, tvState, tvBpm, tvLog, tvSource;
    private ProgressBar meter;
    private OutputView outSelected;                             // Control page: live output of the box on screen
    private PipView pipView;
    private MotionView motionView;
    private View mainRoot;
    private boolean inPip = false;
    private Button btnArm, btnMute, btnPhoneAudio, btnMic;
    private static final int C_TEXT = 0xFFE8EEF8, C_MUTED = 0xFF8B97AB, C_DIM = 0xFF5A6577, C_ACCENT = 0xFF00E5FF,
            C_COYOTE = 0xFFFF3D7F, C_OPOSSUM = 0xFF00E5FF, C_YOKONEX = 0xFFB388FF, C_GO = 0xFF4DFF88, C_DANGER = 0xFFFF3B5C, C_BG = 0xFF0A0C12;
    private LinearLayout llDevices, llChips, llTiming, llApp, llAudio, llMotion, llPicker, llControl, llPaws;
    // ---- pages: the three steps, general settings, and two reading pages opened from there
    private static final int P_CONNECT = 0, P_SOURCE = 1, P_CONTROL = 2, P_SETTINGS = 3, P_HOW = 4, P_LOG = 5;
    private static final int[] PAGES = {R.id.pageConnect, R.id.pageSource, R.id.pageControl, R.id.pageSettings, R.id.pageHow, R.id.pageLog};
    private static final int[] NAV = {R.id.navConnect, R.id.navSource, R.id.navControl};
    private static final int[] NAV_NUM = {R.id.navConnectNum, R.id.navSourceNum, R.id.navControlNum};
    private static final int[] NAV_TEXT = {R.id.navConnectText, R.id.navSourceText, R.id.navControlText};
    // the app's sections, in the bottom bar (docs/dg-tempo/app-navigation.md)
    static final String EXTRA_OPEN_CAGE = "openCage";
    private static final int T_SESSION = 0, T_VIDEOS = 1, T_GROUPS = 2, T_MESSAGES = 3, T_ME = 4;
    private static final int[] TABS = {R.id.tabSession, R.id.tabVideos, R.id.tabGroups, R.id.tabMessages, R.id.tabMe};
    private static int tab = T_SESSION, settingsFrom = 0;
    private VideosTab videosTab;
    private GroupsTab groupsTab;
    private GroupsTab messagesTab;
    private CountBadge messagesBadge;
    private static long featuresAt = 0;                  // when /me last told us which community tabs exist
    // static: survive a rotation or a language change, which recreate the activity
    private static int page = P_CONNECT, cameFrom = P_SETTINGS;
    private static String selKind = "coyote";
    private static final java.util.Map<String, String> selAddr = new java.util.HashMap<>();      // selected box per kind
    private static boolean openFeel = false, openFires = false;
    private View pageMusic, pageMotion, pageCage;
    private Button tabMusic, tabMotion, tabCage, btnCageLock, btnCagePause;
    private LinearLayout llCage;
    private TextView tvCageStatus, tvMoveDelay;
    private androidx.camera.view.PreviewView cagePreview;
    private CageOverlayView cageOverlay, fullOverlay;
    private View fullCage;
    private androidx.camera.view.PreviewView fullPreview;
    private TextView fullTL, fullBL, fullBR;
    private boolean inFullCage = false;
    private static final int REQ_CAMERA = 3, REQ_VIDEO = 4;
    /** AccountActivity from any tab: RESULT_OK after a sign-up or log-in (VideosTab and GroupsTab use it too). */
    static final int REQ_ACCOUNT = 5;
    private static int accountFrom = -1;                        // the tab that opened AccountActivity; -1 none
    private boolean meUnverified = false;                       // the last /me said the email is not verified
    private final Session.Listener sessionListener = c -> runOnUiThread(this::onSessionChanged);
    static final int REQ_TRIVIA_CAMERA = 6;
    private static final int REQ_MIC = 8;                  // asked at the first Start in music mode, not at launch
    private TexturePlayer cageVideo;                            // one player, re-parented between the card and full screen
    private android.widget.FrameLayout cageVideoBox, fullVideoBox;
    private boolean videoUserPaused = false;
    private boolean fullVideoShown = false;                     // full screen: the video starts as a translucent box, tap to reveal
    private TextView fullVideoHint;
    private TextView tvFollowStatus;
    private MotionReadoutView motionReadout;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            svc = ((BeatService.LocalBinder) b).get();
            svc.setUi(MainActivity.this);
            try {
                String ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                svc.log("DG Tempo v" + ver);
            } catch (Exception ignored) {}
            buildControls();
            refreshPipParams();
            reportSelfWindow();
            onDevices();
            onState();
            reofferPhoneAudio();
            showLog();
        }
        @Override public void onServiceDisconnected(ComponentName n) { svc = null; }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LocationShare.register(getApplication());     // "Share my location" pings while the app is open (never in the background)
        Analytics.apply(this);                        // GA4 app stream: everyone who agreed at first launch
        setContentView(R.layout.activity_main);
        Ime.fit(getWindow(), findViewById(R.id.mainRoot), findViewById(R.id.tabBar)); // system bars, the keyboard below composers; tab bar hidden while typing
        tvStatus = findViewById(R.id.tvStatus);
        tvState = findViewById(R.id.tvState);
        tvBpm = findViewById(R.id.tvBpm);
        tvLog = findViewById(R.id.tvLog);
        tvSource = findViewById(R.id.tvSource);
        meter = findViewById(R.id.meter);
        pipView = findViewById(R.id.pipView);
        motionView = findViewById(R.id.motionView);
        mainRoot = findViewById(R.id.mainRoot);
        btnArm = findViewById(R.id.btnArm);
        btnMute = findViewById(R.id.btnMute);
        btnMute.setOnClickListener(v -> { if (svc != null) { svc.setMuted(!svc.muted); onState(); } });
        llDevices = findViewById(R.id.llDevices);
        llChips = findViewById(R.id.llChips);
        llTiming = findViewById(R.id.llTiming);
        llApp = findViewById(R.id.llApp);
        llAudio = findViewById(R.id.llAudio);
        llMotion = findViewById(R.id.llMotion);
        llPicker = findViewById(R.id.llPicker);
        llControl = findViewById(R.id.llControl);
        if (savedInstanceState == null) page = P_CONNECT;
        for (int i = 0; i < NAV.length; i++) { final int pg = i; findViewById(NAV[i]).setOnClickListener(v -> showPage(pg)); }
        for (int i = 0; i < 3; i++) findViewById(NAV_NUM[i]).setBackgroundResource(R.drawable.bg_nav_num);
        findViewById(R.id.tabCoyote).setOnClickListener(v -> pickKind("coyote"));
        findViewById(R.id.tabYokonex).setOnClickListener(v -> pickKind("yokonex"));
        findViewById(R.id.tabOpossum).setOnClickListener(v -> pickKind("opossum"));
        findViewById(R.id.btnHow).setOnClickListener(v -> showPage(P_HOW));
        findViewById(R.id.btnHow1).setOnClickListener(v -> showPage(P_HOW));
        findViewById(R.id.btnLog).setOnClickListener(v -> showPage(P_LOG));
        findViewById(R.id.btnLogCopy).setOnClickListener(v -> copyLog());
        findViewById(R.id.btnHelp).setOnClickListener(v -> {
            View h = findViewById(R.id.llHelp);
            h.setVisibility(h.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        });
        pageMusic = findViewById(R.id.pageMusic);
        pageMotion = findViewById(R.id.pageMotion);
        tabMusic = findViewById(R.id.tabMusic);
        tabMotion = findViewById(R.id.tabMotion);
        motionReadout = findViewById(R.id.motionReadout);
        tabMusic.setOnClickListener(v -> { if (svc != null) { svc.setMode(0); showTab(0); } });
        tabMotion.setOnClickListener(v -> { if (svc != null) { svc.setMode(1); showTab(1); } });
        pageCage = findViewById(R.id.pageCage);
        tabCage = findViewById(R.id.tabCage);
        llCage = findViewById(R.id.llCage);
        llPaws = findViewById(R.id.llPaws);
        tvCageStatus = findViewById(R.id.tvCageStatus);
        cagePreview = findViewById(R.id.cagePreview);
        cagePreview.setScaleType(androidx.camera.view.PreviewView.ScaleType.FIT_CENTER);
        cageOverlay = findViewById(R.id.cageOverlay);
        btnCageLock = findViewById(R.id.btnCageLock);
        btnCagePause = findViewById(R.id.btnCagePause);
        tabCage.setOnClickListener(v -> openCage());
        pageTrivia = findViewById(R.id.pageTrivia);
        tabTrivia = findViewById(R.id.tabTrivia);
        triviaPage = new TriviaPage(this, findViewById(R.id.llTrivia));
        tabTrivia.setOnClickListener(v -> { if (svc != null) { svc.setMode(3); showTab(3); triviaPage.opened(); buildControls(); } });
        cageOverlay.listener = r -> { if (svc != null) svc.setCageBox(r.left, r.top, r.right, r.bottom); };
        btnCageLock.setOnClickListener(v -> {
            if (svc == null) return;
            svc.settings.cageLocked = !svc.settings.cageLocked;
            svc.settingsChanged();
            if (svc.settings.cageLocked) svc.cageLogic.reset();
            refreshCageButtons();
        });
        btnCagePause.setOnClickListener(v -> {
            if (svc == null) return;
            svc.settings.cagePaused = !svc.settings.cagePaused;
            svc.settingsChanged();
            svc.log(svc.settings.cagePaused ? "cage: PAUSED" : "cage: resumed");
            refreshCageButtons();
        });
        findViewById(R.id.btnCageFlip).setOnClickListener(v -> { if (svc != null) { if (recorder != null) recorder.stopIfRecording(); svc.setCageFront(!svc.settings.cageFront); } });
        fullCage = findViewById(R.id.fullCage);
        fullPreview = findViewById(R.id.fullPreview);
        fullPreview.setScaleType(androidx.camera.view.PreviewView.ScaleType.FIT_CENTER);
        fullOverlay = findViewById(R.id.fullOverlay);
        fullOverlay.listener = cageOverlay.listener;
        fullTL = findViewById(R.id.fullTL); fullBL = findViewById(R.id.fullBL); fullBR = findViewById(R.id.fullBR);
        findViewById(R.id.btnCageFull).setOnClickListener(v -> enterFullCage());
        cageVideoBox = findViewById(R.id.cageVideoBox);
        fullVideoBox = findViewById(R.id.fullVideoBox);
        cageVideo = new TexturePlayer(this);
        cageVideo.onPrepared = () -> { if (svc != null && svc.armed && !videoUserPaused) cageVideo.start(); applyFullVideo(); };
        cageVideo.onError = (mp, what, extra) -> { note("video: playback error " + what + "/" + extra); return true; };
        View.OnClickListener toggle = v -> {
            if (cageVideo.isPlaying()) { cageVideo.pause(); videoUserPaused = true; } else { cageVideo.start(); videoUserPaused = false; }
            if (inFullCage) showFullBar();
        };
        cageVideoBox.setOnClickListener(toggle);
        fullVideoHint = new TextView(this);
        fullVideoHint.setText(R.string.cage_video_show);
        fullVideoHint.setTextColor(0xFFE8EEF8); fullVideoHint.setTextSize(13); fullVideoHint.setGravity(Gravity.CENTER);
        fullVideoHint.setPadding(dp(8), dp(8), dp(8), dp(8));
        android.widget.FrameLayout.LayoutParams hl = new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        fullVideoBox.addView(fullVideoHint, hl);
        setupVideoPaneGestures();
        moveVideoTo(cageVideoBox);
        findViewById(R.id.btnFullExit).setOnClickListener(v -> exitFullCage());
        recorder = new RecordController(this, fullCage, fullOverlay, new TextView[]{fullTL, fullBL, fullBR},
                findViewById(R.id.btnFullRec), findViewById(R.id.fullRec), () -> svc == null ? null : svc.cage);
        findViewById(R.id.btnGear).setOnClickListener(v -> {
            if (page == P_SETTINGS) { showPage(settingsFrom); return; }
            if (page < P_SETTINGS) settingsFrom = page;
            showPage(P_SETTINGS);
        });
        setupTabs(savedInstanceState == null);
        Session.get(this).listen(sessionListener);
        Account boot = new Account(this);
        new Thread(boot::retryPendingTerms, "terms-retry").start();   // sign-up could not accept the Terms last time
        Push.register(this);                    // signed in: this phone's push token to the site (nothing in a build without Firebase)
        findViewById(R.id.btnRecOptions).setOnClickListener(v -> recorder.options(null));
        cleanRecordings();
        findViewById(R.id.btnFullLock).setOnClickListener(v -> { btnCageLock.performClick(); showFullBar(); });
        findViewById(R.id.btnFullArm).setOnClickListener(v -> { btnArm.performClick(); showFullBar(); });
        findViewById(R.id.btnFullPause).setOnClickListener(v -> { btnCagePause.performClick(); showFullBar(); });
        fullOverlay.onTap = this::showFullBar;
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (inFullCage) exitFullCage();
                else if (triviaPage != null && triviaPage.back()) { /* closed Trivia full screen */ }
                else if (tab == T_GROUPS && groupsTab != null && groupsTab.back()) { /* closed a Groups screen */ }
                else if (tab == T_MESSAGES && messagesTab != null && messagesTab.back()) { /* closed a Messages screen */ }
                else if (tab != T_SESSION) showSection(T_SESSION);
                else if (page >= P_HOW) showPage(cameFrom);
                else if (page == P_SETTINGS) showPage(settingsFrom);
                else if (page != P_CONNECT) showPage(P_CONNECT);
                else { setEnabled(false); getOnBackPressedDispatcher().onBackPressed(); setEnabled(true); }
            }
        });

        btnArm.setOnClickListener(v -> {
            if (svc == null) return;
            boolean anyConnected = svc.devices.values().stream().anyMatch(d -> d.connected);
            if (!svc.armed && !anyConnected) {
                // nothing to arm: explain and offer to jump straight to scanning
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.arm_no_device_title)
                        .setMessage(R.string.arm_no_device_msg)
                        .setPositiveButton(R.string.btn_scan, (d, w) -> {
                            showPage(P_CONNECT);
                            svc.startScan();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return;
            }
            if (!svc.armed && svc.settings.mode == 0 && svc.micChosen
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                return;
            }
            svc.toggleArm();
        });
        findViewById(R.id.btnPip).setOnClickListener(v -> enterPip(true));
        findViewById(R.id.btnScan).setOnClickListener(v -> { if (svc != null) svc.startScan(); });
        findViewById(R.id.btnSim).setOnClickListener(v -> { if (svc != null) svc.simulate(!svc.simulating()); });
        btnPhoneAudio = findViewById(R.id.btnPhoneAudio);
        btnMic = findViewById(R.id.btnMic);
        btnPhoneAudio.setOnClickListener(v -> requestPhoneAudio());
        btnMic.setOnClickListener(v ->
                startService(new Intent(this, BeatService.class).setAction(BeatService.ACTION_MIC)));   // the service goes foreground only while armed
        setupLanguageSpinner();
        findViewById(R.id.btnReset).setOnClickListener(v -> {
            if (svc == null) return;
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.reset_title)
                    .setMessage(R.string.reset_msg)
                    .setPositiveButton(R.string.reset_confirm, (d, w) -> { svc.resetSettings(); buildControls(); onState(); })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        findViewById(R.id.btnQuit).setOnClickListener(v -> {
            startService(new Intent(this, BeatService.class).setAction(BeatService.ACTION_QUIT));
            finish();
        });
        findViewById(R.id.btnBattery).setOnClickListener(v -> {
            PowerManager pm = getSystemService(PowerManager.class);
            if (pm.isIgnoringBatteryOptimizations(getPackageName())) { note(getString(R.string.battery_ok)); return; }
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        });
        try {
            myVersion = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            ((TextView) findViewById(R.id.tvVersion)).setText(Lang.str(this, R.string.version_fmt, myVersion));
        } catch (Exception ignored) {}
        showPage(page);
        // The 18+ / Terms screen first, then the microphone prompt (so the two never stack).
        LaunchAgreement.ask(this, () -> { Analytics.apply(this); requestPermissionsThenStart(); launchUpdateCheck(); });
    }

    private void setupLanguageSpinner() {
        Spinner sp = findViewById(R.id.spLanguage);
        String[] names = new String[Lang.ALL.length];
        for (int i = 0; i < names.length; i++) names[i] = Lang.ALL[i][1];
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        int idx = Lang.indexOf(getString(R.string.lang_tag));
        sp.setSelection(idx, false);
        final int current = idx;
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == current) return;            // initial callback (or re-pick of the same language): nothing to do
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(Lang.ALL[pos][0]));
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
    }

    // ---- picture-in-picture: small readout over other apps ------------------------------------------

    private boolean pipAllowed() {
        try {
            android.app.AppOpsManager ops = getSystemService(android.app.AppOpsManager.class);
            int mode = Build.VERSION.SDK_INT >= 29
                    ? ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(), getPackageName())
                    : ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(), getPackageName());
            return mode == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return true;
        }
    }

    private android.app.PictureInPictureParams pipParams(boolean autoEnter) {
        android.app.PictureInPictureParams.Builder b = new android.app.PictureInPictureParams.Builder()
                .setAspectRatio(new android.util.Rational(5, 3));
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(autoEnter);      // gesture navigation on Android 12+ enters PiP through this, not onUserLeaveHint
            b.setSeamlessResizeEnabled(false);
        }
        return b.build();
    }

    /** Keep the auto-enter params registered whenever PiP is wanted (Android 12+ needs this for swipe-home). */
    private void refreshPipParams() {
        if (Build.VERSION.SDK_INT < 26 || svc == null) return;
        try { setPictureInPictureParams(pipParams(svc.settings.pip)); } catch (Exception ignored) {}
    }

    private void enterPip(boolean manual) {
        if (Build.VERSION.SDK_INT < 26 || inPip) return;
        if (!pipAllowed()) {
            note("PiP is disabled for this app in Android settings - opening the setting");
            if (manual) {
                try {
                    startActivity(new Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    note("open PiP setting: " + e.getMessage());
                }
            }
            return;
        }
        if (!getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            if (manual) note("PiP: this device reports no picture-in-picture support");
            return;
        }
        try {
            boolean ok = enterPictureInPictureMode(pipParams(svc != null && svc.settings.pip));
            if (!ok && manual) note("PiP refused by the system: " + pipRefusalHint());
        } catch (Exception e) {
            if (manual) note("PiP: " + e.getMessage());
        }
    }

    /** Best guess at why enterPictureInPictureMode() returned false, for the log line. */
    private String pipRefusalHint() {
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        if (km != null && km.isKeyguardLocked()) return "screen is locked";
        if (Build.VERSION.SDK_INT >= 24 && isInMultiWindowMode()) return "app is in split screen - leave split screen first";
        if (!hasWindowFocus()) return "app is not in the foreground";
        return "Android " + Build.VERSION.RELEASE + " on " + Build.MANUFACTURER + " " + Build.MODEL
                + " - check Settings > Apps > DG Tempo > Picture-in-picture, and any OEM 'floating window' / background limits";
    }

    @Override
    protected void onResume() {
        UploadService.resume(this);              // an upload that stopped (app closed, phone restarted) carries on by itself
        super.onResume();
        refreshFeatures();
        boolean refetch = meUnverified && tab != T_ME && new Account(this).signedIn();   // T_ME refetches in showSection
        showSection(tab);
        if (refetch) refreshMe();
        if (messagesTab != null && findViewById(R.id.tabMessages).getVisibility() == View.VISIBLE) messagesTab.startBadge();
        refreshPipParams();
        reportSelfWindow();
        reofferPhoneAudio();
        AppUpdate.resume(this);                  // back from "Allow from this source"
        if (updatePromptDue && !updateBusy()) { updatePromptDue = false; AppUpdate.prompt(this, latest, myVersion, this::updateBusy); }
    }

    /** The system ended the phone-audio share (Android 15: every screen lock): ask for it again right away. */
    private void reofferPhoneAudio() {
        if (svc == null || !svc.phoneAudioLost) return;
        svc.phoneAudioLost = false;
        if (svc.micChosen) return;                    // user already switched to the microphone
        note(getString(R.string.phone_audio_reoffer));
        requestPhoneAudio();
    }

    /** Android 15 stops the phone-audio capture on every screen lock, so keep the screen awake while it runs. */
    private void keepScreenOnWhilePhoneAudio() {
        boolean on = svc != null && "phone".equals(svc.audioSource);
        if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (groupsTab != null) groupsTab.onHide();         // the bell polls only while the app is in the foreground
        if (messagesTab != null) { messagesTab.onHide(); messagesTab.stopBadge(); }   // an open conversation slows down, then stops
        reportSelfWindow();
    }

    @Override
    protected void onStop() {
        super.onStop();
        onScreen = false;
        presence().setVisible(false);
        showPreview();
        if (svc != null) svc.setSelfWindow(false, null);
    }

    private Presence presence() {
        if (presence == null) presence = new Presence(this, () -> { BeatService b = svc; return b != null && (b.audioRunning || b.motionRunning); });
        return presence;
    }

    @Override
    protected void onStart() {
        super.onStart();
        onScreen = true;
        presence().setVisible(true);
        showPreview();
    }

    /** Tell the service where this app is on the shared screen so its own pixels are ignored. */
    private void reportSelfWindow() {
        if (svc == null) return;
        if (inPip) {
            View dv = getWindow().getDecorView();
            int[] loc = new int[2];
            dv.getLocationOnScreen(loc);
            svc.setSelfWindow(false, new android.graphics.Rect(loc[0], loc[1], loc[0] + dv.getWidth(), loc[1] + dv.getHeight()));
        } else {
            svc.setSelfWindow(hasWindowFocus() || !isFinishing() && !inPip && getWindow().getDecorView().isShown(), null);
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        // Android 12+: the auto-enter params registered in refreshPipParams() make the system enter PiP
        // itself. Calling enterPictureInPictureMode() here as well runs mid-transition and returns false,
        // which used to log a spurious "PiP refused" even though the window appeared.
        if (Build.VERSION.SDK_INT >= 31) return;
        if (svc != null && svc.settings.pip) enterPip(false);
    }

    private final android.os.Handler pipTimer = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable pipTick = new Runnable() {
        @Override public void run() {
            if (!inPip) return;
            if (svc != null) { updatePip(); reportSelfWindow(); }
            pipTimer.postDelayed(this, 200);
        }
    };

    @Override
    public void onPictureInPictureModeChanged(boolean isInPip, android.content.res.Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPip, newConfig);
        inPip = isInPip;
        pipView.setVisibility(isInPip ? View.VISIBLE : View.GONE);
        mainRoot.setVisibility(isInPip ? View.GONE : View.VISIBLE);
        if (triviaPage != null) triviaPage.pip(isInPip);
        pipTimer.removeCallbacks(pipTick);
        if (isInPip) pipTimer.post(pipTick);        // own refresh loop: independent of service callbacks while paused
        reportSelfWindow();
        showPreview();
        if (!isInPip) mainRoot.post(this::refitHeaderButtons);   // after the expand animation has settled
    }

    /** Back from the mini window: force the header buttons to re-measure and re-fit their auto-sized text. */
    private void refitHeaderButtons() {
        for (int id : new int[]{R.id.btnArm, R.id.btnMute, R.id.btnPip}) {
            Button b = findViewById(id);
            if (b != null) b.setText(b.getText());
        }
        mainRoot.requestLayout();
    }

    private void updatePip() {
        List<PipView.Row> rows = new ArrayList<>();
        for (LiveRow r : svc.liveRows(this)) rows.add(new PipView.Row(r.tag, r.ready, r.note, r.cap, color(r.kind)));
        double nowP = java.lang.System.nanoTime() / 1e9;
        pipView.setMotion(svc.motionRunning, svc.motion.level, svc.motion.triggerLevel(), svc.motionRate(),
                svc.lastMotionAt > 0 && nowP - svc.lastMotionAt < 0.15);
        pipView.set(svc.liveHeadline(this), svc.tracker.locked(), svc.detector.soundPresent(), rows, getString(R.string.state_no_device));
    }

    private void requestPhoneAudio() {
        if (Build.VERSION.SDK_INT < 29) { note("phone audio needs Android 10+"); return; }
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_ACCOUNT) {
            int from = accountFrom;
            accountFrom = -1;
            if (result != Activity.RESULT_OK) return;
            returnTab = from < 0 ? T_ME : from;
            showReturnTab();
            return;
        }
        if (req == REQ_VIDEO) {
            if (result != Activity.RESULT_OK || data == null || data.getData() == null || svc == null) return;
            android.net.Uri u = data.getData();
            try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
            previewVideo(u);                                // watch it first; nothing is stored or analysed until "use"
            return;
        }
        if (req != REQ_PROJECTION) return;
        if (result != Activity.RESULT_OK || data == null) { note(getString(R.string.phone_audio_denied)); return; }
        Intent i = new Intent(this, BeatService.class).setAction(BeatService.ACTION_PHONE_AUDIO)
                .putExtra(BeatService.EXTRA_CODE, result).putExtra(BeatService.EXTRA_DATA, data);
        ContextCompat.startForegroundService(this, i);
    }

    private String[] neededPermissions() {
        List<String> p = new ArrayList<>();               // no microphone here: asked when the music game starts
        if (Build.VERSION.SDK_INT >= 31) {
            p.add(Manifest.permission.BLUETOOTH_SCAN);
            p.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            p.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
        return p.toArray(new String[0]);
    }

    private void requestPermissionsThenStart() {
        List<String> missing = new ArrayList<>();
        for (String p : neededPermissions())
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        if (missing.isEmpty()) startAndBind();
        else ActivityCompat.requestPermissions(this, missing.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == Push.REQ_PERMISSION) return;        // push notifications: nothing to start
        if (code == REQ_TRIVIA_CAMERA) {                   // Trivia "Film the player"
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED && svc != null) triviaPage.build();
            else note("camera permission denied: filming needs the camera");
            return;
        }
        if (code == REQ_CAMERA) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCage();
            else note("camera permission denied: Chalk Cage needs the camera");
            return;
        }
        if (code == REQ_MIC) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                note(getString(R.string.perm_mic_needed));
                return;
            }
            // the service claims the microphone type only once it is granted: refresh it, then start the game
            startService(new Intent(this, BeatService.class).setAction(BeatService.ACTION_START));
            if (svc != null && !svc.armed) svc.toggleArm();
            return;
        }
        startAndBind();
    }

    private void startAndBind() {
        // A plain start: the service shows its notification (goes foreground) only while armed, capturing
        // phone audio or sharing the second screen, so an idle app leaves no "Stopped" notification behind.
        Intent i = new Intent(this, BeatService.class).setAction(BeatService.ACTION_START);
        try { startService(i); } catch (IllegalStateException e) { /* app already in the background: the bind below creates it */ }
        bindService(new Intent(this, BeatService.class), conn, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onDestroy() {
        boolean exiting = isFinishing();          // back out of the app / PiP window closed (not a rotation or language change)
        Session.get(this).unlisten(sessionListener);
        if (svc != null) { svc.setUi(null); unbindService(conn); svc = null; }
        if (exiting) startService(new Intent(this, BeatService.class).setAction(BeatService.ACTION_QUIT));
        super.onDestroy();
    }

    // ---- the app's sections: Session, Videos, Groups, Messages, Me ------------------------------------

    private void setupTabs(boolean fresh) {
        if (fresh) tab = T_SESSION;
        videosTab = new VideosTab(this, findViewById(R.id.pageVideos));
        groupsTab = new GroupsTab(this, findViewById(R.id.pageGroups), false, false, true);   // the Discover tab (where Groups was)
        messagesTab = new GroupsTab(this, findViewById(R.id.pageMessages), true);
        messagesBadge = CountBadge.on(findViewById(R.id.tabMessages), C_DANGER, C_BG);
        messagesTab.onMessageCount = this::setMessageCount;
        applyCommunityTabs();
        for (int i = 0; i < TABS.length; i++) { final int t = i; findViewById(TABS[i]).setOnClickListener(v -> showSection(t)); }
        findViewById(R.id.armedStop).setOnClickListener(v -> { if (svc != null && svc.armed) svc.toggleArm(); });
        findViewById(R.id.armedOpen).setOnClickListener(v -> showSection(T_SESSION));
        findViewById(R.id.btnMeLogin).setOnClickListener(v -> openAccount(this));
        findViewById(R.id.btnMeEdit).setOnClickListener(v -> MomentsActivity.openStart(this, MomentsActivity.EDIT_PROFILE, null));
        findViewById(R.id.meFollowing).setOnClickListener(v -> MomentsActivity.openStart(this, MomentsActivity.FOLLOWING, null));
        findViewById(R.id.meProfile).setOnClickListener(v -> openMyProfile());
        findViewById(R.id.meAccount).setOnClickListener(v -> openAccount(this));
        findViewById(R.id.meMine).setOnClickListener(v -> { videosTab.preselect(VideosTab.MINE); showSection(T_VIDEOS); });
        findViewById(R.id.meMoments).setOnClickListener(v -> MomentsActivity.open(this));
        findViewById(R.id.meGroups).setOnClickListener(v -> MomentsActivity.openGroups(this, null, null, null));
        findViewById(R.id.meSaved).setOnClickListener(v -> { videosTab.preselect(VideosTab.SAVED); showSection(T_VIDEOS); });
        findViewById(R.id.meUnlocks).setOnClickListener(v -> showUnlocks());
        findViewById(R.id.meLogout).setOnClickListener(v -> new androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(R.string.me_logout_q)
                .setPositiveButton(R.string.me_logout, (d, w) -> new Thread(() -> {
                    new Account(this).signOut();             // the session listener redraws everything
                }).start())
                .setNegativeButton(R.string.up_cancel, null).show());
        handleOpenCage(getIntent());
        if (fresh) handlePush(getIntent());       // not again after a rotation, which keeps the launching intent
        if (fresh) handleVerifyLink(getIntent());
    }

    /** AccountActivity, remembering the tab to come back to after a sign-up or log-in. */
    @SuppressWarnings("deprecation")
    static void openAccount(Activity a) {
        if (a instanceof MainActivity) { accountFrom = tab; a.startActivityForResult(new Intent(a, AccountActivity.class), REQ_ACCOUNT); }
        else a.startActivity(new Intent(a, AccountActivity.class));
    }

    private int returnTab = -1;                   // after a sign-up or log-in, until its tab is switched on

    /** The tab the member signed in from; Groups and Messages appear only once /me answered, so try again then. */
    private void showReturnTab() {
        if (returnTab < 0) return;
        int t = returnTab;
        boolean visible = findViewById(TABS[t]).getVisibility() == View.VISIBLE;
        if (visible || !refreshingMe) returnTab = -1;          // else refreshMe's answer calls this again
        showSection(visible ? t : T_ME);
    }

    /** Signed in, out or as someone else (Session): every screen shows the new account at once. */
    private void onSessionChanged() {
        if (isDestroyed()) return;
        featuresAt = 0;                            // ignore the 5-minute throttle
        meUnverified = false;
        LocationShare.setOn(this, false);          // until /me says how the new account has it
        Analytics.apply(this);                     // signed in, or agreed at first launch: on
        if (groupsTab != null) groupsTab.onSessionChanged();
        if (messagesTab != null) messagesTab.onSessionChanged();
        if (videosTab != null) videosTab.onSessionChanged();
        ((TextView) findViewById(R.id.meName)).setText("");          // never the last account's name while /me loads
        ((TextView) findViewById(R.id.meHandle)).setText("…");
        if (svc != null) { BeatService s = svc; new Thread(s::resetTriviaAccount, "trivia-reset").start(); }
        refreshMe();                               // Me, the tab bar and the community switches
        applyCommunityTabs();
    }

    /** The verification email's App Link (VerifyLink): verify here, refresh /me, say how it went. */
    private void handleVerifyLink(Intent i) {
        if (i == null || !Intent.ACTION_VIEW.equals(i.getAction())) return;
        VerifyLink link = VerifyLink.parse(i.getDataString());
        if (link == null) return;
        i.setData(null);                           // not again after a rotation
        i.setAction(Intent.ACTION_MAIN);
        if (link.kind == VerifyLink.Kind.VERIFIED) { verifiedNow(); return; }
        if (link.kind == VerifyLink.Kind.ERROR) { verifyFailed(link.value); return; }
        Account acct = new Account(this);
        new Thread(() -> {
            String code = null;
            try { acct.verifyEmail(link.value); }
            catch (Account.ApiError e) { code = e.code; }
            catch (org.json.JSONException e) { code = "TOKEN_INVALID"; }
            String c = code;
            runOnUiThread(() -> { if (isDestroyed()) return; if (c == null) verifiedNow(); else verifyFailed(c); });
        }, "verify-email").start();
    }

    private void verifiedNow() {
        meUnverified = false;
        featuresAt = 0;
        refreshMe();
        note(getString(R.string.acct_verified));
    }

    /** An expired or broken link: say so, with a button that sends a new email (signed in) or opens the Account screen. */
    private void verifyFailed(String code) {
        int msg = "TOKEN_EXPIRED".equals(code) ? R.string.acct_verify_expired
                : "NETWORK".equals(code) ? R.string.acct_err_network : R.string.acct_verify_invalid;
        Account acct = new Account(this);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(msg)
                .setPositiveButton(R.string.acct_resend, (d, w) -> {
                    if (!acct.signedIn()) { openAccount(this); return; }
                    new Thread(() -> {
                        String err = null;
                        try { acct.resendVerification(acct.me().optString("email")); }
                        catch (Account.ApiError e) { err = AccountActivity.errorText(this, e); }
                        catch (org.json.JSONException e) { err = getString(R.string.acct_err_generic); }
                        String m = err == null ? getString(R.string.acct_resent) : err;
                        runOnUiThread(() -> note(m));
                    }, "verify-resend").start();
                })
                .setNegativeButton(R.string.up_cancel, null).show();
        refreshMe();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOpenCage(intent);
        handlePush(intent);
        handleVerifyLink(intent);
    }

    /** A tapped push (PushService): its conversation, post, shared video, follower's profile or group chat, or else the notifications list. */
    private void handlePush(Intent i) {
        if (i == null || i.getStringExtra(PushText.X_PUSH) == null) return;
        String conv = i.getStringExtra(PushText.X_CONVERSATION), post = i.getStringExtra(PushText.X_POST);
        String video = i.getStringExtra(PushText.X_VIDEO), profile = i.getStringExtra(PushText.X_PROFILE);
        String chat = i.getStringExtra(PushText.X_CHAT), chatName = i.getStringExtra(PushText.X_CHAT_NAME);
        String moment = i.getStringExtra(PushText.X_MOMENT);
        boolean comments = i.getStringExtra(PushText.X_COMMENTS) != null;
        i.removeExtra(PushText.X_MOMENT); i.removeExtra(PushText.X_COMMENTS);
        i.removeExtra(PushText.X_PUSH); i.removeExtra(PushText.X_CONVERSATION); i.removeExtra(PushText.X_POST);
        i.removeExtra(PushText.X_VIDEO); i.removeExtra(PushText.X_PROFILE);
        i.removeExtra(PushText.X_CHAT); i.removeExtra(PushText.X_CHAT_NAME);
        switch (PushText.route(conv, post, video, profile, chat, moment)) {
            case CONVERSATION:
                showSection(T_MESSAGES);
                if (tab == T_MESSAGES) { messagesTab.openFromPush(new MessagesConversation(messagesTab, conv)); return; }
                if (new Account(this).signedIn()) MomentsActivity.openGroups(this, "conversation", conv, null);   // Messages off on this phone
                return;
            case POST:
                if (new Account(this).signedIn()) MomentsActivity.openGroups(this, "post", post, null);
                return;
            case VIDEO:                           // someone I follow shared a video, or a like or comment on mine
                if (new Account(this).signedIn()) WatchActivity.open(this, video, comments);
                return;
            case CHAT:                            // mentioned in a group chat, or a message of mine removed there
                if (new Account(this).signedIn()) MomentsActivity.openGroups(this, "chat", chat, chatName);
                return;
            case PROFILE:                         // someone followed me: their profile, whichever tabs are on
                if (new Account(this).signedIn()) MomentsActivity.openProfile(this, profile);
                return;
            case MOMENT:                          // a like, comment or reply on a moment, or a new one from someone I follow
                if (new Account(this).signedIn()) MomentsActivity.openMoment(this, moment, comments);
                return;
            default:                              // the bell: in Messages, or in Groups when Messages is off
                if (messagesTab != null && messagesTab.hasBell()) {
                    showSection(T_MESSAGES);
                    if (tab == T_MESSAGES) { messagesTab.openFromPush(new GroupsNotifications(messagesTab)); return; }
                }
                if (new Account(this).signedIn()) MomentsActivity.openGroups(this, "notifications", null, null);
        }
    }

    /** Upload screen → "Record a new one": Session, step 2, Chalk Cage. */
    private void handleOpenCage(Intent i) {
        if (i == null || !i.getBooleanExtra(EXTRA_OPEN_CAGE, false)) return;
        i.removeExtra(EXTRA_OPEN_CAGE);
        showSection(T_SESSION);
        showPage(P_SOURCE);
        findViewById(R.id.tabCage).performClick();
    }

    private void showSection(int t) {
        if (findViewById(TABS[t]).getVisibility() != View.VISIBLE) t = T_SESSION;   // a section the site has not switched on
        if (tab == T_VIDEOS && t != T_VIDEOS && videosTab != null) videosTab.onHide();
        if (t != T_GROUPS && groupsTab != null) groupsTab.onHide();
        if (t != T_MESSAGES && messagesTab != null) messagesTab.onHide();
        tab = t;
        boolean session = t == T_SESSION;
        findViewById(R.id.sessionRoot).setVisibility(session ? View.VISIBLE : View.GONE);
        findViewById(R.id.otherRoot).setVisibility(session ? View.GONE : View.VISIBLE);
        findViewById(R.id.pageVideos).setVisibility(t == T_VIDEOS ? View.VISIBLE : View.GONE);
        findViewById(R.id.pageMe).setVisibility(t == T_ME ? View.VISIBLE : View.GONE);
        findViewById(R.id.pageGroups).setVisibility(t == T_GROUPS ? View.VISIBLE : View.GONE);
        findViewById(R.id.pageMessages).setVisibility(t == T_MESSAGES ? View.VISIBLE : View.GONE);
        for (int i = 0; i < TABS.length; i++) {
            ViewGroup item = findViewById(TABS[i]);
            boolean on = i == t;
            item.setSelected(on);
            ((ImageView) item.getChildAt(0)).setColorFilter(on ? C_ACCENT : C_MUTED);
            TextView label = (TextView) item.getChildAt(1);
            label.setTextColor(on ? C_ACCENT : C_MUTED);
            label.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        if (t == T_VIDEOS && videosTab != null) videosTab.onShow();
        if (t == T_GROUPS && groupsTab != null) groupsTab.onShow();
        if (t == T_MESSAGES && messagesTab != null) messagesTab.onShow();
        if (t == T_GROUPS || t == T_MESSAGES) Push.askPermissionOnce(this);
        if (t == T_ME) { refreshMe(); checkUpdate(); }
        showPreview();
        updateArmedBar();
    }

    private final android.os.Handler armedTick = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable armedTicker = this::updateArmedBar;

    /** On every section but Session, while armed: a red bar with the time, the mode, Open and STOP. */
    private void updateArmedBar() {
        View bar = findViewById(R.id.armedBar);
        armedTick.removeCallbacks(armedTicker);
        boolean show = svc != null && svc.armed && tab != T_SESSION;
        bar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        long s = Math.max(0, Math.round(java.lang.System.nanoTime() / 1e9 - svc.armedSince()));
        ((TextView) findViewById(R.id.armedTime)).setText(getString(R.string.arm_bar_time, android.text.format.DateUtils.formatElapsedTime(s)));
        ((TextView) findViewById(R.id.armedWhat)).setText(tvState.getText());
        armedTick.postDelayed(armedTicker, 1000);
    }

    /** Me: who is signed in; the Groups and Messages tabs appear once the site has them switched on. */
    private boolean refreshingMe = false;
    /** My handle, or my user id without one: what My profile opens (GET /api/v1/users/{key}). */
    private String meKey;

    /** Me → My profile: my own member profile (photos, details, Moments | Videos). */
    private void openMyProfile() {
        if (meKey != null) { MomentsActivity.openStart(this, MomentsActivity.MY_PROFILE, meKey); return; }
        Account acct = new Account(this);
        new Thread(() -> {
            try {
                org.json.JSONObject p = acct.me().optJSONObject("profile");
                String key = GroupsApi.Profile.from(p) == null ? null : GroupsApi.Profile.from(p).key();
                runOnUiThread(() -> { if (isDestroyed() || key == null) return; meKey = key; MomentsActivity.openStart(this, MomentsActivity.MY_PROFILE, key); });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(this, e);
                runOnUiThread(() -> android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show());
            }
        }, "my-profile").start();
    }

    private void refreshMe() {
        Account acct = new Account(this);
        boolean in = acct.signedIn();
        findViewById(R.id.meSignedIn).setVisibility(in ? View.VISIBLE : View.GONE);
        findViewById(R.id.meSignedOut).setVisibility(in ? View.GONE : View.VISIBLE);
        if (!in) { setCommunityTabs(false, false, false); featuresAt = 0; meUnverified = false; meKey = null; return; }
        refreshingMe = true;
        new Thread(() -> {
            try {
                org.json.JSONObject me = acct.me();
                org.json.JSONObject site = siteFeatures(acct);
                runOnUiThread(() -> {
                    refreshingMe = false;
                    if (isDestroyed()) return;
                    meUnverified = !me.optBoolean("emailVerified", true);
                    org.json.JSONObject u = me.optJSONObject("user"), p = me.optJSONObject("profile");
                    String name = p != null ? p.optString("name") : u != null ? u.optString("name") : "";
                    String handle = p == null || p.isNull("handle") ? null : p.optString("handle");
                    GroupsApi.Profile mine = GroupsApi.Profile.from(p);
                    meKey = mine == null ? null : mine.key();
                    long since = WatchActivity.parseTime(p != null ? p.optString("joinedAt") : "");
                    String sub = (handle != null ? "@" + handle : getString(R.string.me_no_handle))
                            + (since > 0 ? " · " + Lang.str(this, R.string.me_since,
                                android.text.format.DateUtils.formatDateTime(this, since, android.text.format.DateUtils.FORMAT_SHOW_YEAR | android.text.format.DateUtils.FORMAT_NO_MONTH_DAY)) : "")
                            + (meUnverified ? " · " + getString(R.string.me_unverified) : "")
                            + (me.optString("email").isEmpty() ? "" : "\n" + me.optString("email"));   // who is signed in
                    ((TextView) findViewById(R.id.meName)).setText(name);
                    ((TextView) findViewById(R.id.meHandle)).setText(sub);
                    org.json.JSONObject f = me.optJSONObject("features");
                    setCommunityTabs(f != null && f.optBoolean("groups"), f != null && f.optBoolean("messages"), f != null && f.optBoolean("media"));
                    setSocialFeatures(site, me);
                    showReturnTab();
                    if (acct.session().flag(Session.HANDLE_NOTICE)) {      // once, right after sign-up
                        acct.session().setFlag(Session.HANDLE_NOTICE, false);
                        if (handle != null) showHandleNotice(handle);
                    }
                });
            } catch (Account.ApiError e) {
                runOnUiThread(() -> { refreshingMe = false; featuresAt = 0; if (!new Account(this).signedIn()) refreshMe(); else showReturnTab(); });
            }
        }, "me").start();
    }

    /** After sign-up: the handle the site picked from the email, and where to change it. */
    private void showHandleNotice(String handle) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(getString(R.string.acct_handle_notice, handle))
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.acct_handle_change, (d, w) -> openAccount(this))
                .show();
    }

    /**
     * Groups and Messages appear only when signed in and /api/v1/me says `features.groups` /
     * `features.messages` (app-navigation.md). The last answer is kept so the tabs don't blink at
     * start; every /me fetch updates it.
     */
    private void setCommunityTabs(boolean groups, boolean messages, boolean media) {
        getSharedPreferences("account", MODE_PRIVATE).edit().putBoolean("features_groups", groups).putBoolean("features_messages", messages)
                .putBoolean("features_media", media).apply();
        featuresAt = System.currentTimeMillis();
        applyCommunityTabs();
    }

    private void applyCommunityTabs() {
        boolean groups = new Account(this).signedIn() && getSharedPreferences("account", MODE_PRIVATE).getBoolean("features_groups", false);
        findViewById(R.id.meGroups).setVisibility(groups ? View.VISIBLE : View.GONE);           // Groups: a row on Me, like Moments
        boolean discover = new Account(this).signedIn() && getSharedPreferences("account", MODE_PRIVATE).getBoolean("features_discover", true);
        findViewById(R.id.tabGroups).setVisibility(discover ? View.VISIBLE : View.GONE);        // that slot is now Discover
        boolean messages = new Account(this).signedIn() && getSharedPreferences("account", MODE_PRIVATE).getBoolean("features_messages", false);
        findViewById(R.id.tabMessages).setVisibility(messages ? View.VISIBLE : View.GONE);
        GroupsTab.messagesOn = messages;
        // The bell lives in Messages (likes, follows, comments, requests); in Groups only when Messages is off.
        if (messagesTab != null) messagesTab.setBell(messages);
        if (groupsTab != null) groupsTab.setBell(!messages);
        GroupsTab.mediaOn = new Account(this).signedIn() && getSharedPreferences("account", MODE_PRIVATE).getBoolean("features_media", false);
        GroupsTab.momentsOn = new Account(this).signedIn() && getSharedPreferences("account", MODE_PRIVATE).getBoolean("features_moments", false);
        GroupsTab.nearbyOn = new Account(this).signedIn() && getSharedPreferences("account", MODE_PRIVATE).getBoolean("features_nearby", false);
        findViewById(R.id.meMoments).setVisibility(GroupsTab.momentsOn ? View.VISIBLE : View.GONE);
        boolean resumed = getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED);
        if (messagesTab != null) {
            if (messages && resumed) messagesTab.startBadge();
            else if (!messages) { messagesTab.stopBadge(); setMessageCount(0); }
        }
        if (((!discover && tab == T_GROUPS) || (!messages && tab == T_MESSAGES)) && resumed) showSection(T_SESSION);
    }

    /** /api/v1/features (momentsEnabled, nearbyEnabled), or null when it can't be read. */
    private static org.json.JSONObject siteFeatures(Account acct) {
        try { return acct.features(); } catch (Account.ApiError e) { return null; }
    }

    /**
     * Moments and Nearby (website docs/social/api.md): `momentsEnabled` / `nearbyEnabled` from
     * /features (an older site without them: off). /me's `locationSharing` is kept for the pings.
     */
    private void setSocialFeatures(org.json.JSONObject site, org.json.JSONObject me) {
        android.content.SharedPreferences p = getSharedPreferences("account", MODE_PRIVATE);
        android.content.SharedPreferences.Editor e = p.edit();
        if (site != null) e.putBoolean("features_moments", site.optBoolean("momentsEnabled")).putBoolean("features_nearby", site.optBoolean("nearbyEnabled"))
                .putBoolean("features_discover", site.optBoolean("discover", true));
        e.apply();
        if (me != null && me.has("locationSharing")) LocationShare.setOn(this, me.optBoolean("locationSharing"));
        applyCommunityTabs();
    }

    /** The Messages tab's badge: unread messages plus open requests. */
    private void setMessageCount(int n) {
        if (messagesBadge != null) messagesBadge.set(n);
        View item = findViewById(R.id.tabMessages);
        item.setContentDescription(n > 0 ? Lang.str(this, R.string.msg_tab_n, n) : getString(R.string.tab_messages));
    }

    /** On return to the app: ask /me again (at most every 5 minutes) whether the community tabs are on. */
    private void refreshFeatures() {
        Account acct = new Account(this);
        if (!acct.signedIn()) { applyCommunityTabs(); return; }
        if (System.currentTimeMillis() - featuresAt < 5 * 60_000) return;
        featuresAt = System.currentTimeMillis();
        new Thread(() -> {
            try {
                org.json.JSONObject me = acct.me(), f = me.optJSONObject("features"), site = siteFeatures(acct);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    setCommunityTabs(f != null && f.optBoolean("groups"), f != null && f.optBoolean("messages"), f != null && f.optBoolean("media"));
                    setSocialFeatures(site, me);
                });
            } catch (Account.ApiError e) {
                featuresAt = 0;
                runOnUiThread(() -> { if (!isDestroyed()) applyCommunityTabs(); });
            }
        }, "features").start();
    }

    /** Me → Unlocked by sharing: paid videos earned by sharing; each opens on the website. */
    private void showUnlocks() {
        Account acct = new Account(this);
        new Thread(() -> {
            try {
                org.json.JSONObject r = acct.unlocks();
                org.json.JSONArray g = r.optJSONArray("granted");
                int n = g == null ? 0 : g.length();
                String[] titles = new String[n], slugs = new String[n];
                for (int i = 0; i < n; i++) { titles[i] = g.optJSONObject(i).optString("title"); slugs[i] = g.optJSONObject(i).optString("slug"); }
                runOnUiThread(() -> {
                    androidx.appcompat.app.AlertDialog.Builder b = new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.me_unlocks);
                    if (n == 0) b.setMessage(R.string.me_unlocks_none);
                    else b.setItems(titles, (d, w) -> WatchActivity.openSite(this, "/watch/" + slugs[w]));
                    b.setPositiveButton(android.R.string.ok, null).show();
                });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(this, e);
                runOnUiThread(() -> note(msg));
            }
        }, "unlocks").start();
    }

    // ---- pages --------------------------------------------------------------------------------------

    private void showPage(int p) {
        if (p >= P_HOW && page < P_HOW) cameFrom = page;
        boolean moved = p != page;
        page = p;
        android.view.inputmethod.InputMethodManager imm = getSystemService(android.view.inputmethod.InputMethodManager.class);
        imm.hideSoftInputFromWindow(mainRoot.getWindowToken(), 0);
        for (int i = 0; i < PAGES.length; i++) findViewById(PAGES[i]).setVisibility(i == p ? View.VISIBLE : View.GONE);
        int tab = p >= P_HOW ? cameFrom : p;
        for (int i = 0; i < NAV.length; i++) {
            boolean on = i == tab;
            findViewById(NAV[i]).setSelected(on);
            TextView num = findViewById(NAV_NUM[i]), text = findViewById(NAV_TEXT[i]);
            num.setSelected(on);
            num.setTextColor(on ? C_BG : C_TEXT);
            text.setTextColor(on ? C_ACCENT : C_MUTED);
        }
        pageNow = p;
        showPreview();
        if (p == P_LOG) showLog();
        ImageButton gear = findViewById(R.id.btnGear);
        gear.setSelected(p == P_SETTINGS);
        gear.setColorFilter(p == P_SETTINGS ? C_ACCENT : C_TEXT);
        android.widget.ScrollView sv = findViewById(R.id.scroll);
        if (moved) sv.post(() -> { if (page == P_LOG) sv.fullScroll(View.FOCUS_DOWN); else sv.scrollTo(0, 0); });
    }

    private String myVersion = "";
    private static String latest;                  // what the site last answered; kept while the app runs
    private static long latestAt;
    private boolean checkingUpdate;

    /** Under the version number: up to date, or a button to the download. Says nothing while offline. */
    private void showUpdate() {
        boolean known = latest != null && !myVersion.isEmpty(), old = known && UpdateCheck.newer(latest, myVersion);
        TextView ok = findViewById(R.id.tvUpToDate);
        ok.setVisibility(known && !old ? View.VISIBLE : View.GONE);
        Button b = findViewById(R.id.btnUpdate);
        b.setVisibility(old ? View.VISIBLE : View.GONE);
        if (old) {
            b.setText(Lang.str(this, R.string.update_available, latest));
            b.setOnClickListener(v -> {
                AppUpdate.start(this, this::updateBusy);       // downloads in the app, then Android's installer
            });
        }
    }

    private static boolean launchChecked;          // once per app start
    private boolean updatePromptDue;               // the modal waits for onResume (a permission prompt was up) and for STOP

    /** Installing closes the app: no update while a session is armed. */
    private boolean updateBusy() { return svc != null && svc.armed; }

    /** On launch: ask the site for the newest version and offer it in a modal (AppUpdate). */
    private void launchUpdateCheck() {
        if (launchChecked || AppUpdate.isDevBuild(myVersion)) return;
        launchChecked = true;
        new Thread(() -> {
            String v = UpdateCheck.fetch();
            runOnUiThread(() -> {
                if (v == null || isDestroyed()) return;
                latest = v; latestAt = android.os.SystemClock.elapsedRealtime();
                if (!AppUpdate.shouldPrompt(this, v, myVersion)) return;
                boolean resumed = getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED);
                if (resumed && !updateBusy()) AppUpdate.prompt(this, v, myVersion, this::updateBusy);
                else updatePromptDue = true;
            });
        }, "update-launch").start();
    }

    private void checkUpdate() {
        showUpdate();
        long now = android.os.SystemClock.elapsedRealtime();
        if (checkingUpdate || latest != null && now - latestAt < 60_000) return;
        checkingUpdate = true;
        new Thread(() -> {
            String v = UpdateCheck.fetch();
            runOnUiThread(() -> {
                checkingUpdate = false;
                if (v != null) { latest = v; latestAt = android.os.SystemClock.elapsedRealtime(); }
                if (!isDestroyed()) showUpdate();
            });
        }, "update-check").start();
    }

    private void showLog() {
        if (svc == null || page != P_LOG || tvLog.hasSelection()) return;         // never pull text away from under a selection
        StringBuilder sb = new StringBuilder();
        synchronized (svc.logLines) { for (String l : svc.logLines) sb.append(l).append('\n'); }
        tvLog.setText(sb.toString());
    }

    private void copyLog() {
        if (svc == null) return;
        StringBuilder sb = new StringBuilder();
        synchronized (svc.logLines) { for (String l : svc.logLines) sb.append(l).append('\n'); }
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("DG Tempo log", sb));
        Button b = findViewById(R.id.btnLogCopy);
        b.setText("✓");
        b.postDelayed(() -> b.setText(R.string.log_copy), 1500);
    }

    // ---- source tabs ----------------------------------------------------------------------------------

    private void showTab(int mode) {
        pageMusic.setVisibility(mode == 0 ? View.VISIBLE : View.GONE);
        pageMotion.setVisibility(mode == 1 ? View.VISIBLE : View.GONE);
        pageCage.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
        pageTrivia.setVisibility(mode == 3 ? View.VISIBLE : View.GONE);
        if (mode != 3 && triviaPage != null) triviaPage.hidden();
        Button[] tabs = {tabMusic, tabMotion, tabCage, tabTrivia};
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setBackgroundResource(mode == i ? R.drawable.bg_btn_accent : R.drawable.bg_btn_ghost);
            tabs[i].setTextColor(mode == i ? C_BG : C_TEXT);
        }
        showPreview();
        // camera game: never let the screen dim or lock while this tab is active
        boolean game = mode == 2 || mode == 3;               // Chalk Cage and Trivia
        if (game) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        mainRoot.setKeepScreenOn(game);                      // view-level flag as well (survives window recreation)
        cagePreview.setKeepScreenOn(mode == 2);
        if (svc != null) svc.setScreenHold(game);             // and a screen wake lock held by the service
        refreshCageButtons();
    }

    private void openCage() {
        if (svc == null) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        svc.setMode(2);
        showTab(2);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> { if (svc != null && svc.cageMode()) buildControls(); }, 1500);   // zoom range known
    }

    // ---- full-screen camera view ----------------------------------------------------------------------

    private final android.os.Handler fullBarTimer = new android.os.Handler(android.os.Looper.getMainLooper());

    /** The full-screen control bar (arm, lock box, pause, rec, exit) always stays on screen; a tap only clears the hint. */
    private void showFullBar() {
        if (!inFullCage) return;
        findViewById(R.id.fullBar).setVisibility(View.VISIBLE);
        findViewById(R.id.fullTapHint).setVisibility(View.GONE);
    }

    private void moveVideoTo(android.widget.FrameLayout box) {
        if (cageVideo.getParent() == box) return;
        if (cageVideo.getParent() != null) ((ViewGroup) cageVideo.getParent()).removeView(cageVideo);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.gravity = Gravity.CENTER;
        box.addView(cageVideo, lp);
    }

    /**
     * Full screen video pane: starts as a translucent box (tap to reveal / hide the picture; sound and timing go on),
     * pinch to resize, drag to move. Size and position are remembered.
     */
    private void applyFullVideo() {
        if (!inFullCage || cageVideo.getParent() != fullVideoBox) return;
        Settings s = svc.settings;
        int sw = fullCage.getWidth() > 0 ? fullCage.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int sh = fullCage.getHeight() > 0 ? fullCage.getHeight() : getResources().getDisplayMetrics().heightPixels;
        float aspect = cageVideo.aspect() > 0 ? cageVideo.aspect() : 0.75f;
        int w = Math.round(sw * Math.max(0.2f, Math.min(1f, s.cageVideoW)));
        int h = Math.round(w / aspect);
        if (h > sh * 0.95f) { h = Math.round(sh * 0.95f); w = Math.round(h * aspect); }
        ViewGroup.LayoutParams blp = fullVideoBox.getLayoutParams();
        blp.width = w; blp.height = h;
        fullVideoBox.setLayoutParams(blp);
        fullVideoBox.setX(Math.max(0, Math.min(sw - w, s.cageVideoX * sw)));
        fullVideoBox.setY(Math.max(0, Math.min(sh - h, s.cageVideoY * sh)));
        cageVideo.setVisibility(fullVideoShown ? View.VISIBLE : View.GONE);
        fullVideoBox.setBackgroundColor(fullVideoShown ? 0xFF000000 : 0x55000000);
        fullVideoHint.setVisibility(fullVideoShown ? View.GONE : View.VISIBLE);
    }

    private void setupVideoPaneGestures() {
        android.view.ScaleGestureDetector sgd = new android.view.ScaleGestureDetector(this, new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(android.view.ScaleGestureDetector d) {
                if (svc == null) return true;
                svc.settings.cageVideoW = Math.max(0.2f, Math.min(1f, svc.settings.cageVideoW * d.getScaleFactor()));
                scaledThisTouch = true;
                applyFullVideo();
                return true;
            }
        });
        final float slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        fullVideoBox.setOnTouchListener((v, e) -> {
            sgd.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downRawX = e.getRawX(); downRawY = e.getRawY(); boxX0 = v.getX(); boxY0 = v.getY(); movedThisTouch = false; scaledThisTouch = false;
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (!sgd.isInProgress() && e.getPointerCount() == 1) {
                        float dx = e.getRawX() - downRawX, dy = e.getRawY() - downRawY;
                        if (Math.hypot(dx, dy) > slop) movedThisTouch = true;
                        if (movedThisTouch) {
                            int sw = fullCage.getWidth(), sh = fullCage.getHeight();
                            v.setX(Math.max(0, Math.min(sw - v.getWidth(), boxX0 + dx)));
                            v.setY(Math.max(0, Math.min(sh - v.getHeight(), boxY0 + dy)));
                        }
                    }
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (svc != null && fullCage.getWidth() > 0) {
                        svc.settings.cageVideoX = v.getX() / fullCage.getWidth();
                        svc.settings.cageVideoY = v.getY() / fullCage.getHeight();
                        if (movedThisTouch || scaledThisTouch) changed();
                    }
                    if (!movedThisTouch && !scaledThisTouch && e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                        fullVideoShown = !fullVideoShown; applyFullVideo(); showFullBar();
                    }
                    break;
            }
            return true;
        });
    }
    private float downRawX, downRawY, boxX0, boxY0;
    private boolean movedThisTouch, scaledThisTouch;

    private boolean hasVideo() { return svc != null && svc.settings.cageFollow && !svc.settings.cageVideoUri.isEmpty(); }
    private String videoLoaded = "";

    /** Prefer the copy inside the app; the picker URI only until the copy exists. */
    private android.net.Uri videoSource() {
        String local = svc.settings.cageVideoLocal;
        if (!local.isEmpty() && new java.io.File(local).exists()) return android.net.Uri.fromFile(new java.io.File(local));
        return android.net.Uri.parse(svc.settings.cageVideoUri);
    }

    /** Show / hide the video boxes and (re)load the chosen clip. */
    private void loadVideo() {
        boolean show = hasVideo();
        cageVideoBox.setVisibility(show && !inFullCage ? View.VISIBLE : View.GONE);
        fullVideoBox.setVisibility(show && inFullCage ? View.VISIBLE : View.GONE);
        if (svc != null) svc.videoPos = () -> show && cageVideo.isPlaying() ? cageVideo.getCurrentPosition() : -1;
        if (!show) { videoLoaded = ""; try { cageVideo.stopPlayback(); } catch (Exception ignored) {} return; }
        android.net.Uri src = videoSource();
        if (src.toString().equals(videoLoaded)) return;                 // already playing this source: do not restart it
        videoLoaded = src.toString();
        try { cageVideo.setSource(src); } catch (Exception e) { note("video: " + e.getMessage()); }
    }

    /** Plays the picked clip in a dialog so the player can check it is the right one before it is stored and analysed. */
    private void previewVideo(android.net.Uri u) {
        android.widget.VideoView vv = new android.widget.VideoView(this);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setBackgroundColor(0xFF000000);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320));
        lp.gravity = Gravity.CENTER;
        box.addView(vv, lp);
        vv.setOnPreparedListener(mp -> { mp.setLooping(true); vv.start(); });
        vv.setOnErrorListener((mp, what, extra) -> { note("video preview: cannot play (" + what + "/" + extra + ")"); return true; });
        box.setOnClickListener(v -> { if (vv.isPlaying()) vv.pause(); else vv.start(); });
        try { vv.setVideoURI(u); } catch (Exception e) { note("video preview: " + e.getMessage()); }
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.cage_video_preview)
                .setView(box)
                .setPositiveButton(R.string.cage_video_use, (d, w) -> {
                    svc.settings.cageVideoUri = u.toString();
                    svc.settings.cageVideoLocal = "";
                    svc.settingsChanged();
                    svc.loadVideoPoses(false);              // same file again = stored copy + saved poses, no re-analysis
                    loadVideo();
                    buildControls();
                })
                .setNeutralButton(R.string.cage_video_another, (d, w) -> pickVideo())
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dlg.setOnDismissListener(d -> { try { vv.stopPlayback(); } catch (Exception ignored) {} });
        dlg.show();
    }

    private void pickVideo() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, REQ_VIDEO); } catch (Exception e) { note("no file picker available: " + e.getMessage()); }
    }

    private RecordController recorder;

    /** Recordings kept for an upload that never happened are removed after a week. */
    private void cleanRecordings() {
        java.io.File[] fs = new java.io.File(getFilesDir(), "recordings").listFiles();
        java.util.Set<String> keep = UploadService.filesInUse(this);
        if (fs != null) for (java.io.File f : fs)
            if (!keep.contains(f.getAbsolutePath()) && f.lastModified() < System.currentTimeMillis() - 7 * 86_400_000L) f.delete();
        // Copies of phone videos whose upload never started (the app was closed mid-copy).
        java.io.File[] picked = new java.io.File(getFilesDir(), UploadService.PICKED_DIR).listFiles();
        if (picked != null) for (java.io.File f : picked)
            if (!keep.contains(f.getAbsolutePath()) && f.lastModified() < System.currentTimeMillis() - 3_600_000L) f.delete();
    }


    private void enterFullCage() {
        if (svc == null || svc.cage == null || inFullCage) return;
        inFullCage = true;
        if (hasVideo()) { cageVideoBox.setVisibility(View.GONE); fullVideoBox.setVisibility(View.VISIBLE); moveVideoTo(fullVideoBox); fullVideoShown = false; fullVideoBox.post(this::applyFullVideo); }
        findViewById(R.id.fullBar).setVisibility(View.VISIBLE);
        View hint = findViewById(R.id.fullTapHint);
        hint.setVisibility(View.VISIBLE);
        fullBarTimer.postDelayed(() -> hint.setVisibility(View.GONE), 4000);
        mainRoot.setVisibility(View.GONE);
        fullCage.setVisibility(View.VISIBLE);
        androidx.core.view.WindowInsetsControllerCompat ic = androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        ic.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        ic.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        showPreview();
        refreshCageButtons();
        updateCageStatus();
    }

    /** The window's top layer, where full-screen views go over everything. */
    ViewGroup screenRoot() { return (ViewGroup) mainRoot.getParent(); }

    /** Full screen hides the status and navigation bars (a swipe shows them for a moment), as full-screen Chalk Cage. */
    void immersive(boolean on) {
        androidx.core.view.WindowInsetsControllerCompat ic = androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (on) {
            ic.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            ic.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        } else ic.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
    }

    private void exitFullCage() {
        if (!inFullCage) return;
        recorder.stopIfRecording();
        inFullCage = false;
        fullCage.setVisibility(View.GONE);
        mainRoot.setVisibility(View.VISIBLE);
        if (hasVideo()) { fullVideoBox.setVisibility(View.GONE); cageVideoBox.setVisibility(View.VISIBLE); moveVideoTo(cageVideoBox); cageVideo.setVisibility(View.VISIBLE); }
        androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        showPreview();
    }

    private int pageNow = 0;
    private boolean onScreen = false;

    /** The camera feeds the preview that is visible, or none: a hidden one would hold up the pictures the game is judged by. */
    private void showPreview() {
        if (svc == null || svc.cage == null || !svc.cageMode()) return;
        svc.cage.attachPreview(!onScreen || inPip ? null : inFullCage ? fullPreview.getSurfaceProvider() : pageNow == P_SOURCE ? cagePreview.getSurfaceProvider() : null);
    }

    /** ARM/STOP in the full-screen bar mirrors the header button (same colours). */
    private void refreshFullArm() {
        if (svc == null) return;
        Button b = findViewById(R.id.btnFullArm);
        b.setText(svc.armed ? R.string.btn_stop : R.string.btn_arm_short);
        b.setBackgroundResource(svc.armed ? R.drawable.bg_btn_danger : R.drawable.bg_btn_go);
        b.setTextColor(C_BG);
    }

    private void refreshCageButtons() {
        if (svc == null) return;
        Settings s = svc.settings;
        btnCageLock.setText(s.cageLocked ? R.string.cage_unlock : R.string.cage_lock);
        btnCagePause.setText(s.cagePaused ? R.string.cage_resume : R.string.cage_pause);
        btnCagePause.setTextColor(s.cagePaused ? C_DANGER : C_TEXT);
        ((Button) findViewById(R.id.btnFullLock)).setText(s.cageLocked ? R.string.cage_unlock : R.string.cage_lock);
        refreshFullArm();
        ((Button) findViewById(R.id.btnFullPause)).setText(s.cagePaused ? R.string.cage_resume : R.string.cage_pause);
        for (CageOverlayView ov : new CageOverlayView[]{cageOverlay, fullOverlay}) {
            ov.locked = s.cageLocked;
            ov.box = new android.graphics.RectF(s.cageL, s.cageT, s.cageR, s.cageB);
            ov.invalidate();
        }
    }

    /** CHALK CAGE tab controls. */
    private void buildCageControls(Settings s) {
        // zoom: the camera's own range (ultra-wide phones go below 1x so the whole room fits)
        int zmin = 5, zmax = 80;
        if (svc.cage != null && svc.cage.running) { zmin = Math.round(svc.cage.zoomMin * 10); zmax = Math.round(svc.cage.zoomMax * 10); }
        addSeek(llCage, R.string.cage_zoom, 0, R.string.end_wide, R.string.end_tele, zmin, Math.max(zmin + 1, zmax),
                Math.max(zmin, Math.min(zmax, s.cageZoomX10)), v -> String.format(java.util.Locale.ROOT, "%.1f×", v / 10.0), v -> svc.setCageZoom(v));
        // always visible, never folded: these have gone missing in refactors before (CageTest guards CageSection)
        subTitle(llCage, R.string.cage_out_title);
        addCageItems(llCage, CageSection.outside(s, s.known()), this::buildControls);
        subTitle(llCage, R.string.cage_dance_title);
        addSwitch(llCage, R.string.cage_dance, R.string.x_cage_dance, s.cageDance, v -> { s.cageDance = v; changed(); buildControls(); });
        if (s.cageDance) {
            addSeek(llCage, R.string.cage_dance_grace, 0, R.string.end_sooner, R.string.end_rarer, 1, 30, s.cageDanceGraceS, v -> v + " s", v -> { s.cageDanceGraceS = v; changed(); });
            addSeek(llCage, R.string.cage_dance_move, 0, R.string.end_still, R.string.end_vigorous, 3, 60, s.cageDanceMovePct, v -> v + " %", v -> { s.cageDanceMovePct = v; changed(); });
        }
        subTitle(llCage, R.string.cage_follow_title);
        addSwitch(llCage, R.string.cage_follow, R.string.x_cage_follow, s.cageFollow, v -> { s.cageFollow = v; if (v) s.cageGest = false; changed(); if (v) svc.loadVideoPoses(false); loadVideo(); buildControls(); });
        if (s.cageFollow) {
            Button pick = ghostButton(R.string.cage_pick_video);
            pick.setOnClickListener(v -> pickVideo());
            llCage.addView(pick);
            tvFollowStatus = new TextView(this);
            tvFollowStatus.setTextColor(C_MUTED); tvFollowStatus.setTextSize(13); tvFollowStatus.setPadding(0, dp(4), 0, dp(4));
            llCage.addView(tvFollowStatus);
            hint(llCage, R.string.cage_video_tap);
            addSeek(llCage, R.string.cage_follow_strict, R.string.x_cage_follow_strict, R.string.end_strict, R.string.end_loose, 10, 70, s.cageFollowDeg, v -> v + "°", v -> { s.cageFollowDeg = v; changed(); });
            addSeek(llCage, R.string.cage_follow_grace, 0, R.string.end_sooner, R.string.end_rarer, 1, 15, s.cageFollowGraceS, v -> v + " s", v -> { s.cageFollowGraceS = v; changed(); });
            addSwitch(llCage, R.string.cage_follow_mirror, R.string.x_cage_follow_mirror, s.cageFollowMirror, v -> { s.cageFollowMirror = v; changed(); });
        }
        subTitle(llCage, R.string.gest_title);
        addSwitch(llCage, R.string.gest_switch, R.string.x_gest, s.cageGest, v -> {
            s.cageGest = v;
            if (v) { s.cageFollow = false; loadVideo(); }      // one set of poses at a time; dancing goes with either
            changed(); buildControls();
        });
        Button lib = ghostButton(R.string.gest_library);
        lib.setText(getString(R.string.gest_library) + "  ·  " + GestureLib.chosen(s.gestMine, s.gestPicked).size() + "/" + GestureLib.all(s.gestMine).size());
        lib.setOnClickListener(v -> showGestures());
        llCage.addView(lib);
        if (s.cageGest) {
            boolean hold = !s.cageDance && s.gestRule == GestureGame.UNTIL_RIGHT;      // with dance mode a gesture is always timed, and stays until done
            if (!s.cageDance)
                addChoice(llCage, R.string.gest_rule, new int[]{R.string.gest_rule_timed, R.string.gest_rule_fix}, s.gestRule, v -> { s.gestRule = v; changed(); buildControls(); });
            addSeek(llCage, R.string.gest_limit, 0, R.string.end_short, R.string.end_long, 1, 30, s.gestLimitS, v -> v + " s", v -> { s.gestLimitS = v; changed(); });
            if (hold) addSeek(llCage, R.string.gest_hold, 0, R.string.end_short, R.string.end_long, 1, 20, s.gestHoldS, v -> v + " s", v -> { s.gestHoldS = v; changed(); });
            else addSeek(llCage, R.string.gest_shock, 0, R.string.end_short, R.string.end_long, 1, 30, s.gestShockS, v -> v + " s", v -> { s.gestShockS = v; changed(); });
            addSeek(llCage, R.string.gest_pause, 0, R.string.end_short, R.string.end_long, 0, 30, s.gestPauseS, v -> v + " s", v -> { s.gestPauseS = v; changed(); });
            addSeek(llCage, R.string.gest_skip, R.string.x_gest_skip, R.string.end_sooner, R.string.end_later, GestureGame.SKIP_MIN_S, GestureGame.SKIP_MAX_S, s.gestSkipS,
                    v -> v + " s", v -> { s.gestSkipS = v; changed(); });
            addSeek(llCage, R.string.cage_follow_strict, 0, R.string.end_strict, R.string.end_loose, 15, 45, s.gestDeg, v -> v + "°", v -> { s.gestDeg = v; changed(); });
        }
        subTitle(llCage, R.string.mirror_switch);
        addSwitch(llCage, R.string.mirror_cam_cage, R.string.x_mirror_cam, svc.cameraOn(), v -> {
            svc.setCamera(v);
            buildControls();
            if (v) llCage.postDelayed(() -> { if (svc != null && svc.cameraOn() && onScreen) showQr(); }, 700);      // the address is there by then
        });
        if (svc.cameraOn()) {
            Button qr = ghostButton(R.string.mirror_qr);
            qr.setOnClickListener(v -> showQr());
            llCage.addView(qr);
        }
        subTitle(llCage, R.string.step4);
        addSwitch(llCage, R.string.cage_voice, 0, s.cageVoice, v -> { s.cageVoice = v; changed(); });
        addSwitch(llCage, R.string.cage_debug, R.string.x_cage_debug, s.cageDebug, v -> { s.cageDebug = v; changed(); });
        addSwitch(llCage, R.string.cage_notdet, 0, s.cageNotDetOut, v -> { s.cageNotDetOut = v; changed(); });
        addSeek(llCage, R.string.cage_outside_pct, 0, R.string.end_hand, R.string.end_body, 5, 80, s.cageOutsidePct, v -> v + " %", v -> { s.cageOutsidePct = v; changed(); });
        addSeek(llCage, R.string.cage_min_area, 0, R.string.end_small, R.string.end_big, 1, 30, s.cageMinAreaPct, v -> v + " %", v -> { s.cageMinAreaPct = v; changed(); });
    }

    /** Draws the "When outside the cage" controls CageSection lists (the Chalk Cage tab and the device Control page). */
    private void addCageItems(LinearLayout p, List<CageSection.Item> items, Runnable rebuild) {
        Settings s = svc.settings;
        for (CageSection.Item it : items) {
            DeviceCfg d = it.dev;
            switch (it.type) {
                case CageSection.MODE: {
                    int[] names = new int[CageSection.MODES.length];
                    for (int i = 0; i < names.length; i++) {
                        int m = CageSection.MODES[i];
                        names[i] = m == CageLogic.SHOCK_WHILE_OUTSIDE ? R.string.cage_mode_while : m == CageLogic.SHOCK_FULL ? R.string.cage_mode_full
                                : m == CageLogic.SHOCK_STOP_EARLY ? R.string.cage_mode_early : R.string.cage_mode_until;
                    }
                    addChoice(p, R.string.cage_out_mode, names, CageSection.modeIndex(s.cageShockMode), v -> { s.cageShockMode = CageSection.MODES[v]; changed(); rebuild.run(); });
                    break;
                }
                case CageSection.WARN:
                    addSeek(p, R.string.cage_warn_s, 0, R.string.end_sooner, R.string.end_rarer, CageLogic.WARN_MIN_S, CageLogic.WARN_MAX_S, CageLogic.clampWarn(s.cageWarnS),
                            v -> v + " s", v -> { s.cageWarnS = CageLogic.clampWarn(v); changed(); });
                    break;
                case CageSection.LENGTH:
                    addSeek(p, R.string.cage_shock_s, 0, R.string.end_short, R.string.end_long, 1, 120, s.cageShockS, v -> v + " s", v -> { s.cageShockS = v; changed(); }, C_POWER_COYOTE);
                    break;
                case CageSection.NO_DEVICE: hint(p, R.string.cage_out_nodev); break;
                case CageSection.DEVICE: {
                    TextView t = new TextView(this);
                    t.setText(d.title());
                    t.setTextColor(color(d.kind)); t.setTextSize(14); t.setTypeface(null, android.graphics.Typeface.BOLD);
                    t.setPadding(0, dp(12), 0, 0);
                    p.addView(t);
                    break;
                }
                case CageSection.SHOCK_OUT:
                    addSwitch(p, R.string.cage_shock_out, d.cageShockOut, v -> { d.cageShockOut = v; changed(); rebuild.run(); });
                    break;
                case CageSection.LEVEL:
                    addSeek(p, R.string.cage_out_level, 0, R.string.end_gentle, R.string.end_hard, 0, d.scale(), Math.max(0, d.cageLevel),
                            v -> v == 0 ? Lang.str(this, R.string.cage_max_n, CageOutputs.maxLevel(d.a)) : String.valueOf(Math.min(v, CageOutputs.maxLevel(d.a))),
                            v -> { d.cageLevel = v == 0 ? -1 : v; changed(); }, power(d.kind));
                    break;
                case CageSection.MAX_HINT: {
                    TextView t = new TextView(this);
                    t.setText(Lang.str(this, R.string.cage_max_low, CageOutputs.maxLevel(d.a)));
                    t.setTextColor(0xFFFFB300); t.setTextSize(12); t.setPadding(0, dp(4), 0, dp(4));
                    p.addView(t);
                    break;
                }
                case CageSection.VIB_IN: addSwitch(p, R.string.cage_vib_in, d.cageVibIn, v -> { d.cageVibIn = v; changed(); }); break;
                case CageSection.VIB_OUT: addSwitch(p, R.string.cage_vib_out, d.cageVibOut, v -> { d.cageVibOut = v; changed(); }); break;
                default: break;
            }
        }
    }

    // ---- gesture library -------------------------------------------------------------------------------

    private void showGestures() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(8));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(body);
        fillGestures(body);
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.gest_library).setView(sv)
                .setPositiveButton(android.R.string.ok, null).setOnDismissListener(d -> { if (svc != null) buildControls(); }).show();
    }

    private void fillGestures(LinearLayout body) {
        Settings s = svc.settings;
        body.removeAllViews();
        hint(body, R.string.gest_library_hint);
        java.util.List<Gesture> all = GestureLib.all(s.gestMine);
        java.util.Set<String> picked = GestureLib.ids(s.gestPicked);
        int[] titles = {R.string.gest_basic, R.string.gest_playful, R.string.gest_hard, R.string.gest_discipline};
        int cols = Math.max(3, Math.min(6, getResources().getConfiguration().screenWidthDp / 120));
        for (int k = 0; k < Gesture.KINDS; k++) {
            final int kind = k;
            subTitle(body, titles[k]);
            LinearLayout row = null;
            int n = 0;
            for (Gesture g : all) {
                if (g.kind != kind) continue;
                if (n++ % cols == 0) { row = new LinearLayout(this); body.addView(row); }
                row.addView(gestureCard(g, picked, body), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            for (; row != null && n % cols != 0; n++) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            Button make = ghostButton(R.string.gest_make);
            make.setOnClickListener(v -> {
                java.util.List<Gesture> now = GestureLib.all(s.gestMine);
                Gesture g = now.size() - GestureLib.BUILT_IN.length >= GestureLib.MAX_MINE ? null : GestureLib.make(kind, now, new java.util.Random());
                if (g == null) { android.widget.Toast.makeText(this, R.string.gest_none_left, android.widget.Toast.LENGTH_LONG).show(); return; }
                now.add(g);
                s.gestMine = GestureLib.saveMine(now);
                s.gestPicked += (s.gestPicked.isEmpty() ? "" : ",") + g.id;
                changed(); fillGestures(body);
            });
            body.addView(make);
        }
    }

    private View gestureCard(Gesture g, java.util.Set<String> picked, LinearLayout body) {
        Settings s = svc.settings;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(4), dp(6), dp(4), dp(6));
        View fig = new View(this) {
            private final android.graphics.Paint p = new android.graphics.Paint();
            @Override protected void onDraw(android.graphics.Canvas c) {
                float z = Math.min(getWidth(), getHeight());
                GestureFigure.draw(c, g.lm, (getWidth() - z) / 2, (getHeight() - z) / 2, z, card.isSelected() ? C_ACCENT : C_MUTED, p);
            }
        };
        card.addView(fig, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)));
        TextView name = new TextView(this);
        name.setText(svc.gestureName(this, g)); name.setTextSize(12); name.setGravity(android.view.Gravity.CENTER); name.setMinLines(2);
        card.addView(name);
        Runnable look = () -> {
            boolean on = card.isSelected();
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(10)); bg.setColor(on ? 0x2200E5FF : 0); bg.setStroke(dp(on ? 2 : 1), on ? C_ACCENT : 0xFF2A3142);
            card.setBackground(new android.graphics.drawable.InsetDrawable(bg, dp(3)));
            name.setTextColor(on ? C_TEXT : C_MUTED);
            name.setText((on ? "✓ " : "") + svc.gestureName(this, g));
            fig.invalidate();
        };
        card.setSelected(picked.contains(g.id));
        look.run();
        card.setOnClickListener(v -> {
            java.util.Set<String> ids = GestureLib.ids(s.gestPicked);
            if (!ids.remove(g.id)) ids.add(g.id);
            s.gestPicked = String.join(",", ids);
            card.setSelected(ids.contains(g.id));
            look.run(); changed();
        });
        if (g.mine()) card.setOnLongClickListener(v -> {
            new androidx.appcompat.app.AlertDialog.Builder(this).setMessage(Lang.str(this, R.string.gest_delete, svc.gestureName(this, g)))
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        java.util.List<Gesture> now = GestureLib.all(s.gestMine);
                        now.removeIf(x -> x.id.equals(g.id));
                        s.gestMine = GestureLib.saveMine(now);
                        java.util.Set<String> ids = GestureLib.ids(s.gestPicked);
                        ids.remove(g.id);
                        s.gestPicked = String.join(",", ids);
                        changed(); fillGestures(body);
                    }).setNegativeButton(android.R.string.cancel, null).show();
            return true;
        });
        return card;
    }

    void addChoice(LinearLayout parent, int labelRes, int[] optionRes, int current, IntConsumer onPick) {
        TextView tv = new TextView(this);
        tv.setTextColor(C_TEXT); tv.setTextSize(14); tv.setPadding(0, dp(10), 0, 0);
        tv.setText(labelRes);
        String[] names = new String[optionRes.length];
        for (int i = 0; i < optionRes.length; i++) names[i] = getString(optionRes[i]);
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(current, false);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { if (pos != current) onPick.accept(pos); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        parent.addView(tv);
        parent.addView(sp);
    }

    private void updateCageStatus() {
        Settings s = svc.settings;
        CageLogic.Out o = svc.cageOut;
        boolean cam = svc.cage != null && svc.cage.running;
        BeatService.CageLine line = svc.cageLine(this);
        String txt = line.text;
        int col = new int[]{C_MUTED, C_GO, 0xFFFFB300, C_POWER_COYOTE, C_ACCENT}[line.tone];
        Gesture gest = s.cageGest ? svc.gestures.now() : null;
        int match = PoseMatch.matchPct(svc.followErr);
        if (s.cageFollow && match >= 0 && o.state != CageLogic.SHOCK && o.state != CageLogic.WARNING) txt += "   " + Lang.str(this, R.string.cage_follow_match, match);
        tvCageStatus.setText(txt);
        tvCageStatus.setTextColor(col);
        if (s.cageFollow) {
            // video follows ARM: plays while armed (unless the player paused it by tapping), pauses when stopped
            if (hasVideo()) {
                if (svc.armed && !videoUserPaused && !cageVideo.isPlaying()) cageVideo.start();
                if (!svc.armed && cageVideo.isPlaying()) cageVideo.pause();
            }
            if (tvFollowStatus != null) {
                String fs = s.cageVideoUri.isEmpty() ? getString(R.string.cage_follow_none)
                        : svc.poseAnalysisPct >= 0 && svc.poseAnalysisPct < 100 ? Lang.str(this, R.string.cage_follow_analysing, svc.poseAnalysisPct)
                        : svc.poseRef != null ? Lang.str(this, R.string.cage_follow_ready, svc.poseRef.judged(), svc.poseRef.durationMs / 1000)
                        : svc.poseStatus.startsWith("error") ? Lang.str(this, R.string.cage_follow_failed, svc.poseStatus.substring(6).trim()) : "…";
                if (match >= 0) fs += "   " + Lang.str(this, R.string.cage_follow_match, match);
                else if (svc.poseRef != null && svc.armed) fs += "   " + getString(R.string.cage_follow_nojudge);
                tvFollowStatus.setText(fs);
            }
        }
        for (CageOverlayView ov : new CageOverlayView[]{cageOverlay, fullOverlay}) {
            ov.state = o.state; ov.detected = o.detected; ov.inside = o.inside; ov.shockLeft = o.shockLeft;
            if (svc.cage != null && svc.cage.aspect > 0) ov.aspect = svc.cage.aspect;
            ov.cx = svc.cageCx; ov.cy = svc.cageCy;
            ov.mask = s.cageDebug && svc.cage != null ? svc.cage.maskBitmap : null;
            ov.showMotion = cam && s.cageLocked && (s.cageDance || !s.cageGest);
            ov.gesture = gest; ov.gestName = gest == null ? "" : svc.gestureName(this, gest);
            ov.gestLeft = svc.gestures.left; ov.gestShare = svc.gestures.share(); ov.gestDone = svc.gestures.recognised(); ov.gestShock = svc.gestures.shocking(); ov.gestRight = svc.gestures.right; ov.gestMatch = PoseMatch.matchPct(svc.gestures.off);
            if (s.pawCage && s.cageDance) {                       // the buttons judge the dance: their amount on the meter, a chip each
                ButtonRule.Result pr = svc.pawRule;
                ov.motion = pr.paused ? 0 : pr.amount; ov.motionMin = s.pawSensPct / 100.0; ov.motionFull = 1.0;
                ov.chips = svc.pawChips(this);
                ov.chipsTop = ov == fullOverlay && fullTL.getHeight() > 0 ? fullTL.getBottom() + 10 : 62;
            } else {
                ov.motion = svc.cageMotion; ov.motionMin = s.cageDanceMovePct / 100.0; ov.motionFull = 0.6;
                ov.chips = null;
            }
            ov.danceMode = s.cageDance; ov.danceShock = o.danceShock; ov.stillS = o.stillS; ov.graceS = s.cageDanceGraceS;
            ov.invalidate();
        }
        if (inFullCage) {
            // corner HUD: top-left = status; bottom-left = devices + rules; bottom-right = timers + flags
            fullTL.setText(txt); fullTL.setTextColor(col);
            StringBuilder lv = new StringBuilder(), caps = new StringBuilder();
            boolean anyShock = false, anyOpo = false, opoOut = false;
            for (BleDevice d : svc.connected()) {
                lv.append(lv.length() == 0 ? "" : "  ").append(d.cfg.tag()).append(' ').append(Math.max(0, d.strength)).append(d.strength > 0 && Settings.estim(d.kind) ? "⚡" : "");
                if (Settings.estim(d.kind)) {
                    if (d.cfg.cageShockOut) { anyShock = true; caps.append(caps.length() == 0 ? "" : "/").append(CageOutputs.shockLevel(d.cfg, d.cfg.a)); }
                } else { anyOpo = true; opoOut |= d.cfg.cageVibOut; }
            }
            boolean fixed = CageLogic.fixedLength(s.cageShockMode);
            String outShock = !anyShock ? getString(R.string.hud_out_none)
                    : fixed ? Lang.str(this, R.string.hud_shock, caps.toString(), s.cageShockS) : getString(R.string.hud_out_until) + " ⚡" + caps;
            String outLine = Lang.str(this, R.string.hud_out, outShock) + (anyOpo ? " · " + getString(opoOut ? R.string.hud_opo_on : R.string.hud_opo_off) : "");
            fullBL.setText(String.format(java.util.Locale.ROOT, "%s\n%s\n%s%s",
                    lv.length() == 0 ? "--" : lv,
                    outLine, Lang.str(this, R.string.hud_warn, CageLogic.clampWarn(s.cageWarnS)),
                    s.cageDance ? "\n" + Lang.str(this, R.string.hud_dance, s.pawCage ? s.pawSensPct : s.cageDanceMovePct, s.cageDanceGraceS) + (s.pawCage ? " 🐾" : "") : ""));
            String timers = o.state == CageLogic.SHOCK ? (fixed ? String.format(java.util.Locale.ROOT, "⚡ %.0f s", o.shockLeft) : "⚡")
                    : o.state == CageLogic.WARNING ? String.format(java.util.Locale.ROOT, "⚠ %.0f s", o.warnLeft)
                    : s.cageFollow && o.offS > 0.3 ? String.format(java.util.Locale.ROOT, "🎯 %.0f / %d s", o.offS, s.cageFollowGraceS)
                    : s.cageDance && o.stillS > 0.5 ? String.format(java.util.Locale.ROOT, "💃 %.0f / %d s", o.stillS, s.cageDanceGraceS) : "";
            if (s.cageFollow && match >= 0) timers = (timers.isEmpty() ? "" : timers + "  ") + Lang.str(this, R.string.cage_follow_match, match);
            fullBR.setText((timers.isEmpty() ? "" : timers + "\n") + (s.cagePaused ? getString(R.string.hud_paused) + "\n" : "") + getString(s.cageLocked ? R.string.hud_locked : R.string.hud_editing)
                    + "\n" + getString(svc.armed ? R.string.hud_armed : R.string.hud_not_armed) + "\n" + Lang.str(this, R.string.hud_zoom, s.cageZoomX10 / 10.0));
        }
    }

    // ---- controls ---------------------------------------------------------------------------------

    private void buildControls() {
        Settings s = svc.settings;
        for (LinearLayout l : new LinearLayout[]{llTiming, llApp, llAudio, llMotion, llCage}) l.removeAllViews();
        showTab(s.mode);
        buildMotionControls(s);
        buildCageControls(s);
        triviaPage.build();
        buildPawControls();
        // source: music
        addSwitch(llAudio, R.string.mic_fallback, R.string.x_mic_fallback, s.micFallback, v -> { s.micFallback = v; changed(); });
        addSwitch(llAudio, R.string.motion_switch, R.string.x_motion, s.screenMotion, v -> { svc.setScreenMotion(v); buildControls(); });
        if (s.screenMotion)
            addSeek(llAudio, R.string.motion_sens, 0, R.string.end_strict, R.string.end_eager, 1, 10, s.motionSens, v -> v + " / 10", v -> { s.motionSens = v; changed(); });
        TextView tvDip = label(R.string.dip_mode, R.string.x_dip);
        Spinner spDip = new Spinner(this);
        ArrayAdapter<String> adDip = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, new String[]{
                getString(R.string.dip_off), getString(R.string.dip_vote), getString(R.string.dip_fire)});
        adDip.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spDip.setAdapter(adDip);
        spDip.setSelection(s.dipMode, false);
        spDip.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == s.dipMode) return;
                svc.setDipMode(pos); buildControls();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        llAudio.addView(tvDip);
        hint(llAudio, R.string.x_dip);
        llAudio.addView(spDip);
        if (s.dipMode != 0 && s.pawHit) hint(llAudio, R.string.dip_by_paws);
        if (s.dipMode != 0 && !s.pawHit)
            addSeek(llAudio, R.string.dip_thr, 0, R.string.end_still, R.string.end_vigorous, 3, 60, s.dipThrX10, v -> String.format(java.util.Locale.ROOT, "%.1f m/s²", v / 10.0), v -> { s.dipThrX10 = v; changed(); });
        Button rot = ghostButton(R.string.btn_rotate);
        rot.setOnClickListener(v -> { svc.tracker.rotateDownbeat(); svc.log("downbeat -> beat " + (svc.tracker.downbeatPhase() + 1)); });
        llAudio.addView(rot);
        // general settings
        addSeek(llTiming, R.string.timing_latency, R.string.x_latency, R.string.end_earlier, R.string.end_later, 0, 400, s.latencyMs, v -> v + " ms", v -> { s.latencyMs = v; changed(); });
        addSeek(llTiming, R.string.timing_bpm_lo, R.string.x_tempo_points, R.string.end_slow, R.string.end_fast, 60, 200, (int) s.bpmLo, v -> v + " BPM",
                v -> { s.bpmLo = Math.min(v, s.bpmHi - 1); changed(); });
        addSeek(llTiming, R.string.timing_bpm_hi, 0, R.string.end_slow, R.string.end_fast, 61, 220, (int) s.bpmHi, v -> v + " BPM",
                v -> { s.bpmHi = Math.max(v, s.bpmLo + 1); changed(); });
        addSwitch(llApp, R.string.pip_switch, R.string.x_pip, s.pip, v -> { s.pip = v; changed(); refreshPipParams(); });
        addSwitch(llApp, R.string.mirror_switch, R.string.x_mirror, svc.mirrorOn(), v -> { svc.setMirror(v); buildControls(); });
        if (svc.mirrorOn()) addSwitch(llApp, R.string.mirror_cam, R.string.x_mirror_cam, svc.cameraOn(), v -> { svc.setCamera(v); buildControls(); });
        llMirror = new LinearLayout(this);
        llMirror.setOrientation(LinearLayout.VERTICAL);
        llMirror.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        llApp.addView(llMirror);
        mirrorShown = null;
        showMirror();
        addSwitch(llApp, R.string.ble_bond, R.string.x_ble_bond, s.bleBond, v -> { s.bleBond = v; changed(); });
        buildControl();
    }

    private LinearLayout llMirror;
    private TextView tvMirror;
    private String mirrorShown;                    // what the block was drawn for: the QR code is only redrawn for a new address

    private androidx.appcompat.app.AlertDialog camAsk;
    private String camAskFor = "";

    /** Another screen would like to see the camera: ask here, once per screen. */
    private void askCamera() {
        CameraShare.Ask a = onScreen && !inPip ? svc.cameraAsking() : null;
        if (camAsk != null && (a == null || !a.id.equals(camAskFor))) { camAsk.dismiss(); camAsk = null; }     // it left, or the camera was switched off
        if (a == null || camAsk != null) return;
        camAskFor = a.id;
        camAsk = new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.cam_ask)
                .setMessage(Lang.str(this, R.string.cam_ask_text, a.number)).setCancelable(false)
                .setPositiveButton(R.string.cam_allow, (d, w) -> { if (svc != null) svc.answerCamera(a, true); camAsk = null; })
                .setNegativeButton(R.string.cam_deny, (d, w) -> { if (svc != null) svc.answerCamera(a, false); camAsk = null; }).show();
    }

    /** The QR code right where the game is set up. */
    private void showQr() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL); box.setGravity(android.view.Gravity.CENTER_HORIZONTAL); box.setPadding(dp(20), dp(8), dp(20), 0);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        drawQr(box, svc.mirrorUrl);
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.mirror_cam_cage).setView(sv).setPositiveButton(android.R.string.ok, null).show();
    }

    /** The second screen's QR code, address and viewer count, under its switch. */
    private void showMirror() {
        if (svc == null || llMirror == null) return;
        String url = svc.mirrorUrl, want = !svc.mirrorOn() ? "" : url == null ? "wait" : url;
        if (!want.equals(mirrorShown)) {
            mirrorShown = want;
            llMirror.removeAllViews();
            tvMirror = null;
            if (want.isEmpty()) return;
            drawQr(llMirror, url);
            if (url == null) return;
            tvMirror = new TextView(this);
            tvMirror.setTextColor(C_MUTED); tvMirror.setTextSize(13); tvMirror.setPadding(0, 0, 0, dp(10));
            llMirror.addView(tvMirror);
        }
        if (tvMirror != null) tvMirror.setText(Lang.str(this, R.string.mirror_viewers, svc.mirrorViewers()) + (svc.cameraOn() ? "  ·  📷 " + svc.cameraViewers() : ""));
    }

    private void drawQr(LinearLayout into, String url) {
        if (url == null) { hint(into, R.string.mirror_no_wifi); return; }
        hint(into, R.string.mirror_open);
        android.graphics.Bitmap qr = qr(url);
        if (qr != null) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(), qr);
            d.setFilterBitmap(false);          // keep the squares sharp
            iv.setImageDrawable(d);
            iv.setContentDescription(url);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(250), dp(250));   // the long code makes a denser picture
            lp.topMargin = dp(10);
            into.addView(iv, lp);
        }
        TextView tv = new TextView(this);
        tv.setText(url.replace("http://", "")); tv.setTextColor(C_ACCENT); tv.setTextSize(15); tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextIsSelectable(true); tv.setTextDirection(View.TEXT_DIRECTION_LTR); tv.setGravity(android.view.Gravity.CENTER);
        tv.setPadding(0, dp(10), 0, dp(4));
        into.addView(tv);
    }

    private static android.graphics.Bitmap qr(String text) {
        try {
            com.google.zxing.common.BitMatrix m = new com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0);
            int w = m.getWidth(), h = m.getHeight();
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) px[y * w + x] = m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
            return android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888);
        } catch (com.google.zxing.WriterException e) { return null; }
    }

    // ---- control page: one box at a time -------------------------------------------------------------

    static int color(String kind) { return "coyote".equals(kind) ? C_COYOTE : "yokonex".equals(kind) ? C_YOKONEX : C_OPOSSUM; }
    static int power(String kind) { return "coyote".equals(kind) ? C_POWER_COYOTE : "yokonex".equals(kind) ? C_POWER_YOKONEX : C_POWER_OPOSSUM; }

    private void pickKind(String kind) { selKind = kind; if (svc != null) buildControl(); }

    /** Jump to a box's dials (header chip, CONNECT page). */
    private void openDevice(DeviceCfg c) {
        selKind = c.kind; selAddr.put(c.kind, c.addr);
        buildControl();
        showPage(P_CONTROL);
    }

    private List<DeviceCfg> boxes(String kind) {
        List<DeviceCfg> out = new ArrayList<>();
        for (DeviceCfg c : svc.settings.known()) if (c.kind.equals(kind)) out.add(c);
        return out;
    }

    private DeviceCfg selected() {
        List<DeviceCfg> l = boxes(selKind);
        for (DeviceCfg c : l) if (c.addr.equals(selAddr.get(selKind))) return c;
        for (DeviceCfg c : l) { BleDevice d = svc.devices.get(c.addr); if (d != null && d.connected) return c; }
        return l.isEmpty() ? null : l.get(0);
    }

    private String controlShown = "";              // what the page was built for: rebuilt only when that changes
    private String controlKey() {
        StringBuilder sb = new StringBuilder(selKind);
        for (DeviceCfg c : svc.settings.known()) {
            BleDevice d = svc.devices.get(c.addr);
            sb.append('|').append(c.addr).append(d != null && d.connected).append(c.enabled);
        }
        return sb.toString();
    }

    private void buildControl() {
        controlShown = controlKey();
        outSelected = null; tvMoveDelay = null;
        int[] tabs = {R.id.tabCoyote, R.id.tabYokonex, R.id.tabOpossum};
        for (int i = 0; i < 3; i++) {
            String k = Settings.KINDS.get(i);
            Button b = findViewById(tabs[i]);
            int n = boxes(k).size();
            boolean on = k.equals(selKind);
            b.setText(DeviceCfg.kindName(k) + (n > 1 ? " ×" + n : ""));
            b.setSelected(on);
            b.setBackground(chipBg(on, color(k)));
            b.setTextColor(on ? C_BG : C_TEXT);
        }
        DeviceCfg c = selected();
        buildPicker(c);
        llControl.removeAllViews();
        if (c == null) {
            LinearLayout card = card(0, 0);
            hint(card, R.string.no_devices);
            Button go = ghostButton(R.string.step1);
            go.setOnClickListener(v -> showPage(P_CONNECT));
            card.addView(go);
            return;
        }
        BleDevice d = svc.devices.get(c.addr);
        boolean up = d != null && d.connected;

        // who it is
        LinearLayout who = card(0, 0);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.EditText et = new android.widget.EditText(this);
        et.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        et.setHint(R.string.dev_name); et.setHintTextColor(C_MUTED); et.setTextColor(C_TEXT); et.setTextSize(15);
        et.setSingleLine(true); et.setText(c.nick);
        et.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        et.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(24)});
        et.setContentDescription(getString(R.string.dev_name));
        et.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence q, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence q, int a, int b, int n) {}
            @Override public void afterTextChanged(android.text.Editable e) { c.nick = e.toString(); changed(); buildPicker(c); }
        });
        row.addView(et, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (up) row.addView(testButton(c));
        who.addView(row);
        TextView info = new TextView(this);
        info.setTextColor(up ? C_GO : C_MUTED); info.setTextSize(13); info.setPadding(dp(4), dp(4), 0, 0);
        info.setText(deviceInfo(c, d));
        who.addView(info);
        if (up) {
            addSwitch(who, c.enabled ? R.string.dev_pulse_on : R.string.dev_pulse_off, c.enabled, v -> svc.setDeviceEnabled(c, v));
            outSelected = new OutputView(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
            lp.topMargin = dp(6);
            who.addView(outSelected, lp);
        }

        // how strong
        LinearLayout str = card(R.string.sec_strength, color(c.kind));
        if ("yokonex".equals(c.kind)) hint(str, R.string.yk_hint);
        boolean vib = "opossum".equals(c.kind);
        addSwitch(str, vib ? R.string.vib_both_motors : R.string.coy_channel_b, R.string.x_both, c.second, v -> { c.second = v; changed(); buildControl(); });
        if (c.second) addSwitch(str, R.string.link_ab, R.string.x_link, c.link, v -> { c.setLinked(v); changed(); buildControl(); });
        addSwitch(str, vib ? R.string.vib_follow : R.string.coy_auto, vib ? R.string.x_vib_follow : R.string.x_auto, c.follow, v -> { c.follow = v; changed(); buildControl(); });
        boolean split = c.second && !c.link;
        int one = c.second ? R.string.chan_ab : R.string.chan_a;
        strengthDials(str, c, c.a, split ? R.string.chan_a : one);
        if (split) strengthDials(str, c, c.b, R.string.chan_b);

        // how it feels
        LinearLayout feel = fold(R.string.sec_feel, color(c.kind), openFeel, v -> openFeel = v);
        feelDials(feel, c, c.a, split ? R.string.chan_a : one);
        if (split) feelDials(feel, c, c.b, R.string.chan_b);
        for (DeviceCfg o : boxes(c.kind)) if (o != c) {
            Button b = ghostButton(R.string.copy_feel);
            b.setAllCaps(false);
            b.setText(Lang.str(this, R.string.copy_feel, o.title()));
            b.setOnClickListener(v -> { c.copyFeel(o); changed(); buildControl(); });
            feel.addView(b);
        }

        // when it fires: the rules of the source picked in step 2
        LinearLayout p = fold(R.string.sec_fires, color(c.kind), openFires, v -> openFires = v);
        Settings s = svc.settings;
        if (s.mode == 1) {
            addGyroWave(p, vib ? Waveforms.OPOSSUM : Waveforms.COYOTE, c.a, split ? R.string.chan_a : one);
            if (split) addGyroWave(p, vib ? Waveforms.OPOSSUM : Waveforms.COYOTE, c.b, R.string.chan_b);
        }
        if (s.mode != 2) hint(p, vib ? R.string.rules_vib : R.string.rules_estim);
        if (s.mode == 0) { if (vib) musicRulesVib(p, s); else musicRulesEstim(p, s); }
        else if (s.mode == 1) gyroRules(p, s, vib);
        else {
            // Chalk Cage: the same per-box controls (same prefs) as the cage tab's "When outside the cage"
            subTitle(p, R.string.cage_out_title);
            addCageItems(p, CageSection.forDevice(c), this::buildControl);
            if (!vib && (s.cageDance || s.cageFollow || s.cageGest)) {
                boolean yk = "yokonex".equals(c.kind);
                addSeek(p, yk ? R.string.yk_dance_level : R.string.cage_dance_level, 0, R.string.end_gentle, R.string.end_hard, 0, c.scale(), Math.max(0, c.danceLevel),
                        v -> v == 0 ? getString(R.string.cage_same_level) : String.valueOf(v), v -> { c.danceLevel = v == 0 ? -1 : v; changed(); }, power(c.kind));
            }
        }
    }

    /** One chip per box of this kind, plus the way to connect another. */
    private void buildPicker(DeviceCfg sel) {
        llPicker.removeAllViews();
        List<DeviceCfg> l = boxes(selKind);
        if (l.isEmpty()) return;
        LinearLayout row = null;
        for (int i = 0; i <= l.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setPadding(0, dp(8), 0, 0);
                llPicker.addView(row);
            }
            DeviceCfg c = i < l.size() ? l.get(i) : null;
            boolean on = c != null && c == sel;
            BleDevice d = c == null ? null : svc.devices.get(c.addr);
            Button b = new Button(this);
            b.setAllCaps(false); b.setStateListAnimator(null); b.setTextSize(14); b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setBackground(chipBg(on, color(selKind)));
            b.setTextColor(on ? C_BG : c == null || d != null && d.connected ? C_TEXT : C_MUTED);
            b.setSelected(on);
            b.setText(c == null ? "+ " + getString(R.string.nav_connect) : c.nick.trim().isEmpty() ? c.label() : c.tag() + " · " + c.nick.trim());
            b.setOnClickListener(v -> { if (c == null) showPage(P_CONNECT); else { selAddr.put(selKind, c.addr); buildControl(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1);
            if (i % 2 == 1) lp.setMarginStart(dp(8));
            row.addView(b, lp);
        }
        if (l.size() % 2 == 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));     // keep a lone chip at half width
    }

    private android.graphics.drawable.Drawable chipBg(boolean on, int color) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setColor(on ? color : 0xFF12151E);
        g.setStroke(dp(1), on ? color : 0xFF2B3550);
        return g;
    }

    private Button testButton(DeviceCfg c) {
        Button b = ghostButton(R.string.btn_test);
        b.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        b.setTextSize(12);
        b.setOnClickListener(v -> svc.testPulse(svc.devices.get(c.addr)));
        return b;
    }

    /** e.g. "connected 82% · paired · …4F:A2": the end of the address tells boxes with the same name apart. */
    private String deviceInfo(DeviceCfg c, BleDevice d) {
        String id = " · …" + c.addr.substring(Math.max(0, c.addr.length() - 5));
        if (d == null) return getString(R.string.remembered) + id;
        if (d.sim()) return "✓ " + getString(R.string.sim_state);
        if (d.connected) return "✓ " + getString(R.string.connected) + (d.battery >= 0 ? " " + d.battery + "%" : "") + (d.bonded() ? " · " + getString(R.string.paired) : "") + id;
        return getString(d.waiting ? R.string.waiting_dev : R.string.connecting) + id;
    }

    private LinearLayout card(int titleRes, int color) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundResource(R.drawable.bg_card);
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        if (titleRes != 0) {
            TextView tv = new TextView(this);
            tv.setText(titleRes); tv.setTextColor(color); tv.setTextSize(16); tv.setTypeface(null, android.graphics.Typeface.BOLD);
            l.addView(tv);
        }
        llControl.addView(l, lp);
        return l;
    }

    /** A card whose body opens and closes; returns the body. */
    private LinearLayout fold(int titleRes, int color, boolean open, java.util.function.Consumer<Boolean> remember) {
        LinearLayout card = card(0, 0);
        TextView tv = new TextView(this);
        String title = getString(titleRes);
        tv.setText((open ? "▾  " : "▸  ") + title);
        tv.setTextColor(color); tv.setTextSize(16); tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setMinHeight(dp(44));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(open ? View.VISIBLE : View.GONE);
        tv.setOnClickListener(v -> {
            boolean now = body.getVisibility() != View.VISIBLE;
            body.setVisibility(now ? View.VISIBLE : View.GONE);
            tv.setText((now ? "▾  " : "▸  ") + title);
            remember.accept(now);
        });
        card.setPadding(dp(14), dp(2), dp(14), dp(6));
        card.addView(tv);
        card.addView(body);
        return body;
    }

    /** Music rules shared by every Coyote and YokoNex. */
    private void musicRulesEstim(LinearLayout p, Settings s) {
        if (s.screenMotion) addSwitch(p, R.string.motion_coyote, 0, s.motionCoyote, v -> { s.motionCoyote = v; changed(); });
        if (s.dipMode == 2) addSwitch(p, R.string.dip_coyote, 0, s.dipCoyote, v -> { s.dipCoyote = v; changed(); });
        addSwitch(p, R.string.move_delay, R.string.x_move_delay, s.moveDelayOn, v -> { svc.setMoveDelay(v); buildControls(); });
        tvMoveDelay = null;
        if (s.moveDelayOn) {
            tvMoveDelay = new TextView(this);
            tvMoveDelay.setTextColor(C_GO); tvMoveDelay.setTextSize(12); tvMoveDelay.setTypeface(android.graphics.Typeface.MONOSPACE);
            tvMoveDelay.setPadding(0, dp(4), 0, dp(4));
            p.addView(tvMoveDelay);
            addSeek(p, R.string.move_delay_max, 0, R.string.end_sooner, R.string.end_rarer, 5, 300, s.moveDelayMaxS, v -> v + " s", v -> { s.moveDelayMaxS = v; changed(); });
            addSwitch(p, R.string.move_delay_random, R.string.x_move_delay_random, s.moveDelayRandom, v -> { s.moveDelayRandom = v; changed(); buildControls(); });
            if (s.moveDelayRandom)
                addSwitch(p, R.string.move_delay_show, R.string.x_move_delay_show, s.moveDelayShowLimit, v -> { s.moveDelayShowLimit = v; changed(); });
            addSeek(p, R.string.move_delay_need, 0, R.string.end_still, R.string.end_vigorous, 5, 100, s.moveDelayNeedPct, v -> v + " %", v -> { s.moveDelayNeedPct = v; changed(); });
            addSwitch(p, R.string.move_delay_final, R.string.x_move_delay_final, s.moveDelayFinal, v -> { s.moveDelayFinal = v; changed(); buildControls(); });
            if (s.moveDelayFinal)
                addSeek(p, R.string.move_delay_shock, 0, R.string.end_short, R.string.end_long, 1, 30, s.moveDelayShockS, v -> v + " s", v -> { s.moveDelayShockS = v; changed(); }, C_POWER_COYOTE);
        }
        addSeek(p, R.string.sens_level, R.string.x_sens, R.string.end_strict, R.string.end_eager, 1, 10, s.coyoteSens, v -> v + " / 10", v -> { s.coyoteSens = v; changed(); });
        addRate(p, s.coyotePulseRate, v -> { s.coyotePulseRate = v; changed(); });
        addSeek(p, R.string.bpm_min, R.string.x_bpm_range, R.string.end_slow, R.string.end_fast, 60, 220, s.coyoteBpmMin, v -> v <= 60 ? getString(R.string.bpm_any) : v + " BPM",
                v -> { s.coyoteBpmMin = v; if (s.coyoteBpmMax < v) s.coyoteBpmMax = v; changed(); });
        addSeek(p, R.string.bpm_max, 0, R.string.end_slow, R.string.end_fast, 60, 220, s.coyoteBpmMax, v -> v >= 220 ? getString(R.string.bpm_any) : v + " BPM",
                v -> { s.coyoteBpmMax = v; if (s.coyoteBpmMin > v) s.coyoteBpmMin = v; changed(); });
        TextView tvTimer = label(R.string.coy_timer, R.string.x_timer);
        Spinner spTimer = new Spinner(this);
        ArrayAdapter<String> adTimer = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, new String[]{
                getString(R.string.timer_off), getString(R.string.timer_peak), getString(R.string.timer_random)});
        adTimer.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spTimer.setAdapter(adTimer);
        spTimer.setSelection(s.coyoteTimerMode, false);
        spTimer.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == s.coyoteTimerMode) return;
                s.coyoteTimerMode = pos; changed(); buildControls();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        p.addView(tvTimer);
        hint(p, R.string.x_timer);
        p.addView(spTimer);
        if (s.coyoteTimerMode != 0)
            addSwitch(p, R.string.timer_pause_move, R.string.x_timer_pause_move, s.timerPauseOnMove, v -> { s.timerPauseOnMove = v; changed(); });
        if (s.coyoteTimerMode == 1)
            addSeek(p, R.string.coy_max_wait, 0, R.string.end_sooner, R.string.end_rarer, 5, 300, s.coyoteMaxWaitS, v -> v + " s", v -> { s.coyoteMaxWaitS = v; changed(); });
        if (s.coyoteTimerMode == 2) {
            addSeek(p, R.string.timer_rand_min, 0, R.string.end_sooner, R.string.end_rarer, 1, 600, s.coyoteRandMinS, v -> v + " s",
                    v -> { s.coyoteRandMinS = v; if (s.coyoteRandMaxS < v) s.coyoteRandMaxS = v; changed(); });
            addSeek(p, R.string.timer_rand_max, 0, R.string.end_sooner, R.string.end_rarer, 1, 600, s.coyoteRandMaxS, v -> v + " s",
                    v -> { s.coyoteRandMaxS = v; if (s.coyoteRandMinS > v) s.coyoteRandMinS = v; changed(); });
        }
    }

    /** Music rules shared by every Opossum. */
    private void musicRulesVib(LinearLayout p, Settings s) {
        if (s.screenMotion) addSwitch(p, R.string.motion_opossum, 0, s.motionOpossum, v -> { s.motionOpossum = v; changed(); });
        if (s.dipMode == 2) addSwitch(p, R.string.dip_opossum, 0, s.dipOpossum, v -> { s.dipOpossum = v; changed(); });
        addSwitch(p, R.string.vib_any_music, R.string.x_vib_any, s.vibAnyMusic, v -> { s.vibAnyMusic = v; changed(); buildControls(); });
        if (!s.vibAnyMusic) {
            addSeek(p, R.string.sens_level, R.string.x_sens, R.string.end_strict, R.string.end_eager, 1, 10, s.vibSens, v -> v + " / 10", v -> { s.vibSens = v; changed(); });
            addRate(p, s.vibPulseRate, v -> { s.vibPulseRate = v; changed(); });
            addSeek(p, R.string.bpm_min, R.string.x_bpm_range, R.string.end_slow, R.string.end_fast, 60, 220, s.vibBpmMin, v -> v <= 60 ? getString(R.string.bpm_any) : v + " BPM",
                    v -> { s.vibBpmMin = v; if (s.vibBpmMax < v) s.vibBpmMax = v; changed(); });
            addSeek(p, R.string.bpm_max, 0, R.string.end_slow, R.string.end_fast, 60, 220, s.vibBpmMax, v -> v >= 220 ? getString(R.string.bpm_any) : v + " BPM",
                    v -> { s.vibBpmMax = v; if (s.vibBpmMin > v) s.vibBpmMin = v; changed(); });
        }
    }

    private void gyroRules(LinearLayout p, Settings s, boolean vib) {
        if (!vib) {
            addRelation(p, R.string.rel_tilt, true, s.coyoteTiltRel, v -> { s.coyoteTiltRel = v; changed(); });
            addRelation(p, R.string.rel_move, false, s.coyoteMoveRel, v -> { s.coyoteMoveRel = v; changed(); });
            return;
        }
        TextView tvConst = new TextView(this);
        tvConst.setTextColor(C_TEXT); tvConst.setTextSize(14); tvConst.setPadding(0, dp(10), 0, 0);
        tvConst.setText(R.string.vib_gyro_const);
        Spinner spConst = new Spinner(this);
        ArrayAdapter<String> adConst = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, new String[]{
                getString(R.string.vib_gyro_follow), getString(R.string.vib_gyro_on), getString(R.string.vib_gyro_off)});
        adConst.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spConst.setAdapter(adConst);
        spConst.setSelection(s.vibGyroConst, false);
        spConst.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == s.vibGyroConst) return;
                s.vibGyroConst = pos; changed(); buildControls();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        p.addView(tvConst);
        p.addView(spConst);
        if (s.vibGyroConst == 0) {
            addRelation(p, R.string.rel_tilt, true, s.vibTiltRel, v -> { s.vibTiltRel = v; changed(); });
            addRelation(p, R.string.rel_move, false, s.vibMoveRel, v -> { s.vibMoveRel = v; changed(); });
        }
    }

    /** GYRO source: calibration of the sensors. How each device follows them is on its own page. */
    private void buildMotionControls(Settings s) {
        addSeek(llMotion, R.string.tilt_dead, 0, R.string.end_flat, R.string.end_upright, 0, 45, s.tiltDeadDeg, v -> v + "°",
                v -> { s.tiltDeadDeg = v; if (s.tiltMaxDeg <= v) s.tiltMaxDeg = v + 5; changed(); });
        addSeek(llMotion, R.string.tilt_full, 0, R.string.end_flat, R.string.end_upright, 5, 90, s.tiltMaxDeg, v -> v + "°",
                v -> { s.tiltMaxDeg = v; if (s.tiltDeadDeg >= v) s.tiltDeadDeg = Math.max(0, v - 5); changed(); });
        addSeek(llMotion, R.string.move_full, 0, R.string.end_still, R.string.end_vigorous, 5, 150, s.moveFullX10, v -> String.format(java.util.Locale.ROOT, "%.1f m/s²", v / 10.0),
                v -> { s.moveFullX10 = v; changed(); });
        addSeek(llMotion, R.string.gyro_full, 0, R.string.end_still, R.string.end_vigorous, 5, 100, s.gyroFullX10, v -> String.format(java.util.Locale.ROOT, "%.1f rad/s", v / 10.0),
                v -> { s.gyroFullX10 = v; changed(); });
    }

    /** Gyro-mode waveform for one channel: "same as music" (default), the simple pulse, or any library pattern. */
    private void addGyroWave(LinearLayout parent, Waveforms.Waveform[] table, Settings.ChannelCfg c, int chanRes) {
        TextView tv = new TextView(this);
        tv.setTextColor(C_TEXT); tv.setTextSize(14); tv.setPadding(0, dp(10), 0, 0);
        tv.setText(getString(R.string.gyro_wave) + "  (" + getString(chanRes) + ")");
        List<String> names = new ArrayList<>();
        names.add(getString(R.string.wave_same));
        names.add(Waveforms.Waveform.simple(30).label(this));
        for (Waveforms.Waveform w : table) names.add(w.label(this) + "  (" + String.format(java.util.Locale.ROOT, "%.1f", w.seconds()) + " s)");
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        int cur = c.gyroWave.isEmpty() ? 0 : 1 + Waveforms.indexOf(table, c.gyroWave);
        sp.setSelection(cur, false);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == cur) return;
                c.gyroWave = pos == 0 ? "" : pos == 1 ? Waveforms.SIMPLE_ID : table[pos - 2].id;
                changed();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        parent.addView(tv);
        parent.addView(sp);
    }

    private void addRelation(LinearLayout parent, int labelRes, boolean tilt, int current, IntConsumer onPick) {
        TextView tv = new TextView(this);
        tv.setTextColor(C_TEXT); tv.setTextSize(14); tv.setPadding(0, dp(10), 0, 0);
        tv.setText(labelRes);
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, new String[]{
                getString(R.string.rel_ignore),
                getString(tilt ? R.string.rel_more_tilt : R.string.rel_more_move),
                getString(tilt ? R.string.rel_less_tilt : R.string.rel_less_move)});
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(current, false);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { if (pos != current) onPick.accept(pos); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        parent.addView(tv);
        parent.addView(sp);
    }

    private void updateMotionReadout() {
        MotionSensors m = svc.motionSensors;
        boolean run = m != null && m.running;
        List<MotionReadoutView.Row> rows = new ArrayList<>();
        for (BleDevice d : svc.connected())
            rows.add(new MotionReadoutView.Row(d.cfg.tag(), svc.nextLevel(d, 0), svc.drive(d.kind), color(d.kind)));
        motionReadout.set(run, run ? m.tiltDeg : 0, svc.tiltF, run ? Math.max(m.accel, m.gyro) : 0, svc.moveF, rows);
    }

    /** Strength of one channel of one box. The Opossum plays a fixed level when it does not follow the tempo. */
    private void strengthDials(LinearLayout parent, DeviceCfg d, Settings.ChannelCfg c, int titleRes) {
        boolean vib = "opossum".equals(d.kind);
        int top = d.scale(), col = power(d.kind);
        subTitle(parent, titleRes);
        if (vib && !d.follow) {
            addSeek(parent, R.string.vib_manual, 0, R.string.end_gentle, R.string.end_hard, 0, top, c.manual, v -> v + " / " + top, v -> { c.manual = v; changed(); }, col);
            return;
        }
        // base can never pass MAX: lowering MAX pulls the base dial down with it
        SeekBar[] base = new SeekBar[1];
        addSeek(parent, vib ? R.string.vib_max : R.string.coy_max, vib ? 0 : "yokonex".equals(d.kind) ? R.string.yk_x_max : R.string.x_max, R.string.end_gentle, R.string.end_hard, 0, top, c.max, v -> v + " / " + top,
                v -> { c.max = v; if (c.min > v) { c.min = v; if (base[0] != null) base[0].setProgress(v); } changed(); }, col);
        base[0] = addSeek(parent, vib ? R.string.vib_min : R.string.coy_base, vib ? 0 : R.string.x_base, R.string.end_gentle, R.string.end_hard, 0, top, c.min, String::valueOf,
                v -> { c.min = Math.min(v, c.max); if (v > c.max) base[0].setProgress(c.max); changed(); }, col);
        if (!vib) addSwitch(parent, R.string.coy_random_level, R.string.x_random, c.randomLevel, v -> { c.randomLevel = v; changed(); });
    }

    /** How one channel of one box feels: waveform, intensity or pulse width, frequency, length. */
    private void feelDials(LinearLayout parent, DeviceCfg d, Settings.ChannelCfg c, int titleRes) {
        boolean vib = "opossum".equals(d.kind), yk = "yokonex".equals(d.kind);
        subTitle(parent, titleRes);
        if (!yk) {
            addWave(parent, vib ? Waveforms.OPOSSUM : Waveforms.COYOTE, c.wave, id -> { c.wave = id; changed(); });
            hint(parent, R.string.x_wave);
        }
        addSwitch(parent, R.string.wave_mode_beat, R.string.x_wave_mode, !c.continuous, v -> { c.continuous = !v; changed(); });
        if (!yk) addSeek(parent, vib ? R.string.vib_intensity : R.string.coy_intensity, R.string.x_intensity, R.string.end_soft, R.string.end_strong, 0, 100, c.intensity, v -> v + " %", v -> { c.intensity = v; changed(); });
        if (yk) {
            addSeek(parent, R.string.coy_freq, R.string.yk_x_freq, R.string.end_throb, R.string.end_buzz, 1, YokonexProtocol.MAX_HZ, c.freq, v -> v + " Hz", v -> { c.freq = v; changed(); });
            addSeek(parent, R.string.yk_width, R.string.yk_x_width, R.string.end_soft, R.string.end_strong, 0, YokonexProtocol.MAX_US, c.pulseUs, v -> v + " µs", v -> { c.pulseUs = v; changed(); });
        } else if (!vib) {
            addSeek(parent, R.string.coy_freq, R.string.x_freq, R.string.end_throb, R.string.end_buzz, 10, 240, c.freq, String::valueOf, v -> { c.freq = v; changed(); });
        }
        addSeek(parent, vib ? R.string.vib_burst : R.string.timing_burst, vib ? R.string.x_vib_burst : yk ? R.string.yk_x_burst : R.string.x_burst,
                R.string.end_short, R.string.end_long, vib || yk ? 100 : 25, 3000, c.burstMs, v -> v + " ms", v -> { c.burstMs = v; changed(); });
    }


    // ---- PawPrints buttons (docs/dg-tempo/pawprints.md) -------------------------------------------

    /** The button section of the device list. Returns whether it shows anything. */
    private boolean pawRows() {
        List<PawCfg> known = svc.settings.knownPaws();
        List<BeatService.Found> found = new ArrayList<>();
        for (BeatService.Found f : svc.found.values())
            if (f.kind.startsWith("pawprints") && (svc.settings.findPaw(f.device.getAddress()) == null || !svc.settings.findPaw(f.device.getAddress()).known)) found.add(f);
        java.util.Set<String> shown = new java.util.HashSet<>();
        for (PawCfg c : known) shown.add(c.addr);
        List<PawDevice> pending = new ArrayList<>();                     // connecting to one the scan found, not known yet
        for (PawDevice d : svc.paws.values()) if (!shown.contains(d.address())) pending.add(d);
        if (known.isEmpty() && found.isEmpty() && pending.isEmpty()) return false;
        subTitle(llDevices, R.string.paw_section);
        for (PawCfg c : known) pawRow(c, svc.paws.get(c.addr), null);
        for (PawDevice d : pending) pawRow(d.paw, d, null);
        for (BeatService.Found f : found) if (!svc.paws.containsKey(f.device.getAddress())) pawRow(null, null, f);
        if (!known.isEmpty()) {                                          // the switches live in Settings; make them findable from here
            Button go = ghostButton(R.string.paw_open_settings);
            go.setOnClickListener(v -> { settingsFrom = page; showPage(P_SETTINGS); scrollToPaws(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
            lp.topMargin = dp(8);
            llDevices.addView(go, lp);
        }
        return true;
    }

    /** After opening Settings: bring the Movement buttons card into view. */
    private void scrollToPaws() {
        android.widget.ScrollView sv = findViewById(R.id.scroll);
        View card = (View) llPaws.getParent();
        sv.postDelayed(() -> {
            int y = 0;
            for (View v = card; v != null && v != sv; v = (View) v.getParent()) y += v.getTop();
            sv.smoothScrollTo(0, Math.max(0, y - dp(8)));
        }, 120);
    }

    private void pawRow(PawCfg c, PawDevice d, BeatService.Found f) {
        boolean up = d != null && d.connected;
        String addr = c != null ? c.addr : f.device.getAddress();
        String id = addr.startsWith("sim-") ? "" : " · …" + addr.substring(Math.max(0, addr.length() - 5));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_card);
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView tv = new TextView(this);
        tv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        tv.setText(c != null ? "● " + c.title(this) : getString(R.string.paw_found));
        tv.setTextColor(c != null ? PawProtocol.argb(c.color) : C_TEXT);
        tv.setTextSize(15); tv.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(tv);
        TextView ti = new TextView(this);
        String info;
        boolean old = f != null && "pawprints-old".equals(f.kind);
        if (old) info = getString(R.string.paw_old);
        else if (f != null) info = f.name + id + (f.rssi != 0 ? " · " + f.rssi + " dBm" : "");
        else if (d == null) info = getString(R.string.remembered) + id;
        else if (d.sim()) info = "✓ " + getString(R.string.sim_state);
        else if (up) info = "✓ " + getString(R.string.connected) + (d.battery >= 0 ? " " + d.battery + "%" : "") + id;
        else info = getString(d.waiting ? R.string.waiting_dev : R.string.connecting) + id;
        if (c != null && !c.calibrated()) info += " · " + getString(R.string.paw_uncal);
        ti.setText(info); ti.setTextColor(up ? C_GO : old ? C_DANGER : C_MUTED); ti.setTextSize(13);
        box.addView(ti);
        if (up) {                                                          // live movement: filled from onState
            LinearLayout live = new LinearLayout(this);
            live.setGravity(Gravity.CENTER_VERTICAL);
            live.setPadding(0, dp(6), 0, 0);
            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setTag("pawbar-" + addr);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(PawProtocol.argb(c.color)));
            live.addView(bar, new LinearLayout.LayoutParams(0, dp(10), 1));
            TextView val = new TextView(this);
            val.setTag("pawval-" + addr);
            val.setTextColor(C_MUTED); val.setTextSize(12);
            val.setTypeface(android.graphics.Typeface.MONOSPACE);
            val.setPadding(dp(8), 0, 0, 0);
            live.addView(val);
            box.addView(live);
            if (d.sim()) {
                TextView sl = new TextView(this);
                sl.setText(R.string.paw_sim_slider); sl.setTextColor(C_MUTED); sl.setTextSize(12);
                sl.setPadding(0, dp(6), 0, 0);
                box.addView(sl);
                SeekBar sb = new SeekBar(this);
                sb.setMax(100);
                sb.setProgress((int) Math.round(d.simLevel * 100));
                sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onProgressChanged(SeekBar b, int v, boolean user) { d.simLevel = v / 100.0; }
                    @Override public void onStartTrackingTouch(SeekBar b) {}
                    @Override public void onStopTrackingTouch(SeekBar b) {}
                });
                box.addView(sb);
                Button press = ghostButton(R.string.paw_sim_press);         // a button press, for Multiple Choice Trivia
                press.setOnClickListener(v -> d.simPress());
                box.addView(press);
            }
        }
        LinearLayout row = new LinearLayout(this);
        List<Button> bs = new ArrayList<>();
        if (up) {
            Button find = ghostButton(R.string.paw_find);
            find.setOnClickListener(v -> svc.findPaw(addr));
            bs.add(find);
        }
        if (c != null && c.known) {
            Button ed = ghostButton(R.string.paw_edit);
            ed.setOnClickListener(v -> editPaw(c));
            bs.add(ed);
        }
        if (!old) {
            Button b = ghostButton(d != null ? R.string.btn_disconnect : R.string.btn_connect);
            b.setOnClickListener(v -> { if (d != null) svc.disconnect(addr); else svc.connect(addr); });
            bs.add(b);
        }
        if (c != null && c.known && !up) {
            Button fb = ghostButton(R.string.btn_forget);
            fb.setOnClickListener(v -> svc.forgetPaw(c));
            bs.add(fb);
        }
        for (Button x : bs) {
            x.setTextSize(12);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            lp.topMargin = dp(8);
            if (row.getChildCount() > 0) lp.setMarginStart(dp(6));
            row.addView(x, lp);
        }
        if (!bs.isEmpty()) box.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        llDevices.addView(box, lp);
    }

    /** Name and colour of a button. */
    private void editPaw(PawCfg c) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint(R.string.paw_name_hint);
        name.setText(c.nick);
        l.addView(name);
        LinearLayout colors = new LinearLayout(this);
        colors.setPadding(0, dp(12), 0, 0);
        int[] pick = {c.color};
        List<TextView> dots = new ArrayList<>();
        for (int col : PawProtocol.COLORS) {
            TextView dot = new TextView(this);
            dot.setGravity(Gravity.CENTER);
            dot.setTextSize(26);
            dot.setTextColor(PawProtocol.argb(col));
            dot.setText(col == pick[0] ? "◉" : "●");
            dot.setOnClickListener(v -> { pick[0] = col; for (int i = 0; i < dots.size(); i++) dots.get(i).setText(PawProtocol.COLORS[i] == col ? "◉" : "●"); });
            dots.add(dot);
            colors.addView(dot, new LinearLayout.LayoutParams(0, dp(44), 1));
        }
        l.addView(colors);
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.paw_edit_title)
                .setView(l)
                .setPositiveButton(android.R.string.ok, (dlg, w) -> {
                    c.nick = name.getText().toString().trim();
                    c.color = pick[0];
                    svc.savePaw(c);
                    buildPawControls();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Live movement bars in the device list and the rule line in Settings, every tick. */
    private void updatePawBars() {
        for (PawDevice d : svc.paws.values()) {
            if (!d.connected) continue;
            ProgressBar bar = llDevices.findViewWithTag("pawbar-" + d.address());
            TextView val = llDevices.findViewWithTag("pawval-" + d.address());
            double sc = d.score();
            boolean fresh = d.meter.lastAt > 0 && java.lang.System.nanoTime() / 1e9 - d.meter.lastAt <= ButtonRule.FRESH_S;
            if (bar != null) bar.setProgress((int) Math.round(sc * 100));
            if (val != null) val.setText(fresh ? String.format(java.util.Locale.ROOT, "%3d%% · %3d", Math.round(sc * 100), d.meter.raw) : "—");
        }
        if (tvPawLive != null) tvPawLive.setText(pawLiveText());
    }

    private String pawLiveText() {
        ButtonRule.Result r = svc.pawRule;
        if (r.chosen == 0) return getString(R.string.paw_none_chosen);
        if (r.paused) return getString(R.string.paw_paused);
        return Lang.str(this, R.string.paw_live, r.live, r.chosen, r.need, (int) Math.round(r.amount * 100),
                getString(r.moving ? R.string.paw_moving : R.string.paw_still));
    }

    private TextView tvPawLive;
    private String pawShown = "";
    private String pawKey() {
        StringBuilder sb = new StringBuilder();
        for (PawCfg c : svc.settings.knownPaws()) sb.append(c.addr).append(c.nick).append(c.color).append(c.calibrated()).append(svc.settings.pawChosen.contains(c.addr)).append('|');
        return sb.toString();
    }

    /** Settings card "Movement buttons": which buttons count, how many must move, sensitivity, calibration, where they are used. */
    private void buildPawControls() {
        if (llPaws == null || svc == null) return;
        Settings s = svc.settings;
        pawShown = pawKey();
        llPaws.removeAllViews();
        hint(llPaws, R.string.paw_card_hint);
        List<PawCfg> known = s.knownPaws();
        if (known.isEmpty()) { hint(llPaws, R.string.paw_none); tvPawLive = null; return; }
        subTitle(llPaws, R.string.paw_chosen);
        for (PawCfg c : known) {
            CheckBox cb = new CheckBox(this);
            cb.setText(c.title(this) + (c.calibrated() ? "" : " · " + getString(R.string.paw_uncal)));
            cb.setTextColor(PawProtocol.argb(c.color));
            cb.setChecked(s.pawChosen.contains(c.addr));
            cb.setOnCheckedChangeListener((b, on) -> {
                if (on) s.pawChosen.add(c.addr); else s.pawChosen.remove(c.addr);
                changed();
                buildPawControls();
            });
            llPaws.addView(cb);
        }
        int chosen = 0;
        for (PawCfg c : known) if (s.pawChosen.contains(c.addr)) chosen++;
        final int nChosen = Math.max(1, chosen);
        addSeek(llPaws, R.string.paw_need, 1, nChosen, s.pawNeed <= 0 ? nChosen : Math.min(s.pawNeed, nChosen),
                v -> v >= nChosen ? getString(R.string.paw_need_all) + " (" + nChosen + ")" : String.valueOf(v),
                v -> { s.pawNeed = v >= nChosen ? 0 : v; changed(); });
        addSeek(llPaws, R.string.paw_sens, R.string.x_paw_sens, R.string.end_still, R.string.end_vigorous, 5, 90, s.pawSensPct,
                v -> v + "%", v -> { s.pawSensPct = v; changed(); });
        tvPawLive = new TextView(this);
        tvPawLive.setTextColor(C_ACCENT);
        tvPawLive.setTextSize(13);
        tvPawLive.setPadding(0, dp(8), 0, dp(4));
        llPaws.addView(tvPawLive);
        Button cal = ghostButton(R.string.paw_calibrate);
        cal.setOnClickListener(v -> calibratePaws());
        llPaws.addView(cal);
        subTitle(llPaws, R.string.paw_use);
        addSwitch(llPaws, R.string.paw_use_cage, R.string.x_paw_cage, s.pawCage, v -> { s.pawCage = v; changed(); });
        addSwitch(llPaws, R.string.paw_use_move, R.string.x_paw_move, s.pawMove, v -> { s.pawMove = v; changed(); });
        addSwitch(llPaws, R.string.paw_use_gyro, R.string.x_paw_gyro, s.pawGyro, v -> { s.pawGyro = v; changed(); });
        addSwitch(llPaws, R.string.paw_use_hit, R.string.x_paw_hit, s.pawHit, v -> { s.pawHit = v; changed(); buildControls(); });
    }

    /** About 15 s, guided by voice: stand still (5 s, rest levels), then dance (8 s, dance levels), per connected button. */
    private void calibratePaws() {
        List<PawDevice> on = new ArrayList<>();
        for (PawDevice d : svc.paws.values()) if (d.connected) on.add(d);
        if (on.isEmpty()) { Toast.makeText(this, R.string.paw_cal_need, Toast.LENGTH_LONG).show(); return; }
        TextView big = new TextView(this);
        big.setTextSize(28); big.setGravity(Gravity.CENTER); big.setTextColor(C_TEXT);
        big.setPadding(dp(16), dp(28), dp(16), dp(28));
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.paw_cal_title).setView(big)
                .setNegativeButton(android.R.string.cancel, null).create();
        java.util.Map<String, List<Double>> still = new java.util.HashMap<>(), dance = new java.util.HashMap<>();
        for (PawDevice d : on) { still.put(d.address(), new ArrayList<>()); dance.put(d.address(), new ArrayList<>()); }
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        long start = android.os.SystemClock.elapsedRealtime();
        final int STILL_MS = 5000, GAP_MS = 1500, DANCE_MS = 8000;
        boolean[] spokeDance = {false};
        svc.announce(getString(R.string.paw_cal_still));
        Runnable step = new Runnable() {
            @Override public void run() {
                if (!dlg.isShowing()) return;
                long t = android.os.SystemClock.elapsedRealtime() - start;
                if (t < STILL_MS) {
                    big.setText(getString(R.string.paw_cal_still) + "\n" + (STILL_MS - t + 999) / 1000);
                    if (t > 1000) for (PawDevice d : on) still.get(d.address()).add(d.meter.peak());   // the first second still holds the walk to the spot
                } else if (t < STILL_MS + GAP_MS + DANCE_MS) {
                    if (!spokeDance[0]) { spokeDance[0] = true; svc.announce(getString(R.string.paw_cal_dance)); }
                    long left = STILL_MS + GAP_MS + DANCE_MS - t;
                    big.setText(getString(R.string.paw_cal_dance) + "\n" + (left + 999) / 1000);
                    if (t > STILL_MS + GAP_MS) for (PawDevice d : on) dance.get(d.address()).add(d.meter.peak());
                } else {
                    StringBuilder out = new StringBuilder(getString(R.string.paw_cal_done));
                    for (PawDevice d : on) {
                        double[] r = ButtonRule.calibrate(toArray(still.get(d.address())), toArray(dance.get(d.address())));
                        d.paw.rest = r[0]; d.paw.dance = r[1];
                        svc.log(String.format(java.util.Locale.ROOT, "calibrated %s: rest %.0f, dance %.0f (raw)", d.paw.title(MainActivity.this), r[0], r[1]));
                        if (ButtonRule.hardlyMoved(r[0], r[1])) out.append("\n").append(Lang.str(MainActivity.this, R.string.paw_cal_hardly, d.paw.title(MainActivity.this)));
                    }
                    svc.settings.save(MainActivity.this);
                    svc.announce(getString(R.string.paw_cal_done));
                    big.setTextSize(16);
                    big.setText(out);
                    dlg.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).setText(android.R.string.ok);
                    buildPawControls();
                    onDevices();
                    return;
                }
                h.postDelayed(this, 100);
            }
        };
        dlg.show();
        h.post(step);
    }

    private static double[] toArray(List<Double> l) {
        double[] a = new double[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return a;
    }

    // ---- small view factories (design system) -------------------------------------------------------

    Button ghostButton(int textRes) {
        Button b = new Button(new android.view.ContextThemeWrapper(this, R.style.BtnGhost), null, 0);
        b.setBackgroundResource(R.drawable.bg_btn_ghost);
        b.setTextColor(C_TEXT);
        b.setText(textRes);
        b.setAllCaps(true);
        b.setTextSize(13);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    void subTitle(LinearLayout parent, int textRes) {
        TextView t = new TextView(this);
        t.setText(textRes);
        t.setTextColor(C_MUTED);
        t.setTextSize(11);
        t.setAllCaps(true);
        t.setLetterSpacing(0.12f);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);   // "A + B" is Latin in every language: still follow the layout
        t.setPadding(0, dp(14), 0, dp(2));
        parent.addView(t);
    }

    void hint(LinearLayout parent, int textRes) {
        TextView t = new TextView(this);
        t.setText(textRes);
        t.setTextColor(C_MUTED);
        t.setTextSize(12);
        t.setLineSpacing(dp(2), 1f);
        t.setPadding(0, dp(4), 0, dp(4));
        parent.addView(t);
    }

    /** Label row: text + a tappable ⓘ that expands the explainer under it (returns the label view). */
    private TextView label(int labelRes, int hintRes) {
        TextView tv = new TextView(this);
        tv.setTextColor(C_TEXT);
        tv.setTextSize(14);
        tv.setPadding(0, dp(12), 0, 0);
        tv.setText(getString(labelRes) + (hintRes != 0 ? "  ⓘ" : ""));
        if (hintRes != 0) {
            tv.setTag(R.id.tvLog, hintRes);
        }
        return tv;
    }

    void changed() { if (svc != null) svc.settingsChanged(); }

    /** e.g. "C: go 110-180 BPM" - which tempo range triggers this device, and whether it fires right now. */
    private String fireLine(BleDevice d) {
        Settings s = svc.settings;
        String tag = d.cfg.tag(), kind = d.kind;
        if ("opossum".equals(kind) && s.vibAnyMusic)
            return tag + ":" + (svc.deviceActive(d) ? "▶" : "·") + " " + getString(R.string.any_sound);
        if (Settings.estim(kind) && s.coyoteTimerMode != 0)                       // timer drives the e-stim: show the timer, not the beat lock
            return tag + ":" + (svc.deviceActive(d) ? "▶" : "·") + " ⏱ " + (svc.timerNote.isEmpty() ? getString(R.string.coy_timer) : svc.timerNote);
        String range = s.bpmMin(kind) <= 60 && s.bpmMax(kind) >= 220 ? getString(R.string.bpm_any)
                : (s.bpmMin(kind) <= 60 ? "≤" + s.bpmMax(kind) : s.bpmMax(kind) >= 220 ? "≥" + s.bpmMin(kind)
                : s.bpmMin(kind) + "-" + s.bpmMax(kind)) + " BPM";
        String why = svc.deviceActive(d) ? "▶" : !svc.tracker.locked() ? "·"
                : !s.bpmAllowed(kind, svc.tracker.bpm()) ? "✗bpm" : "✗lock";
        return tag + ":" + why + " " + range;
    }

    private void addRate(LinearLayout parent, int current, IntConsumer onPick) {
        TextView tv = label(R.string.pulse_rate, R.string.x_rate);
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, new String[]{
                getString(R.string.pulse_rate_downbeat), getString(R.string.pulse_rate_beat),
                getString(R.string.pulse_rate_2), getString(R.string.pulse_rate_4)});
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(current);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { onPick.accept(pos); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        parent.addView(tv);
        hint(parent, R.string.x_rate);
        parent.addView(sp);
    }

    private void addWave(LinearLayout parent, Waveforms.Waveform[] table, String current, java.util.function.Consumer<String> onPick) {
        List<String> names = new ArrayList<>();
        names.add(Waveforms.Waveform.simple(30).label(this));
        for (Waveforms.Waveform w : table) names.add(w.label(this) + "  (" + String.format(java.util.Locale.ROOT, "%.1f", w.seconds()) + " s)");
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(Waveforms.indexOf(table, current));
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                onPick.accept(pos == 0 ? Waveforms.SIMPLE_ID : table[pos - 1].id);
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        parent.addView(sp);
    }

    void addSeek(LinearLayout parent, int labelRes, int min, int max, int value, IntFunction<String> fmt, IntConsumer onChange) {
        addSeek(parent, labelRes, 0, 0, 0, min, max, value, fmt, onChange);
    }

    /**
     * Slider row: label + value (tap the value to type), an optional ⓘ explainer, −/+ steppers, and small
     * end labels under the track saying what each direction means (so nobody has to remember a sentence).
     */
    void addSeek(LinearLayout parent, int labelRes, int hintRes, int endLeftRes, int endRightRes,
                         int min, int max, int value, IntFunction<String> fmt, IntConsumer onChange) {
        addSeek(parent, labelRes, hintRes, endLeftRes, endRightRes, min, max, value, fmt, onChange, 0);
    }

    private static final int C_POWER_COYOTE = 0xFFFF2A4A, C_POWER_OPOSSUM = 0xFF39FF7A, C_POWER_YOKONEX = 0xFFA070FF;

    /** accent != 0: a POWER slider: track, thumb, value and steppers glow in the device colour so it stands out. */
    SeekBar addSeek(LinearLayout parent, int labelRes, int hintRes, int endLeftRes, int endRightRes,
                         int min, int max, int value, IntFunction<String> fmt, IntConsumer onChange, int accent) {
        String label = getString(labelRes);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(12), 0, 0);
        TextView tvName = new TextView(this);
        tvName.setTextColor(C_TEXT);
        tvName.setTextSize(14);
        tvName.setText(label);
        tvName.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView tv = new TextView(this);            // the value, tappable
        tv.setTextDirection(View.TEXT_DIRECTION_LTR);   // "2 / 200", never "200 / 2"
        tv.setTextColor(accent != 0 ? accent : C_ACCENT);
        tv.setTextSize(accent != 0 ? 17 : 15);
        if (accent != 0) {
            tv.setShadowLayer(14f, 0, 0, accent);    // neon glow on the number
            tvName.setTextColor(accent);
            tvName.setText("⚡ " + label);
        }
        tv.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        tv.setPadding(dp(8), 0, dp(4), 0);
        head.addView(tvName);
        head.addView(tv);
        TextView tvHint = null;
        if (hintRes != 0) {
            TextView info = new TextView(this);
            info.setText("ⓘ");
            info.setTextColor(C_ACCENT);
            info.setTextSize(18);
            info.setPadding(dp(10), 0, dp(4), 0);
            head.addView(info);
            tvHint = new TextView(this);
            tvHint.setText(hintRes);
            tvHint.setTextColor(C_MUTED);
            tvHint.setTextSize(12);
            tvHint.setLineSpacing(dp(2), 1f);
            tvHint.setPadding(dp(10), dp(4), 0, dp(4));
            tvHint.setVisibility(View.GONE);
            final TextView h = tvHint;
            View.OnClickListener toggle = v -> h.setVisibility(h.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            info.setOnClickListener(toggle);
            tvName.setOnClickListener(toggle);
        }
        SeekBar sb = new SeekBar(this);
        sb.setMin(min); sb.setMax(max); sb.setProgress(value);
        sb.setPadding(dp(14), dp(14), dp(14), dp(14));
        if (accent != 0) {
            android.content.res.ColorStateList tint = android.content.res.ColorStateList.valueOf(accent);
            sb.setProgressTintList(tint);
            sb.setThumbTintList(tint);
            sb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf((accent & 0x00FFFFFF) | 0x33000000));
        }
        Runnable refresh = () -> tv.setText(fmt.apply(sb.getProgress()));
        refresh.run();
        IntConsumer setValue = v -> {
            int nv = Math.max(min, Math.min(max, v));
            if (nv == sb.getProgress()) return;
            sb.setProgress(nv);           // triggers onProgressChanged(fromUser=false) below
            onChange.accept(nv);
            refresh.run();
        };
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                refresh.run();
                if (fromUser) onChange.accept(p);
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        // tap the value to type an exact number
        tv.setOnClickListener(v -> {
            android.widget.EditText et = new android.widget.EditText(this);
            et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            et.setText(String.valueOf(sb.getProgress()));
            et.selectAll();
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(label + "  (" + min + " – " + max + ")")
                    .setView(et)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        try { setValue.accept(Integer.parseInt(et.getText().toString().trim())); } catch (NumberFormatException ignored) {}
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Button minus = stepButton("−", -1, sb, setValue), plus = stepButton("+", +1, sb, setValue);
        if (accent != 0) { minus.setTextColor(accent); plus.setTextColor(accent); }
        row.addView(minus);
        sb.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(sb);
        row.addView(plus);
        parent.addView(head);
        if (tvHint != null) parent.addView(tvHint);
        parent.addView(row);
        if (endLeftRes != 0 || endRightRes != 0) {
            LinearLayout ends = new LinearLayout(this);
            ends.setOrientation(LinearLayout.HORIZONTAL);
            ends.setPadding(dp(52), 0, dp(52), 0);
            TextView l = new TextView(this), r = new TextView(this);
            l.setText(endLeftRes != 0 ? getString(endLeftRes) : "");
            r.setText(endRightRes != 0 ? getString(endRightRes) : "");
            for (TextView e : new TextView[]{l, r}) { e.setTextColor(C_DIM); e.setTextSize(11); }
            l.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            r.setGravity(Gravity.END);
            ends.addView(l);
            ends.addView(r);
            parent.addView(ends);
        }
        return sb;
    }

    /** −/+ button: tap = one step, press and hold = repeat (faster after a moment). */
    private Button stepButton(String text, int delta, SeekBar sb, IntConsumer setValue) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(20);
        b.setTextColor(C_ACCENT);
        b.setBackgroundResource(R.drawable.bg_btn_ghost);
        b.setMinWidth(0); b.setMinimumWidth(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(46), dp(42));
        lp.leftMargin = dp(2); lp.rightMargin = dp(2);
        b.setLayoutParams(lp);
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final int[] ticks = {0};
        Runnable[] rep = new Runnable[1];
        rep[0] = () -> {
            setValue.accept(sb.getProgress() + delta * (ticks[0] > 15 ? 5 : 1));
            ticks[0]++;
            h.postDelayed(rep[0], 90);
        };
        b.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    ticks[0] = 0;
                    setValue.accept(sb.getProgress() + delta);
                    h.postDelayed(rep[0], 400);
                    v.setPressed(true);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    h.removeCallbacks(rep[0]);
                    v.setPressed(false);
                    return true;
            }
            return false;
        });
        return b;
    }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    void addSwitch(LinearLayout parent, int labelRes, boolean value, java.util.function.Consumer<Boolean> onChange) {
        addSwitch(parent, labelRes, 0, value, onChange);
    }

    /** Switch row with an optional ⓘ explainer that expands under it. */
    void addSwitch(LinearLayout parent, int labelRes, int hintRes, boolean value, java.util.function.Consumer<Boolean> onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(6));
        Switch sw = new Switch(this);
        sw.setText(labelRes);
        sw.setTextColor(C_TEXT);
        sw.setTextSize(14);
        sw.setChecked(value);
        sw.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        sw.setOnCheckedChangeListener((CompoundButton b, boolean c) -> onChange.accept(c));
        row.addView(sw);
        TextView tvHint = null;
        if (hintRes != 0) {
            TextView info = new TextView(this);
            info.setText("ⓘ");
            info.setTextColor(C_ACCENT);
            info.setTextSize(18);
            info.setPadding(dp(10), 0, dp(4), 0);
            row.addView(info);
            tvHint = new TextView(this);
            tvHint.setText(hintRes);
            tvHint.setTextColor(C_MUTED);
            tvHint.setTextSize(12);
            tvHint.setLineSpacing(dp(2), 1f);
            tvHint.setPadding(dp(10), 0, 0, dp(6));
            tvHint.setVisibility(View.GONE);
            final TextView h = tvHint;
            info.setOnClickListener(v -> h.setVisibility(h.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        }
        parent.addView(row);
        if (tvHint != null) parent.addView(tvHint);
    }

    // ---- service callbacks ----------------------------------------------------------------------------

    @Override
    public void onDevices() {
        if (svc == null) return;
        if (hasVideo()) loadVideo();                                    // picks up the in-app copy once it exists
        tvSource.setText("phone".equals(svc.audioSource) ? R.string.src_now_phone
                : "mic".equals(svc.audioSource) ? R.string.src_now_mic : svc.micWaiting() ? R.string.src_now_mic_idle : R.string.src_now_none);
        keepScreenOnWhilePhoneAudio();
        if (!controlKey().equals(controlShown)) buildControl();
        Button scan = findViewById(R.id.btnScan);
        scan.setText(svc.scanning ? R.string.scanning : R.string.btn_scan);
        scan.setEnabled(!svc.scanning);
        llDevices.removeAllViews();
        List<DeviceCfg> known = svc.settings.known();
        int up = (int) svc.connected().stream().filter(d -> !d.sim()).count();
        ((Button) findViewById(R.id.btnSim)).setText(svc.simulating() ? R.string.sim_remove : R.string.sim_add);
        // connected boxes first, then the remembered ones, then what the scan found
        boolean head = false;
        for (int pass = 0; pass < 2; pass++) {
            head = false;
            for (DeviceCfg c : known) {
                BleDevice d = svc.devices.get(c.addr);
                if ((d != null && d.connected) != (pass == 0)) continue;
                if (!head) { subTitle(llDevices, pass == 0 ? R.string.connected : R.string.remembered); head = true; }
                deviceRow(c.title(), deviceInfo(c, d), c.kind, c.addr, c, d);
            }
        }
        head = false;
        for (BeatService.Found f : svc.found.values()) {
            if (f.kind.startsWith("pawprints")) continue;              // listed under PawPrints buttons
            String addr = f.device.getAddress();
            DeviceCfg c = svc.settings.find(addr);
            if (c != null && c.known) continue;
            if (!head) { subTitle(llDevices, R.string.grp_found); head = true; }
            BleDevice d = svc.devices.get(addr);
            deviceRow(getString("coyote".equals(f.kind) ? R.string.dev_coyote : "yokonex".equals(f.kind) ? R.string.dev_yokonex : R.string.dev_opossum),
                    d != null ? getString(R.string.connecting) : f.name + " · …" + addr.substring(Math.max(0, addr.length() - 5)) + (f.rssi != 0 ? " · " + f.rssi + " dBm" : ""), f.kind, addr, null, d);
        }
        boolean anyPaw = pawRows();
        if (known.isEmpty() && !head && !anyPaw) hint(llDevices, svc.scanning ? R.string.scanning : R.string.no_devices);
        if (!pawKey().equals(pawShown)) buildPawControls();
        ((TextView) findViewById(R.id.tvCount)).setText(Lang.str(this, R.string.count_note, up));
        TextView lim = findViewById(R.id.tvLimit);
        boolean failed = !svc.connectFailed.isEmpty();
        lim.setVisibility(failed ? View.VISIBLE : View.GONE);
        if (failed) lim.setText(Lang.str(this, R.string.limit_hint, svc.connectFailed));
    }

    /** One box in the list. c = its profile if it is already remembered, d = its link if there is one. */
    private void deviceRow(String title, String info, String kind, String addr, DeviceCfg c, BleDevice d) {
        boolean up = d != null && d.connected;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_card);
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView tv = new TextView(this);
        tv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        tv.setText(title); tv.setTextColor(color(kind)); tv.setTextSize(15); tv.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(tv);
        TextView ti = new TextView(this);
        ti.setText(info); ti.setTextColor(up ? C_GO : C_MUTED); ti.setTextSize(13);
        box.addView(ti);
        LinearLayout row = new LinearLayout(this);
        List<Button> bs = new ArrayList<>();
        if (up && c != null) {
            Button open = ghostButton(R.string.nav_control);
            open.setOnClickListener(v -> openDevice(c));
            bs.add(open);
            bs.add(testButton(c));
        }
        Button b = ghostButton(d != null ? R.string.btn_disconnect : R.string.btn_connect);
        b.setOnClickListener(v -> { if (d != null) svc.disconnect(addr); else svc.connect(addr); });
        bs.add(b);
        if (c != null && !up) {
            Button fb = ghostButton(R.string.btn_forget);
            fb.setOnClickListener(v -> svc.forget(c));
            bs.add(fb);
        }
        for (Button x : bs) {
            x.setTextSize(12);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            lp.topMargin = dp(8);
            if (row.getChildCount() > 0) lp.setMarginStart(dp(6));
            row.addView(x, lp);
        }
        box.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        llDevices.addView(box, lp);
    }

    private String chipsShown = "";
    /** Header: one chip per connected box, four to a row. */
    private void updateChips(List<BleDevice> on) {
        StringBuilder key = new StringBuilder();
        for (BleDevice d : on) key.append(d.address()).append(',');
        if (!key.toString().equals(chipsShown) || on.isEmpty() && llChips.getChildCount() > 0) {
            chipsShown = key.toString();
            llChips.removeAllViews();
            LinearLayout row = null;
            int per = Math.max(2, Math.min(4, on.size()));
            for (int i = 0; i < on.size(); i++) {
                if (i % per == 0) { row = new LinearLayout(this); row.setPadding(0, dp(6), 0, 0); llChips.addView(row); }
                BleDevice d = on.get(i);
                DeviceChipView v = new DeviceChipView(this);
                v.setTag(d.address());
                v.setContentDescription(d.cfg.title());
                v.setOnClickListener(x -> { DeviceCfg c = svc == null ? null : svc.settings.find(d.address()); if (c != null) openDevice(c); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
                if (i % per > 0) lp.setMarginStart(dp(6));
                row.addView(v, lp);
            }
            for (int i = on.size(); row != null && i % per != 0; i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1);
                lp.setMarginStart(dp(6));
                row.addView(new View(this), lp);
            }
        }
        for (BleDevice d : on) {
            DeviceChipView v = llChips.findViewWithTag(d.address());
            if (v != null) v.set(d, svc.histPos, color(d.kind));
        }
    }

    @Override
    public void onLog(String line) { showLog(); }

    /** Write to the app log (the service keeps it). */
    private void note(String line) { if (svc != null) svc.log(line); }

    @Override
    public void onState() {
        if (svc == null) return;
        if (inPip) { updatePip(); return; }
        TempoTracker tr = svc.tracker;
        List<BleDevice> on = svc.connected();
        boolean anyConn = !on.isEmpty();
        String state = getString(!anyConn ? R.string.state_no_device : svc.armed ? R.string.state_armed : R.string.state_stopped)
                + (svc.muted ? " · " + getString(R.string.state_muted) : "");
        StringBuilder devs = new StringBuilder();
        StringBuilder lines = new StringBuilder();
        for (BleDevice d : on) {
            devs.append(d.cfg.tag()).append(':').append(Math.max(0, d.strength)).append('(').append(d.actualA).append(')');
            if (Settings.estim(d.kind) && d.cfg.second) devs.append('/').append(Math.max(0, d.strengthB)).append('(').append(d.actualB).append(')');
            devs.append(' ');
            lines.append(lines.length() == 0 ? "\n" : "   ").append(fireLine(d));
        }
        if (svc.triviaMode()) triviaPage.refresh();
        tvState.setText(state + " · " + getString(svc.cageMode() ? R.string.sec_cage : svc.triviaMode() ? R.string.tr_name : svc.gyroMode() ? R.string.sec_motion
                : "phone".equals(svc.audioSource) ? R.string.src_now_phone : "mic".equals(svc.audioSource) ? R.string.src_now_mic : svc.micWaiting() ? R.string.src_now_mic_idle : R.string.src_now_none));
        updateChips(on);
        String bar = tr.barKnown() ? Lang.str(this, R.string.bar_n, tr.downbeatPhase() + 1) : getString(R.string.bar_unknown);
        tvStatus.setText(Lang.str(this, R.string.status_fmt, state, devs, bar, svc.bursts)
                + (svc.audioRunning ? "" : "  " + getString(R.string.state_mic_off))
                + String.format(java.util.Locale.ROOT, "\n%s ♪ %d   lock %.0f%%   %s %.0f dB (+%.0f over floor)", svc.detector.soundPresent() ? "♫" : "·",
                svc.onsetCount, tr.confidence * 100, "phone".equals(svc.audioSource) ? "in" : "mic",
                svc.detector.levelDb, svc.detector.musicDb)
                + lines
                + (svc.timerNote.isEmpty() ? "" : "   ⏱ " + svc.timerNote)
                + (svc.delayNote.isEmpty() ? "" : "   " + svc.delayNote)
                + (svc.settings.dipMode != 0 && svc.settings.pawHit ? String.format(java.util.Locale.ROOT, "   ⇣ 🐾 %d", svc.pawHits)
                    : svc.settings.dipMode != 0 && svc.motionSensors != null && svc.motionSensors.running
                    ? String.format(java.util.Locale.ROOT, "   ⇣ %d (%.1f)", svc.motionSensors.dips, svc.motionSensors.vert) : "")
                + (svc.motionRunning ? String.format(java.util.Locale.ROOT, "\n▦ motion %.1f (floor %.1f)  onsets %d  downbeat votes %d", svc.motion.level, svc.motion.floorLevel, svc.motion.onsets, tr.evidenceHits) : ""));
        // locked: orange number. Still deciding: grey "~" number with how periodic the beats are. Nothing: dash.
        double now = java.lang.System.nanoTime() / 1e9;
        if (tvMoveDelay != null) tvMoveDelay.setText(svc.moveDelayReadout(this));
        if (page == P_SETTINGS) showMirror();
        askCamera();
        if (svc.cageMode()) {
            updateCageStatus();
            tvBpm.setText("▣ " + svc.cageNote(this));
            tvBpm.setTextColor(svc.cageOut.state == CageLogic.SHOCK ? C_POWER_COYOTE : svc.cageOut.state == CageLogic.WARNING ? 0xFFFFB300 : svc.cageOut.inside ? C_GO : C_DIM);
        } else if (svc.gyroMode()) {
            updateMotionReadout();
            MotionSensors m = svc.motionSensors;
            tvBpm.setText(String.format(java.util.Locale.ROOT, "%.0f°  ⟲%.0f%%", m != null && m.running ? m.tiltDeg : 0, svc.moveF * 100));
            tvBpm.setTextColor(svc.armed && (svc.drive("coyote") >= 0.05 || svc.drive("opossum") >= 0.05) ? C_ACCENT : C_DIM);
        } else if (tr.locked()) {
            tvBpm.setText(String.format(java.util.Locale.ROOT, "%.1f BPM ●", tr.bpm()));
            tvBpm.setTextColor(now - svc.lastFlash < 0.12 ? 0xFFFFFFFF : C_ACCENT);
        } else if (tr.bpm() > 0) {
            tvBpm.setText(String.format(java.util.Locale.ROOT, "~%.0f BPM ○ %.0f%%", tr.bpm(), tr.confidence * 100));
            tvBpm.setTextColor(C_DIM);
        } else {
            tvBpm.setText(getString(R.string.bpm_none));
            tvBpm.setTextColor(C_DIM);
        }
        meter.setProgress((int) Math.max(0, Math.min(100, (svc.detector.levelDb + 60) * 100 / 60)));
        double nowS = java.lang.System.nanoTime() / 1e9;
        motionView.setVisibility(svc.motionRunning || svc.settings.screenMotion ? View.VISIBLE : View.GONE);
        motionView.set(svc.motionRunning, svc.motion.level, svc.motion.triggerLevel(), svc.motion.onsets, svc.motionRate(),
                svc.lastMotionAt > 0 && nowS - svc.lastMotionAt < 0.15);
        DeviceCfg c = page == P_CONTROL && outSelected != null ? selected() : null;
        BleDevice sel = c == null ? null : svc.devices.get(c.addr);
        if (sel != null && sel.connected)
            outSelected.setData(sel.hist, svc.histPos, sel.strengthNorm, c.label(),
                    String.format(java.util.Locale.ROOT, "%d/%d %d%%", Math.max(0, sel.strength), sel.cap(), sel.slotNow), color(c.kind), c.enabled);
        btnArm.setText(svc.armed ? R.string.btn_stop : R.string.btn_arm);
        btnArm.setBackgroundResource(svc.armed ? R.drawable.bg_btn_danger : R.drawable.bg_btn_go);
        if (inFullCage) refreshFullArm();
        btnArm.setTextColor(C_BG);
        updateArmedBar();
        updatePawBars();
        btnMute.setText(svc.muted ? R.string.btn_unmute : R.string.btn_mute);
        btnMute.setTextColor(svc.muted ? C_DANGER : C_TEXT);
        highlightSource(btnPhoneAudio, "phone".equals(svc.audioSource));
        highlightSource(btnMic, "mic".equals(svc.audioSource));
    }

    /** Green outline + tint on the audio-source button that is currently feeding the detector. */
    private void highlightSource(Button b, boolean active) {
        if (b == null) return;
        b.setBackgroundResource(active ? R.drawable.bg_btn_ghost_on : R.drawable.bg_btn_ghost);
        b.setTextColor(active ? C_GO : C_TEXT);
    }
}
