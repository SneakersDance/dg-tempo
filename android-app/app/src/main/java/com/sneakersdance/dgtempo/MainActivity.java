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
import android.widget.CompoundButton;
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
    private BeatService svc;
    private TextView tvStatus, tvBpm, tvLog, tvSource;
    private ProgressBar meter;
    private OutputView outCoyote, outOpossum, outYokonex;
    private PipView pipView;
    private MotionView motionView;
    private View mainRoot;
    private boolean inPip = false;
    private Button btnArm, btnAdvanced, btnMute, btnPhoneAudio, btnMic;
    private static final int C_TEXT = 0xFFE8EEF8, C_MUTED = 0xFF8B97AB, C_DIM = 0xFF5A6577, C_ACCENT = 0xFF00E5FF,
            C_COYOTE = 0xFFFF3D7F, C_OPOSSUM = 0xFF00E5FF, C_YOKONEX = 0xFFB388FF, C_GO = 0xFF4DFF88, C_DANGER = 0xFFFF3B5C, C_BG = 0xFF0A0C12;
    private LinearLayout llDevices, llCoyote, llOpossum, llTiming, llAudio, llRate, llCoyoteOut, llOpossumOut, llYokonexOut, llMotion;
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
            StringBuilder sb = new StringBuilder();
            synchronized (svc.logLines) { for (String l : svc.logLines) sb.append(l).append('\n'); }
            tvLog.setText(sb.toString());
        }
        @Override public void onServiceDisconnected(ComponentName n) { svc = null; }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        tvStatus = findViewById(R.id.tvStatus);
        tvBpm = findViewById(R.id.tvBpm);
        tvLog = findViewById(R.id.tvLog);
        tvSource = findViewById(R.id.tvSource);
        meter = findViewById(R.id.meter);
        outCoyote = findViewById(R.id.outCoyote);
        outOpossum = findViewById(R.id.outOpossum);
        outYokonex = findViewById(R.id.outYokonex);
        pipView = findViewById(R.id.pipView);
        motionView = findViewById(R.id.motionView);
        mainRoot = findViewById(R.id.mainRoot);
        btnArm = findViewById(R.id.btnArm);
        btnAdvanced = findViewById(R.id.btnAdvanced);
        btnMute = findViewById(R.id.btnMute);
        btnMute.setOnClickListener(v -> { if (svc != null) { svc.setMuted(!svc.muted); onState(); } });
        llDevices = findViewById(R.id.llDevices);
        llCoyote = findViewById(R.id.llCoyote);
        llOpossum = findViewById(R.id.llOpossum);
        llTiming = findViewById(R.id.llTiming);
        llAudio = findViewById(R.id.llAudio);
        llRate = findViewById(R.id.llRate);
        llCoyoteOut = findViewById(R.id.llCoyoteOut);
        llOpossumOut = findViewById(R.id.llOpossumOut);
        llYokonexOut = findViewById(R.id.llYokonexOut);
        llMotion = findViewById(R.id.llMotion);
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
        tvCageStatus = findViewById(R.id.tvCageStatus);
        cagePreview = findViewById(R.id.cagePreview);
        cagePreview.setScaleType(androidx.camera.view.PreviewView.ScaleType.FIT_CENTER);
        cageOverlay = findViewById(R.id.cageOverlay);
        btnCageLock = findViewById(R.id.btnCageLock);
        btnCagePause = findViewById(R.id.btnCagePause);
        tabCage.setOnClickListener(v -> openCage());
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
        findViewById(R.id.btnCageFlip).setOnClickListener(v -> { if (svc != null) svc.setCageFront(!svc.settings.cageFront); });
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
        cageVideo.onError = (mp, what, extra) -> { onLog("video: playback error " + what + "/" + extra); return true; };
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
        findViewById(R.id.btnFullLock).setOnClickListener(v -> { btnCageLock.performClick(); showFullBar(); });
        findViewById(R.id.btnFullArm).setOnClickListener(v -> { btnArm.performClick(); showFullBar(); });
        findViewById(R.id.btnFullPause).setOnClickListener(v -> { btnCagePause.performClick(); showFullBar(); });
        fullOverlay.onTap = this::showFullBar;
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (inFullCage) exitFullCage();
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
                            svc.startScan();
                            findViewById(R.id.btnScan).getParent().requestChildFocus(findViewById(R.id.btnScan), findViewById(R.id.btnScan));
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return;
            }
            svc.toggleArm();
        });
        findViewById(R.id.btnTest).setOnClickListener(v -> { if (svc != null) svc.testPulse(); });
        findViewById(R.id.btnPip).setOnClickListener(v -> enterPip(true));
        findViewById(R.id.btnScan).setOnClickListener(v -> { if (svc != null) svc.startScan(); });
        btnPhoneAudio = findViewById(R.id.btnPhoneAudio);
        btnMic = findViewById(R.id.btnMic);
        btnPhoneAudio.setOnClickListener(v -> requestPhoneAudio());
        btnMic.setOnClickListener(v ->
                ContextCompat.startForegroundService(this, new Intent(this, BeatService.class).setAction(BeatService.ACTION_MIC)));
        btnAdvanced.setOnClickListener(v -> {
            boolean show = llTiming.getVisibility() != View.VISIBLE;
            llTiming.setVisibility(show ? View.VISIBLE : View.GONE);
            btnAdvanced.setText(show ? R.string.btn_advanced_hide : R.string.btn_advanced_show);
        });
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
            if (pm.isIgnoringBatteryOptimizations(getPackageName())) { onLog(getString(R.string.battery_ok)); return; }
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        });
        try {
            String ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            ((TextView) findViewById(R.id.tvVersion)).setText(Lang.str(this, R.string.version_fmt, ver));
        } catch (Exception ignored) {}
        requestPermissionsThenStart();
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
            onLog("PiP is disabled for this app in Android settings - opening the setting");
            if (manual) {
                try {
                    startActivity(new Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    onLog("open PiP setting: " + e.getMessage());
                }
            }
            return;
        }
        if (!getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            if (manual) onLog("PiP: this device reports no picture-in-picture support");
            return;
        }
        try {
            boolean ok = enterPictureInPictureMode(pipParams(svc != null && svc.settings.pip));
            if (!ok && manual) onLog("PiP refused by the system: " + pipRefusalHint());
        } catch (Exception e) {
            if (manual) onLog("PiP: " + e.getMessage());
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
        super.onResume();
        refreshPipParams();
        reportSelfWindow();
        reofferPhoneAudio();
    }

    /** The system ended the phone-audio share (Android 15: every screen lock): ask for it again right away. */
    private void reofferPhoneAudio() {
        if (svc == null || !svc.phoneAudioLost) return;
        svc.phoneAudioLost = false;
        if (svc.audioRunning) return;                 // user already switched to the microphone
        onLog(getString(R.string.phone_audio_reoffer));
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
        reportSelfWindow();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (svc != null) svc.setSelfWindow(false, null);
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
        pipTimer.removeCallbacks(pipTick);
        if (isInPip) pipTimer.post(pipTick);        // own refresh loop: independent of service callbacks while paused
        reportSelfWindow();
        if (!isInPip) mainRoot.post(this::refitHeaderButtons);   // after the expand animation has settled
    }

    /** Back from the mini window: force the header buttons to re-measure and re-fit their auto-sized text. */
    private void refitHeaderButtons() {
        for (int id : new int[]{R.id.btnArm, R.id.btnTest, R.id.btnMute, R.id.btnPip}) {
            Button b = findViewById(id);
            if (b != null) b.setText(b.getText());
        }
        mainRoot.requestLayout();
    }

    private void updatePip() {
        TempoTracker tr = svc.tracker;
        String bpm = svc.cageMode() ? svc.cageNote(this)
                : svc.gyroMode()
                ? String.format(java.util.Locale.ROOT, "%.0f°", svc.motionSensors != null && svc.motionSensors.running ? svc.motionSensors.tiltDeg : 0)
                : tr.locked() ? String.format(java.util.Locale.ROOT, "%.0f", tr.bpm()) : tr.bpm() > 0 ? String.format(java.util.Locale.ROOT, "~%.0f", tr.bpm()) : "—";
        BleDevice dc = svc.devices.get("coyote"), dop = svc.devices.get("opossum");
        Settings st = svc.settings;
        // left: just the cap. In the bar: while firing, the A/B level being sent; otherwise why not (silent / lock / range)
        String lvC = dc != null && dc.connected ? String.valueOf(st.chan("coyote", 0).max) : "--";
        String lvO = dop != null && dop.connected ? String.valueOf(st.vibFollowTempo ? st.chan("opossum", 0).max : st.chan("opossum", 0).manual) : "--";
        // firing: the A/B level being sent. Otherwise: the level the NEXT pulse would have, then why we wait / the countdown
        String nC = svc.readiness("coyote") >= 1 && dc != null
                ? String.format(java.util.Locale.ROOT, "A %d  B %d", Math.max(0, dc.strength), st.channelB ? Math.max(0, dc.strengthB) : 0)
                : (dc != null && dc.connected ? "→" + svc.nextLevel("coyote", 0) + (st.channelB && !st.coyoteLink ? "/" + svc.nextLevel("coyote", 1) : "") + "  " : "") + svc.readinessNote(this, "coyote");
        String nO = svc.readiness("opossum") >= 1 && dop != null
                ? String.format(java.util.Locale.ROOT, "A %d  B %d", Math.max(0, dop.strength), st.vibBothMotors ? Math.max(0, dop.strengthB) : dop.actualB)
                : (dop != null && dop.connected ? "→" + svc.nextLevel("opossum", 0) + (st.vibBothMotors && !st.vibLink ? "/" + svc.nextLevel("opossum", 1) : "") + "  " : "") + svc.readinessNote(this, "opossum");
        double nowP = java.lang.System.nanoTime() / 1e9;
        pipView.setMotion(svc.motionRunning, svc.motion.level, svc.motion.triggerLevel(), svc.motionRate(),
                svc.lastMotionAt > 0 && nowP - svc.lastMotionAt < 0.15);
        BleDevice dy = svc.devices.get("yokonex");
        boolean yOn = dy != null && dy.connected;
        pipView.setYokonex(yOn, svc.readiness("yokonex"), !yOn ? "" : svc.readiness("yokonex") >= 1
                ? String.format(java.util.Locale.ROOT, "A %d  B %d", Math.max(0, dy.strength), st.ykChannelB ? Math.max(0, dy.strengthB) : 0)
                : "→" + svc.nextLevel("yokonex", 0) + (st.ykChannelB && !st.ykLink ? "/" + svc.nextLevel("yokonex", 1) : "") + "  " + svc.readinessNote(this, "yokonex"),
                String.valueOf(st.chan("yokonex", 0).max));
        pipView.set(bpm, tr.locked(), svc.detector.soundPresent(),
                svc.readiness("coyote"), nC, lvC,
                svc.readiness("opossum"), nO, lvO);
    }

    private void requestPhoneAudio() {
        if (Build.VERSION.SDK_INT < 29) { onLog("phone audio needs Android 10+"); return; }
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_VIDEO) {
            if (result != Activity.RESULT_OK || data == null || data.getData() == null || svc == null) return;
            android.net.Uri u = data.getData();
            try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
            previewVideo(u);                                // watch it first; nothing is stored or analysed until "use"
            return;
        }
        if (req != REQ_PROJECTION) return;
        if (result != Activity.RESULT_OK || data == null) { onLog(getString(R.string.phone_audio_denied)); return; }
        Intent i = new Intent(this, BeatService.class).setAction(BeatService.ACTION_PHONE_AUDIO)
                .putExtra(BeatService.EXTRA_CODE, result).putExtra(BeatService.EXTRA_DATA, data);
        ContextCompat.startForegroundService(this, i);
    }

    private String[] neededPermissions() {
        List<String> p = new ArrayList<>();
        p.add(Manifest.permission.RECORD_AUDIO);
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
        if (code == REQ_CAMERA) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCage();
            else onLog("camera permission denied: Chalk Cage needs the camera");
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startAndBind();
        } else {
            tvStatus.setText(R.string.perm_mic_needed);
        }
    }

    private void startAndBind() {
        Intent i = new Intent(this, BeatService.class).setAction(BeatService.ACTION_START);
        ContextCompat.startForegroundService(this, i);
        bindService(new Intent(this, BeatService.class), conn, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onDestroy() {
        boolean exiting = isFinishing();          // back out of the app / PiP window closed (not a rotation or language change)
        if (svc != null) { svc.setUi(null); unbindService(conn); svc = null; }
        if (exiting) startService(new Intent(this, BeatService.class).setAction(BeatService.ACTION_QUIT));
        super.onDestroy();
    }

    // ---- tabs ---------------------------------------------------------------------------------------

    private void showTab(int mode) {
        pageMusic.setVisibility(mode == 0 ? View.VISIBLE : View.GONE);
        pageMotion.setVisibility(mode == 1 ? View.VISIBLE : View.GONE);
        pageCage.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
        Button[] tabs = {tabMusic, tabMotion, tabCage};
        for (int i = 0; i < 3; i++) {
            tabs[i].setBackgroundResource(mode == i ? R.drawable.bg_btn_accent : R.drawable.bg_btn_ghost);
            tabs[i].setTextColor(mode == i ? C_BG : C_TEXT);
        }
        if (mode == 2 && svc != null && svc.cage != null) svc.cage.attachPreview(cagePreview.getSurfaceProvider());
        // camera game: never let the screen dim or lock while this tab is active
        if (mode == 2) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        mainRoot.setKeepScreenOn(mode == 2);                 // view-level flag as well (survives window recreation)
        cagePreview.setKeepScreenOn(mode == 2);
        if (svc != null) svc.setScreenHold(mode == 2);        // and a screen wake lock held by the service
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
        if (svc.cage != null) svc.cage.attachPreview(cagePreview.getSurfaceProvider());
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> { if (svc != null && svc.cageMode()) buildControls(); }, 1500);   // zoom range known
    }

    // ---- full-screen camera view ----------------------------------------------------------------------

    private final android.os.Handler fullBarTimer = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable hideFullBar = () -> findViewById(R.id.fullBar).setVisibility(View.GONE);

    /** Show the full-screen control bar for a few seconds (tap the screen to bring it back). */
    private void showFullBar() {
        if (!inFullCage) return;
        View bar = findViewById(R.id.fullBar);
        bar.setVisibility(bar.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        findViewById(R.id.fullTapHint).setVisibility(View.GONE);
        fullBarTimer.removeCallbacks(hideFullBar);
        if (bar.getVisibility() == View.VISIBLE) fullBarTimer.postDelayed(hideFullBar, 5000);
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
        try { cageVideo.setSource(src); } catch (Exception e) { onLog("video: " + e.getMessage()); }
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
        vv.setOnErrorListener((mp, what, extra) -> { onLog("video preview: cannot play (" + what + "/" + extra + ")"); return true; });
        box.setOnClickListener(v -> { if (vv.isPlaying()) vv.pause(); else vv.start(); });
        try { vv.setVideoURI(u); } catch (Exception e) { onLog("video preview: " + e.getMessage()); }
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
        try { startActivityForResult(i, REQ_VIDEO); } catch (Exception e) { onLog("no file picker available: " + e.getMessage()); }
    }

    private void enterFullCage() {
        if (svc == null || svc.cage == null || inFullCage) return;
        inFullCage = true;
        if (hasVideo()) { cageVideoBox.setVisibility(View.GONE); fullVideoBox.setVisibility(View.VISIBLE); moveVideoTo(fullVideoBox); fullVideoShown = false; fullVideoBox.post(this::applyFullVideo); }
        findViewById(R.id.fullBar).setVisibility(View.GONE);
        View hint = findViewById(R.id.fullTapHint);
        hint.setVisibility(View.VISIBLE);
        fullBarTimer.postDelayed(() -> hint.setVisibility(View.GONE), 4000);
        mainRoot.setVisibility(View.GONE);
        fullCage.setVisibility(View.VISIBLE);
        androidx.core.view.WindowInsetsControllerCompat ic = androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        ic.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        ic.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        svc.cage.attachPreview(fullPreview.getSurfaceProvider());
        refreshCageButtons();
        updateCageStatus();
    }

    private void exitFullCage() {
        if (!inFullCage) return;
        inFullCage = false;
        fullCage.setVisibility(View.GONE);
        mainRoot.setVisibility(View.VISIBLE);
        if (hasVideo()) { fullVideoBox.setVisibility(View.GONE); cageVideoBox.setVisibility(View.VISIBLE); moveVideoTo(cageVideoBox); cageVideo.setVisibility(View.VISIBLE); }
        androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        if (svc != null && svc.cage != null) svc.cage.attachPreview(cagePreview.getSurfaceProvider());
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
        addSeek(llCage, R.string.cage_level, 0, R.string.end_gentle, R.string.end_hard, 0, 200, Math.max(0, s.cageShockLevel),
                v -> v == 0 ? "MAX" : String.valueOf(v), v -> { s.cageShockLevel = v == 0 ? -1 : v; changed(); }, C_POWER_COYOTE);
        addSeek(llCage, R.string.yk_cage_level, 0, R.string.end_gentle, R.string.end_hard, 0, YokonexProtocol.MAX_LEVEL, Math.max(0, s.ykCageLevel),
                v -> v == 0 ? "MAX" : String.valueOf(v), v -> { s.ykCageLevel = v == 0 ? -1 : v; changed(); }, C_POWER_YOKONEX);
        addSeek(llCage, R.string.cage_shock_s, 0, R.string.end_short, R.string.end_long, 1, 120, s.cageShockS, v -> v + " s", v -> { s.cageShockS = v; changed(); }, C_POWER_COYOTE);
        addSeek(llCage, R.string.cage_warn_s, 0, R.string.end_sooner, R.string.end_rarer, 0, 30, s.cageWarnS, v -> v + " s", v -> { s.cageWarnS = v; changed(); });
        addChoice(llCage, R.string.cage_shock_mode, new int[]{R.string.cage_mode_full, R.string.cage_mode_early, R.string.cage_mode_until}, s.cageShockMode, v -> { s.cageShockMode = v; changed(); });
        addChoice(llCage, R.string.cage_vib, new int[]{R.string.cage_vib_off, R.string.cage_vib_always, R.string.cage_vib_inside, R.string.cage_vib_outside}, s.cageVib, v -> { s.cageVib = v; changed(); });
        subTitle(llCage, R.string.cage_dance_title);
        addSwitch(llCage, R.string.cage_dance, R.string.x_cage_dance, s.cageDance, v -> { s.cageDance = v; changed(); buildControls(); });
        if (s.cageDance) {
            addSeek(llCage, R.string.cage_dance_grace, 0, R.string.end_sooner, R.string.end_rarer, 1, 30, s.cageDanceGraceS, v -> v + " s", v -> { s.cageDanceGraceS = v; changed(); });
            addSeek(llCage, R.string.cage_dance_move, 0, R.string.end_still, R.string.end_vigorous, 3, 60, s.cageDanceMovePct, v -> v + " %", v -> { s.cageDanceMovePct = v; changed(); });
            addSeek(llCage, R.string.cage_dance_level, 0, R.string.end_gentle, R.string.end_hard, 0, 200, Math.max(0, s.cageDanceLevel),
                    v -> v == 0 ? getString(R.string.cage_same_level) : String.valueOf(v), v -> { s.cageDanceLevel = v == 0 ? -1 : v; changed(); }, C_POWER_COYOTE);
        }
        subTitle(llCage, R.string.cage_follow_title);
        addSwitch(llCage, R.string.cage_follow, R.string.x_cage_follow, s.cageFollow, v -> { s.cageFollow = v; changed(); if (v) svc.loadVideoPoses(false); loadVideo(); buildControls(); });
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
            if (!s.cageDance)
                addSeek(llCage, R.string.cage_dance_level, 0, R.string.end_gentle, R.string.end_hard, 0, 200, Math.max(0, s.cageDanceLevel),
                        v -> v == 0 ? getString(R.string.cage_same_level) : String.valueOf(v), v -> { s.cageDanceLevel = v == 0 ? -1 : v; changed(); }, C_POWER_COYOTE);
        }
        if (s.cageDance || s.cageFollow)
            addSeek(llCage, R.string.yk_dance_level, 0, R.string.end_gentle, R.string.end_hard, 0, YokonexProtocol.MAX_LEVEL, Math.max(0, s.ykDanceLevel),
                    v -> v == 0 ? getString(R.string.cage_same_level) : String.valueOf(v), v -> { s.ykDanceLevel = v == 0 ? -1 : v; changed(); }, C_POWER_YOKONEX);
        subTitle(llCage, R.string.step4);
        addSwitch(llCage, R.string.cage_voice, 0, s.cageVoice, v -> { s.cageVoice = v; changed(); });
        addSwitch(llCage, R.string.cage_debug, R.string.x_cage_debug, s.cageDebug, v -> { s.cageDebug = v; changed(); });
        addSwitch(llCage, R.string.cage_notdet, 0, s.cageNotDetOut, v -> { s.cageNotDetOut = v; changed(); });
        addSeek(llCage, R.string.cage_outside_pct, 0, R.string.end_hand, R.string.end_body, 5, 80, s.cageOutsidePct, v -> v + " %", v -> { s.cageOutsidePct = v; changed(); });
        addSeek(llCage, R.string.cage_min_area, 0, R.string.end_small, R.string.end_big, 1, 30, s.cageMinAreaPct, v -> v + " %", v -> { s.cageMinAreaPct = v; changed(); });
    }

    private void addChoice(LinearLayout parent, int labelRes, int[] optionRes, int current, IntConsumer onPick) {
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
        String txt; int col;
        if (!cam) { txt = getString(R.string.cage_st_nocam); col = C_DIM; }
        else if (s.cagePaused) { txt = getString(R.string.cage_st_paused); col = C_DANGER; }
        else if (!s.cageLocked) { txt = getString(R.string.cage_st_draw); col = C_ACCENT; }
        else if (o.state == CageLogic.SHOCK) {
            txt = Lang.str(this, R.string.cage_st_shock, o.shockLeft) + (o.returnedDuringShock ? "  " + getString(R.string.cage_st_back) : "");
            col = o.returnedDuringShock ? C_GO : C_POWER_COYOTE;
        }
        else if (o.state == CageLogic.WARNING) { txt = Lang.str(this, R.string.cage_st_warn, o.warnLeft); col = 0xFFFFB300; }
        else if (o.followShock) { txt = getString(R.string.cage_st_follow_shock); col = C_POWER_COYOTE; }
        else if (o.danceShock) { txt = getString(R.string.cage_st_dance_shock); col = C_POWER_COYOTE; }
        else if (!o.detected) { txt = getString(R.string.cage_st_none); col = C_MUTED; }
        else if (s.cageDance && o.stillS > 0.5) { txt = Lang.str(this, R.string.cage_st_still, o.stillS, s.cageDanceGraceS); col = 0xFFFFB300; }
        else { txt = getString(o.inside ? R.string.cage_st_inside : R.string.cage_st_outside); col = o.inside ? C_GO : C_DANGER; }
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
            ov.cx = svc.cageCx; ov.cy = svc.cageCy;
            ov.mask = s.cageDebug && svc.cage != null ? svc.cage.maskBitmap : null;
            ov.showMotion = cam && s.cageLocked;
            ov.motion = svc.cageMotion; ov.motionMin = s.cageDanceMovePct / 100.0;
            ov.danceMode = s.cageDance; ov.danceShock = o.danceShock; ov.stillS = o.stillS; ov.graceS = s.cageDanceGraceS;
            ov.invalidate();
        }
        if (inFullCage) {
            // corner HUD: top-left = status; bottom-left = devices + rules; bottom-right = timers + flags
            fullTL.setText(txt); fullTL.setTextColor(col);
            BleDevice dc = svc.devices.get("coyote"), dop = svc.devices.get("opossum");
            String lvl = s.cageShockLevel < 0 ? "MAX" : String.valueOf(s.cageShockLevel);
            int[] vib = {R.string.off, R.string.hud_vib_always, R.string.hud_vib_inside, R.string.hud_vib_outside};
            BleDevice dy = svc.devices.get("yokonex");
            String yk = dy != null && dy.connected ? "   Y " + Math.max(0, dy.strength) + (dy.strength > 0 ? "⚡" : "") : "";
            fullBL.setText(String.format(java.util.Locale.ROOT, "C %s%s   O %s%s\n%s\n%s\n%s%s",
                    dc != null && dc.connected ? String.valueOf(Math.max(0, dc.strength)) : "--", dc != null && dc.connected && dc.strength > 0 ? "⚡" : "",
                    dop != null && dop.connected ? String.valueOf(Math.max(0, dop.strength)) : "--", yk,
                    Lang.str(this, R.string.hud_shock, lvl, s.cageShockS), Lang.str(this, R.string.hud_warn, s.cageWarnS),
                    Lang.str(this, R.string.hud_vib, getString(vib[Math.max(0, Math.min(3, s.cageVib))])),
                    s.cageDance ? "\n" + Lang.str(this, R.string.hud_dance, s.cageDanceMovePct, s.cageDanceGraceS) : ""));
            String timers = o.state == CageLogic.SHOCK ? String.format(java.util.Locale.ROOT, "⚡ %.0f s", o.shockLeft)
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
        llCoyote.removeAllViews(); llOpossum.removeAllViews(); llTiming.removeAllViews();
        llAudio.removeAllViews(); llRate.removeAllViews(); llCoyoteOut.removeAllViews(); llOpossumOut.removeAllViews(); llYokonexOut.removeAllViews();
        llMotion.removeAllViews();
        llCage.removeAllViews();
        showTab(s.mode);
        buildMotionControls(s);
        buildCageControls(s);
        addSwitch(llAudio, R.string.mic_fallback, R.string.x_mic_fallback, s.micFallback, v -> { s.micFallback = v; changed(); });
        addSwitch(llAudio, R.string.ble_bond, R.string.x_ble_bond, s.bleBond, v -> { s.bleBond = v; changed(); });
        addSwitch(llAudio, R.string.motion_switch, R.string.x_motion, s.screenMotion, v -> { svc.setScreenMotion(v); buildControls(); });
        if (s.screenMotion) {
            addSeek(llAudio, R.string.motion_sens, 0, R.string.end_strict, R.string.end_eager, 1, 10, s.motionSens, v -> v + " / 10", v -> { s.motionSens = v; changed(); });
            addSwitch(llAudio, R.string.motion_coyote, 0, s.motionCoyote, v -> { s.motionCoyote = v; changed(); });
            addSwitch(llAudio, R.string.motion_opossum, 0, s.motionOpossum, v -> { s.motionOpossum = v; changed(); });
        }

        // Coyote output dials (common to both tabs): one set for A+B when linked, otherwise a set per channel
        addSwitch(llCoyoteOut, R.string.coy_channel_b, R.string.x_both, s.channelB, v -> { s.channelB = v; changed(); buildControls(); });
        if (s.channelB) addSwitch(llCoyoteOut, R.string.link_ab, R.string.x_link, s.coyoteLink, v -> { s.setLinked("coyote", v); changed(); buildControls(); });
        if (s.coyoteLink || !s.channelB) {
            coyoteChannelDials(llCoyoteOut, s.cA, R.string.chan_ab);
        } else {
            coyoteChannelDials(llCoyoteOut, s.cA, R.string.chan_a);
            coyoteChannelDials(llCoyoteOut, s.cB, R.string.chan_b);
        }
        // YokoNex output dials: same shape as the Coyote's, on the YokoNex scale. Triggers are the Coyote's.
        hint(llYokonexOut, R.string.yk_hint);
        addSwitch(llYokonexOut, R.string.coy_channel_b, 0, s.ykChannelB, v -> { s.ykChannelB = v; changed(); buildControls(); });
        if (s.ykChannelB) addSwitch(llYokonexOut, R.string.link_ab, R.string.x_link, s.ykLink, v -> { s.setLinked("yokonex", v); changed(); buildControls(); });
        if (s.ykLink || !s.ykChannelB) {
            yokonexChannelDials(llYokonexOut, s.yA, s.ykChannelB ? R.string.chan_ab : R.string.chan_a);
        } else {
            yokonexChannelDials(llYokonexOut, s.yA, R.string.chan_a);
            yokonexChannelDials(llYokonexOut, s.yB, R.string.chan_b);
        }
        // Coyote music triggers
        addSwitch(llCoyote, R.string.coy_auto, R.string.x_auto, s.autoStrength, v -> { s.autoStrength = v; changed(); });
        subTitle(llCoyote, R.string.move_delay_title);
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
        llCoyote.addView(tvDip);
        hint(llCoyote, R.string.x_dip);
        llCoyote.addView(spDip);
        if (s.dipMode != 0)
            addSeek(llCoyote, R.string.dip_thr, 0, R.string.end_still, R.string.end_vigorous, 3, 60, s.dipThrX10, v -> String.format(java.util.Locale.ROOT, "%.1f m/s²", v / 10.0), v -> { s.dipThrX10 = v; changed(); });
        if (s.dipMode == 2) {
            addSwitch(llCoyote, R.string.dip_coyote, 0, s.dipCoyote, v -> { s.dipCoyote = v; changed(); });
            addSwitch(llCoyote, R.string.dip_opossum, 0, s.dipOpossum, v -> { s.dipOpossum = v; changed(); });
        }
        addSwitch(llCoyote, R.string.move_delay, R.string.x_move_delay, s.moveDelayOn, v -> { svc.setMoveDelay(v); buildControls(); });
        tvMoveDelay = null;
        if (s.moveDelayOn) {
            tvMoveDelay = new TextView(this);
            tvMoveDelay.setTextColor(C_GO); tvMoveDelay.setTextSize(12); tvMoveDelay.setTypeface(android.graphics.Typeface.MONOSPACE);
            tvMoveDelay.setPadding(0, dp(4), 0, dp(4));
            llCoyote.addView(tvMoveDelay);
            addSeek(llCoyote, R.string.move_delay_max, 0, R.string.end_sooner, R.string.end_rarer, 5, 300, s.moveDelayMaxS, v -> v + " s", v -> { s.moveDelayMaxS = v; changed(); });
            addSwitch(llCoyote, R.string.move_delay_random, R.string.x_move_delay_random, s.moveDelayRandom, v -> { s.moveDelayRandom = v; changed(); buildControls(); });
            if (s.moveDelayRandom)
                addSwitch(llCoyote, R.string.move_delay_show, R.string.x_move_delay_show, s.moveDelayShowLimit, v -> { s.moveDelayShowLimit = v; changed(); });
            addSeek(llCoyote, R.string.move_delay_need, 0, R.string.end_still, R.string.end_vigorous, 5, 100, s.moveDelayNeedPct, v -> v + " %", v -> { s.moveDelayNeedPct = v; changed(); });
            addSwitch(llCoyote, R.string.move_delay_final, R.string.x_move_delay_final, s.moveDelayFinal, v -> { s.moveDelayFinal = v; changed(); buildControls(); });
            if (s.moveDelayFinal)
                addSeek(llCoyote, R.string.move_delay_shock, 0, R.string.end_short, R.string.end_long, 1, 30, s.moveDelayShockS, v -> v + " s", v -> { s.moveDelayShockS = v; changed(); }, C_POWER_COYOTE);
        }
        subTitle(llCoyote, R.string.step4);
        addSeek(llCoyote, R.string.sens_level, R.string.x_sens, R.string.end_strict, R.string.end_eager, 1, 10, s.coyoteSens, v -> v + " / 10", v -> { s.coyoteSens = v; changed(); });
        addRate(llCoyote, s.coyotePulseRate, v -> { s.coyotePulseRate = v; changed(); });
        addSeek(llCoyote, R.string.bpm_min, R.string.x_bpm_range, R.string.end_slow, R.string.end_fast, 60, 220, s.coyoteBpmMin, v -> v <= 60 ? getString(R.string.bpm_any) : v + " BPM",
                v -> { s.coyoteBpmMin = v; if (s.coyoteBpmMax < v) s.coyoteBpmMax = v; changed(); });
        addSeek(llCoyote, R.string.bpm_max, 0, R.string.end_slow, R.string.end_fast, 60, 220, s.coyoteBpmMax, v -> v >= 220 ? getString(R.string.bpm_any) : v + " BPM",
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
        llCoyote.addView(tvTimer);
        hint(llCoyote, R.string.x_timer);
        llCoyote.addView(spTimer);
        if (s.coyoteTimerMode != 0)
            addSwitch(llCoyote, R.string.timer_pause_move, R.string.x_timer_pause_move, s.timerPauseOnMove, v -> { s.timerPauseOnMove = v; changed(); });
        if (s.coyoteTimerMode == 1)
            addSeek(llCoyote, R.string.coy_max_wait, 0, R.string.end_sooner, R.string.end_rarer, 5, 300, s.coyoteMaxWaitS, v -> v + " s", v -> { s.coyoteMaxWaitS = v; changed(); });
        if (s.coyoteTimerMode == 2) {
            addSeek(llCoyote, R.string.timer_rand_min, 0, R.string.end_sooner, R.string.end_rarer, 1, 600, s.coyoteRandMinS, v -> v + " s",
                    v -> { s.coyoteRandMinS = v; if (s.coyoteRandMaxS < v) s.coyoteRandMaxS = v; changed(); });
            addSeek(llCoyote, R.string.timer_rand_max, 0, R.string.end_sooner, R.string.end_rarer, 1, 600, s.coyoteRandMaxS, v -> v + " s",
                    v -> { s.coyoteRandMaxS = v; if (s.coyoteRandMinS > v) s.coyoteRandMinS = v; changed(); });
        }

        addSwitch(llOpossumOut, R.string.vib_both_motors, R.string.x_both, s.vibBothMotors, v -> { s.vibBothMotors = v; changed(); buildControls(); });
        if (s.vibBothMotors) addSwitch(llOpossumOut, R.string.link_ab, R.string.x_link, s.vibLink, v -> { s.setLinked("opossum", v); changed(); buildControls(); });
        addSwitch(llOpossumOut, R.string.vib_follow, R.string.x_vib_follow, s.vibFollowTempo, v -> { s.vibFollowTempo = v; changed(); buildControls(); });
        if (s.vibLink || !s.vibBothMotors) {
            opossumChannelDials(llOpossumOut, s.oA, R.string.chan_ab);
        } else {
            opossumChannelDials(llOpossumOut, s.oA, R.string.chan_a);
            opossumChannelDials(llOpossumOut, s.oB, R.string.chan_b);
        }
        // Opossum music triggers
        addSwitch(llOpossum, R.string.vib_any_music, R.string.x_vib_any, s.vibAnyMusic, v -> { s.vibAnyMusic = v; changed(); buildControls(); });
        if (!s.vibAnyMusic) {
            subTitle(llOpossum, R.string.step4);
            addSeek(llOpossum, R.string.sens_level, R.string.x_sens, R.string.end_strict, R.string.end_eager, 1, 10, s.vibSens, v -> v + " / 10", v -> { s.vibSens = v; changed(); });
            addRate(llOpossum, s.vibPulseRate, v -> { s.vibPulseRate = v; changed(); });
            addSeek(llOpossum, R.string.bpm_min, R.string.x_bpm_range, R.string.end_slow, R.string.end_fast, 60, 220, s.vibBpmMin, v -> v <= 60 ? getString(R.string.bpm_any) : v + " BPM",
                    v -> { s.vibBpmMin = v; if (s.vibBpmMax < v) s.vibBpmMax = v; changed(); });
            addSeek(llOpossum, R.string.bpm_max, 0, R.string.end_slow, R.string.end_fast, 60, 220, s.vibBpmMax, v -> v >= 220 ? getString(R.string.bpm_any) : v + " BPM",
                    v -> { s.vibBpmMax = v; if (s.vibBpmMin > v) s.vibBpmMin = v; changed(); });
        }

        addSeek(llTiming, R.string.timing_latency, R.string.x_latency, R.string.end_earlier, R.string.end_later, 0, 400, s.latencyMs, v -> v + " ms", v -> { s.latencyMs = v; changed(); });
        Button rot = ghostButton(R.string.btn_rotate);
        rot.setOnClickListener(v -> { svc.tracker.rotateDownbeat(); svc.log("downbeat -> beat " + (svc.tracker.downbeatPhase() + 1)); });
        llTiming.addView(rot);
        addSeek(llTiming, R.string.timing_bpm_lo, R.string.x_tempo_points, R.string.end_slow, R.string.end_fast, 60, 200, (int) s.bpmLo, v -> v + " BPM",
                v -> { s.bpmLo = Math.min(v, s.bpmHi - 1); changed(); });
        addSeek(llTiming, R.string.timing_bpm_hi, 0, R.string.end_slow, R.string.end_fast, 61, 220, (int) s.bpmHi, v -> v + " BPM",
                v -> { s.bpmHi = Math.max(v, s.bpmLo + 1); changed(); });
        addSwitch(llTiming, R.string.pip_switch, R.string.x_pip, s.pip, v -> { s.pip = v; changed(); refreshPipParams(); });
    }

    /** GYRO tab: relations per device + calibration sliders. */
    private void buildMotionControls(Settings s) {
        hint(llMotion, R.string.x_motion_mode);
        subTitle(llMotion, R.string.sec_estim);
        addRelation(llMotion, R.string.rel_tilt, true, s.coyoteTiltRel, v -> { s.coyoteTiltRel = v; changed(); });
        addRelation(llMotion, R.string.rel_move, false, s.coyoteMoveRel, v -> { s.coyoteMoveRel = v; changed(); });
        addGyroWave(llMotion, Waveforms.COYOTE, s.cA, R.string.chan_a);
        if (s.channelB && !s.coyoteLink) addGyroWave(llMotion, Waveforms.COYOTE, s.cB, R.string.chan_b);
        subTitle(llMotion, R.string.sec_vib);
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
        llMotion.addView(tvConst);
        llMotion.addView(spConst);
        if (s.vibGyroConst == 0) {
            addRelation(llMotion, R.string.rel_tilt, true, s.vibTiltRel, v -> { s.vibTiltRel = v; changed(); });
            addRelation(llMotion, R.string.rel_move, false, s.vibMoveRel, v -> { s.vibMoveRel = v; changed(); });
        }
        addGyroWave(llMotion, Waveforms.OPOSSUM, s.oA, R.string.chan_a);
        if (s.vibBothMotors && !s.vibLink) addGyroWave(llMotion, Waveforms.OPOSSUM, s.oB, R.string.chan_b);
        subTitle(llMotion, R.string.step4);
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
        Settings s = svc.settings;
        double dC = svc.drive("coyote"), dO = svc.drive("opossum");
        int sC = MotionMap.strength(dC, s.chan("coyote", 0).min, s.chan("coyote", 0).max);
        int sO = MotionMap.strength(dO, s.vibFollowTempo ? s.chan("opossum", 0).min : s.chan("opossum", 0).manual,
                s.vibFollowTempo ? s.chan("opossum", 0).max : s.chan("opossum", 0).manual);
        motionReadout.set(run, run ? m.tiltDeg : 0, svc.tiltF, run ? Math.max(m.accel, m.gyro) : 0, svc.moveF, dC, sC, dO, sO);
    }

    /** Coyote output dials for one channel config (strength, random, waveform, mode, intensity, freq, pulse length). */
    private void coyoteChannelDials(LinearLayout parent, Settings.ChannelCfg c, int titleRes) {
        subTitle(parent, titleRes);
        addSeek(parent, R.string.coy_max, R.string.x_max, R.string.end_gentle, R.string.end_hard, 0, 200, c.max, v -> v + " / 200",
                v -> { c.max = v; if (c.min > v) c.min = v; changed(); }, C_POWER_COYOTE);
        addSeek(parent, R.string.coy_base, R.string.x_base, R.string.end_gentle, R.string.end_hard, 0, 200, c.min, String::valueOf,
                v -> { c.min = Math.min(v, c.max); changed(); }, C_POWER_COYOTE);
        addSwitch(parent, R.string.coy_random_level, R.string.x_random, c.randomLevel, v -> { c.randomLevel = v; changed(); });
        addWave(parent, Waveforms.COYOTE, c.wave, id -> { c.wave = id; changed(); });
        hint(parent, R.string.x_wave);
        addSwitch(parent, R.string.wave_mode_beat, R.string.x_wave_mode, !c.continuous, v -> { c.continuous = !v; changed(); });
        addSeek(parent, R.string.coy_intensity, R.string.x_intensity, R.string.end_soft, R.string.end_strong, 0, 100, c.intensity, v -> v + " %", v -> { c.intensity = v; changed(); });
        addSeek(parent, R.string.coy_freq, R.string.x_freq, R.string.end_throb, R.string.end_buzz, 10, 240, c.freq, String::valueOf, v -> { c.freq = v; changed(); });
        addSeek(parent, R.string.timing_burst, R.string.x_burst, R.string.end_short, R.string.end_long, 25, 3000, c.burstMs, v -> v + " ms", v -> { c.burstMs = v; changed(); });
    }

    /** YokoNex output dials for one channel: levels 0-276, Hz and pulse width instead of DG-Lab waveforms. */
    private void yokonexChannelDials(LinearLayout parent, Settings.ChannelCfg c, int titleRes) {
        subTitle(parent, titleRes);
        addSeek(parent, R.string.coy_max, R.string.yk_x_max, R.string.end_gentle, R.string.end_hard, 0, YokonexProtocol.MAX_LEVEL, c.max, v -> v + " / " + YokonexProtocol.MAX_LEVEL,
                v -> { c.max = v; if (c.min > v) c.min = v; changed(); }, C_POWER_YOKONEX);
        addSeek(parent, R.string.coy_base, R.string.x_base, R.string.end_gentle, R.string.end_hard, 0, YokonexProtocol.MAX_LEVEL, c.min, String::valueOf,
                v -> { c.min = Math.min(v, c.max); changed(); }, C_POWER_YOKONEX);
        addSwitch(parent, R.string.coy_random_level, R.string.x_random, c.randomLevel, v -> { c.randomLevel = v; changed(); });
        addSwitch(parent, R.string.wave_mode_beat, R.string.x_wave_mode, !c.continuous, v -> { c.continuous = !v; changed(); });
        addSeek(parent, R.string.coy_freq, R.string.yk_x_freq, R.string.end_throb, R.string.end_buzz, 1, YokonexProtocol.MAX_HZ, c.freq, v -> v + " Hz", v -> { c.freq = v; changed(); });
        addSeek(parent, R.string.yk_width, R.string.yk_x_width, R.string.end_soft, R.string.end_strong, 0, YokonexProtocol.MAX_US, c.pulseUs, v -> v + " µs", v -> { c.pulseUs = v; changed(); });
        addSeek(parent, R.string.timing_burst, R.string.yk_x_burst, R.string.end_short, R.string.end_long, 100, 3000, c.burstMs, v -> v + " ms", v -> { c.burstMs = v; changed(); });
    }

    /** Opossum output dials for one motor config. */
    private void opossumChannelDials(LinearLayout parent, Settings.ChannelCfg c, int titleRes) {
        Settings s = svc.settings;
        subTitle(parent, titleRes);
        if (s.vibFollowTempo) {
            addSeek(parent, R.string.vib_min, 0, R.string.end_gentle, R.string.end_hard, 0, 200, c.min, String::valueOf, v -> { c.min = Math.min(v, c.max); changed(); }, C_POWER_OPOSSUM);
            addSeek(parent, R.string.vib_max, 0, R.string.end_gentle, R.string.end_hard, 0, 200, c.max, String::valueOf,
                    v -> { c.max = v; if (c.min > v) c.min = v; changed(); }, C_POWER_OPOSSUM);
        } else {
            addSeek(parent, R.string.vib_manual, 0, R.string.end_gentle, R.string.end_hard, 0, 200, c.manual, v -> v + " / 200", v -> { c.manual = v; changed(); }, C_POWER_OPOSSUM);
        }
        addWave(parent, Waveforms.OPOSSUM, c.wave, id -> { c.wave = id; changed(); });
        addSwitch(parent, R.string.wave_mode_beat, R.string.x_wave_mode, !c.continuous, v -> { c.continuous = !v; changed(); });
        addSeek(parent, R.string.vib_intensity, R.string.x_intensity, R.string.end_soft, R.string.end_strong, 0, 100, c.intensity, v -> v + " %", v -> { c.intensity = v; changed(); });
        addSeek(parent, R.string.vib_burst, R.string.x_vib_burst, R.string.end_short, R.string.end_long, 100, 3000, c.burstMs, v -> v + " ms", v -> { c.burstMs = v; changed(); });
    }

    // ---- small view factories (design system) -------------------------------------------------------

    private Button ghostButton(int textRes) {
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

    private void subTitle(LinearLayout parent, int textRes) {
        TextView t = new TextView(this);
        t.setText(textRes);
        t.setTextColor(C_MUTED);
        t.setTextSize(11);
        t.setAllCaps(true);
        t.setLetterSpacing(0.12f);
        t.setPadding(0, dp(14), 0, dp(2));
        parent.addView(t);
    }

    private void hint(LinearLayout parent, int textRes) {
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

    private void changed() { if (svc != null) svc.settingsChanged(); }

    /** e.g. "C: go 110-180 BPM" - which tempo range triggers this device, and whether it fires right now. */
    private String fireLine(String tag, String kind) {
        Settings s = svc.settings;
        if ("opossum".equals(kind) && s.vibAnyMusic)
            return tag + ":" + (svc.deviceActive(kind) ? "▶" : "·") + " " + getString(R.string.any_sound);
        if ("coyote".equals(kind) && s.coyoteTimerMode != 0)                       // timer drives the Coyote: show the timer, not the beat lock
            return tag + ":" + (svc.deviceActive(kind) ? "▶" : "·") + " ⏱ " + (svc.timerNote.isEmpty() ? getString(R.string.coy_timer) : svc.timerNote);
        String range = s.bpmMin(kind) <= 60 && s.bpmMax(kind) >= 220 ? getString(R.string.bpm_any)
                : (s.bpmMin(kind) <= 60 ? "≤" + s.bpmMax(kind) : s.bpmMax(kind) >= 220 ? "≥" + s.bpmMin(kind)
                : s.bpmMin(kind) + "-" + s.bpmMax(kind)) + " BPM";
        String why = svc.deviceActive(kind) ? "▶" : !svc.tracker.locked() ? "·"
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

    private void addSeek(LinearLayout parent, int labelRes, int min, int max, int value, IntFunction<String> fmt, IntConsumer onChange) {
        addSeek(parent, labelRes, 0, 0, 0, min, max, value, fmt, onChange);
    }

    /**
     * Slider row: label + value (tap the value to type), an optional ⓘ explainer, −/+ steppers, and small
     * end labels under the track saying what each direction means (so nobody has to remember a sentence).
     */
    private void addSeek(LinearLayout parent, int labelRes, int hintRes, int endLeftRes, int endRightRes,
                         int min, int max, int value, IntFunction<String> fmt, IntConsumer onChange) {
        addSeek(parent, labelRes, hintRes, endLeftRes, endRightRes, min, max, value, fmt, onChange, 0);
    }

    private static final int C_POWER_COYOTE = 0xFFFF2A4A, C_POWER_OPOSSUM = 0xFF39FF7A, C_POWER_YOKONEX = 0xFFA070FF;

    /** accent != 0: a POWER slider: track, thumb, value and steppers glow in the device colour so it stands out. */
    private void addSeek(LinearLayout parent, int labelRes, int hintRes, int endLeftRes, int endRightRes,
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

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void addSwitch(LinearLayout parent, int labelRes, boolean value, java.util.function.Consumer<Boolean> onChange) {
        addSwitch(parent, labelRes, 0, value, onChange);
    }

    /** Switch row with an optional ⓘ explainer that expands under it. */
    private void addSwitch(LinearLayout parent, int labelRes, int hintRes, boolean value, java.util.function.Consumer<Boolean> onChange) {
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
                : "mic".equals(svc.audioSource) ? R.string.src_now_mic : R.string.src_now_none);
        keepScreenOnWhilePhoneAudio();
        llDevices.removeAllViews();
        // connected / connecting devices first (they stop advertising, so a new scan would drop them), then scan results
        java.util.List<BeatService.Found> rows = new ArrayList<>();
        java.util.Set<String> shown = new java.util.HashSet<>();
        for (BleDevice d : svc.devices.values()) {
            BeatService.Found f = svc.found.get(d.address());
            if (f == null) f = new BeatService.Found(d.device, d.name.isEmpty() ? d.label : d.name, d.kind, 0);
            rows.add(f); shown.add(d.address());
        }
        for (BeatService.Found f : svc.found.values()) if (!shown.contains(f.device.getAddress())) rows.add(f);
        if (rows.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText(svc.scanning ? R.string.scanning : R.string.no_devices);
            tv.setTextColor(C_MUTED);
            tv.setPadding(0, dp(8), 0, dp(4));
            llDevices.addView(tv);
        }
        for (BeatService.Found f : rows) {
            BleDevice d = svc.devices.get(f.kind);
            boolean isThis = d != null && d.address().equals(f.device.getAddress());
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, 8, 0, 8);
            TextView tv = new TextView(this);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            boolean remembered = f.device.getAddress().equals(svc.settings.addr(f.kind));
            String state = !isThis ? "" : d.connected
                    ? "  ✓ " + getString(R.string.connected) + (d.battery >= 0 ? " " + d.battery + "%" : "") + (d.bonded() ? " · " + getString(R.string.paired) : "")
                    : d.waiting ? "  " + getString(R.string.waiting_dev) : "  " + getString(R.string.connecting);
            tv.setText(getString("coyote".equals(f.kind) ? R.string.dev_coyote : "yokonex".equals(f.kind) ? R.string.dev_yokonex : R.string.dev_opossum)
                    + "\n" + f.name + (f.rssi != 0 ? "  " + f.rssi + " dBm" : remembered ? "  · " + getString(R.string.remembered) : "") + state);
            tv.setTextColor(isThis && d.connected ? C_GO : C_TEXT);
            Button b = ghostButton(isThis ? R.string.btn_disconnect : R.string.btn_connect);
            b.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            b.setOnClickListener(v -> { if (isThis) svc.disconnect(f.kind); else svc.connect(f.device.getAddress()); });
            row.addView(tv);
            row.addView(b);
            if (remembered && !(isThis && d.connected)) {
                Button fb = ghostButton(R.string.btn_forget);
                fb.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                fb.setOnClickListener(v -> svc.forget(f.kind));
                row.addView(fb);
            }
            llDevices.addView(row);
            if (isThis && d.connected) {
                Switch sw = new Switch(this);
                boolean en = svc.settings.enabled(f.kind);
                sw.setText(en ? R.string.dev_pulse_on : R.string.dev_pulse_off);
                sw.setChecked(en);
                sw.setTextColor(C_TEXT);
                sw.setPadding(dp(8), 0, 0, dp(8));
                sw.setOnCheckedChangeListener((CompoundButton cb, boolean c) -> svc.setDeviceEnabled(f.kind, c));
                llDevices.addView(sw);
            }
        }
    }

    @Override
    public void onLog(String line) {
        tvLog.append(line + "\n");
        String t = tvLog.getText().toString();
        int lines = t.split("\n").length;
        if (lines > 16) tvLog.setText(t.substring(t.indexOf('\n') + 1));
    }

    @Override
    public void onState() {
        if (svc == null) return;
        if (inPip) { updatePip(); return; }
        TempoTracker tr = svc.tracker;
        boolean anyConn = svc.devices.values().stream().anyMatch(d -> d.connected);
        String state = getString(!anyConn ? R.string.state_no_device : svc.armed ? R.string.state_armed : R.string.state_stopped)
                + (svc.muted ? " · " + getString(R.string.state_muted) : "");
        StringBuilder devs = new StringBuilder();
        for (BleDevice d : svc.devices.values()) if (d.connected) {
            devs.append(d.label.charAt(0)).append(':').append(Math.max(0, d.strength)).append('(').append(d.actualA).append(')');
            if (Settings.estim(d.kind) && svc.settings.secondChannel(d.kind)) devs.append('/').append(Math.max(0, d.strengthB)).append('(').append(d.actualB).append(')');
            devs.append(' ');
        }
        String bar = tr.barKnown() ? Lang.str(this, R.string.bar_n, tr.downbeatPhase() + 1) : getString(R.string.bar_unknown);
        tvStatus.setText(Lang.str(this, R.string.status_fmt, state, devs, bar, svc.bursts)
                + (svc.audioRunning ? "" : "  " + getString(R.string.state_mic_off))
                + String.format(java.util.Locale.ROOT, "\n%s ♪ %d   lock %.0f%%   %s %.0f dB (+%.0f over floor)", svc.detector.soundPresent() ? "♫" : "·",
                svc.onsetCount, tr.confidence * 100, "phone".equals(svc.audioSource) ? "in" : "mic",
                svc.detector.levelDb, svc.detector.musicDb)
                + "\n" + fireLine("C", "coyote") + "   " + fireLine("O", "opossum")
                + (svc.timerNote.isEmpty() ? "" : "   ⏱ " + svc.timerNote)
                + (svc.delayNote.isEmpty() ? "" : "   " + svc.delayNote)
                + (svc.settings.dipMode != 0 && svc.motionSensors != null && svc.motionSensors.running
                    ? String.format(java.util.Locale.ROOT, "   ⇣ %d (%.1f)", svc.motionSensors.dips, svc.motionSensors.vert) : "")
                + (svc.motionRunning ? String.format(java.util.Locale.ROOT, "\n▦ motion %.1f (floor %.1f)  onsets %d  downbeat votes %d", svc.motion.level, svc.motion.floorLevel, svc.motion.onsets, tr.evidenceHits) : ""));
        // locked: orange number. Still deciding: grey "~" number with how periodic the beats are. Nothing: dash.
        double now = java.lang.System.nanoTime() / 1e9;
        if (tvMoveDelay != null) tvMoveDelay.setText(svc.moveDelayReadout(this));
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
        BleDevice dc = svc.devices.get("coyote"), dop = svc.devices.get("opossum");
        boolean cOn = dc != null && dc.connected, oOn = dop != null && dop.connected;
        outCoyote.setData(svc.histCoyote, svc.histPos, svc.strengthNormCoyote, "Coyote",
                cOn ? String.format(java.util.Locale.ROOT, "%d/%d  %3d%%", Math.max(0, dc.strength), svc.settings.chan("coyote", 0).max, svc.slotNowCoyote) : "--",
                C_COYOTE, cOn && svc.settings.coyoteEnabled);
        outOpossum.setData(svc.histOpossum, svc.histPos, svc.strengthNormOpossum, "Opossum",
                oOn ? String.format(java.util.Locale.ROOT, "%d/200  %3d%%", Math.max(0, dop.strength), svc.slotNowOpossum) : "--",
                C_OPOSSUM, oOn && svc.settings.opossumEnabled);
        BleDevice dy = svc.devices.get("yokonex");
        boolean yOn = dy != null && dy.connected;
        outYokonex.setVisibility(yOn ? View.VISIBLE : View.GONE);
        if (yOn) outYokonex.setData(svc.histYokonex, svc.histPos, svc.strengthNormYokonex, "YokoNex",
                String.format(java.util.Locale.ROOT, "%d/%d", Math.max(0, dy.strength), svc.settings.chan("yokonex", 0).max), C_YOKONEX, svc.settings.ykEnabled);
        btnArm.setText(svc.armed ? R.string.btn_stop : R.string.btn_arm);
        btnArm.setBackgroundResource(svc.armed ? R.drawable.bg_btn_danger : R.drawable.bg_btn_go);
        if (inFullCage) refreshFullArm();
        btnArm.setTextColor(C_BG);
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
