package com.sneakersdance.dgtempo;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Watches shared videos as a vertical feed: one full-screen page per video that follows the finger
 * and snaps, like the website's /watch and /tempo/[id] pages. Swipe up anywhere (video, title,
 * buttons) for the next video of the list it was opened from, down for the previous one; the next
 * page of the list loads near its end. Title, uploader, description and actions sit over the bottom
 * of the video and step aside while the player's controls are shown (tap the video).
 *
 * One ExoPlayer moves to whichever page the feed settles on; signed HLS addresses come from
 * /playback (short-lived, so a prefetched one is used for a minute at most). Reporting, editing and
 * appeals open the website's page for the video (docs/dg-tempo/safety.md). Full screen hides the
 * overlays, holds the page still and turns sideways for a wide video. The screen stays on while a
 * video plays.
 */
public final class WatchActivity extends AppCompatActivity {
    /** The VideoCache list the feed came from (paging), or null (one video, opened by id). */
    private String listKey;
    private final List<JSONObject> items = new ArrayList<>();
    private Account acct;
    private ExoPlayer player;
    private RecyclerView rv;
    private Pager lm;
    private Adapter adapter;
    private ImageButton back;
    /** The page playing (or about to), -1 before the first settle. */
    private int cur = -1;
    private Page curPage;
    private boolean full, started, controls, paging;
    private int gen, videoW, videoH;
    private long resumeMs;
    /** Playback addresses by video id: {address, fetched at (elapsedRealtime)}. */
    private final Map<String, Object[]> hlsCache = new HashMap<>();
    private SocialApi social;
    private GroupsUi ui;
    /** The settled page's view: sent after 3 s of playback, once per visit (docs/social/engagement.md). */
    private final ViewPing viewPing = ViewPing.video();
    private final android.os.Handler tick = new android.os.Handler(android.os.Looper.getMainLooper());
    private long lastTick;
    /** Open the comments once the first page settles (a comment notification). */
    private boolean openComments;
    private android.app.Dialog sheet;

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
    static void open(Context c, JSONObject video, String listKey) { open(c, video, listKey, false); }

    static void open(Context c, JSONObject video, String listKey, boolean comments) {
        Intent i = new Intent(c, WatchActivity.class).putExtra("video", video.toString()).putExtra("comments", comments);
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
    static void open(android.app.Activity a, String id) { open(a, id, false); }

    /** The same, with its comments open (a comment or reply notification). */
    static void open(android.app.Activity a, String id, boolean comments) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}")) return;     // an id goes into the path as is
        Account acct = new Account(a);
        new Thread(() -> {
            try {
                JSONObject v = acct.video(id);
                a.runOnUiThread(() -> { if (!a.isDestroyed()) open(a, v, null, comments); });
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

    private JSONObject current() { return cur >= 0 && cur < items.size() ? items.get(cur) : null; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        acct = new Account(this);
        social = new SocialApi(acct);
        ui = new GroupsUi(this);
        openComments = getIntent().getBooleanExtra("comments", false);
        JSONObject first;
        try { first = new JSONObject(getIntent().getStringExtra("video")); } catch (JSONException | NullPointerException e) { finish(); return; }
        listKey = getIntent().getStringExtra("list");
        int start = 0;
        VideoCache.Entry e = listKey == null ? null : VideoCache.get(listKey);
        if (e != null) {
            for (JSONObject x : e.items) items.add(VideoCache.copy(x));
            start = WatchNav.indexOf(items, VideoCache.id(first), getIntent().getIntExtra("index", 0));
            if (start < 0 || !VideoCache.id(items.get(start)).equals(VideoCache.id(first))) { items.clear(); listKey = null; }
        } else listKey = null;
        if (items.isEmpty()) { items.add(first); start = 0; }

        getWindow().setStatusBarColor(0xFF000000);
        getWindow().setNavigationBarColor(0xFF000000);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        root.setFitsSystemWindows(true);

        rv = new RecyclerView(this);
        lm = new Pager(this);
        rv.setLayoutManager(lm);
        rv.setHasFixedSize(true);
        rv.setItemAnimator(null);
        adapter = new Adapter();
        rv.setAdapter(adapter);
        new PagerSnapHelper().attachToRecyclerView(rv);       // one page per swipe, settles on the nearer page
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(@NonNull RecyclerView r, int st) {
                if (st == RecyclerView.SCROLL_STATE_IDLE) settle();
            }
        });
        root.addView(rv, new FrameLayout.LayoutParams(-1, -1));

        back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(0xFFFFFFFF);
        back.setBackgroundResource(android.R.drawable.list_selector_background);
        back.setContentDescription(getString(R.string.vid_back));
        back.setOnClickListener(x -> finish());
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START);
        bp.setMargins(dp(4), dp(4), 0, 0);
        root.addView(back, bp);

        getOnBackPressedDispatcher().addCallback(this, leaveFull);
        setContentView(root);
        lm.scrollToPosition(start);
        rv.post(this::settle);
    }

