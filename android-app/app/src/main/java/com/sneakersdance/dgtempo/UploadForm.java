package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.format.DateUtils;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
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
import androidx.appcompat.app.AppCompatDialog;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The share form: one card per video, each with its title, who can see it, how many people are on
 * camera, and the three binding statements (safety.md §1), ticked per video because they are
 * statements about that video. The category is fixed by where the video comes from: a Chalk Cage /
 * Trivia recording, or videos picked from the phone (TempoCategory). The statements' text comes from
 * the server, in English, because that version is the one that counts. A missing handle is asked
 * once for the whole form.
 *
 * The form opens at once: each video's still, length and size (two at a time), the account and the
 * statements arrive in the background (the statements kept from last time are drawn meanwhile).
 * "Upload N videos" sends the complete cards (UploadGate / UploadBatch); the rest stay with a note of
 * what they still need, and the form closes when no card is left. A still plays its video in the
 * card; one at a time.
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
        final AtomicBoolean closed = new AtomicBoolean();   // the card was removed or the form closed
    }

    /** A Chalk Cage recording from files/recordings. */
    static void show(Activity a, File file, long durationMs) { show(a, file, durationMs, TempoCategory.CHALK_CAGE); }

    /** A recording from files/recordings, of a game with its own category (Chalk Cage or Trivia); length 0 = read it here. */
    static void show(Activity a, File file, long durationMs, String category) {
        Source s = new Source();
        s.file = file; s.size = file.length(); s.durationMs = durationMs; s.name = file.getName(); s.category = TempoCategory.parse(category);
        s.metaDone = durationMs > 0;
        show(a, Collections.singletonList(s));
    }

    /** One video from the phone (photo picker). */
    static void show(Activity a, Uri uri) { showPicked(a, Collections.singletonList(uri)); }

    /**
     * Videos from the phone (photo picker), one card each. The form opens at once; lengths, sizes and
     * stills are read meanwhile. Each is copied into app storage when its upload starts.
     */
    static void showPicked(Activity a, List<Uri> uris) {
        List<Source> l = new ArrayList<>();
        for (Uri u : uris) {
            if (u == null) continue;
            Source s = new Source();
            s.uri = u; s.size = -1; s.name = "video.mp4"; s.category = TempoCategory.VIDEO;
            l.add(s);
        }
        if (!l.isEmpty()) show(a, l);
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

    private static final String[] VIS_KEYS = {"public", "uploaders", "private"};

    // ---------------------------------------------------------------- one video's card

    /** One video in the form; touched on the main thread only (src's fields excepted). */
    private static final class Card {
        final Form f;
        final Source src;
        final UploadBatch.Card st = new UploadBatch.Card();
        LinearLayout root, statementsBox;
        TextView label, videoNote, errorNote, copying;
        EditText title, people;
        RadioGroup vis;
        ImageButton remove;
        CheckBox[] boxes = new CheckBox[0];

        FrameLayout previewBox;
        ImageView thumb, play;
        ImageButton mute;
        PlayerView pv;
        ExoPlayer player;

        Card(Form f, Source src) { this.f = f; this.src = src; }

        Activity a() { return f.a; }

        /** Refreshes what the gate needs from the card's fields, and its line about the video. */
        void update() {
            st.video = UploadGate.video(src.metaDone, src.durationMs, src.size);
            int ticked = 0;
            for (CheckBox c : boxes) if (c.isChecked()) ticked++;
            st.ticked = ticked;
            st.hasTitle = title.getText().toString().trim().length() > 0;
            showVideo();
            errorNote.setText(st.error == null ? "" : st.error);
            errorNote.setVisibility(st.error == null ? View.GONE : View.VISIBLE);
            remove.setEnabled(!st.sending);
            remove.setAlpha(st.sending ? 0.4f : 1f);
        }

        void showVideo() {
            Activity a = a();
            String msg;
            int color = f.muted;
            switch (st.video) {
                case UploadGate.CHECKING: msg = a.getString(R.string.up_checking); break;
                case UploadGate.OK:
                    msg = DateUtils.formatElapsedTime(src.durationMs / 1000) + " · " + TempoCategory.sizeLabel(src.size);
                    break;
                case UploadGate.DURATION:
                    msg = Lang.str(a, R.string.upl_too_long, DateUtils.formatElapsedTime(src.durationMs / 1000),
                            DateUtils.formatElapsedTime(TempoCategory.MAX_DURATION_MS / 1000));
                    color = f.danger; break;
                case UploadGate.SIZE:
                    msg = Lang.str(a, R.string.upl_too_large, TempoCategory.sizeLabel(src.size), TempoCategory.sizeLabel(TempoCategory.MAX_BYTES));
                    color = f.danger; break;
                default: msg = a.getString(R.string.upl_unreadable); color = f.danger; break;
            }
            videoNote.setText(msg);
            videoNote.setTextColor(color);
        }

        /** This card's three statements; drawn again (unticked) only when the server's text changed. */
        void showConsent(JSONArray st) {
            statementsBox.removeAllViews();
            boxes = new CheckBox[st == null ? 0 : st.length()];
            for (int i = 0; i < boxes.length; i++) {
                JSONObject s = st.optJSONObject(i);
                CheckBox b = new CheckBox(a());
                b.setText(s == null ? "" : s.optString("text")); b.setTextColor(f.text); b.setTextSize(13);
                b.setTextDirection(View.TEXT_DIRECTION_LTR);
                b.setOnCheckedChangeListener((v, on) -> f.gate());
                boxes[i] = b; statementsBox.addView(b);
            }
        }

        // ------------------------------------------------------------ the preview

        void showMute(boolean m) {
            mute.setImageResource(m ? R.drawable.ic_volume_off : R.drawable.ic_volume_on);
            mute.setContentDescription(a().getString(m ? R.string.up_unmute : R.string.up_mute));
        }

        @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
        void startPreview() {
            if (player != null) return;
            Uri u = src.uri != null ? src.uri : src.file != null ? Uri.fromFile(src.file) : null;
            if (u == null) return;
            if (f.playing != null && f.playing != this) f.playing.stopPreview();   // one preview at a time
            f.playing = this;
            Activity a = a();
            player = new ExoPlayer.Builder(a).build();
            pv = (PlayerView) android.view.LayoutInflater.from(a).inflate(R.layout.upload_preview_player, previewBox, false);
            pv.setPlayer(player);
            previewBox.addView(pv, 0);
            thumb.setVisibility(View.GONE);
            play.setVisibility(View.GONE);
            mute.setVisibility(View.VISIBLE);
            mute.bringToFront();
            boolean m = f.mutedPref();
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

        /** Back to the still (another preview started, the card went, the form closed, or the screen went away). */
        void stopPreview() {
            if (player != null) { player.release(); player = null; }
            if (pv != null) { pv.setPlayer(null); pv.setKeepScreenOn(false); previewBox.removeView(pv); pv = null; }
            if (f.playing == this) f.playing = null;
            thumb.setVisibility(View.VISIBLE);
            play.setVisibility(View.VISIBLE);
            mute.setVisibility(View.GONE);
        }
    }

    // ---------------------------------------------------------------- the form

    /** The form's moving parts; touched on the main thread only. */
    private static final class Form {
        Activity a;
        Account acct;
        AppCompatDialog d;
        final List<Card> cards = new ArrayList<>();
        final List<Source> all = new ArrayList<>();        // every source the form had, for the clean-up when it closes
        LinearLayout list, notesBox, handleBox;
        TextView heading, footerNote;
        Button send;
        EditText handle;
        JSONObject me, consent;
        String[] ids = new String[0];
        boolean busy, handleSet;
        Card playing;
        ExecutorService meta;
        LifecycleObserver stopper;
        final AtomicBoolean leaving = new AtomicBoolean();
        int text, muted, danger, pad;

        boolean mutedPref() { return a.getSharedPreferences(UploadGate.PREF, Activity.MODE_PRIVATE).getBoolean(UploadGate.MUTED, UploadGate.MUTED_DEFAULT); }

        int statements() { return ids.length; }

        boolean memberHasHandle() {
            JSONObject profile = me == null ? null : me.optJSONObject("profile");
            return handleSet || (profile != null && !profile.isNull("handle"));
        }

        void gate() {
            if (send == null) return;
            List<UploadBatch.Card> sts = new ArrayList<>();
            for (Card c : cards) { c.update(); sts.add(c.st); }
            UploadBatch.Footer ft = UploadBatch.footer(sts, me != null, statements(), busy);
            send.setEnabled(ft.enabled);
            send.setAlpha(ft.enabled ? 1f : 0.5f);
            send.setText(cards.size() == 1 || ft.ready == 0 ? a.getString(R.string.up_send) : Lang.plural(a, R.plurals.up_send_n, ft.ready));
            StringBuilder sb = new StringBuilder();
            if (cards.size() > 1 || ft.unusable > 0) {
                if (ft.incomplete > 0) sb.append(Lang.plural(a, R.plurals.up_need_more, ft.incomplete));
                if (ft.unusable > 0) { if (sb.length() > 0) sb.append('\n'); sb.append(Lang.plural(a, R.plurals.up_cannot_share, ft.unusable)); }
            }
            footerNote.setText(sb);
            footerNote.setVisibility(sb.length() == 0 ? View.GONE : View.VISIBLE);
            heading.setText(cards.size() <= 1 ? a.getString(R.string.up_form_title) : Lang.plural(a, R.plurals.up_form_title_n, cards.size()));
            for (int i = 0; i < cards.size(); i++) {
                Card c = cards.get(i);
                c.label.setVisibility(cards.size() > 1 ? View.VISIBLE : View.GONE);
                c.label.setText(Lang.str(a, R.string.up_card_n, i + 1, cards.size()));
                c.remove.setVisibility(cards.size() > 1 ? View.VISIBLE : View.GONE);
            }
        }

        TextView note(LinearLayout into, String s, int color) {
            TextView t = new TextView(a); t.setText(s); t.setTextColor(color); t.setTextSize(13); into.addView(t); return t;
        }

        void showMe(JSONObject m) {
            me = m;
            notesBox.removeAllViews();
            if (!m.optBoolean("uploadsOpen")) note(notesBox, a.getString(R.string.up_err_closed), muted);
            if (!m.optBoolean("emailVerified")) note(notesBox, a.getString(R.string.acct_err_verify), muted);
            showHandle();
            gate();
        }

        /** The handle field, once for all the cards, while the member has none. */
        void showHandle() {
            if (memberHasHandle()) { handleBox.removeAllViews(); handle = null; return; }
            if (handle != null) return;
            handle = new EditText(a);
            handle.setHint(R.string.up_handle_hint); handle.setSingleLine(true); handle.setTextColor(text);
            handleBox.addView(handle);
        }

        /** Draws the statements on every card; the same ones again keep their ticks. */
        void showConsent(JSONObject c) {
            if (consent != null && consent.toString().equals(c.toString())) return;
            consent = c;
            JSONArray st = c.optJSONArray("statements");
            ids = new String[st == null ? 0 : st.length()];
            for (int i = 0; i < ids.length; i++) { JSONObject s = st.optJSONObject(i); ids[i] = s == null ? "" : s.optString("id"); }
            for (Card k : cards) k.showConsent(st);
            rulesNote.setText(c.optString("contentRules"));
            rulesNote.setTextColor(muted);
            gate();
        }

        TextView rulesNote;

        /** Signed out, or the terms must be accepted first: the form closes and Account opens. */
        boolean leaveFor(Account.ApiError e) {
            if (!"TERMS_REQUIRED".equals(e.code) && !"UNAUTHORIZED".equals(e.code)) return false;
            if (!leaving.compareAndSet(false, true)) return true;
            Toast.makeText(a, AccountActivity.errorText(a, e), Toast.LENGTH_LONG).show();
            d.dismiss();
            a.startActivity(new Intent(a, AccountActivity.class));
            return true;
        }

        void failed(Account.ApiError e, boolean consentPart) {
            if (leaveFor(e)) return;
            String msg = AccountActivity.errorText(a, e);
            if (consentPart) { if (consent == null) { rulesNote.setText(msg); rulesNote.setTextColor(danger); } }
            else if (me == null) { notesBox.removeAllViews(); note(notesBox, msg, danger); }
        }

        /** The card goes (× or uploaded); an unclaimed copy of its video is deleted. The form closes with its last card unless an upload round is finishing. */
        void remove(Card c, boolean sent) {
            c.stopPreview();
            cards.remove(c);
            list.removeView(c.root);
            if (!sent) { c.src.closed.set(true); cleanUp(c.src); }
            if (cards.isEmpty() && !sent) d.dismiss();
            else gate();
        }
    }

    /** A copy of a picked video that no upload took over is not kept. */
    private static void cleanUp(Source src) {
        synchronized (src) { if (src.uri != null && src.file != null && !src.handedOver) { src.file.delete(); src.file = null; } }
    }

    private static void show(Activity a, List<Source> sources) {
        Account acct = new Account(a);
        if (!acct.signedIn()) {
            Toast.makeText(a, R.string.up_sign_in_first, Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(a, AccountActivity.class));
            return;
        }
        Form f = build(a, acct, sources);
        AtomicBoolean closed = f.leaving;
        // The account and the statements in parallel; the videos' lengths, sizes and stills meanwhile.
        new Thread(() -> {
            try {
                JSONObject me = acct.me();
                a.runOnUiThread(() -> { if (f.d.isShowing()) f.showMe(me); });
            } catch (Account.ApiError e) {
                a.runOnUiThread(() -> { if (f.d.isShowing()) f.failed(e, false); });
            }
        }, "upload-me").start();
        new Thread(() -> {
            try {
                JSONObject c = acct.consent();
                keepConsent(a, c);
                a.runOnUiThread(() -> { if (f.d.isShowing()) f.showConsent(c); });
            } catch (Account.ApiError e) {
                a.runOnUiThread(() -> { if (f.d.isShowing()) f.failed(e, true); });
            }
        }, "upload-consent").start();
        f.meta = Executors.newFixedThreadPool(Math.min(UploadBatch.META_THREADS, f.cards.size()));
        for (Card c : new ArrayList<>(f.cards)) f.meta.execute(() -> { if (!c.src.closed.get() && !closed.get()) readVideo(a, c); });
        f.meta.shutdown();                                  // the threads end once every card was read
    }

    /** Size, name and a still first (quick), then the length, which may mean reading into the file. */
    private static void readVideo(Activity a, Card card) {
        Source src = card.src;
        int w = Math.min(720, a.getResources().getDisplayMetrics().widthPixels), h = w * 3 / 4;
        Bitmap still = null;
        if (src.uri != null) {
            try (android.database.Cursor c = a.getContentResolver().query(src.uri, new String[]{OpenableColumns.SIZE, OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    if (!c.isNull(0)) src.size = c.getLong(0);
                    if (!c.isNull(1) && !c.getString(1).isEmpty()) src.name = c.getString(1);
                }
            } catch (Exception ignored) {}
            a.runOnUiThread(() -> { if (!src.closed.get()) card.f.gate(); });     // a file over the size limit says so at once
            if (Build.VERSION.SDK_INT >= 29) {
                try { still = a.getContentResolver().loadThumbnail(src.uri, new Size(w, h), null); } catch (Exception ignored) {}
                postStill(a, card, still);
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
                postStill(a, card, still);
            }
        } catch (Exception ignored) {
        } finally { try { r.release(); } catch (Exception ignored) {} }
        if (src.file != null && src.uri == null) src.size = src.file.length();
        src.metaDone = true;
        a.runOnUiThread(() -> { if (!src.closed.get()) card.f.gate(); });
    }

    private static void postStill(Activity a, Card card, Bitmap b) {
        if (b != null) a.runOnUiThread(() -> { if (!card.src.closed.get()) card.thumb.setImageBitmap(b); });
    }

    // ---------------------------------------------------------------- building it

    private static Form build(Activity a, Account acct, List<Source> sources) {
        Form f = new Form();
        f.a = a; f.acct = acct;
        float dens = a.getResources().getDisplayMetrics().density;
        int pad = f.pad = Math.round(16 * dens);
        f.text = ContextCompat.getColor(a, R.color.text); f.muted = ContextCompat.getColor(a, R.color.muted);
        f.danger = ContextCompat.getColor(a, R.color.danger);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(a, R.color.bg));
        root.setFitsSystemWindows(true);

        // Header: close and the title.
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(ContextCompat.getColor(a, R.color.panel));
        head.setPadding(pad / 4, pad / 4, pad, pad / 4);
        ImageButton close = new ImageButton(a);
        close.setImageResource(R.drawable.ic_close);
        close.setColorFilter(f.text);
        close.setBackgroundResource(android.R.drawable.list_selector_background);
        close.setContentDescription(a.getString(R.string.up_cancel));
        head.addView(close, new LinearLayout.LayoutParams(Math.round(48 * dens), Math.round(48 * dens)));
        f.heading = new TextView(a);
        f.heading.setTextColor(f.text); f.heading.setTextSize(19); f.heading.setTypeface(null, Typeface.BOLD);
        head.addView(f.heading, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(head);

        // The cards, with the account notes and the shared handle above them.
        ScrollView sv = new ScrollView(a);
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad * 3 / 4, pad * 3 / 4, pad * 3 / 4, pad);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        f.notesBox = new LinearLayout(a);
        f.notesBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(f.notesBox);
        f.handleBox = new LinearLayout(a);
        f.handleBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(f.handleBox);
        f.list = new LinearLayout(a);
        f.list.setOrientation(LinearLayout.VERTICAL);
        body.addView(f.list);
        f.rulesNote = f.note(body, "", f.muted);

        // Footer: what is missing, and Upload.
        LinearLayout foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setBackgroundColor(ContextCompat.getColor(a, R.color.panel));
        foot.setPadding(pad, pad / 2, pad, pad / 2);
        f.footerNote = f.note(foot, "", f.muted);
        f.footerNote.setPadding(0, 0, 0, pad / 2);
        f.send = new Button(a, null, 0, R.style.BtnAccent);
        foot.addView(f.send, new LinearLayout.LayoutParams(-1, Math.round(48 * dens)));
        root.addView(foot);

        JSONObject kept = keptConsent(a);
        for (Source s : sources) {
            Card c = card(f, s);
            f.cards.add(c); f.all.add(s); f.list.addView(c.root);
        }

        AppCompatDialog d = f.d = new AppCompatDialog(a, R.style.Theme_DGTempo);
        d.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        if (d.getWindow() != null) {
            d.getWindow().setLayout(-1, -1);
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        close.setOnClickListener(v -> d.dismiss());
        if (a instanceof LifecycleOwner) {               // the screen goes away: the preview stops
            f.stopper = new DefaultLifecycleObserver() { @Override public void onStop(@NonNull LifecycleOwner o) { if (f.playing != null) f.playing.stopPreview(); } };
            ((LifecycleOwner) a).getLifecycle().addObserver(f.stopper);
        }
        d.setOnDismissListener(x -> {                     // copies no upload took over are not kept
            f.leaving.set(true);
            if (f.playing != null) f.playing.stopPreview();
            if (f.stopper != null) ((LifecycleOwner) a).getLifecycle().removeObserver(f.stopper);
            for (Source s : f.all) { s.closed.set(true); cleanUp(s); }
        });
        d.show();

        if (kept != null) f.showConsent(kept);           // last time's statements at once; the fresh copy replaces them if they changed
        else f.rulesNote.setText(a.getString(R.string.up_loading));
        f.note(f.notesBox, a.getString(R.string.up_loading), f.muted);
        f.gate();
        f.send.setOnClickListener(v -> send(f));
        return f;
    }

    /** One video's card: its still and preview, what is known about it, title, who can see it, people, the three statements. */
    private static Card card(Form f, Source src) {
        Activity a = f.a;
        Card c = new Card(f, src);
        float dens = a.getResources().getDisplayMetrics().density;
        int pad = f.pad;
        c.root = new LinearLayout(a, null, 0, R.style.Card);
        c.root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.bottomMargin = Math.round(12 * dens);
        c.root.setLayoutParams(rp);

        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        c.label = new TextView(a);
        c.label.setTextColor(f.text); c.label.setTextSize(14); c.label.setTypeface(null, Typeface.BOLD);
        top.addView(c.label, new LinearLayout.LayoutParams(0, -2, 1));
        c.remove = new ImageButton(a);
        c.remove.setImageResource(R.drawable.ic_close);
        c.remove.setColorFilter(f.muted);
        c.remove.setBackgroundResource(android.R.drawable.list_selector_background);
        c.remove.setContentDescription(a.getString(R.string.up_remove));
        c.remove.setOnClickListener(v -> { if (!c.st.sending) f.remove(c, false); });
        top.addView(c.remove, new LinearLayout.LayoutParams(Math.round(40 * dens), Math.round(40 * dens)));
        c.root.addView(top);

        // The video itself: its still with a play button; tapping plays it here, with sound unless muted.
        c.previewBox = new FrameLayout(a);
        c.previewBox.setBackgroundColor(0xFF000000);
        c.thumb = new ImageView(a);
        c.thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
        c.thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        c.previewBox.addView(c.thumb, new FrameLayout.LayoutParams(-1, -1));
        c.play = new ImageView(a);
        c.play.setImageResource(R.drawable.ic_play_overlay);
        c.play.setContentDescription(a.getString(R.string.up_preview_play));
        c.previewBox.addView(c.play, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        c.previewBox.setOnClickListener(v -> c.startPreview());
        c.mute = new ImageButton(a);
        c.mute.setBackgroundColor(0x66000000);
        c.mute.setColorFilter(0xFFFFFFFF);
        c.mute.setVisibility(View.GONE);
        c.mute.setOnClickListener(v -> {                  // one choice for every card, remembered
            boolean m = !f.mutedPref();
            a.getSharedPreferences(UploadGate.PREF, Activity.MODE_PRIVATE).edit().putBoolean(UploadGate.MUTED, m).apply();
            if (c.player != null) c.player.setVolume(m ? 0f : 1f);
            c.showMute(m);
        });
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(pad * 3, pad * 3, Gravity.TOP | Gravity.END);
        mp.setMargins(pad / 2, pad / 2, pad / 2, pad / 2);
        c.previewBox.addView(c.mute, mp);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, Math.round(200 * dens));
        pp.bottomMargin = pad / 4;
        c.root.addView(c.previewBox, pp);
        c.videoNote = f.note(c.root, "", f.muted);
        c.videoNote.setPadding(0, 0, 0, pad / 2);

        TextView cat = new TextView(a);
        cat.setText(a.getString(R.string.up_category, a.getString(VideosTab.categoryName(src.category))));
        cat.setTextColor(f.text); cat.setTextSize(14);
        cat.setPadding(0, 0, 0, pad / 4);
        c.root.addView(cat);

        c.title = new EditText(a);
        c.title.setHint(R.string.up_title_hint); c.title.setSingleLine(true); c.title.setTextColor(f.text);
        c.title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        c.title.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st1, int n, int af) {}
            public void onTextChanged(CharSequence s, int st1, int b, int n) {}
            public void afterTextChanged(android.text.Editable e) { f.gate(); }
        });
        c.root.addView(c.title);

        c.vis = new RadioGroup(a);
        int[] opts = {R.string.up_vis_public, R.string.up_vis_uploaders, R.string.up_vis_private};
        for (int i = 0; i < opts.length; i++) {
            RadioButton r = new RadioButton(a); r.setId(View.generateViewId()); r.setTag(VIS_KEYS[i]); r.setText(opts[i]); r.setTextColor(f.text);
            c.vis.addView(r);
            if (i == 0) c.vis.check(r.getId());            // Public preselected (sharing.md)
        }
        c.root.addView(c.vis);

        c.people = new EditText(a);
        c.people.setHint(R.string.up_people_hint); c.people.setInputType(InputType.TYPE_CLASS_NUMBER); c.people.setText("1"); c.people.setTextColor(f.text);
        c.root.addView(c.people);

        f.note(c.root, a.getString(R.string.up_binding_note), f.muted);
        c.statementsBox = new LinearLayout(a);
        c.statementsBox.setOrientation(LinearLayout.VERTICAL);
        c.root.addView(c.statementsBox);
        c.copying = f.note(c.root, "", f.muted);
        c.copying.setVisibility(View.GONE);
        c.errorNote = f.note(c.root, "", f.danger);
        c.errorNote.setVisibility(View.GONE);
        return c;
    }

    // ---------------------------------------------------------------- uploading

    /** What one card sends, read on the main thread when Upload is tapped. */
    private static final class Job {
        Card card;
        String title, visibility;
        int people;
        boolean[] ticks;
    }

    /**
     * Starts the complete cards one after the other: each copies its video (picked ones) and starts
     * its own UploadService job, then leaves the form. A failure stays on its card. The form closes
     * when no card is left.
     */
    private static void send(Form f) {
        Activity a = f.a;
        List<Job> jobs = new ArrayList<>();
        for (Card c : f.cards) {
            if (!UploadBatch.ready(c.st, f.me != null, f.statements())) continue;
            Job j = new Job();
            j.card = c;
            j.title = c.title.getText().toString().trim();
            RadioButton r = c.vis.findViewById(c.vis.getCheckedRadioButtonId());
            j.visibility = r == null ? VIS_KEYS[0] : (String) r.getTag();
            try { j.people = Integer.parseInt(c.people.getText().toString().trim()); } catch (NumberFormatException e) { j.people = 0; }
            j.ticks = new boolean[c.boxes.length];
            for (int i = 0; i < c.boxes.length; i++) j.ticks[i] = c.boxes[i].isChecked();
            c.st.sending = true; c.st.error = null;
            jobs.add(j);
        }
        if (jobs.isEmpty()) return;
        f.busy = true; f.gate();
        final boolean hasHandle = f.memberHasHandle();
        final String typed = f.handle == null ? null : f.handle.getText().toString();
        final JSONObject consent = f.consent;
        final String[] ids = f.ids;
        new Thread(() -> {
            boolean handleSet = false;
            int started = 0;
            for (Job j : jobs) {
                Card card = j.card;
                Source src = card.src;
                if (src.closed.get()) continue;
                String err = null;
                try {
                    JSONObject c = new JSONObject().put("version", consent.optString("version"));
                    for (int i = 0; i < ids.length && i < j.ticks.length; i++) c.put(ids[i], j.ticks[i]);
                    File file = prepare(a, src, card.copying);
                    if (file == null) continue;                      // removed or closed while copying
                    JSONObject body = new JSONObject()
                            .put("sizeBytes", file.length())
                            .put("durationSec", Math.max(1, src.durationMs / 1000.0))
                            .put("fileName", src.name)
                            .put("title", j.title)
                            .put("visibility", j.visibility)
                            .put("peopleOnCamera", j.people)
                            .put("category", src.category)
                            .put("consent", c);
                    if (TempoCategory.CHALK_CAGE.equals(src.category)) body.put("overlay", "cage");
                    String h = UploadBatch.handleFor(hasHandle, handleSet, typed);
                    if (h != null) body.put("handle", h);
                    JSONObject r = f.acct.startUpload(body);
                    if (h != null) handleSet = true;
                    boolean gone;
                    synchronized (src) {                              // the clean-up deletes a copy nobody took
                        gone = src.closed.get() && src.uri != null;
                        if (!gone) {
                            UploadService.start(a, r.getString("id"), r.getString("uploadUrl"), file, j.title,
                                    UploadService.TARGET_SHARE, body.optString("visibility", null), src.category);
                            src.handedOver = true;
                        }
                    }
                    if (gone) { try { f.acct.deleteVideo(r.getString("id")); } catch (Account.ApiError ignored) {} continue; }
                    started++;
                    a.runOnUiThread(() -> { card.st.sending = false; card.copying.setVisibility(View.GONE); if (f.cards.contains(card)) f.remove(card, true); });
                    continue;
                } catch (Account.ApiError e) {
                    Account.ApiError ex = e;
                    a.runOnUiThread(() -> f.leaveFor(ex));
                    err = AccountActivity.errorText(a, e);
                } catch (NoSpace e) {
                    err = a.getString(R.string.up_err_space);
                } catch (IOException e) {
                    err = a.getString(R.string.upl_unreadable);
                } catch (Exception e) {
                    err = a.getString(R.string.acct_err_generic);
                }
                final String msg = err;
                a.runOnUiThread(() -> { card.st.sending = false; card.st.error = msg; card.copying.setVisibility(View.GONE); f.gate(); });
            }
            final int n = started;
            final boolean hs = handleSet;
            a.runOnUiThread(() -> {
                f.busy = false;
                for (Job j : jobs) j.card.st.sending = false;
                if (hs) { f.handleSet = true; f.showHandle(); }
                if (!f.d.isShowing()) return;
                if (f.cards.isEmpty()) {
                    Toast.makeText(a, R.string.up_started, Toast.LENGTH_LONG).show();
                    f.d.dismiss();
                    return;
                }
                if (n > 0) Toast.makeText(a, Lang.plural(a, R.plurals.up_started_some, n), Toast.LENGTH_LONG).show();
                else if (jobs.size() == 1 && jobs.get(0).card.st.error != null) Toast.makeText(a, jobs.get(0).card.st.error, Toast.LENGTH_LONG).show();
                f.gate();
            });
        }, "upload-start").start();
    }

    private static final class NoSpace extends IOException {}

    /**
     * The file to upload. A picked video is copied into files/picked first, with its progress on its
     * card: the tus upload then reads a file that stays put, so it resumes after the app or phone
     * restarts, which a picker address does not promise. Null when the card or form was closed meanwhile.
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
        return out;
    }
}
