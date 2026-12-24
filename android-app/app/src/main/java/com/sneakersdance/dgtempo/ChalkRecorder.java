package com.sneakersdance.dgtempo;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.HandlerThread;

import androidx.camera.core.AspectRatio;
import androidx.camera.core.CameraEffect;
import androidx.camera.effects.Frame;
import androidx.camera.effects.OverlayEffect;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;

import java.io.File;

/**
 * Records full-screen Chalk Cage with CameraX's own encoder. The game overlay is drawn onto the
 * recorded frames only (OverlayEffect targeting video capture); the on-screen preview is untouched.
 * The overlay is a snapshot of what the screen shows over the camera picture, refreshed by the
 * activity a few times a second, so the video matches what the player saw.
 */
final class ChalkRecorder {
    interface Done { void onDone(File file, long durationMs, String error); }

    static final long MAX_MS = 30 * 60 * 1000L;           // 30 minutes: as other phone videos and the server (LIMITS.maxDurationSec)
    static final long MAX_BYTES = 1024L * 1024 * 1024;    // and 1 GB

    private final Context ctx;
    private HandlerThread thread;
    private OverlayEffect effect;
    private VideoCapture<Recorder> capture;
    private Recording recording;
    /** Where the picture drawn over the camera frames comes from (upright, covering the whole frame; null = camera only). */
    interface OverlaySource { Bitmap overlay(); }

    private final OverlaySource source;
    volatile Bitmap overlay;               // the default source: set by the caller (RecordController snapshots the screen)
    volatile boolean watermark = true;
    volatile long startedAt = 0;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix toBuffer = new Matrix();

    ChalkRecorder(Context ctx) { this(ctx, null); }

    /** @param source the overlay for each frame; null = whatever was last put in {@link #overlay}. Other game modes pass their own. */
    ChalkRecorder(Context ctx, OverlaySource source) {
        this.ctx = ctx.getApplicationContext();
        this.source = source != null ? source : () -> overlay;
        mark.setColor(0xCCFFFFFF);
        mark.setShadowLayer(3f, 0, 0, Color.BLACK);
        mark.setFakeBoldText(true);
    }

    boolean recording() { return recording != null; }

    /**
     * The shape every camera stream of a recording game uses (preview, analysis, video): 16:9, which is 9:16 upright,
     * so the preview shows what is recorded and boxes drawn over it match the video.
     */
    static androidx.camera.core.resolutionselector.ResolutionSelector shape(android.util.Size size) {
        androidx.camera.core.resolutionselector.ResolutionSelector.Builder b = new androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                .setAspectRatioStrategy(androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY);
        if (size != null) b.setResolutionStrategy(new androidx.camera.core.resolutionselector.ResolutionStrategy(size,
                androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER));
        return b.build();
    }

    /** The use case to bind next to preview and analysis; made once per recording. */
    VideoCapture<Recorder> capture() {
        if (capture == null) {
            Recorder rec = new Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .setAspectRatio(AspectRatio.RATIO_16_9)       // 9:16 upright, the shape of phone videos
                    .setTargetVideoEncodingBitRate(4_000_000)
                    .build();
            capture = new VideoCapture.Builder<>(rec)
                    .setMirrorMode(androidx.camera.core.MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)    // as shown on screen
                    .build();
        }
        return capture;
    }

    CameraEffect effect() {
        if (effect == null) {
            thread = new HandlerThread("chalk-rec");
            thread.start();
            effect = new OverlayEffect(CameraEffect.VIDEO_CAPTURE, 0, new Handler(thread.getLooper()),
                    t -> android.util.Log.w("ChalkRecorder", "overlay", t));
            effect.setOnDrawListener(this::draw);
        }
        return effect;
    }

    /** Draws in upright, as-seen coordinates: the buffer is rotated (and mirrored for the front camera) later. */
    private boolean draw(Frame f) {
        Canvas c = f.getOverlayCanvas();
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        Rect crop = f.getCropRect();
        int rot = f.getRotationDegrees();
        float uw = rot % 180 == 0 ? crop.width() : crop.height(), uh = rot % 180 == 0 ? crop.height() : crop.width();
        Matrix up = new Matrix();                          // buffer -> what the viewer sees
        up.postTranslate(-crop.exactCenterX(), -crop.exactCenterY());
        up.postRotate(rot);
        if (f.isMirroring()) up.postScale(-1, 1);
        up.postTranslate(uw / 2f, uh / 2f);
        if (!up.invert(toBuffer)) return true;
        c.save();
        c.concat(toBuffer);
        Bitmap o = source.overlay();
        if (o != null && !o.isRecycled()) c.drawBitmap(o, null, new RectF(0, 0, uw, uh), bmp);
        if (watermark) {
            mark.setTextSize(Math.min(uh * 0.028f, uw * 0.03f));   // by width too: a tall 9:16 frame must not make it run across the corner text
            String s = "DG Tempo · sneakersdance.com";
            // Top-right: the bottom corners hold the read-out panels.
            c.drawText(s, uw - mark.measureText(s) - uw * 0.03f, uh * 0.025f + mark.getTextSize(), mark);
        }
        c.restore();
        return true;
    }

    /** Starts writing to `out`; the camera must already be bound with capture() and effect(). */
    @SuppressLint("MissingPermission")    // the caller asks for RECORD_AUDIO before passing audio = true
    void start(File out, boolean audio, Done done) {
        FileOutputOptions opts = new FileOutputOptions.Builder(out)
                .setDurationLimitMillis(MAX_MS)
                .setFileSizeLimit(MAX_BYTES)
                .build();
        PendingRecording p = capture().getOutput().prepareRecording(ctx, opts);
        if (audio) p = p.withAudioEnabled();
        startedAt = System.currentTimeMillis();
        recording = p.start(androidx.core.content.ContextCompat.getMainExecutor(ctx), e -> {
            if (!(e instanceof VideoRecordEvent.Finalize)) return;
            VideoRecordEvent.Finalize fin = (VideoRecordEvent.Finalize) e;
            recording = null;
            int err = fin.getError();
            long ms = fin.getRecordingStats().getRecordedDurationNanos() / 1_000_000L;
            // Hitting the length or size limit is a normal end; anything else with no picture is a failure.
            boolean limit = err == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                    || err == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED;
            String msg = err == VideoRecordEvent.Finalize.ERROR_NONE || limit ? null
                    : (fin.getCause() != null ? fin.getCause().getMessage() : "error " + err);
            if (msg != null && (!out.exists() || out.length() == 0)) { done.onDone(null, 0, msg); return; }
            done.onDone(out, ms, null);
        });
    }

    void stop() {
        Recording r = recording;
        if (r != null) r.stop();
    }

    /** After a recording: drop the use case and effect so the camera runs as before. */
    void release() {
        capture = null;
        if (effect != null) { effect.close(); effect = null; }
        if (thread != null) { thread.quitSafely(); thread = null; }
        overlay = null;                                    // the activity owns (and reuses) the bitmaps
    }
}
