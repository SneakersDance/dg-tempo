package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.format.DateUtils;
import android.util.Size;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The share form: title, who can see it, how many people are on camera, and the three binding
 * statements (safety.md §1). The category is fixed by where the video comes from: a Chalk Cage
 * recording, or any video picked from the phone (TempoCategory). Their text comes from the server, in English, because that version is
 * the one that counts; the upload button stays off until all three are ticked.
 *
 * The form opens at once: the video's still, length and size, the account and the statements
 * arrive in the background (the statements kept from last time are drawn meanwhile), and Upload
 * stays off until they are known and fine (UploadGate). The still plays the video in the form.
 */
final class UploadForm {
    private UploadForm() {}

    /** What is being shared: a Chalk Cage / Trivia recording (file), or a video picked from the phone (uri). */
    private static final class Source {
        volatile File file;        // the recording, or the copy of the picked video once made
        Uri uri;                   // the picked video; null for a recording
        volatile long size, durationMs;
        volatile boolean metaDone; // length and size have been read (or could not be)
        volatile String name;
        String category;
        boolean handedOver;        // the upload owns the copy now
        final AtomicBoolean closed = new AtomicBoolean();
    }

    /** A Chalk Cage recording from files/recordings. */
    static void show(Activity a, File file, long durationMs) { show(a, file, durationMs, TempoCategory.CHALK_CAGE); }

    /** A recording from files/recordings, of a game with its own category (Chalk Cage or Trivia); length 0 = read it here. */
    static void show(Activity a, File file, long durationMs, String category) {
        Source s = new Source();
        s.file = file; s.size = file.length(); s.durationMs = durationMs; s.name = file.getName(); s.category = TempoCategory.parse(category);
        s.metaDone = durationMs > 0;
        show(a, s);
    }

    /**
     * Any video from the phone (photo picker). The form opens at once; its length, size and still are
     * read meanwhile. Copied into app storage when the member taps Upload.
     */
    static void show(Activity a, Uri uri) {
        Source s = new Source();
        s.uri = uri; s.size = -1; s.name = "video.mp4"; s.category = TempoCategory.VIDEO;
        show(a, s);
    }

    // ---------------------------------------------------------------- consent statements, kept

    /** The last statements from the server (memory, then prefs): drawn at once next time and refreshed quietly. */
    private static volatile JSONObject lastConsent;

    private static JSONObject keptConsent(Activity a) {
        JSONObject c = lastConsent;
        if (c != null) return c;
        String t = a.getSharedPreferences(UploadGate.PREF, Activity.MODE_PRIVATE).getString("consent", null);
        try { return t == null ? null : (lastConsent = new JSONObject(t)); } catch (org.json.JSONException e) { return null; }
    }

    private static void keepConsent(Activity a, JSONObject c) {
        lastConsent = c;
        a.getSharedPreferences(UploadGate.PREF, Activity.MODE_PRIVATE).edit()
                .putString("consent", c.toString()).putString("consentVersion", c.optString("version")).apply();
    }

    // ---------------------------------------------------------------- the form

    /** The form's moving parts; touched on the main thread only. */
    private static final class Form {
        Activity a;
        Account acct;
        Source src;
        AlertDialog d;
        Button send;
        EditText title, handle;
        LinearLayout notesBox, handleBox, statementsBox;
        TextView videoNote;
        ImageView thumb;
        JSONObject me, consent;
        CheckBox[] boxes = new CheckBox[0];
        String[] ids = new String[0];
        boolean busy;
        final AtomicBoolean leaving = new AtomicBoolean();
        int text, muted, danger, pad;

        void gate() {
            if (send == null) return;
            int ticked = 0;
            for (CheckBox c : boxes) if (c.isChecked()) ticked++;
            String video = UploadGate.video(src.metaDone, src.durationMs, src.size);
            send.setEnabled(UploadGate.canUpload(video, me != null, boxes.length, ticked, title.getText().toString().trim().length() > 0, busy));
            showVideo(video);
        }

