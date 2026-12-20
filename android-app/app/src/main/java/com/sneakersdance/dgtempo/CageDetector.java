package com.sneakersdance.dgtempo;

import android.content.Context;
import android.graphics.RectF;
import android.media.Image;

import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.LifecycleOwner;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.SegmentationMask;
import com.google.mlkit.vision.segmentation.Segmenter;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;
import com.google.mlkit.vision.pose.Pose;
import com.google.mlkit.vision.pose.PoseDetection;
import com.google.mlkit.vision.pose.PoseDetector;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;

import java.nio.FloatBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Camera + on-device person segmentation. Each analysed frame yields: how much of the frame is
 * "person" and what share of that person lies outside the box. No frame is kept; they only go to a second screen
 * while one is allowed to watch (picture != null).
 * The box is in normalised upright-image coordinates (0..1); the front camera is mirrored to match
 * the mirrored preview.
 */
public final class CageDetector {
    public interface Listener { void onFrame(double area, double outsideShare, float cx, float cy, double motion); }

    private final Context ctx;
    private final LifecycleOwner owner;
    private ProcessCameraProvider provider;
    private Preview preview;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private Segmenter segmenter;
    private PoseDetector poseDet;
    public volatile boolean poseOn = false;              // follow-the-video: also run the pose model
    public volatile float[] pose;                        // latest landmarks (33 x x,y,conf normalised), null = none
    public volatile float poseAspect = 1f;               // upright image width / height
    public volatile long poseAt = 0;                     // nanoTime of the latest pose
    public volatile boolean running = false, front = false;
    public volatile RectF box = new RectF(0.2f, 0.1f, 0.8f, 0.9f);
    public volatile Listener listener;
    public volatile long frames = 0;
    public volatile int maskW = 0, maskH = 0;
    public volatile boolean debugMask = false;           // build a small translucent bitmap of the person mask
    private boolean[] prevGrid;                          // person cells of the previous frame (for silhouette motion)
    public volatile double motion = 0;                   // share of the silhouette that changed since the last frame, smoothed
    public volatile android.graphics.Bitmap maskBitmap;
    private long lastAt = 0;
    public volatile java.util.function.Consumer<byte[]> picture;       // gets each analysed frame as a JPEG, like the preview: upright, mirrored, with the box
    public volatile float aspect = 0;                                  // width / height of the upright picture, 0 = none seen yet
    public volatile String sizes = "";                                  // what the camera gave us, for the log
    public Runnable onBound;
    public volatile int boxColor = 0xFF00E5FF;
    private volatile Preview.SurfaceProvider pendingSurface;
    private androidx.camera.core.Camera camera;
    public volatile float zoomMin = 1f, zoomMax = 1f, zoom = 1f;
    private float wantedZoom = 1f;
    final ChalkRecorder recorder;
    private volatile boolean recordWanted = false;     // bind a VideoCapture (with the overlay effect) next to the others

    public CageDetector(Context ctx, LifecycleOwner owner) { this.ctx = ctx; this.owner = owner; recorder = new ChalkRecorder(ctx); }