    /** Leaving full screen comes before leaving the screen. */
    private final OnBackPressedCallback leaveFull = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { exitFull(); }
    };

    /** Vertical pages; held still in full screen. */
    private final class Pager extends LinearLayoutManager {
        Pager(Context c) { super(c, RecyclerView.VERTICAL, false); }
        @Override public boolean canScrollVertically() { return !full && super.canScrollVertically(); }
        /** The pages above and below are laid out (bound, measured) while idle, so a swipe never waits for one. */
        @Override protected void calculateExtraLayoutSpace(@NonNull RecyclerView.State st, @NonNull int[] extra) {
            extra[0] = extra[1] = getHeight();
        }
    }

    // ---------------------------------------------------------------- pages

    /** One video's page: still, player, and the overlay with title, uploader, description and actions. */
    private final class Page extends RecyclerView.ViewHolder {
        final FrameLayout box;
        final PlayerView pv;
        final ImageView still;
        final TextView state;
        final LinearLayout info, rail;
        TextView save, like, likeCount, comments, views;
        JSONObject v;
        final DoubleTap taps = new DoubleTap(dp(48));
        float downX, downY; long downAt;

        @OptIn(markerClass = UnstableApi.class)
        Page(FrameLayout box) {
            super(box);
            this.box = box;
            box.setBackgroundColor(0xFF000000);
            pv = new PlayerView(WatchActivity.this);
            pv.setBackgroundColor(0xFF000000);
            pv.setShutterBackgroundColor(0xFF000000);
            pv.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            pv.setControllerAutoShow(false);                  // the title shows first; a tap brings the controls
            pv.setShowPreviousButton(false);
            pv.setShowNextButton(false);
            pv.setFullscreenButtonClickListener(WatchActivity.this::setFull);
            pv.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) vis -> {
                if (this != curPage) return;
                controls = vis == View.VISIBLE;
                showOverlay(this);
            });
            box.addView(pv, new FrameLayout.LayoutParams(-1, -1));
            still = new ImageView(WatchActivity.this);
            still.setScaleType(ImageView.ScaleType.FIT_CENTER);
            still.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            box.addView(still, new FrameLayout.LayoutParams(-1, -1));   // not clickable: taps reach the player
            state = new TextView(WatchActivity.this);
            state.setTextColor(0xFFFFFFFF); state.setTextSize(14); state.setGravity(Gravity.CENTER);
            state.setPadding(dp(24), 0, dp(24), 0);
            state.setVisibility(View.GONE);
            box.addView(state, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
            info = new LinearLayout(WatchActivity.this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(14), dp(40), dp(14), dp(16));
            info.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xCC000000, 0x00000000}));
            info.setPaddingRelative(dp(14), dp(40), dp(76), dp(16));     // the rail is beside it, on the end side
            box.addView(info, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            rail = new LinearLayout(WatchActivity.this);
            rail.setOrientation(LinearLayout.VERTICAL);
            rail.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(68), -2, Gravity.BOTTOM | Gravity.END);
            rlp.bottomMargin = dp(20);
            box.addView(rail, rlp);
            pv.setOnTouchListener(this::onVideoTouch);
        }

        /**
         * Taps on the video (not on the player's own buttons): a double tap likes it with a heart where
         * the finger was; a single tap waits DoubleTap.TIMEOUT_MS, then does what it always did
         * (the player's controls). Swipes still reach the feed, which takes the touch over.
         */
        private boolean onVideoTouch(View view, android.view.MotionEvent e) {
            int slop = android.view.ViewConfiguration.get(WatchActivity.this).getScaledTouchSlop();
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY(); downAt = e.getEventTime();
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                    boolean still = Math.abs(e.getX() - downX) < slop && Math.abs(e.getY() - downY) < slop
                            && e.getEventTime() - downAt < android.view.ViewConfiguration.getLongPressTimeout();
                    if (!still) return true;
                    if (taps.tap(e.getEventTime(), e.getX(), e.getY()) == DoubleTap.Result.DOUBLE) {
                        SocialUi.heartBurst(box, e.getX(), e.getY());
                        if (v != null && !v.optBoolean("liked")) setLiked(this, v, true);
                    } else {
                        pv.postDelayed(() -> { if (taps.singleDue(SystemClock.uptimeMillis())) pv.performClick(); }, DoubleTap.TIMEOUT_MS + 10);
                    }
                    return true;
                case android.view.MotionEvent.ACTION_CANCEL:
                    taps.cancel();
                    return true;
                default:
                    return true;
            }
        }

        void bind(JSONObject video) {
            v = video;
            still.setVisibility(View.VISIBLE);
            still.setImageDrawable(null);
            Thumbs.loadKept(still, VideoCell.thumbKey(v), v.isNull("thumbnailUrl") ? null : v.optString("thumbnailUrl"));
            state.setVisibility(View.GONE);
            if (!"ready".equals(v.optString("status"))) { state.setText(R.string.vid_not_ready); state.setVisibility(View.VISIBLE); }
            info.removeAllViews();
            save = null;
            taps.cancel();
            buildRail(this);

            TextView title = new TextView(WatchActivity.this);
            title.setText(v.optString("title")); title.setTextColor(0xFFFFFFFF); title.setTextSize(17); title.setTypeface(null, Typeface.BOLD);
            title.setMaxLines(2); title.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(title);
            JSONObject up = v.optJSONObject("uploader");
            String handle = up == null || up.isNull("handle") ? null : up.optString("handle");
            TextView who = new TextView(WatchActivity.this);
            String name = handle != null ? "@" + handle : up == null ? "" : up.optString("name");
            long at = parseTime(v.optString("createdAt"));
            CharSequence when = at <= 0 ? "" : " · " + DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
            who.setText(name + when + " · " + getString(VideosTab.categoryName(v)));
            who.setTextColor(0xFFE0E0E0); who.setTextSize(13);
            who.setPadding(0, dp(4), 0, dp(2));
            if (handle != null) who.setOnClickListener(x -> MomentsActivity.openProfile(WatchActivity.this, handle));
            info.addView(who);
            if (!v.isNull("description") && !v.optString("description").isEmpty()) {
                TextView d = new TextView(WatchActivity.this);
                d.setText(v.optString("description")); d.setTextColor(0xFFFFFFFF); d.setTextSize(14);
                d.setPadding(0, dp(4), 0, 0);
                d.setMaxLines(3); d.setEllipsize(TextUtils.TruncateAt.END);
                d.setOnClickListener(x -> {                   // tap: the whole text, tap again: three lines
                    boolean open = d.getMaxLines() == 3;
                    d.setMaxLines(open ? 40 : 3);
                });
                info.addView(d);
            }

            LinearLayout actions = new LinearLayout(WatchActivity.this);
            actions.setPadding(0, dp(10), 0, 0);
            boolean mine = v.optBoolean("mine");
            String id = v.optString("id");
            final JSONObject mineV = v;
            if (!mine) {
                action(actions, R.string.vid_report, x -> openSite(WatchActivity.this, "/tempo/" + id));
            } else {
                action(actions, R.string.vid_edit_site, x -> { editedOnSite(); openSite(WatchActivity.this, "/tempo/" + id); });
                action(actions, R.string.vid_delete, x -> confirmDelete(id));
                if (v.optBoolean("canAppeal"))
                    action(actions, R.string.vid_appeal, x -> { editedOnSite(); openSite(WatchActivity.this, "/tempo/" + id); });
            }
            info.addView(actions);
            showOverlay(this);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Page> {
        @NonNull @Override public Page onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            FrameLayout box = new FrameLayout(WatchActivity.this);
            box.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));       // a page is the whole feed
            return new Page(box);
        }
        @Override public void onBindViewHolder(@NonNull Page p, int pos) {
            p.bind(items.get(pos));
            if (pos == cur && p != curPage) {                 // re-bound current page (turned, re-laid out)
                if (curPage != null && player != null) PlayerView.switchTargetView(player, curPage.pv, p.pv);
                curPage = p;
                if (player != null && player.getPlaybackState() == Player.STATE_READY) p.still.setVisibility(View.GONE);
            }
        }
        @Override public void onViewRecycled(@NonNull Page p) {
            if (p == curPage) { p.pv.setPlayer(null); curPage = null; }
        }
        @Override public int getItemCount() { return items.size(); }
    }

    /** The overlay hides while the player's controls are up and in full screen. */
    private void showOverlay(Page p) {
        boolean hide = full || (p == curPage && controls);
        p.rail.animate().cancel();
        p.rail.animate().alpha(hide ? 0f : 1f).setDuration(150)
                .withStartAction(() -> { if (!hide) p.rail.setVisibility(View.VISIBLE); })
                .withEndAction(() -> { if (hide) p.rail.setVisibility(View.GONE); })
                .start();
        p.info.animate().cancel();
        p.info.animate().alpha(hide ? 0f : 1f).setDuration(150)
                .withStartAction(() -> { if (!hide) p.info.setVisibility(View.VISIBLE); })
                .withEndAction(() -> { if (hide) p.info.setVisibility(View.GONE); })
                .start();
    }

    /** The feed came to rest: play the page it rests on (if it changed), prefetch the next. */
    private void settle() {
        View snap = rv.getChildCount() == 0 ? null : findSnap();
        int pos = WatchNav.settled(snap == null ? -1 : lm.getPosition(snap), items.size());
        if (pos < 0) return;
        RecyclerView.ViewHolder h = rv.findViewHolderForAdapterPosition(pos);
        if (!(h instanceof Page)) return;
        Page p = (Page) h;
        if (pos == cur && p == curPage && player != null) return;
        boolean moved = pos != cur;
        if (curPage != null && curPage != p) { curPage.pv.setPlayer(null); curPage.still.setVisibility(View.VISIBLE); }
        cur = pos; curPage = p;
        controls = false;
        p.pv.hideController();
        showOverlay(p);
        if (moved) { resumeMs = 0; videoW = 0; videoH = 0; viewPing.reset(); }
        if (openComments) { openComments = false; openSheet(p); }
        if (started) startPlayback();
        if (listKey != null) {
            VideoCache.Entry e = VideoCache.get(listKey);
            if (e != null && WatchNav.loadAhead(pos, items.size(), e.more())) loadMore();
        }
        if (pos + 1 < items.size()) prefetch(items.get(pos + 1));
    }

    /** The page filling most of the feed (what PagerSnapHelper snaps to). */
    private View findSnap() {
        View best = null; int bestD = Integer.MAX_VALUE, mid = rv.getHeight() / 2;
        for (int i = 0; i < rv.getChildCount(); i++) {
            View c = rv.getChildAt(i);
            int d = Math.abs((c.getTop() + c.getBottom()) / 2 - mid);
            if (d < bestD) { bestD = d; best = c; }
        }
        return best;
    }

    // ---------------------------------------------------------------- playback

    @Override protected void onStart() {
        super.onStart();
        started = true;
        startPlayback();
        lastTick = SystemClock.elapsedRealtime();
        tick.removeCallbacks(ticker);
        tick.postDelayed(ticker, 500);
    }

    /** Twice a second while on screen: has the settled page played 3 s yet? */
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!started) return;
            long now = SystemClock.elapsedRealtime();
            JSONObject v = current();
            boolean playing = player != null && player.isPlaying() && v != null && !v.optBoolean("mine");
            if (viewPing.update(playing, now) && v != null) sendView(v);
            tick.postDelayed(this, 500);
        }
    };

    /** Plays the current page: a fresh kept address at once, else asks /playback; an answer for a page since left is dropped. */
    private void startPlayback() {
        final int g = ++gen;
        JSONObject v = current();
        Page p = curPage;
        if (v == null || p == null) return;
        if (player != null) { player.stop(); player.clearMediaItems(); }
        setKeepOn(false);
        if (!"ready".equals(v.optString("status"))) return;
        String id = v.optString("id");
        Object[] kept;
        synchronized (hlsCache) { kept = hlsCache.get(id); }
        if (kept != null && WatchNav.fresh((Long) kept[1], SystemClock.elapsedRealtime())) { play((String) kept[0]); return; }
        new Thread(() -> {
            try {
                String hls = acct.playback(id);
                if (hls != null) synchronized (hlsCache) { hlsCache.put(id, new Object[]{hls, SystemClock.elapsedRealtime()}); }
                runOnUiThread(() -> { if (!isFinishing() && hls != null && g == gen && started) play(hls); });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(this, e);
                runOnUiThread(() -> { if (g == gen && curPage != null) { curPage.state.setText(msg); curPage.state.setVisibility(View.VISIBLE); } });
            }
        }, "playback").start();
    }

    /** The next page's address, fetched while this one plays so a swipe starts at once. */
    private void prefetch(JSONObject v) {
        if (!"ready".equals(v.optString("status"))) return;
        String id = v.optString("id");
        Object[] kept;
        synchronized (hlsCache) { kept = hlsCache.get(id); }
        if (kept != null && WatchNav.fresh((Long) kept[1], SystemClock.elapsedRealtime())) return;
        new Thread(() -> {
            try {
                String hls = acct.playback(id);
                if (hls != null) synchronized (hlsCache) { hlsCache.put(id, new Object[]{hls, SystemClock.elapsedRealtime()}); }
            } catch (Account.ApiError ignored) {}
        }, "playback-next").start();
    }

    @OptIn(markerClass = UnstableApi.class)
    private void play(String hls) {
        if (curPage == null) return;
        if (player == null) {
            player = new ExoPlayer.Builder(this).build();
            player.setRepeatMode(Player.REPEAT_MODE_ONE);       // a feed loops the video until the member moves on
            player.addListener(new Player.Listener() {
                @Override public void onIsPlayingChanged(boolean playing) { setKeepOn(playing); }
                @Override public void onRenderedFirstFrame() { if (curPage != null) curPage.still.setVisibility(View.GONE); }
                @Override public void onVideoSizeChanged(@NonNull VideoSize s) {
                    if (s.width <= 0 || s.height <= 0) return;
                    videoW = Math.round(s.width * s.pixelWidthHeightRatio); videoH = s.height;
                    if (full) applyOrientation();
                }
            });
        }
        curPage.state.setVisibility(View.GONE);
        curPage.pv.setPlayer(player);
        player.setMediaItem(new MediaItem.Builder().setUri(hls).setMimeType(MimeTypes.APPLICATION_M3U8).build());
        if (resumeMs > 0) player.seekTo(resumeMs);
        player.prepare();
        player.play();
    }

    /** The screen stays on while a video plays, and may sleep again when paused. */
    private void setKeepOn(boolean on) {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onStop() {
        super.onStop();
        started = false;
        tick.removeCallbacks(ticker);
        viewPing.update(false, SystemClock.elapsedRealtime());
        gen++;
        if (player != null) {
            resumeMs = player.getCurrentPosition();         // back here: carry on from this point
            if (curPage != null) { curPage.pv.setPlayer(null); curPage.still.setVisibility(View.VISIBLE); }
            player.release(); player = null;                // the address expires: ask again on return
        }
        synchronized (hlsCache) { hlsCache.clear(); }
        setKeepOn(false);
    }

    // ---------------------------------------------------------------- paging

    /** The list's next page, appended to the kept list (the Videos tab sees it too) and to the feed. */
    private void loadMore() {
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
                int was = items.size();
                java.util.Set<String> have = new java.util.HashSet<>();
                for (JSONObject x : items) have.add(VideoCache.id(x));
                for (JSONObject x : VideoCache.items(page)) if (have.add(VideoCache.id(x))) items.add(VideoCache.copy(x));
                if (items.size() > was) adapter.notifyItemRangeInserted(was, items.size() - was);
                if (cur + 1 < items.size()) prefetch(items.get(cur + 1));
            });
        }, "watch-more").start();
    }

    // ---------------------------------------------------------------- full screen

    /** From the player's full-screen button (which keeps its own on/off icon). */
    private void setFull(boolean on) {
        full = on;
        back.setVisibility(on ? View.GONE : View.VISIBLE);
        if (curPage != null) showOverlay(curPage);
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
        JSONObject v = current();
        int w = videoW > 0 ? videoW : v == null ? 0 : v.optInt("width"), h = videoH > 0 ? videoH : v == null ? 0 : v.optInt("height");
        setRequestedOrientation(WatchNav.landscape(w, h) ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }

    /** Back in full screen: press the player's own button, so its icon flips back too. */
    private void exitFull() {
        View btn = curPage == null ? null : curPage.pv.findViewById(androidx.media3.ui.R.id.exo_fullscreen);
        if (btn != null && btn.getVisibility() == View.VISIBLE && btn.isEnabled()) btn.performClick();
        if (full) setFull(false);
    }

    @Override public void onConfigurationChanged(@NonNull Configuration c) {
        super.onConfigurationChanged(c);
        // turned: the same player carries on; pages take the new size and the feed stays on its page
        if (cur >= 0) rv.post(() -> lm.scrollToPositionWithOffset(cur, 0));
    }

    // ---------------------------------------------------------------- actions

    private Button action(LinearLayout row, int text, View.OnClickListener l) {
        Button b = new Button(this, null, 0, R.style.BtnGhost);
        if (text != 0) b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1);
        if (row.getChildCount() > 0) lp.setMarginStart(dp(8));
        row.addView(b, lp);
        return b;
    }

    private void showSaved(Page p) {
        if (p.save == null) return;
        boolean on = p.v.optBoolean("saved");
        railSet(p.save, on ? "★" : "☆", getString(on ? R.string.vid_saved_on : R.string.vid_save), on ? 0xFFFFC940 : 0xFFFFFFFF);
        p.save.setContentDescription(getString(on ? R.string.vid_saved_on : R.string.vid_save));
    }

    // ---------------------------------------------------------------- likes, comments, views (docs/social)

    /** The rail on the end side: ♥ likes, 💬 comments, 👁 views, and ☆ save for someone else's video. */
    private void buildRail(Page p) {
        p.rail.removeAllViews();
        JSONObject v = p.v;
        boolean ready = "ready".equals(v.optString("status"));
        // The creator at the top, like TikTok: their picture opens their profile (Moments | Videos, Follow).
        GroupsApi.Profile up = GroupsApi.Profile.from(v.optJSONObject("uploader"));
        if (up != null) {
            FrameLayout ring = new FrameLayout(this);
            GradientDrawable border = new GradientDrawable();
            border.setShape(GradientDrawable.OVAL);
            border.setStroke(dp(2), 0xFFFFFFFF);
            ring.setForeground(border);
            View av = SocialUi.avatar(ui, up, 48);
            ring.addView(av, new FrameLayout.LayoutParams(dp(48), dp(48)));
            String who = up.handle != null ? "@" + up.handle : up.name;
            ring.setContentDescription(getString(R.string.vid_creator_profile, who == null ? "" : who));
            if (up.handle != null) {
                ring.setOnClickListener(x -> MomentsActivity.openProfile(this, up.handle));
                ring.setFocusable(true);
            }
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp(48), dp(48));
            rl.gravity = Gravity.CENTER_HORIZONTAL;
            rl.bottomMargin = dp(10);
            p.rail.addView(ring, rl);
        }
        p.like = railItem(p.rail, x -> { if (p.v != null) setLiked(p, p.v, !p.v.optBoolean("liked")); });
        p.like.setPadding(0, dp(6), 0, 0);
        // the count under the heart: who liked it (the heart itself still likes)
        p.likeCount = railItem(p.rail, x -> { if (p.v != null) MomentsActivity.openLikers(this, SocialApi.TEMPO, p.v.optString("id")); });
        p.likeCount.setPadding(0, 0, 0, dp(6));
        p.comments = railItem(p.rail, x -> openSheet(p));
        p.views = railItem(p.rail, null);
        p.save = v.optBoolean("mine") ? null : railItem(p.rail, x -> toggleSave(p, p.v));
        p.like.setEnabled(ready); p.likeCount.setEnabled(ready); p.comments.setEnabled(ready);
        showCounts(p);
        showSaved(p);
    }

    private TextView railItem(LinearLayout rail, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(0xFFFFFFFF);
        t.setShadowLayer(6, 0, 0, 0xCC000000);
        t.setPadding(0, dp(6), 0, dp(6));
        if (l != null) { t.setOnClickListener(l); t.setBackgroundResource(android.R.drawable.list_selector_background); }
        else t.setFocusable(true);
        rail.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    /** A big symbol over a small label (either may be left out: the ♥ and its count are two taps). */
    private void railSet(TextView t, String icon, String label, int iconColor) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        b.append(icon, new android.text.style.AbsoluteSizeSpan(30, true), 0);
        b.setSpan(new android.text.style.ForegroundColorSpan(iconColor), 0, icon.length(), 0);
        if (label == null) { t.setText(b); return; }        // the heart alone: its count is a tap of its own
        if (!icon.isEmpty()) b.append("\n");
        int at = b.length();
        b.append(label);
        b.setSpan(new android.text.style.AbsoluteSizeSpan(12, true), at, b.length(), 0);
        b.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), at, b.length(), 0);
        t.setText(b);
    }

    private void showCounts(Page p) {
        if (p.like == null || p.v == null) return;
        SocialApi.Engagement e = SocialApi.Engagement.of(p.v);
        railSet(p.like, "♥", null, e.liked ? SocialUi.RED : 0xFFFFFFFF);
        p.like.setContentDescription(ui.s(e.liked ? R.string.so_rail_liked : R.string.so_rail_like, Counts.brief(e.likes)));
        railSet(p.likeCount, "", Counts.brief(e.likes), 0xFFFFFFFF);
        p.likeCount.setContentDescription(getString(R.string.so_see_likers));
        railSet(p.comments, "💬", Counts.brief(e.comments), 0xFFFFFFFF);
        p.comments.setContentDescription(ui.s(R.string.so_rail_comments, Counts.brief(e.comments)));
        railSet(p.views, "👁", Counts.brief(e.views), 0xFFFFFFFF);
        p.views.setContentDescription(ui.s(R.string.so_rail_views, Counts.brief(e.views)));
    }

    private static void put(JSONObject o, String k, Object v) { try { o.put(k, v); } catch (JSONException ignored) {} }

    /** The video's counts changed: this page, and every kept list (the grids' ♥ and 👁). */
    private void changed(JSONObject v, String... kv) {
        for (int i = 0; i < kv.length; i += 2) put(v, kv[i], kv[i + 1].equals("true") ? Boolean.TRUE : kv[i + 1].equals("false") ? Boolean.FALSE : (Object) Integer.valueOf(kv[i + 1]));
        String id = v.optString("id");
        JSONObject now = VideoCache.copy(v);
        VideoCache.patch(id, x -> {
            for (String k : new String[]{"likes", "liked", "comments", "views", "commentsEnabled"}) if (now.has(k)) put(x, k, now.opt(k));
        });
        Page p = pageOf(v);
        if (p != null) showCounts(p);
    }

    private Page pageOf(JSONObject v) {
        for (int i = 0; i < rv.getChildCount(); i++) {
            RecyclerView.ViewHolder h = rv.getChildViewHolder(rv.getChildAt(i));
            if (h instanceof Page && ((Page) h).v == v) return (Page) h;
        }
        return null;
    }

    /** Optimistic: the heart turns at once; the server's count follows, a refusal turns it back. */
    private void setLiked(Page p, JSONObject v, boolean on) {
        SocialApi.Engagement e = SocialApi.Engagement.of(v);
        if (e.liked == on) return;
        String id = v.optString("id");
        changed(v, "liked", String.valueOf(on), "likes", String.valueOf(Math.max(0, e.likes + (on ? 1 : -1))));
        new Thread(() -> {
            try {
                SocialApi.Likes l = social.like(SocialApi.TEMPO, id, on);
                runOnUiThread(() -> { if (!isDestroyed()) changed(v, "liked", String.valueOf(l.liked), "likes", String.valueOf(l.likes)); });
            } catch (Account.ApiError err) {
                String msg = SocialUi.error(ui, err);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    changed(v, "liked", String.valueOf(e.liked), "likes", String.valueOf(e.likes));
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                });
            }
        }, "like").start();
    }

    /** After 3 s of playback; the server decides whether it counts (once a day per member). */
    private void sendView(JSONObject v) {
        String id = v.optString("id");
        new Thread(() -> {
            try {
                SocialApi.Viewed r = social.view(SocialApi.TEMPO, id);
                if (r.counted) runOnUiThread(() -> { if (!isDestroyed()) changed(v, "views", String.valueOf(r.views)); });
            } catch (Account.ApiError ignored) {}               // best effort
        }, "view").start();
    }

    /** 💬: the comments over the bottom of the video. */
    private void openSheet(Page p) {
        if (p == null || p.v == null || (sheet != null && sheet.isShowing())) return;
        JSONObject v = p.v;
        SocialApi.Engagement e = SocialApi.Engagement.of(v);
        SocialComments sc = new SocialComments(this, ui, social, SocialApi.TEMPO, v.optString("id"), v.optBoolean("mine"), e.comments, e.commentsEnabled);
        sc.onCount = d -> changed(v, "comments", String.valueOf(Math.max(0, SocialApi.Engagement.of(v).comments + d)));
        sc.onEnabled = on -> changed(v, "commentsEnabled", String.valueOf(on));
        sc.openProfile = prof -> MomentsActivity.openProfile(this, prof.handle);
        sheet = SocialComments.sheet(sc, () -> sheet = null);
    }

    /** Title, visibility and the rest are changed on the website: the app's copies of Mine and the feed are refreshed on next show. */
    private static void editedOnSite() { VideoCache.markStale(VideoCache.MINE); VideoCache.markStale(VideoCache.FEED); }

    /** Optimistic: the button and every kept list (Saved, the flag elsewhere) change at once; a refusal undoes both. */
    private void toggleSave(Page p, JSONObject cur) {
        boolean want = !cur.optBoolean("saved");
        String id = cur.optString("id");
        try { cur.put("saved", want); } catch (JSONException ignored) {}
        if (p.v == cur) showSaved(p);
        VideoCache.Undo undo = VideoCache.setSaved(cur, want);
        new Thread(() -> {
            try { acct.setSaved(id, want); }
            catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(this, e);
                runOnUiThread(() -> {
                    undo.undo();
                    try { cur.put("saved", !want); } catch (JSONException ignored) {}
                    if (p.v == cur) showSaved(p);           // the page may show another video by now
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

}