        void showVideo(String video) {
            String msg;
            int color = muted;
            switch (video) {
                case UploadGate.CHECKING: msg = a.getString(R.string.up_checking); break;
                case UploadGate.OK:
                    msg = DateUtils.formatElapsedTime(src.durationMs / 1000) + " · " + TempoCategory.sizeLabel(src.size);
                    break;
                case UploadGate.DURATION:
                    msg = Lang.str(a, R.string.upl_too_long, DateUtils.formatElapsedTime(src.durationMs / 1000),
                            DateUtils.formatElapsedTime(TempoCategory.MAX_DURATION_MS / 1000));
                    color = danger; break;
                case UploadGate.SIZE:
                    msg = Lang.str(a, R.string.upl_too_large, TempoCategory.sizeLabel(src.size), TempoCategory.sizeLabel(TempoCategory.MAX_BYTES));
                    color = danger; break;
                default: msg = a.getString(R.string.upl_unreadable); color = danger; break;
            }
            videoNote.setText(msg);
            videoNote.setTextColor(color);
        }

        TextView note(LinearLayout into, String s, int color) {
            TextView t = new TextView(a); t.setText(s); t.setTextColor(color); t.setTextSize(13); into.addView(t); return t;
        }

        void showMe(JSONObject m) {
            me = m;
            notesBox.removeAllViews();
            if (!m.optBoolean("uploadsOpen")) note(notesBox, a.getString(R.string.up_err_closed), muted);
            if (!m.optBoolean("emailVerified")) note(notesBox, a.getString(R.string.acct_err_verify), muted);
            JSONObject profile = m.optJSONObject("profile");
            handleBox.removeAllViews();
            handle = null;
            if (profile == null || profile.isNull("handle")) {
                handle = new EditText(a);
                handle.setHint(R.string.up_handle_hint); handle.setSingleLine(true); handle.setTextColor(text);
                handleBox.addView(handle);
            }
            gate();
        }

        /** Draws the statements; the same ones again keep their ticks. */
        void showConsent(JSONObject c) {
            if (consent != null && consent.toString().equals(c.toString())) return;
            consent = c;
            statementsBox.removeAllViews();
            JSONArray st = c.optJSONArray("statements");
            boxes = new CheckBox[st == null ? 0 : st.length()];
            ids = new String[boxes.length];
            for (int i = 0; i < boxes.length; i++) {
                JSONObject s = st.optJSONObject(i);
                ids[i] = s == null ? "" : s.optString("id");
                CheckBox b = new CheckBox(a);
                b.setText(s == null ? "" : s.optString("text")); b.setTextColor(text); b.setTextSize(13);
                b.setTextDirection(View.TEXT_DIRECTION_LTR);
                b.setOnCheckedChangeListener((v, on) -> gate());
                boxes[i] = b; statementsBox.addView(b);
            }
            note(statementsBox, c.optString("contentRules"), muted);
            gate();
        }

        /** Signed out, or the terms must be accepted first: the form closes and Account opens. */
        void failed(Account.ApiError e, boolean consentPart) {
            String msg = AccountActivity.errorText(a, e);
            if ("TERMS_REQUIRED".equals(e.code) || "UNAUTHORIZED".equals(e.code)) {
                if (!leaving.compareAndSet(false, true)) return;
                Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
                d.dismiss();
                a.startActivity(new Intent(a, AccountActivity.class));
                return;
            }
            if (consentPart) { if (consent == null) { statementsBox.removeAllViews(); note(statementsBox, msg, danger); } }
            else if (me == null) { notesBox.removeAllViews(); note(notesBox, msg, danger); }
        }

        // ---------------------------------------------------------------- the preview

        FrameLayout previewBox;
        ImageView play;
        ImageButton mute;
        PlayerView pv;
        ExoPlayer player;
        LifecycleObserver stopper;

        boolean mutedPref() { return a.getSharedPreferences(UploadGate.PREF, Activity.MODE_PRIVATE).getBoolean(UploadGate.MUTED, UploadGate.MUTED_DEFAULT); }

