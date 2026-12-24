package com.sneakersdance.dgtempo;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.lifecycle.LifecycleOwner;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;

/**
 * "Film the player" in Multiple Choice Trivia: the front (selfie) or back camera with a preview, recorded by ChalkRecorder
 * with the game drawn over the frames (TriviaPage draws the overlay bitmaps). No person detection: just the picture.
 * The front camera is mirrored as on screen; the back one is not. ChalkRecorder draws the overlay upright either way.
 */
final class TriviaCamera {
    private final Context ctx;
    private final LifecycleOwner owner;
    final ChalkRecorder recorder;
    private ProcessCameraProvider provider;
    private PreviewView view;
    volatile Bitmap overlay;
    private boolean on, front = true;
    String error;

    TriviaCamera(Context ctx, LifecycleOwner owner) {
        this.ctx = ctx; this.owner = owner;
        recorder = new ChalkRecorder(ctx, () -> overlay);
    }

    boolean on() { return on; }
    boolean recording() { return recorder.recording(); }
    boolean front() { return front; }

    /**
     * Which camera films. Not recording: shows the other one now. Recording: the caller stops the recording first
     * (TriviaFilm.flip); the other camera is bound when it has been written (see record()).
     */
    void setFront(boolean f) {
        if (f == front) return;
        front = f;
        if (on && !recorder.recording()) bindWhenShown.run();
    }

    /**
     * Binds once the preview is on screen: a hidden PreviewView has no surface yet, and CameraX gives up on a session
     * whose preview surface does not come within 5 s (the page is built at launch, before Trivia is opened).
     */
    private final Runnable bindWhenShown = new Runnable() {
        @Override public void run() {
            if (!on || view == null) return;
            view.removeCallbacks(this);
            if (view.isShown() && view.getWidth() > 0) bind();
            else view.postDelayed(this, 300);
        }
    };

    private CameraSelector lens() { return front ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA; }

    /** Main thread: camera on, showing in `v`, ready to record. */
    void start(PreviewView v) {
        view = v; on = true;
        ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(ctx);
        f.addListener(() -> {
            try { provider = f.get(); if (on) bindWhenShown.run(); }
            catch (Exception e) { error = e.getMessage(); android.util.Log.e("TriviaCamera", "init", e); }
        }, androidx.core.content.ContextCompat.getMainExecutor(ctx));
    }

    private void bind() {
        if (provider == null) return;
        provider.unbindAll();
        Preview p = new Preview.Builder().setResolutionSelector(ChalkRecorder.shape(null)).build();   // the recorded 9:16
        p.setSurfaceProvider(view.getSurfaceProvider());
        try {
            UseCaseGroup g = new UseCaseGroup.Builder().addUseCase(p).addUseCase(recorder.capture()).addEffect(recorder.effect()).build();
            provider.bindToLifecycle(owner, lens(), g);
            error = null;
        } catch (Exception e) {
            error = e.getMessage();
            android.util.Log.e("TriviaCamera", "bind", e);
            try { provider.bindToLifecycle(owner, lens(), p); } catch (Exception ignored) {}
        }
    }

    /** Starts writing; `done` runs on the main thread when it ends. */
    void record(File out, boolean audio, ChalkRecorder.Done done) {
        if (provider == null || error != null) { done.onDone(null, 0, error != null ? error : "camera not ready"); return; }
        recorder.start(out, audio, (file, ms, err) -> {
            recorder.release();
            if (on) bindWhenShown.run();                      // fresh use cases for the next recording (and the other camera after a flip)
            done.onDone(file, ms, err);
        });
    }

    void stopRecording() { recorder.stop(); }

    void stop() {
        on = false;
        if (view != null) view.removeCallbacks(bindWhenShown);
        boolean rec = recorder.recording();
        if (rec) recorder.stop();                             // its done callback releases the recorder
        if (provider != null) provider.unbindAll();
        if (!rec) recorder.release();
    }
}
