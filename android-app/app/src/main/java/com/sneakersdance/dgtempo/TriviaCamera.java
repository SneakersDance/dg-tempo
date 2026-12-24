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
 * "Film the player" in Multiple Choice Trivia: the front camera with a preview, recorded by ChalkRecorder with the
 * game drawn over the frames (TriviaPage draws the overlay bitmaps). No person detection: just the picture.
 */
final class TriviaCamera {
    private final Context ctx;
    private final LifecycleOwner owner;
    final ChalkRecorder recorder;
    private ProcessCameraProvider provider;
    private PreviewView view;
    volatile Bitmap overlay;
    private boolean on;
    String error;

    TriviaCamera(Context ctx, LifecycleOwner owner) {
        this.ctx = ctx; this.owner = owner;
        recorder = new ChalkRecorder(ctx, () -> overlay);
    }

    boolean on() { return on; }
    boolean recording() { return recorder.recording(); }

    /** Main thread: camera on, showing in `v`, ready to record. */
    void start(PreviewView v) {
        view = v; on = true;
        ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(ctx);
        f.addListener(() -> {
            try { provider = f.get(); if (on) bind(); }
            catch (Exception e) { error = e.getMessage(); android.util.Log.e("TriviaCamera", "init", e); }
        }, androidx.core.content.ContextCompat.getMainExecutor(ctx));
    }

    private void bind() {
        if (provider == null) return;
        provider.unbindAll();
        Preview p = new Preview.Builder().build();
        p.setSurfaceProvider(view.getSurfaceProvider());
        try {
            UseCaseGroup g = new UseCaseGroup.Builder().addUseCase(p).addUseCase(recorder.capture()).addEffect(recorder.effect()).build();
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, g);
            error = null;
        } catch (Exception e) {
            error = e.getMessage();
            android.util.Log.e("TriviaCamera", "bind", e);
            try { provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, p); } catch (Exception ignored) {}
        }
    }

    /** Starts writing; `done` runs on the main thread when it ends. */
    void record(File out, boolean audio, ChalkRecorder.Done done) {
        if (provider == null || error != null) { done.onDone(null, 0, error != null ? error : "camera not ready"); return; }
        recorder.start(out, audio, (file, ms, err) -> {
            recorder.release();
            if (on) bind();                                   // fresh use cases for the next recording
            done.onDone(file, ms, err);
        });
    }

    void stopRecording() { recorder.stop(); }

    void stop() {
        on = false;
        boolean rec = recorder.recording();
        if (rec) recorder.stop();                             // its done callback releases the recorder
        if (provider != null) provider.unbindAll();
        if (!rec) recorder.release();
    }
}