        void showMute(boolean m) {
            mute.setImageResource(m ? R.drawable.ic_volume_off : R.drawable.ic_volume_on);
            mute.setContentDescription(a.getString(m ? R.string.up_unmute : R.string.up_mute));
        }

        @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
        void startPreview() {
            if (player != null) return;
            Uri u = src.uri != null ? src.uri : src.file != null ? Uri.fromFile(src.file) : null;
            if (u == null) return;
            player = new ExoPlayer.Builder(a).build();
            pv = (PlayerView) android.view.LayoutInflater.from(a).inflate(R.layout.upload_preview_player, previewBox, false);
            pv.setPlayer(player);
            previewBox.addView(pv, 0);
            thumb.setVisibility(View.GONE);
            play.setVisibility(View.GONE);
            mute.setVisibility(View.VISIBLE);
            mute.bringToFront();
            boolean m = mutedPref();
            player.setVolume(m ? 0f : 1f);                   // sound on unless the member muted it last time
            showMute(m);
            player.addListener(new Player.Listener() {
                @Override public void onIsPlayingChanged(boolean playing) { if (pv != null) pv.setKeepScreenOn(playing); }
                @Override public void onPlayerError(@NonNull androidx.media3.common.PlaybackException e) {
                    Toast.makeText(a, R.string.upl_unreadable, Toast.LENGTH_SHORT).show();
                    stopPreview();
                }
            });
            player.setMediaItem(MediaItem.fromUri(u));
            player.prepare();
            player.play();
        }

        /** Back to the still (the form closed, or the screen went away). */
        void stopPreview() {
            if (player != null) { player.release(); player = null; }
            if (pv != null) { pv.setPlayer(null); pv.setKeepScreenOn(false); previewBox.removeView(pv); pv = null; }
            thumb.setVisibility(View.VISIBLE);
            play.setVisibility(View.VISIBLE);
            mute.setVisibility(View.GONE);
        }
    }

    private static void show(Activity a, Source src) {
        Account acct = new Account(a);
        if (!acct.signedIn()) {
            Toast.makeText(a, R.string.up_sign_in_first, Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(a, AccountActivity.class));
            return;
        }
        Form f = build(a, acct, src);
        // The account and the statements in parallel; the video's length, size and still meanwhile.
        new Thread(() -> {
            try {
                JSONObject me = acct.me();
                a.runOnUiThread(() -> { if (!src.closed.get()) f.showMe(me); });
            } catch (Account.ApiError e) {
                a.runOnUiThread(() -> { if (!src.closed.get()) f.failed(e, false); });
            }
        }, "upload-me").start();
        new Thread(() -> {
            try {
                JSONObject c = acct.consent();
                keepConsent(a, c);
                a.runOnUiThread(() -> { if (!src.closed.get()) f.showConsent(c); });
            } catch (Account.ApiError e) {
                a.runOnUiThread(() -> { if (!src.closed.get()) f.failed(e, true); });
            }
        }, "upload-consent").start();
        new Thread(() -> readVideo(a, src, f), "upload-meta").start();
    }

