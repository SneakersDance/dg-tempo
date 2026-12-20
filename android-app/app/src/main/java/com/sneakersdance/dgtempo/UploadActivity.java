package com.sneakersdance.dgtempo;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Videos → Upload: the running and queued uploads with their percentage and state, the result of
 * the last one, and the recordings on this phone that can be shared (docs/dg-tempo/app-navigation.md).
 * Chalk Cage recordings are shared as "Chalk Cage"; any other video from the phone, chosen with the
 * system photo picker, as "Video" (TempoCategory).
 */
public final class UploadActivity extends AppCompatActivity implements UploadService.Listener {
    private LinearLayout jobsBox, lastBox, filesBox;
    private final Map<String, View[]> jobViews = new HashMap<>();     // id → {card, title, bar, pct, state, cancel}
    private int cText, cMuted, cAccent;
    private final ActivityResultLauncher<PickVisualMediaRequest> pickVideo =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> { if (uri != null) picked(uri); });

    private int dp(int x) { return Math.round(x * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cText = ContextCompat.getColor(this, R.color.text); cMuted = ContextCompat.getColor(this, R.color.muted);
        cAccent = ContextCompat.getColor(this, R.color.accent);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.bg));
        root.setFitsSystemWindows(true);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(ContextCompat.getColor(this, R.color.panel));
        head.setPadding(dp(4), dp(4), dp(12), dp(4));
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(cText);
        back.setBackgroundResource(android.R.drawable.list_selector_background);
        back.setContentDescription(getString(R.string.vid_back));
        back.setOnClickListener(x -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = new TextView(this);
        t.setText(R.string.upl_title); t.setTextColor(cText); t.setTextSize(19); t.setTypeface(null, Typeface.BOLD);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(head);

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(12), dp(12), dp(12), dp(24));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        jobsBox = new LinearLayout(this); jobsBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(jobsBox);
        lastBox = new LinearLayout(this); lastBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(lastBox);

        Button rec = new Button(this, null, 0, R.style.BtnGhost);
        rec.setText(R.string.upl_record_new);
        rec.setOnClickListener(x -> {
            startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_OPEN_CAGE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, dp(52));
        rp.bottomMargin = dp(10);
        body.addView(rec, rp);

        Button pick = new Button(this, null, 0, R.style.BtnGhost);
        pick.setText(R.string.upl_pick_phone);
        pick.setOnClickListener(x -> {
            try {
                pickVideo.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE).build());
            } catch (android.content.ActivityNotFoundException e) {
                android.widget.Toast.makeText(this, R.string.upl_unreadable, android.widget.Toast.LENGTH_LONG).show();
            }
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(52));
        pp.bottomMargin = dp(14);
        body.addView(pick, pp);

        TextView sec = new TextView(this, null, 0, R.style.SectionTitle);
        sec.setText(R.string.upl_on_phone);
        body.addView(sec);
        filesBox = new LinearLayout(this); filesBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(filesBox);
        TextView hint = new TextView(this, null, 0, R.style.Hint);
        hint.setText(R.string.upl_kinds);
        body.addView(hint);
        setContentView(root);
    }

    @Override protected void onStart() {
        super.onStart();
        UploadService.listen(this);
        UploadService.resume(this);              // a stopped upload carries on by itself
        onUploadsChanged();
        showFiles();
    }

    @Override protected void onStop() { super.onStop(); UploadService.unlisten(this); }

    // ---------------------------------------------------------------- uploads

    @Override public void onUploadsChanged() {
        List<UploadService.Job> js = UploadService.jobs(this);
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (UploadService.Job j : js) {
            ids.add(j.id);
            View[] vs = jobViews.get(j.id);
            if (vs == null) { vs = jobCard(j); jobViews.put(j.id, vs); jobsBox.addView(vs[0]); }
            ((TextView) vs[1]).setText(j.title);
            ProgressBar bar = (ProgressBar) vs[2];
            bar.setProgress(j.percent());
            ((TextView) vs[3]).setText(getString(R.string.upl_pct, j.percent()));
            String st = UploadProgress.label(this, j.state, j.percent(), j.error);
            if (j.restarted) st += "\n" + getString(R.string.upl_restarted);
            ((TextView) vs[4]).setText(st);
            vs[0].setContentDescription(j.title + ", " + st);
        }
        for (String id : jobViews.keySet().toArray(new String[0]))
            if (!ids.contains(id)) { jobsBox.removeView(jobViews.get(id)[0]); jobViews.remove(id); }

        lastBox.removeAllViews();
        JSONObject last = UploadService.last(this);
        if (last.has("title") && js.isEmpty()) {
            LinearLayout card = card();
            TextView tt = text(last.optString("title"), 15, cText); tt.setTypeface(null, Typeface.BOLD);
            card.addView(tt);
            String err = last.isNull("error") ? null : last.optString("error", null);
            card.addView(text(UploadProgress.label(this, last.optString("state"), 100, err), 13,
                    UploadProgress.FAILED.equals(last.optString("state")) ? ContextCompat.getColor(this, R.color.danger) : cMuted));
            Button ok = new Button(this, null, 0, R.style.BtnGhost);
            ok.setText(R.string.upl_dismiss);
            ok.setOnClickListener(x -> UploadService.clearLast(this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
            lp.topMargin = dp(8);
            card.addView(ok, lp);
            lastBox.addView(card);
        }
        showFiles();
    }

    private View[] jobCard(UploadService.Job j) {
        LinearLayout card = card();
        card.setFocusable(true);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(j.title, 15, cText);
        title.setTypeface(null, Typeface.BOLD);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView pct = text("", 15, cAccent);
        pct.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        row.addView(pct);
        card.addView(row);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(cAccent));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this, R.color.track)));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(8));
        bp.topMargin = dp(8); bp.bottomMargin = dp(6);
        card.addView(bar, bp);
        TextView state = text("", 13, cMuted);
        card.addView(state);
        Button cancel = new Button(this, null, 0, R.style.BtnGhost);
        cancel.setText(R.string.up_cancel);
        String id = j.id;
        cancel.setOnClickListener(x -> new androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(R.string.upl_cancel_msg)
                .setPositiveButton(R.string.up_cancel, (d, w) -> UploadService.cancel(this, id))
                .setNegativeButton(R.string.upl_keep, null).show());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, dp(44));
        cp.topMargin = dp(8);
        card.addView(cancel, cp);
        return new View[]{card, title, bar, pct, state, cancel};
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundResource(R.drawable.bg_card);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        return t;
    }

    // ---------------------------------------------------------------- recordings on the phone

    private String filesShown = null;                     // null: nothing drawn yet

    private void showFiles() {
        File[] fs = new File(getFilesDir(), "recordings").listFiles(f -> f.getName().endsWith(".mp4"));
        Set<String> busy = UploadService.filesInUse(this);
        StringBuilder key = new StringBuilder();
        if (fs != null) {
            Arrays.sort(fs, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
            for (File f : fs) if (!busy.contains(f.getAbsolutePath())) key.append(f.getName()).append('|');
        }
        if (key.toString().equals(filesShown)) return;                 // progress ticks: nothing to rebuild
        filesShown = key.toString();
        filesBox.removeAllViews();
        if (key.length() == 0) { filesBox.addView(text(getString(R.string.upl_none), 14, cMuted)); return; }
        for (File f : fs) if (!busy.contains(f.getAbsolutePath())) filesBox.addView(fileRow(f));
    }

    private View fileRow(File f) {
        LinearLayout row = card();
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(ContextCompat.getColor(this, R.color.track));
        thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(thumb, new LinearLayout.LayoutParams(dp(60), dp(80)));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(12), 0, dp(8), 0);
        TextView when = text(DateUtils.formatDateTime(this, f.lastModified(), DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH), 15, cText);
        mid.addView(when);
        long gone = f.lastModified() + 7 * 86_400_000L;          // MainActivity.cleanRecordings
        TextView keep = text(Lang.str(this, R.string.upl_kept_until,
                DateUtils.formatDateTime(this, gone, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH)), 12, cMuted);
        mid.addView(keep);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        Button up = new Button(this, null, 0, R.style.BtnAccent);
        up.setText(R.string.up_send);
        up.setEnabled(false);
        row.addView(up, new LinearLayout.LayoutParams(-2, dp(44)));
        new Thread(() -> {                         // length and first frame: slow on big files, so off the main thread
            long ms = 0; Bitmap frame = null;
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(f.getAbsolutePath());
                String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                ms = d == null ? 0 : Long.parseLong(d);
                frame = r.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, dp(120), dp(160));
            } catch (Exception ignored) {
            } finally { try { r.release(); } catch (Exception ignored) {} }
            final long dur = ms; final Bitmap fr = frame;
            runOnUiThread(() -> {
                if (fr != null) thumb.setImageBitmap(fr);
                if (dur > 0) when.setText(when.getText() + " · " + DateUtils.formatElapsedTime(dur / 1000));
                up.setEnabled(dur > 0);
                up.setOnClickListener(x -> UploadForm.show(this, f, dur));
            });
        }, "rec-meta").start();
        return row;
    }

    // ---------------------------------------------------------------- a video from the phone

    /** Reads the picked video's length and size, says so if it is over the limits, then opens the form. */
    private void picked(Uri uri) {
        new Thread(() -> {
            long size = -1, ms = 0;
            String name = null;
            try (android.database.Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE, OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    if (!c.isNull(0)) size = c.getLong(0);
                    if (!c.isNull(1)) name = c.getString(1);
                }
            } catch (Exception ignored) {}
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(this, uri);
                String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                ms = d == null ? 0 : Long.parseLong(d);
            } catch (Exception ignored) {
            } finally { try { r.release(); } catch (Exception ignored) {} }
            final long fSize = size, fMs = ms;
            final String fName = name == null || name.isEmpty() ? "video.mp4" : name;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                String broken = fSize <= 0 || fMs <= 0 ? "unreadable" : TempoCategory.limitBroken(fMs, fSize);
                if (broken == null) { UploadForm.show(this, uri, fMs, fSize, fName); return; }
                String msg;
                if ("duration".equals(broken)) msg = Lang.str(this, R.string.upl_too_long,
                        DateUtils.formatElapsedTime(fMs / 1000), DateUtils.formatElapsedTime(TempoCategory.MAX_DURATION_MS / 1000));
                else if ("size".equals(broken)) msg = Lang.str(this, R.string.upl_too_large,
                        TempoCategory.sizeLabel(fSize), TempoCategory.sizeLabel(TempoCategory.MAX_BYTES));
                else msg = getString(R.string.upl_unreadable);
                new AlertDialog.Builder(this).setMessage(msg).setPositiveButton(R.string.upl_dismiss, null).show();
            });
        }, "picked-meta").start();
    }
}
