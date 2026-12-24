package com.sneakersdance.dgtempo;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * The record button of full-screen Chalk Cage (docs/dg-tempo/recording.md in the website repo):
 * start and stop, the red dot with the time, the overlay snapshots that go into the video, and the
 * choices once a recording ends (save to the phone, upload, both, delete).
 */
final class RecordController {
    static final String PREFS = "rec";
    private final Activity a;
    private final View stage, overlay;               // fullCage and the CageOverlayView on it
    private final TextView[] hud;                     // the corner read-outs: top-left, bottom-left, bottom-right
    private final Button button;
    private final TextView dot;
    private final java.util.function.Supplier<CageDetector> cage;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Bitmap[] buffers = new Bitmap[3];   // rotated so the encoder thread never reads one being drawn
    private int next = 0;
    private File current;

    RecordController(Activity a, View stage, View overlay, TextView[] hud, Button button, TextView dot,
                     java.util.function.Supplier<CageDetector> cage) {
        this.a = a; this.stage = stage; this.overlay = overlay; this.hud = hud; this.button = button; this.dot = dot; this.cage = cage;
        button.setOnClickListener(v -> toggle());
        button.setOnLongClickListener(v -> { options(null); return true; });
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    boolean recording() { CageDetector c = cage.get(); return c != null && c.isRecording(); }

    void toggle() {
        CageDetector c = cage.get();
        if (c == null) return;
        if (c.isRecording()) { c.stopRecording(); return; }
        if (!prefs(a).getBoolean("asked", false)) { options(this::start); return; }
        start();
    }

    /** Stops if recording (leaving full screen, switching camera). */
    void stopIfRecording() { CageDetector c = cage.get(); if (c != null && c.isRecording()) c.stopRecording(); }

    /** What goes into the video; asked before the first recording, and on a long press. */
    void options(Runnable then) {
        SharedPreferences p = prefs(a);
        String[] items = { a.getString(R.string.rec_opt_overlay), a.getString(R.string.rec_opt_watermark), a.getString(R.string.rec_opt_mic),
                a.getString(R.string.rec_opt_wifi) };
        boolean[] on = { p.getBoolean("overlay", true), p.getBoolean("mark", true), p.getBoolean("mic", true), p.getBoolean("wifiOnly", false) };
        new AlertDialog.Builder(a)
                .setTitle(R.string.rec_opt_title)
                .setMultiChoiceItems(items, on, (d, i, v) -> on[i] = v)
                .setPositiveButton(then != null ? R.string.rec_start : R.string.acct_save, (d, w) -> {
                    p.edit().putBoolean("overlay", on[0]).putBoolean("mark", on[1]).putBoolean("mic", on[2]).putBoolean("wifiOnly", on[3])
                            .putBoolean("asked", true).apply();
                    UploadService.nudge(a);                  // a waiting upload re-checks the network rule
                    if (then != null) then.run();
                })
                .setNegativeButton(R.string.up_cancel, null)
                .show();
    }

    private void start() {
        CageDetector c = cage.get();
        if (c == null) return;
        File dir = new File(a.getFilesDir(), "recordings");
        if (!dir.isDirectory() && !dir.mkdirs()) { Toast.makeText(a, R.string.rec_failed, Toast.LENGTH_LONG).show(); return; }
        if (dir.getUsableSpace() < 200L * 1024 * 1024) { Toast.makeText(a, R.string.rec_no_space, Toast.LENGTH_LONG).show(); return; }
        SharedPreferences p = prefs(a);
        boolean mic = p.getBoolean("mic", true)
                && ContextCompat.checkSelfPermission(a, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        c.recorder.watermark = p.getBoolean("mark", true);
        boolean withOverlay = p.getBoolean("overlay", true);
        current = new File(dir, "chalk-cage-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new java.util.Date()) + ".mp4");
        c.startRecording(current, mic, this::done);
        if (!c.isRecording()) return;                  // done() already reported why
        button.setText(R.string.rec_stop);
        dot.setVisibility(View.VISIBLE);
        ui.post(tick);
        if (withOverlay) ui.post(snap);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            CageDetector c = cage.get();
            if (c == null || !c.isRecording()) return;
            long s = (System.currentTimeMillis() - c.recorder.startedAt) / 1000;
            dot.setText(String.format(Locale.ROOT, "● REC %d:%02d", s / 60, s % 60));
            ui.postDelayed(this, 500);
        }
    };

    /** About 7 times a second: draw what lies over the camera picture into a frame-sized bitmap. */
    private final Runnable snap = new Runnable() {
        @Override public void run() {
            CageDetector c = cage.get();
            if (c == null || !c.isRecording()) return;
            try { c.recorder.overlay = snapshot(c.aspect); } catch (RuntimeException | OutOfMemoryError e) { android.util.Log.w("Record", "snapshot", e); }
            ui.postDelayed(this, 140);
        }
    };

    private Bitmap snapshot(float aspect) {
        int sw = stage.getWidth(), sh = stage.getHeight();
        if (sw == 0 || sh == 0 || aspect <= 0) return null;
        // The preview is FIT_CENTER: the camera frame is the centred rectangle of this aspect.
        float fw = sw, fh = sw / aspect;
        if (fh > sh) { fh = sh; fw = sh * aspect; }
        float left = (sw - fw) / 2f, top = (sh - fh) / 2f;
        int bw = 720, bh = Math.round(720 / aspect);
        Bitmap b = buffers[next];
        if (b == null || b.getWidth() != bw || b.getHeight() != bh) buffers[next] = b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        next = (next + 1) % buffers.length;
        b.eraseColor(Color.TRANSPARENT);
        Canvas cv = new Canvas(b);
        float k = bw / fw;
        cv.scale(k, k);
        cv.save();
        cv.translate(-left, -top);
        overlay.draw(cv);                              // box, gesture card, warnings: in screen coordinates
        cv.restore();
        // Corner read-outs sit at the screen's corners, possibly in the bands outside the picture: pin them inside it.
        float m = 14 * a.getResources().getDisplayMetrics().density;
        for (int i = 0; i < hud.length; i++) {
            TextView t = hud[i];
            if (t == null || t.getVisibility() != View.VISIBLE || t.getWidth() == 0) continue;
            float x = i == 2 ? fw - t.getWidth() - m : m, y = i == 0 ? m : fh - t.getHeight() - m;
            cv.save(); cv.translate(x, y); t.draw(cv); cv.restore();
        }
        return b;
    }

    private void done(File f, long ms, String err) {
        button.setText(R.string.rec_record);
        dot.setVisibility(View.GONE);
        ui.removeCallbacks(tick); ui.removeCallbacks(snap);
        if (f == null) {
            Toast.makeText(a, a.getString(R.string.rec_failed) + (err != null ? " (" + err + ")" : ""), Toast.LENGTH_LONG).show();
            return;
        }
        review(a, f, ms, TempoCategory.CHALK_CAGE);
    }

    /** A finished recording: save to the phone, upload (in this category), both, or delete. Also used by Trivia. */
    static void review(Activity a, File f, long ms, String category) {
        if (ms < 1000) { f.delete(); return; }
        String[] items = { a.getString(R.string.rec_save), a.getString(R.string.rec_upload), a.getString(R.string.rec_save_upload), a.getString(R.string.rec_delete) };
        new AlertDialog.Builder(a)
                .setTitle(a.getString(R.string.rec_done_title, ms / 60000, (ms / 1000) % 60))
                .setItems(items, (d, which) -> {
                    if (which == 0 || which == 2) save(a, f);
                    if (which == 1 || which == 2) UploadForm.show(a, f, ms, category);
                    if (which == 0 || which == 3) f.delete();    // saved copy is in the album; or thrown away
                })
                .setCancelable(false)
                .show();
    }

    /** Copies to Movies/DG Tempo in the phone's gallery. */
    private static void save(Activity a, File f) {
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, f.getName());
            v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            Uri uri;
            if (Build.VERSION.SDK_INT >= 29) {
                v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/DG Tempo");
                uri = a.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new java.io.IOException("no media store");
                try (InputStream in = new FileInputStream(f); OutputStream out = a.getContentResolver().openOutputStream(uri)) { copy(in, out); }
            } else {
                if (ContextCompat.checkSelfPermission(a, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    a.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 9);
                    Toast.makeText(a, R.string.rec_need_storage, Toast.LENGTH_LONG).show();
                    return;
                }
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "DG Tempo");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("no folder");
                File dst = new File(dir, f.getName());
                try (InputStream in = new FileInputStream(f); OutputStream out = new FileOutputStream(dst)) { copy(in, out); }
                android.media.MediaScannerConnection.scanFile(a, new String[]{dst.getAbsolutePath()}, null, null);
            }
            Toast.makeText(a, R.string.rec_saved, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(a, R.string.rec_save_failed, Toast.LENGTH_LONG).show();
        }
    }

    private static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[64 * 1024];
        for (int r; (r = in.read(buf)) > 0; ) out.write(buf, 0, r);
    }
}