    /** Size, name and a still first (quick), then the length, which may mean reading into the file. */
    private static void readVideo(Activity a, Source src, Form f) {
        int w = Math.min(720, a.getResources().getDisplayMetrics().widthPixels), h = w * 3 / 4;
        Bitmap still = null;
        if (src.uri != null) {
            try (android.database.Cursor c = a.getContentResolver().query(src.uri, new String[]{OpenableColumns.SIZE, OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    if (!c.isNull(0)) src.size = c.getLong(0);
                    if (!c.isNull(1) && !c.getString(1).isEmpty()) src.name = c.getString(1);
                }
            } catch (Exception ignored) {}
            a.runOnUiThread(() -> { if (!src.closed.get()) f.gate(); });     // a file over the size limit says so at once
            if (Build.VERSION.SDK_INT >= 29) {
                try { still = a.getContentResolver().loadThumbnail(src.uri, new Size(w, h), null); } catch (Exception ignored) {}
                postStill(a, src, f, still);
            }
        }
        if (src.metaDone && still != null) return;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            if (src.uri != null) r.setDataSource(a, src.uri); else r.setDataSource(src.file.getAbsolutePath());
            if (!src.metaDone) {
                String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                src.durationMs = d == null ? 0 : Long.parseLong(d);
            }
            if (still == null) {
                still = Build.VERSION.SDK_INT >= 27
                        ? r.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
                        : r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                postStill(a, src, f, still);
            }
        } catch (Exception ignored) {
        } finally { try { r.release(); } catch (Exception ignored) {} }
        if (src.file != null && src.uri == null) src.size = src.file.length();
        src.metaDone = true;
        a.runOnUiThread(() -> { if (!src.closed.get()) f.gate(); });
    }

    private static void postStill(Activity a, Source src, Form f, Bitmap b) {
        if (b != null) a.runOnUiThread(() -> { if (!src.closed.get()) f.thumb.setImageBitmap(b); });
    }

    private static Form build(Activity a, Account acct, Source src) {
        Form f = new Form();
        f.a = a; f.acct = acct; f.src = src;
        int pad = f.pad = Math.round(16 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        int text = f.text = ContextCompat.getColor(a, R.color.text), muted = f.muted = ContextCompat.getColor(a, R.color.muted);
        f.danger = ContextCompat.getColor(a, R.color.danger);

        // The video itself: its still with a play button; tapping plays it here, with sound unless muted.
        f.previewBox = new FrameLayout(a);
        f.previewBox.setBackgroundColor(0xFF000000);
        f.thumb = new ImageView(a);
        f.thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
        f.thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        f.previewBox.addView(f.thumb, new FrameLayout.LayoutParams(-1, -1));
        f.play = new ImageView(a);
        f.play.setImageResource(R.drawable.ic_play_overlay);
        f.play.setContentDescription(a.getString(R.string.up_preview_play));
        f.previewBox.addView(f.play, new FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER));
        f.previewBox.setOnClickListener(v -> f.startPreview());
        f.mute = new ImageButton(a);
        f.mute.setBackgroundColor(0x66000000);
        f.mute.setColorFilter(0xFFFFFFFF);
        f.mute.setVisibility(View.GONE);
        f.mute.setOnClickListener(v -> {
            boolean m = !f.mutedPref();
            a.getSharedPreferences(UploadGate.PREF, Activity.MODE_PRIVATE).edit().putBoolean(UploadGate.MUTED, m).apply();
            if (f.player != null) f.player.setVolume(m ? 0f : 1f);
            f.showMute(m);
        });
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(pad * 3, pad * 3, android.view.Gravity.TOP | android.view.Gravity.END);
        mp.setMargins(pad / 2, pad / 2, pad / 2, pad / 2);
        f.previewBox.addView(f.mute, mp);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, Math.round(220 * a.getResources().getDisplayMetrics().density));
        pp.bottomMargin = pad / 4;
        box.addView(f.previewBox, pp);
        f.videoNote = f.note(box, "", muted);
        f.videoNote.setPadding(0, 0, 0, pad / 2);

        f.notesBox = new LinearLayout(a);
        f.notesBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(f.notesBox);

        TextView cat = new TextView(a);
        cat.setText(a.getString(R.string.up_category, a.getString(VideosTab.categoryName(src.category))));
        cat.setTextColor(text); cat.setTextSize(14);
        cat.setPadding(0, 0, 0, pad / 2);
        box.addView(cat);

        EditText title = f.title = new EditText(a);
        title.setHint(R.string.up_title_hint); title.setSingleLine(true); title.setTextColor(text);
        title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        box.addView(title);
        f.handleBox = new LinearLayout(a);
        f.handleBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(f.handleBox);

