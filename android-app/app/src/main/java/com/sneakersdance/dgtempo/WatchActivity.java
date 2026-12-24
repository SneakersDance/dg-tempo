package com.sneakersdance.dgtempo;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Watches one shared video: signed HLS address from /playback (minted per request, short-lived),
 * title, uploader, save. Reporting, editing and appeals open the website's page for the video,
 * which has the full forms (docs/dg-tempo/safety.md).
 */
public final class WatchActivity extends AppCompatActivity {
    private JSONObject v;
    private Account acct;
    private ExoPlayer player;
    private PlayerView pv;
    private TextView state;
    private Button save;
    private boolean saved;

    static void openSite(Context c, String path) {
        try { c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Account.BASE + path))); }
        catch (android.content.ActivityNotFoundException e) { Toast.makeText(c, Account.BASE + path, Toast.LENGTH_LONG).show(); }
    }

    /** Opens a video from the Videos list or the Following feed: the list's JSON is the video. */
    static void open(Context c, JSONObject video) {
        c.startActivity(new Intent(c, WatchActivity.class).putExtra("video", video.toString()));
    }

    /**
     * Opens a shared video by id (a following_video notification or push): fetches it first
     * (GET /api/v1/tempo/videos/{id}); a video that is gone or no longer visible gives a toast.
     */
    static void open(android.app.Activity a, String id) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}")) return;     // an id goes into the path as is
        Account acct = new Account(a);
        new Thread(() -> {
            try {
                JSONObject v = acct.video(id);
                a.runOnUiThread(() -> { if (!a.isDestroyed()) open(a, v); });
            } catch (Account.ApiError e) {
                String msg = "NOT_FOUND".equals(e.code) ? a.getString(R.string.fo_video_gone) : AccountActivity.errorText(a, e);
                a.runOnUiThread(() -> { if (!a.isDestroyed()) Toast.makeText(a, msg, Toast.LENGTH_LONG).show(); });
            }
        }, "watch-open").start();
    }

    /** ISO 8601 from the API to epoch millis, or 0. */
    static long parseTime(String iso) {
        try { return java.time.Instant.parse(iso).toEpochMilli(); } catch (Exception e) { return 0; }
    }

    private int dp(int x) { return Math.round(x * getResources().getDisplayMetrics().density); }

    @OptIn(markerClass = UnstableApi.class)
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        acct = new Account(this);
        try { v = new JSONObject(getIntent().getStringExtra("video")); } catch (JSONException | NullPointerException e) { finish(); return; }
        int cText = ContextCompat.getColor(this, R.color.text), cMuted = ContextCompat.getColor(this, R.color.muted);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.bg));
        root.setFitsSystemWindows(true);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(4), dp(12), dp(4));
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(cText);
        back.setBackgroundResource(android.R.drawable.list_selector_background);
        back.setContentDescription(getString(R.string.vid_back));
        back.setOnClickListener(x -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = new TextView(this);
        t.setText(v.optString("title")); t.setTextColor(cText); t.setTextSize(17); t.setTypeface(null, Typeface.BOLD);
        t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(head);

        pv = new PlayerView(this);
        pv.setBackgroundColor(0xFF000000);
        int w = v.optInt("width", 3), h = v.optInt("height", 4);
        if (w <= 0 || h <= 0) { w = 3; h = 4; }
        int screenW = getResources().getDisplayMetrics().widthPixels, maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.6f);
        root.addView(pv, new LinearLayout.LayoutParams(-1, Math.min(maxH, screenW * h / w)));

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(12), dp(14), dp(24));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        state = new TextView(this);
        state.setTextColor(cMuted); state.setTextSize(13); state.setVisibility(View.GONE);
        body.addView(state);

        TextView title = new TextView(this);
        title.setText(v.optString("title")); title.setTextColor(cText); title.setTextSize(18); title.setTypeface(null, Typeface.BOLD);
        body.addView(title);
        TextView cat = new TextView(this);
        cat.setText(VideosTab.categoryName(v)); cat.setTextColor(cMuted); cat.setTextSize(12);
        cat.setBackgroundResource(R.drawable.bg_card);
        cat.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.topMargin = dp(6);
        body.addView(cat, cp);
        JSONObject up = v.optJSONObject("uploader");
        String handle = up == null || up.isNull("handle") ? null : up.optString("handle");
        TextView who = new TextView(this);
        String name = handle != null ? "@" + handle : up == null ? "" : up.optString("name");
        long at = parseTime(v.optString("createdAt"));
        who.setText(at <= 0 ? name : name + " · " + DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));
        who.setTextColor(ContextCompat.getColor(this, R.color.accent)); who.setTextSize(13);
        who.setPadding(0, dp(4), 0, dp(4));
        if (handle != null) who.setOnClickListener(x -> openSite(this, "/u/" + handle));
        body.addView(who);
        if (!v.isNull("description") && !v.optString("description").isEmpty()) {
            TextView d = new TextView(this);
            d.setText(v.optString("description")); d.setTextColor(cText); d.setTextSize(14);
            d.setPadding(0, dp(6), 0, 0);
            body.addView(d);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setPadding(0, dp(14), 0, 0);
        boolean mine = v.optBoolean("mine");
        saved = v.optBoolean("saved");
        String id = v.optString("id");
        if (!mine) {
            save = action(actions, 0, x -> toggleSave(id));
            showSaved();
            action(actions, R.string.vid_report, x -> openSite(this, "/tempo/" + id));
        } else {
            action(actions, R.string.vid_edit_site, x -> { editedOnSite(); openSite(this, "/tempo/" + id); });
            action(actions, R.string.vid_delete, x -> confirmDelete(id));
        }
        body.addView(actions);
        if (mine && v.optBoolean("canAppeal")) {
            Button ap = new Button(this, null, 0, R.style.BtnGhost);
            ap.setText(R.string.vid_appeal);
            ap.setOnClickListener(x -> { editedOnSite(); openSite(this, "/tempo/" + id); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
            lp.topMargin = dp(8);
            body.addView(ap, lp);
        }
        setContentView(root);
    }

    private Button action(LinearLayout row, int text, View.OnClickListener l) {
        Button b = new Button(this, null, 0, R.style.BtnGhost);
        if (text != 0) b.setText(text);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
        if (row.getChildCount() > 0) lp.setMarginStart(dp(8));
        row.addView(b, lp);
        return b;
    }

    private void showSaved() { if (save != null) save.setText(saved ? R.string.vid_saved_on : R.string.vid_save); }

    /** Title, visibility and the rest are changed on the website: the app's copies of Mine and the feed are refreshed on next show. */
    private static void editedOnSite() { VideoCache.markStale(VideoCache.MINE); VideoCache.markStale(VideoCache.FEED); }

    /** Optimistic: the button and every kept list (Saved, the flag elsewhere) change at once; a refusal undoes both. */
    private void toggleSave(String id) {
        boolean want = !saved;
        saved = want; showSaved();
        try { v.put("saved", want); } catch (JSONException ignored) {}
        VideoCache.Undo undo = VideoCache.setSaved(v, want);
        new Thread(() -> {
            try { acct.setSaved(id, want); }
            catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(this, e);
                runOnUiThread(() -> {
                    undo.undo();
                    saved = !want; showSaved();
                    try { v.put("saved", !want); } catch (JSONException ignored) {}
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void confirmDelete(String id) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.vid_delete)
                .setMessage(R.string.vid_delete_msg)
                .setPositiveButton(R.string.vid_delete, (d, w) -> {
                    // Optimistic: gone from Mine and the feed at once; put back if the server says no.
                    VideoCache.Undo undo = VideoCache.remove(id);
                    android.content.Context app = getApplicationContext();
                    new Thread(() -> {
                        try { acct.deleteVideo(id); runOnUiThread(this::finish); }
                        catch (Account.ApiError e) {
                            String msg = AccountActivity.errorText(this, e);
                            runOnUiThread(() -> { undo.undo(); Toast.makeText(app, msg, Toast.LENGTH_LONG).show(); });
                        }
                    }).start();
                })
                .setNegativeButton(R.string.up_cancel, null)
                .show();
    }

    @Override protected void onStart() {
        super.onStart();
        if (!"ready".equals(v.optString("status"))) {
            state.setText(R.string.vid_not_ready); state.setVisibility(View.VISIBLE);
            return;
        }
        String id = v.optString("id");
        new Thread(() -> {
            try {
                String hls = acct.playback(id);
                runOnUiThread(() -> { if (!isFinishing() && hls != null) play(hls); });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(this, e);
                runOnUiThread(() -> { state.setText(msg); state.setVisibility(View.VISIBLE); });
            }
        }, "playback").start();
    }

    private void play(String hls) {
        if (player != null) player.release();
        player = new ExoPlayer.Builder(this).build();
        pv.setPlayer(player);
        player.setMediaItem(new MediaItem.Builder().setUri(hls).setMimeType(MimeTypes.APPLICATION_M3U8).build());
        player.prepare();
        player.play();
    }

    @Override protected void onStop() {
        super.onStop();
        if (player != null) { player.release(); player = null; pv.setPlayer(null); }   // the address expires: ask again on return
    }
}