    public void start(boolean frontCamera) {
        this.front = frontCamera;
        ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(ctx);
        f.addListener(() -> {
            try {
                provider = f.get();
                bind();
            } catch (Exception e) {
                android.util.Log.e("CageDetector", "camera init", e);
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(ctx));
    }

    private static androidx.camera.core.resolutionselector.ResolutionSelector shape(android.util.Size size) {
        androidx.camera.core.resolutionselector.ResolutionSelector.Builder b = new androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                .setAspectRatioStrategy(androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY);
        if (size != null) b.setResolutionStrategy(new androidx.camera.core.resolutionselector.ResolutionStrategy(size,
                androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER));
        return b.build();
    }

    private void bind() {
        if (provider == null) return;
        provider.unbindAll();
        if (segmenter == null) {
            segmenter = Segmentation.getClient(new SelfieSegmenterOptions.Builder()
                    .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
                    .enableRawSizeMask()
                    .build());
        }
        // Both streams in the same shape: the box is drawn over the preview and measured on the analysed picture. (A plain
        // target resolution is turned with the phone, and could end up as a square picture under a 4:3 preview.)
        preview = new Preview.Builder().setResolutionSelector(shape(null)).build();
        if (pendingSurface != null) preview.setSurfaceProvider(pendingSurface);
        ImageAnalysis analysis = new ImageAnalysis.Builder()
                .setResolutionSelector(shape(new android.util.Size(640, 480)))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();
        analysis.setAnalyzer(exec, this::analyze);
        CameraSelector sel = front ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
        try {
            if (recordWanted) {
                // Three streams; CameraX 1.4 shares one between preview and video on cameras that can't run three.
                androidx.camera.core.UseCaseGroup g = new androidx.camera.core.UseCaseGroup.Builder()
                        .addUseCase(preview).addUseCase(analysis).addUseCase(recorder.capture())
                        .addEffect(recorder.effect()).build();
                camera = provider.bindToLifecycle(owner, sel, g);
            } else camera = provider.bindToLifecycle(owner, sel, preview, analysis);
            running = true;
            if (preview.getResolutionInfo() != null && analysis.getResolutionInfo() != null)
                sizes = "preview " + preview.getResolutionInfo().getResolution() + ", judged " + analysis.getResolutionInfo().getResolution();
            if (onBound != null) onBound.run();
            androidx.camera.core.ZoomState z = camera.getCameraInfo().getZoomState().getValue();
            if (z != null) { zoomMin = z.getMinZoomRatio(); zoomMax = z.getMaxZoomRatio(); }
            setZoom(wantedZoom);
        } catch (Exception e) {
            android.util.Log.e("CageDetector", "bind", e);
            running = false;
            if (recordWanted) { recordWanted = false; bindError = e.getMessage(); bind(); }    // record failed: keep the game going
        }
    }
    private String bindError;

    /** Main thread. Rebinds with video, then starts writing; `done` runs on the main thread. */
    public void startRecording(java.io.File out, boolean audio, ChalkRecorder.Done done) {
        if (provider == null || recorder.recording()) { done.onDone(null, 0, "camera not ready"); return; }
        recordWanted = true;
        bindError = null;
        bind();
        if (!recordWanted) { recorder.release(); done.onDone(null, 0, "this camera can't record: " + bindError); return; }
        recorder.start(out, audio, (f, ms, err) -> {
            recordWanted = false;
            recorder.release();
            bind();                                              // back to preview + analysis only
            done.onDone(f, ms, err);
        });
    }

    public void stopRecording() { recorder.stop(); }

    public boolean isRecording() { return recorder.recording(); }

    /** The activity hands over its PreviewView surface when the tab is visible (null to detach). */
    public void attachPreview(Preview.SurfaceProvider sp) {
        pendingSurface = sp;
        Preview p = preview;
        if (p != null) androidx.core.content.ContextCompat.getMainExecutor(ctx).execute(() -> p.setSurfaceProvider(sp));
    }

    /** Zoom ratio; below 1.0 means the ultra-wide lens on phones that have one. Clamped to what the camera offers. */
    public void setZoom(float ratio) {
        wantedZoom = ratio;
        androidx.camera.core.Camera cam = camera;
        if (cam == null) return;
        float r = Math.max(zoomMin, Math.min(zoomMax, ratio));
        zoom = r;
        androidx.core.content.ContextCompat.getMainExecutor(ctx).execute(() -> cam.getCameraControl().setZoomRatio(r));
    }

    public void setFront(boolean f) {
        if (f == front) return;
        front = f;
        androidx.core.content.ContextCompat.getMainExecutor(ctx).execute(this::bind);
    }

    public void stop() {
        running = false;
        androidx.core.content.ContextCompat.getMainExecutor(ctx).execute(() -> { if (provider != null) provider.unbindAll(); });
    }

    @androidx.annotation.OptIn(markerClass = androidx.camera.core.ExperimentalGetImage.class)
    private void analyze(ImageProxy proxy) {
        long now = System.nanoTime();
        Image img = proxy.getImage();
        if (img == null || now - lastAt < 90_000_000L) { proxy.close(); return; }   // ~10 fps is plenty
        lastAt = now;
        int rot = proxy.getImageInfo().getRotationDegrees();
        aspect = rot % 180 == 0 ? (float) proxy.getWidth() / proxy.getHeight() : (float) proxy.getHeight() / proxy.getWidth();
        java.util.function.Consumer<byte[]> pic = picture;
        if (pic != null) try { pic.accept(jpeg(proxy, rot)); } catch (RuntimeException | OutOfMemoryError e) { android.util.Log.w("CageDetector", "picture", e); }
        InputImage in = InputImage.fromMediaImage(img, rot);
        boolean wantPose = poseOn;
        if (wantPose && poseDet == null)
            poseDet = PoseDetection.getClient(new PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build());
        int upW = rot % 180 != 0 ? in.getHeight() : in.getWidth(), upH = rot % 180 != 0 ? in.getWidth() : in.getHeight();
        segmenter.process(in)
                .addOnSuccessListener(exec, this::onMask)
                .continueWithTask(exec, t -> wantPose ? poseDet.process(in) : com.google.android.gms.tasks.Tasks.forResult((Pose) null))
                .addOnSuccessListener(exec, p -> onPose(p, upW, upH))
                .addOnCompleteListener(exec, t -> proxy.close());
    }

    private byte[] jpeg(ImageProxy proxy, int rot) {
        android.graphics.Bitmap raw = proxy.toBitmap();
        float k = Math.min(1f, 480f / Math.max(raw.getWidth(), raw.getHeight()));
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.postRotate(rot); m.postScale(front ? -k : k, k);
        android.graphics.Bitmap up = android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
        if (!up.isMutable()) up = up.copy(android.graphics.Bitmap.Config.ARGB_8888, true);
        android.graphics.Paint p = new android.graphics.Paint();
        p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(boxColor);
        RectF b = box;
        new android.graphics.Canvas(up).drawRect(b.left * up.getWidth(), b.top * up.getHeight(), b.right * up.getWidth(), b.bottom * up.getHeight(), p);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(32768);
        up.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, out);
        return out.toByteArray();
    }

    private void onPose(Pose p, int w, int h) {
        if (p == null || p.getAllPoseLandmarks().isEmpty()) { pose = null; return; }
        float[] lm = PoseAnalyzer.landmarks(p, w, h);
        poseAspect = w / (float) h;
        pose = lm;
        poseAt = System.nanoTime();
    }

    private void onMask(SegmentationMask mask) {
        int w = mask.getWidth(), h = mask.getHeight();
        maskW = w; maskH = h;
        java.nio.ByteBuffer bb = mask.getBuffer();
        bb.rewind();
        FloatBuffer buf = bb.order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();   // one float (0..1) per pixel
        RectF b = box;
        float bl = front ? 1 - b.right : b.left, br = front ? 1 - b.left : b.right;
        long person = 0, outside = 0;
        double sx = 0, sy = 0;
        int step = Math.max(1, w / 128);                      // sample ~128 columns: cheap and plenty
        int gw = (w + step - 1) / step, gh = (h + step - 1) / step;
        int[] px = debugMask ? new int[gw * gh] : null;
        boolean[] grid = new boolean[gw * gh];
        long changed = 0, union = 0;
        for (int y = 0; y < h; y += step) {
            float fy = (y + 0.5f) / h;
            boolean yIn = fy >= b.top && fy <= b.bottom;
            for (int x = 0; x < w; x += step) {
                float conf = buf.get(y * w + x);
                if (px != null && conf >= 0.6f) {
                    int gx = x / step; if (front) gx = gw - 1 - gx;       // mirror like the preview
                    px[(y / step) * gw + gx] = conf >= 0.85f ? 0x9900FF88 : 0x6600FF88;
                }
                boolean isP = conf >= 0.6f;
                int gi = (y / step) * gw + (x / step);
                grid[gi] = isP;
                if (prevGrid != null && prevGrid.length == grid.length) {
                    boolean was = prevGrid[gi];
                    if (isP || was) { union++; if (isP != was) changed++; }
                }
                if (!isP) continue;
                person++;
                float fx = (x + 0.5f) / w;
                sx += fx; sy += fy;
                if (!(yIn && fx >= bl && fx <= br)) outside++;
            }
        }
        frames++;
        if (prevGrid != null && union > 0) {
            double m = changed / (double) union;
            motion += (m - motion) * 0.4;                     // ~3-frame smoothing at 10 fps
        }
        prevGrid = grid;
        if (px != null) {
            android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(px, gw, gh, android.graphics.Bitmap.Config.ARGB_8888);
            maskBitmap = bm;
        } else maskBitmap = null;
        long cells = (long) gh * gw;
        double area = person / (double) Math.max(1, cells);
        double share = person == 0 ? 1.0 : outside / (double) person;
        float cx = person == 0 ? -1 : (float) (sx / person), cy = person == 0 ? -1 : (float) (sy / person);
        if (front && cx >= 0) cx = 1 - cx;
        Listener l = listener;
        if (l != null) l.onFrame(area, share, cx, cy, motion);
    }
}