        RadioGroup vis = new RadioGroup(a);
        int[][] opts = {{R.string.up_vis_public, 0}, {R.string.up_vis_uploaders, 1}, {R.string.up_vis_private, 2}};
        String[] keys = {"public", "uploaders", "private"};
        for (int[] o : opts) {
            RadioButton r = new RadioButton(a); r.setId(1000 + o[1]); r.setText(o[0]); r.setTextColor(text); vis.addView(r);
        }
        vis.check(1000);                                   // Public preselected (sharing.md)
        box.addView(vis);

        EditText people = new EditText(a);
        people.setHint(R.string.up_people_hint); people.setInputType(InputType.TYPE_CLASS_NUMBER); people.setText("1"); people.setTextColor(text);
        box.addView(people);

        f.note(box, a.getString(R.string.up_binding_note), muted);
        f.statementsBox = new LinearLayout(a);
        f.statementsBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(f.statementsBox);
        TextView copying = f.note(box, "", muted);
        copying.setVisibility(View.GONE);

        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        AlertDialog d = f.d = new AlertDialog.Builder(a)
                .setTitle(R.string.up_form_title)
                .setView(sv)
                .setPositiveButton(R.string.up_send, null)
                .setNegativeButton(R.string.up_cancel, null)
                .create();
        if (a instanceof LifecycleOwner) {               // the screen goes away: the preview stops
            f.stopper = new DefaultLifecycleObserver() { @Override public void onStop(@NonNull LifecycleOwner o) { f.stopPreview(); } };
            ((LifecycleOwner) a).getLifecycle().addObserver(f.stopper);
        }
        d.setOnDismissListener(x -> {                     // a copy no upload took over is not kept
            src.closed.set(true);
            f.stopPreview();
            if (f.stopper != null) ((LifecycleOwner) a).getLifecycle().removeObserver(f.stopper);
            synchronized (src) { if (src.uri != null && src.file != null && !src.handedOver) { src.file.delete(); src.file = null; } }
        });
        d.show();

