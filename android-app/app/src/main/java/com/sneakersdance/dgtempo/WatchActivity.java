package com.sneakersdance.dgtempo;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Watches one shared video: signed HLS address from /playback (minted per request, short-lived),
 * title, uploader, save. Reporting, editing and appeals open the website's page for the video,
 * which has the full forms (docs/dg-tempo/safety.md).
 *
 * Opened from a list, a vertical fling on the player (or the player's previous / next buttons)
 * moves to the next or previous video of that list, loading its next page when needed. The
 * full-screen button hides everything but the player and the system bars, sideways for a wide
 * video. The screen stays on while a video plays.
 */
public final class WatchActivity extends AppCompatActivity {
    private JSONObject v;
    /** The VideoCache list the video was opened from (swipe order), or null (opened by id). */
    private String listKey;
    private int index;
    private Account acct;
    private ExoPlayer player;
    private PlayerView pv;
    private SwipeFrame swipe;
    private LinearLayout root, head, body;
    private ScrollView sv;
    private TextView headTitle, state;
    private Button save;
    private boolean saved, full, started;
    private int cText, cMuted, gen, videoW, videoH;
    private long resumeMs;

    static void openSite(Context c, String path) {
        try { c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Account.BASE + path))); }
        catch (android.content.ActivityNotFoundException e) { Toast.makeText(c, Account.BASE + path, Toast.LENGTH_LONG).show(); }
    }

    /** Opens a video from the Videos list or the Following feed: the list's JSON is the video. */
    static void open(Context c, JSONObject video) { open(c, video, null); }

    /**
     * Opens a video of a kept list (VideoCache key, e.g. "feed:trivia"): swiping up and down then
     * moves through that list. Null: this video only.
     */
    static void open(Context c, JSONObject video, String listKey) {
        Intent i = new Intent(c, WatchActivity.class).putExtra("video", video.toString());
        if (listKey != null) {
            VideoCache.Entry e = VideoCache.get(listKey);
            int at = e == null ? -1 : WatchNav.indexOf(e.items, VideoCache.id(video), -1);
            if (at >= 0 && e.items.size() > 0 && VideoCache.id(e.items.get(at)).equals(VideoCache.id(video)))
                i.putExtra("list", listKey).putExtra("index", at);
        }
        c.startActivity(i);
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
        listKey = getIntent().getStringExtra("list");
        index = getIntent().getIntExtra("index", 0);
        cText = ContextCompat.getColor(this, R.color.text); cMuted = ContextCompat.getColor(this, R.color.muted);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.bg));
        root.setFitsSystemWindows(true);

        head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(4), dp(12), dp(4));
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(cText);
        back.setBackgroundResource(android.R.drawable.list_selector_background);
        back.setContentDescription(getString(R.string.vid_back));
        back.setOnClickListener(x -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        headTitle = new TextView(this);
        headTitle.setTextColor(cText); headTitle.setTextSize(17); headTitle.setTypeface(null, Typeface.BOLD);
        headTitle.setMaxLines(1); headTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(headTitle, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(head);

        // The player sits in a frame that catches vertical flings: up = next video, down = previous.
        swipe = new SwipeFrame(this, dir -> go(dir));
        swipe.setBackgroundColor(0xFF000000);
        pv = new PlayerView(this);
        pv.setBackgroundColor(0xFF000000);
        pv.setFullscreenButtonClickListener(this::setFull);
        pv.setShowPreviousButton(listKey != null);
        pv.setShowNextButton(listKey != null);
        swipe.addView(pv, new FrameLayout.LayoutParams(-1, -1));
        root.addView(swipe);

        sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(12), dp(14), dp(24));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        getOnBackPressedDispatcher().addCallback(this, leaveFull);
        bind();
        setContentView(root);
    }

    /** Leaving full screen comes before leaving the screen. */
    private final OnBackPressedCallback leaveFull = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { exitFull(); }
    };

    /** Title, details and actions of the current video `v`. */
    private void bind() {
        headTitle.setText(v.optString("title"));
        layoutPlayer();
        body.removeAllViews();
        save = null;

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
        sv.scrollTo(0, 0);
    }

    /** The player's box: the whole screen in full screen, else the video's shape up to 60% of the height. */
    private void layoutPlayer() {
        LinearLayout.LayoutParams lp;
        if (full) lp = new LinearLayout.LayoutParams(-1, 0, 1);
        else {
            int w = v.optInt("width", 3), h = v.optInt("height", 4);
            if (w <= 0 || h <= 0) { w = 3; h = 4; }
            int screenW = getResources().getDisplayMetrics().widthPixels, maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.6f);
            lp = new LinearLayout.LayoutParams(-1, Math.min(maxH, screenW * h / w));
        }
        swipe.setLayoutParams(lp);
    }

    @Override public void onConfigurationChanged(@NonNull Configuration c) {
        super.onConfigurationChanged(c);
        layoutPlayer();                                     // turned: the same player carries on, only the box changes
    }

    // ---------------------------------------------------------------- full screen

    /** From the player's full-screen button (which keeps its own on/off icon). */
    private void setFull(boolean on) {
        full = on;
        head.setVisibility(on ? View.GONE : View.VISIBLE);
        sv.setVisibility(on ? View.GONE : View.VISIBLE);
        layoutPlayer();
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (on) {
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsetsCompat.Type.systemBars());
        } else bars.show(WindowInsetsCompat.Type.systemBars());
        applyOrientation();
        leaveFull.setEnabled(on);
    }

    private void applyOrientation() {
        if (!full) { setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); return; }
        int w = videoW > 0 ? videoW : v.optInt("width"), h = videoH > 0 ? videoH : v.optInt("height");
        setRequestedOrientation(WatchNav.landscape(w, h) ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }

    /** Back in full screen: press the player's own button, so its icon flips back too. */
    private void exitFull() {
        View btn = pv.findViewById(androidx.media3.ui.R.id.exo_fullscreen);
        if (btn != null && btn.getVisibility() == View.VISIBLE && btn.isEnabled()) btn.performClick();
        if (full) setFull(false);
    }

    // ---------------------------------------------------------------- next / previous

    /** One step through the list the video was opened from (+1 next, -1 previous). */
    private void go(int dir) {
        if (listKey == null) return;
        VideoCache.Entry e = VideoCache.get(listKey);
        if (e == null) return;
        int at = WatchNav.indexOf(e.items, VideoCache.id(v), index);
        int to = WatchNav.step(at, dir, e.items.size(), e.more());
        if (to == WatchNav.AT_START) hint(R.string.vid_first);
        else if (to == WatchNav.AT_END) hint(R.string.vid_last);
        else if (to == WatchNav.LOADING) { hint(R.string.vid_loading_more); loadMore(() -> go(dir)); }
        else if (to >= 0) show(e.items.get(to), to, e);
    }

    private Toast hintToast;

    private void hint(int text) {
        if (hintToast != null) hintToast.cancel();
        hintToast = Toast.makeText(this, text, Toast.LENGTH_SHORT);
        hintToast.show();
    }

    private void show(JSONObject next, int at, VideoCache.Entry e) {
        stopPlayer();
        resumeMs = 0;
        videoW = 0; videoH = 0;
        v = VideoCache.copy(next);
        index = at;
        bind();
        if (full) applyOrientation();
        if (started) startPlayback();
        if (WatchNav.loadAhead(at, e.items.size(), e.more())) loadMore(null);
    }

    private boolean paging;

    /** The list's next page, appended to the kept list (the Videos tab sees it too); then `after`. */
    private void loadMore(Runnable after) {
        VideoCache.Entry e = VideoCache.get(listKey);
        if (e == null || !e.more() || paging) return;
        paging = true;
        final String key = listKey, from = e.cursor;
        new Thread(() -> {
            JSONObject r = null;
            try { r = acct.videos(VideoCache.listOf(key), WatchNav.categoryOf(key), from); }
            catch (Account.ApiError ignored) {}
            final JSONObject page = r;
            runOnUiThread(() -> {
                paging = false;
                if (isDestroyed() || page == null) return;
                VideoCache.Entry now = VideoCache.get(key);
                if (now != null && from.equals(now.cursor)) VideoCache.append(key, VideoCache.items(page), VideoCache.nextCursor(page));
                VideoCache.Entry after2 = VideoCache.get(key);
                if (after != null && after2 != null && !from.equals(after2.cursor)) after.run();   // only when the list moved on
            });
        }, "watch-more").start();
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
        final JSONObject cur = v;                       // the member may have swiped on by the time the server answers
        saved = want; showSaved();
        try { cur.put("saved", want); } catch (JSONException ignored) {}
        VideoCache.Undo undo = VideoCache.setSaved(cur, want);
        new Thread(() -> {
            try { acct.setSaved(id, want); }
            catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(this, e);
                runOnUiThread(() -> {
                    undo.undo();
                    try { cur.put("saved", !want); } catch (JSONException ignored) {}
                    if (cur == v) { saved = !want; showSaved(); }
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
        started = true;
        startPlayback();
    }

    /** Asks for the current video's playback address and plays it; an answer for a video since left is dropped. */
    private void startPlayback() {
        final int g = ++gen;
        if (!"ready".equals(v.optString("status"))) {
            state.setText(R.string.vid_not_ready); state.setVisibility(View.VISIBLE);
            return;
        }
        String id = v.optString("id");
        new Thread(() -> {
            try {
                String hls = acct.playback(id);
                runOnUiThread(() -> { if (!isFinishing() && hls != null && g == gen && started) play(hls); });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(this, e);
                runOnUiThread(() -> { if (g == gen) { state.setText(msg); state.setVisibility(View.VISIBLE); } });
            }
        }, "playback").start();
    }

    @OptIn(markerClass = UnstableApi.class)
    private void play(String hls) {
        stopPlayer();
        player = new ExoPlayer.Builder(this).build();
        player.addListener(new Player.Listener() {
            // the screen stays on while the video plays, and may sleep again when paused or over
            @Override public void onIsPlayingChanged(boolean playing) { pv.setKeepScreenOn(playing); }
            @Override public void onVideoSizeChanged(@NonNull VideoSize s) {
                if (s.width <= 0 || s.height <= 0) return;
                videoW = Math.round(s.width * s.pixelWidthHeightRatio); videoH = s.height;
                if (full) applyOrientation();
            }
        });
        pv.setPlayer(listKey == null ? player : new ForwardingPlayer(player) {
            // the controller's previous / next buttons step through the list
            @Override public boolean isCommandAvailable(int c) {
                return c == COMMAND_SEEK_TO_NEXT || c == COMMAND_SEEK_TO_PREVIOUS || super.isCommandAvailable(c);
            }
            @Override public Commands getAvailableCommands() {
                return super.getAvailableCommands().buildUpon().addAll(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_PREVIOUS).build();
            }
            @Override public void seekToNext() { pv.post(() -> go(1)); }
            @Override public void seekToPrevious() { pv.post(() -> go(-1)); }
        });
        player.setMediaItem(new MediaItem.Builder().setUri(hls).setMimeType(MimeTypes.APPLICATION_M3U8).build());
        if (resumeMs > 0) player.seekTo(resumeMs);
        player.prepare();
        player.play();
    }

    private void stopPlayer() {
        if (player != null) { player.release(); player = null; pv.setPlayer(null); }
        pv.setKeepScreenOn(false);
    }

    @Override protected void onStop() {
        super.onStop();
        started = false;
        gen++;
        if (player != null) resumeMs = player.getCurrentPosition();     // back here: carry on from this point
        stopPlayer();                                                     // the address expires: ask again on return
    }

    /** Catches vertical flings over the player without taking taps or the seek bar's sideways drags. */
    private static final class SwipeFrame extends FrameLayout {
        interface OnSwipe { void swiped(int dir); }
        private final OnSwipe cb;
        private final int slop;
        private final float minTravel, minSpeed;
        private float x0, y0;
        private boolean mine;
        private VelocityTracker vt;

        SwipeFrame(Context c, OnSwipe cb) {
            super(c);
            this.cb = cb;
            ViewConfiguration vc = ViewConfiguration.get(c);
            slop = vc.getScaledTouchSlop();
            float d = c.getResources().getDisplayMetrics().density;
            minTravel = 60 * d;
            minSpeed = Math.max(vc.getScaledMinimumFlingVelocity(), 300 * d);
        }

        private void track(MotionEvent e) {
            if (vt == null) vt = VelocityTracker.obtain();
            vt.addMovement(e);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            track(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: x0 = e.getX(); y0 = e.getY(); mine = false; break;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getX() - x0, dy = e.getY() - y0;
                    if (Math.abs(dy) > slop && Math.abs(dy) > 1.5f * Math.abs(dx)) mine = true;   // the child gets a cancel
                    break;
                }
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: recycle(); break;
                default: break;
            }
            return mine;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            track(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP) {
                vt.computeCurrentVelocity(1000);
                int dir = WatchNav.fling(e.getX() - x0, e.getY() - y0, vt.getYVelocity(), minTravel, minSpeed);
                recycle();
                if (dir != 0) cb.swiped(dir);
            } else if (a == MotionEvent.ACTION_CANCEL) recycle();
            return true;
        }

        private void recycle() { if (vt != null) { vt.recycle(); vt = null; } mine = false; }
    }
}