        Button send = f.send = d.getButton(AlertDialog.BUTTON_POSITIVE);
        JSONObject kept = keptConsent(a);
        if (kept != null) f.showConsent(kept);           // last time's statements at once; the fresh copy replaces them if they changed
        else f.note(f.statementsBox, a.getString(R.string.up_loading), muted);
        f.note(f.notesBox, a.getString(R.string.up_loading), muted);
        title.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st1, int c, int af) {}
            public void onTextChanged(CharSequence s, int st1, int b, int c) {}
            public void afterTextChanged(android.text.Editable e) { f.gate(); }
        });
        f.gate();
        send.setOnClickListener(v -> {
            f.busy = true; f.gate();
            int n;
            try { n = Integer.parseInt(people.getText().toString().trim()); } catch (NumberFormatException e) { n = 0; }
            final int peopleN = n;
            String h = f.handle == null ? null : f.handle.getText().toString().trim();
            final JSONObject consent = f.consent;
            final CheckBox[] boxes = f.boxes;
            final String[] ids = f.ids;
            final boolean[] ticks = new boolean[boxes.length];
            for (int i = 0; i < boxes.length; i++) ticks[i] = boxes[i].isChecked();
            final String titleText = title.getText().toString().trim();
            final String visibility = keys[vis.getCheckedRadioButtonId() - 1000];
            Runnable again = () -> { f.busy = false; f.gate(); };
            new Thread(() -> {
                try {
                    JSONObject c = new JSONObject().put("version", consent.optString("version"));
                    for (int i = 0; i < ids.length; i++) c.put(ids[i], ticks[i]);
                    File file = prepare(a, src, copying);
                    if (file == null) return;                        // closed while copying
                    JSONObject body = new JSONObject()
                            .put("sizeBytes", file.length())
                            .put("durationSec", Math.max(1, src.durationMs / 1000.0))
                            .put("fileName", src.name)
                            .put("title", titleText)
                            .put("visibility", visibility)
                            .put("peopleOnCamera", peopleN)
                            .put("category", src.category)
                            .put("consent", c);
                    if (TempoCategory.CHALK_CAGE.equals(src.category)) body.put("overlay", "cage");
                    if (h != null && !h.isEmpty()) body.put("handle", h);
                    JSONObject r = acct.startUpload(body);
                    boolean gone;
                    synchronized (src) {                              // the dismiss listener deletes a copy nobody took
                        gone = src.closed.get() && src.uri != null;
                        if (!gone) {
                            UploadService.start(a, r.getString("id"), r.getString("uploadUrl"), file, titleText,
                                    UploadService.TARGET_SHARE, body.optString("visibility", null), src.category);
                            src.handedOver = true;
                        }
                    }
                    if (gone) { try { acct.deleteVideo(r.getString("id")); } catch (Account.ApiError ignored) {} return; }
                    a.runOnUiThread(() -> { Toast.makeText(a, R.string.up_started, Toast.LENGTH_LONG).show(); d.dismiss(); });
                } catch (Account.ApiError e) {
                    String msg = AccountActivity.errorText(a, e);
                    a.runOnUiThread(() -> { Toast.makeText(a, msg, Toast.LENGTH_LONG).show(); again.run(); });
                } catch (NoSpace e) {
                    a.runOnUiThread(() -> { Toast.makeText(a, R.string.up_err_space, Toast.LENGTH_LONG).show(); copying.setVisibility(View.GONE); again.run(); });
                } catch (IOException e) {
                    a.runOnUiThread(() -> { Toast.makeText(a, R.string.upl_unreadable, Toast.LENGTH_LONG).show(); copying.setVisibility(View.GONE); again.run(); });
                } catch (Exception e) {
                    a.runOnUiThread(() -> { Toast.makeText(a, R.string.acct_err_generic, Toast.LENGTH_LONG).show(); again.run(); });
                }
            }).start();
        });
        return f;
    }

    private static final class NoSpace extends IOException {}

    /**
     * The file to upload. A picked video is copied into files/picked first, with its progress in the
     * form: the tus upload then reads a file that stays put, so it resumes after the app or phone
     * restarts, which a picker address does not promise. Null when the form was closed meanwhile.
     */
    private static File prepare(Activity a, Source src, TextView progress) throws IOException {
        synchronized (src) { if (src.uri == null || src.file != null) return src.file; }
        File dir = new File(a.getFilesDir(), UploadService.PICKED_DIR);
        dir.mkdirs();
        if (src.size > 0 && dir.getUsableSpace() < src.size + 50L * 1024 * 1024) throw new NoSpace();
        String ext = src.name != null && src.name.lastIndexOf('.') > 0 ? src.name.substring(src.name.lastIndexOf('.')).toLowerCase(java.util.Locale.ROOT) : ".mp4";
        if (!ext.matches("\\.[a-z0-9]{1,5}")) ext = ".mp4";
        File out = new File(dir, java.util.UUID.randomUUID() + ext);
        a.runOnUiThread(() -> { progress.setText(Lang.str(a, R.string.up_copying, 0)); progress.setVisibility(View.VISIBLE); });
        try (InputStream in = a.getContentResolver().openInputStream(src.uri); OutputStream o = new FileOutputStream(out)) {
            if (in == null) throw new IOException("no stream");
            byte[] buf = new byte[256 * 1024];
            long done = 0; int lastPct = -1, n;
            while ((n = in.read(buf)) > 0) {
                if (src.closed.get()) { out.delete(); return null; }
                o.write(buf, 0, n);
                done += n;
                int pct = UploadProgress.percent(done, src.size);
                if (pct != lastPct) { lastPct = pct; a.runOnUiThread(() -> progress.setText(Lang.str(a, R.string.up_copying, pct))); }
            }
        } catch (IOException e) { out.delete(); throw e; }
        synchronized (src) {
            if (src.closed.get()) { out.delete(); return null; }
            src.file = out;
        }
        a.runOnUiThread(() -> progress.setVisibility(View.GONE));
        return out;
    }
}
