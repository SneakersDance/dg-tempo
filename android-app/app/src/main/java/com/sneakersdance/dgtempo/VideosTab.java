package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The Videos tab: everyone's shared recordings, saved ones and your own (docs/dg-tempo/sharing.md,
 * app-navigation.md). Lists come from /api/v1/tempo/*, a page at a time; tapping opens WatchActivity.
 * Upload (top right) opens UploadActivity; a running upload shows its percentage above the list.
 * The feed can be narrowed to one category (All · Chalk Cage · Videos, TempoCategory).
 *
 * Lists are kept in VideoCache (docs/fix-plans/2-videos-tab-cache.md): coming back to the tab draws
 * the kept list at once, where it was scrolled to, and refreshes page 1 in the background when it is
 * older than 30 s or marked stale; the answer is merged in (a 304 changes nothing). Pull down to
 * refresh at any time. Page 1 of each list is also kept on disk, without its signed addresses, so the
 * first open after a restart draws at once too.
 */
final class VideosTab implements UploadService.Listener {
    static final String FEED = VideoCache.FEED, SAVED = VideoCache.SAVED, MINE = VideoCache.MINE;
    /** How many videos of each list are written to disk. */
    static final int DISK_ITEMS = 40;

    private final Activity a;
    private Account acct;
    private final LinearLayout signedOut, signedIn;
    private final TextView notice, uploadNote, empty;
    private final Button[] lists = new Button[3];
    private final Button[] chips = new Button[4];
    private final LinearLayout chipRow;
    private static final String[] CATS = {null, TempoCategory.CHALK_CAGE, TempoCategory.TRIVIA, TempoCategory.VIDEO};
    private String category = null;                    // feed filter; null: all
    private final RecyclerView rv;
    private final GridLayoutManager gl;
    private final androidx.swiperefreshlayout.widget.SwipeRefreshLayout swipe;
    private final android.widget.ProgressBar spinner;
    private final TextView newChip;
    private final Adapter adapter = new Adapter();
    private String list = FEED;
    /** Keys with a page-1 refresh or a next page on the way. */
    private final java.util.Set<String> refreshing = new java.util.HashSet<>(), paging = new java.util.HashSet<>();
    /** Scroll position of each list while another one is shown. */
    private final java.util.Map<String, android.os.Parcelable> scroll = new java.util.HashMap<>();
    private int session = 0;                           // drops answers from before a sign-in / sign-out
    private boolean shown = false;
    private final int cText, cMuted, cAccent, cBg;
    private final VideoCache.Listener cacheListener = new Weak(this);

    VideosTab(Activity a, FrameLayout host) {
        this.a = a;
        acct = new Account(a);
        VideoCache.notifier = r -> { if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) r.run(); else MAIN.post(r); };
        cText = ContextCompat.getColor(a, R.color.text); cMuted = ContextCompat.getColor(a, R.color.muted);
        cAccent = ContextCompat.getColor(a, R.color.accent); cBg = ContextCompat.getColor(a, R.color.bg);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(12), dp(12), 0);
        host.addView(root, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(a);
        title.setText(R.string.tab_videos); title.setTextSize(19); title.setTypeface(null, Typeface.BOLD); title.setTextColor(cText);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button up = new Button(a, null, 0, R.style.BtnAccent);
        up.setText(R.string.vid_upload);
        up.setCompoundDrawablesRelativeWithIntrinsicBounds(tinted(R.drawable.ic_plus, cBg), null, null, null);
        up.setCompoundDrawablePadding(dp(4));
        up.setPadding(dp(14), 0, dp(16), 0);
        up.setOnClickListener(v -> a.startActivity(new Intent(a, UploadActivity.class)));
        head.addView(up, new LinearLayout.LayoutParams(-2, dp(44)));
        root.addView(head);

        signedIn = new LinearLayout(a);
        signedIn.setOrientation(LinearLayout.VERTICAL);
        root.addView(signedIn, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout seg = new LinearLayout(a);
        seg.setPadding(0, dp(10), 0, dp(6));
        String[] keys = {FEED, SAVED, MINE};
        int[] names = {R.string.vid_everyone, R.string.vid_saved, R.string.vid_mine};
        for (int i = 0; i < 3; i++) {
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setText(names[i]);
            final String k = keys[i];
            b.setOnClickListener(v -> show(k));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (i > 0) lp.setMarginStart(dp(6));
            seg.addView(b, lp);
            lists[i] = b;
        }
        signedIn.addView(seg);

        chipRow = new LinearLayout(a);
        chipRow.setPadding(0, 0, 0, dp(6));
        int[] catNames = {R.string.vid_cat_all, R.string.cat_chalk_cage, R.string.cat_trivia, R.string.vid_cat_videos};
        for (int i = 0; i < catNames.length; i++) {
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setText(catNames[i]); b.setTextSize(13); b.setAllCaps(false);
            b.setMinWidth(0); b.setMinimumWidth(0);
            b.setPadding(dp(12), 0, dp(12), 0);
            final String c = CATS[i];
            b.setOnClickListener(v -> { if (!java.util.Objects.equals(category, c)) { keepScroll(); category = c; showChips(); open(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
            if (i > 0) lp.setMarginStart(dp(6));
            chipRow.addView(b, lp);
            chips[i] = b;
        }
        android.widget.HorizontalScrollView chipScroll = new android.widget.HorizontalScrollView(a);    // four chips: may not fit narrow phones
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.addView(chipRow);
        signedIn.addView(chipScroll);

        uploadNote = note();
        uploadNote.setOnClickListener(v -> a.startActivity(new Intent(a, UploadActivity.class)));
        signedIn.addView(uploadNote);
        notice = note();
        signedIn.addView(notice);
        empty = new TextView(a);
        empty.setTextColor(cMuted); empty.setTextSize(14); empty.setPadding(0, dp(24), 0, 0); empty.setGravity(Gravity.CENTER_HORIZONTAL);
        empty.setVisibility(View.GONE);
        signedIn.addView(empty);

        rv = new RecyclerView(a);
        gl = new GridLayoutManager(a, 2);
        rv.setLayoutManager(gl);
        rv.setAdapter(adapter);
        rv.setClipToPadding(false);
        rv.setPadding(0, dp(4), 0, dp(12));
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView r, int dx, int dy) {
                if (gl.findLastVisibleItemPosition() >= adapter.items.size() - 4) loadMore();
                if (gl.findFirstVisibleItemPosition() <= 0) newChip.setVisibility(View.GONE);
            }
        });
        FrameLayout stack = new FrameLayout(a);
        swipe = new androidx.swiperefreshlayout.widget.SwipeRefreshLayout(a);
        swipe.setColorSchemeColors(cAccent);
        swipe.setOnRefreshListener(() -> refresh(true));
        swipe.addView(rv, new ViewGroup.LayoutParams(-1, -1));
        stack.addView(swipe, new FrameLayout.LayoutParams(-1, -1));
        spinner = new android.widget.ProgressBar(a);
        spinner.setIndeterminate(true);
        spinner.setVisibility(View.GONE);
        stack.addView(spinner, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        newChip = new TextView(a);
        newChip.setBackgroundResource(R.drawable.bg_btn_accent);
        newChip.setTextColor(cBg); newChip.setTextSize(13); newChip.setTypeface(null, Typeface.BOLD);
        newChip.setPadding(dp(14), dp(6), dp(14), dp(6));
        newChip.setVisibility(View.GONE);
        newChip.setOnClickListener(v -> { newChip.setVisibility(View.GONE); rv.smoothScrollToPosition(0); });
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        clp.topMargin = dp(8);
        stack.addView(newChip, clp);
        signedIn.addView(stack, new LinearLayout.LayoutParams(-1, 0, 1));

        signedOut = new LinearLayout(a);
        signedOut.setOrientation(LinearLayout.VERTICAL);
        signedOut.setPadding(0, dp(16), 0, 0);
        TextView why = new TextView(a);
        why.setText(R.string.vid_signed_out); why.setTextColor(cText); why.setTextSize(14);
        signedOut.addView(why);
        Button login = new Button(a, null, 0, R.style.BtnAccent);
        login.setText(R.string.me_login);
        login.setOnClickListener(v -> MainActivity.openAccount(a));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, dp(48));
        llp.topMargin = dp(12);
        signedOut.addView(login, llp);
        root.addView(signedOut);
    }

    private TextView note() {
        TextView t = new TextView(a);
        t.setBackgroundResource(R.drawable.bg_card);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setTextColor(cText); t.setTextSize(13);
        t.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private int dp(int v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    private android.graphics.drawable.Drawable tinted(int res, int color) {
        android.graphics.drawable.Drawable d = ContextCompat.getDrawable(a, res).mutate();
        d.setTint(color);
        d.setBounds(0, 0, dp(18), dp(18));
        return d;
    }

    // ---------------------------------------------------------------- showing

    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Called when the tab becomes visible (and on return to the app). */
    void onShow() {
        if (!acct.signedIn()) acct = new Account(a);       // signed in since (AccountActivity has its own Account)
        boolean in = acct.signedIn();
        signedIn.setVisibility(in ? View.VISIBLE : View.GONE);
        signedOut.setVisibility(in ? View.GONE : View.VISIBLE);
        UploadService.listen(this);
        onUploadsChanged();
        shown = true;
        VideoCache.listen(cacheListener);
        if (in) show(list);
    }

    void onHide() {
        UploadService.unlisten(this);
        shown = false;
        keepScroll();
    }

    /**
     * Signed in, signed out or another account: everything kept for the last one goes (memory, disk
     * copies, stills) and the tab starts over.
     */
    void onSessionChanged() {
        session++;
        acct = new Account(a);
        refreshing.clear(); paging.clear(); scroll.clear();
        VideoCache.clear();
        clearDisk(a);
        Thumbs.clear(a);
        Badges.clear();
        adapter.key = null; adapter.items.clear(); adapter.notifyDataSetChanged();
        newChip.setVisibility(View.GONE); notice.setVisibility(View.GONE);
        if (!acct.signedIn()) list = FEED;
        if (shown) onShow();
    }

    /** Picks the list the tab opens with next (Me → My videos / Saved). */
    void preselect(String which) { if (!which.equals(list)) keepScroll(); list = which; }

    /** Opens one list ("feed", "saved", "mine"), from the buttons or from the Me tab. */
    void show(String which) {
        if (!which.equals(list)) keepScroll();
        list = which;
        String[] keys = {FEED, SAVED, MINE};
        for (int i = 0; i < 3; i++) {
            boolean on = keys[i].equals(which);
            lists[i].setBackgroundResource(on ? R.drawable.bg_btn_accent : R.drawable.bg_btn_ghost);
            lists[i].setTextColor(on ? cBg : cText);
            lists[i].setSelected(on);
        }
        showChips();
        if (acct.signedIn()) open();
    }

    private void showChips() {
        chipRow.setVisibility(FEED.equals(list) ? View.VISIBLE : View.GONE);
        for (int i = 0; i < chips.length; i++) {
            boolean on = java.util.Objects.equals(CATS[i], category);
            chips[i].setBackgroundResource(on ? R.drawable.bg_btn_accent : R.drawable.bg_btn_ghost);
            chips[i].setTextColor(on ? cBg : cText);
            chips[i].setSelected(on);
        }
    }

    @Override public void onUploadsChanged() {
        List<UploadService.Job> js = UploadService.jobs(a);
        if (js.isEmpty()) { uploadNote.setVisibility(View.GONE); return; }
        UploadService.Job j = js.get(0);
        String more = js.size() > 1 ? "  " + Lang.str(a, R.string.vid_upload_more, js.size() - 1) : "";
        uploadNote.setText("“" + j.title + "” · " + UploadProgress.label(a, j.state, j.percent(), j.error) + more);
        uploadNote.setVisibility(View.VISIBLE);
    }

    private String key() { return VideoCache.key(list, FEED.equals(list) ? category : null); }
    private String cat() { return FEED.equals(list) ? category : null; }

    private void keepScroll() {
        if (adapter.key != null && !adapter.items.isEmpty()) scroll.put(adapter.key, gl.onSaveInstanceState());
    }

    /** Draws the list on show (kept copy, else the disk copy, else a spinner) and refreshes it if it is old. */
    private void open() {
        String k = key();
        if (!VideoCache.has(k)) VideoCache.fromDisk(k, readDisk(a, k));
        draw(k);
        if (VideoCache.needsRefresh(k, System.currentTimeMillis())) refresh(false);
    }

    /** The cache changed (a refresh, a next page, or the app's own change): redraw if it is the list on show. */
    private void onCacheChanged(String k) {
        saveDiskSoon(k);
        if (shown && k.equals(key())) draw(k);
    }

    private void draw(String k) {
        VideoCache.Entry e = VideoCache.get(k);
        boolean busy = refreshing.contains(k);
        spinner.setVisibility(e == null && busy ? View.VISIBLE : View.GONE);
        if (!busy) swipe.setRefreshing(false);
        List<JSONObject> now = e == null ? new ArrayList<>() : e.items;
        if (!k.equals(adapter.key)) {
            adapter.key = k;
            adapter.items.clear(); adapter.items.addAll(now);
            adapter.notifyDataSetChanged();
            newChip.setVisibility(View.GONE);
            android.os.Parcelable st = scroll.remove(k);
            if (st != null) gl.onRestoreInstanceState(st); else gl.scrollToPosition(0);
        } else {
            List<JSONObject> old = new ArrayList<>(adapter.items);
            androidx.recyclerview.widget.DiffUtil.DiffResult d = androidx.recyclerview.widget.DiffUtil.calculateDiff(new Diff(old, now));
            adapter.items.clear(); adapter.items.addAll(now);
            d.dispatchUpdatesTo(adapter);
        }
        showNotice(e == null ? null : e.meta);
        if (e != null && e.items.isEmpty()) {
            empty.setText(FEED.equals(list) && category != null ? R.string.vid_empty_cat
                    : FEED.equals(list) ? R.string.vid_empty_feed : SAVED.equals(list) ? R.string.vid_empty_saved : R.string.vid_empty_mine);
            empty.setVisibility(View.VISIBLE);
        } else if (e != null || busy) empty.setVisibility(View.GONE);
    }

    private void showNotice(JSONObject m) {
        JSONObject unlocked = m == null ? null : m.optJSONObject("unlocked");
        if (unlocked != null) {
            notice.setText(Lang.str(a, R.string.vid_unlocked, unlocked.optString("title")));
            String slug = unlocked.optString("slug");
            notice.setOnClickListener(v -> WatchActivity.openSite(a, "/watch/" + slug));
            notice.setVisibility(View.VISIBLE);
        } else if (m != null && FEED.equals(list) && m.has("qualifies") && !m.optBoolean("qualifies")) {
            notice.setText(R.string.vid_share_to_see);
            notice.setOnClickListener(null);
            notice.setVisibility(View.VISIBLE);
        } else notice.setVisibility(View.GONE);
    }

    /** Page 1 again, merged into the kept list. `pulled`: the member pulled down (an error then says so). */
    private void refresh(boolean pulled) {
        String k = key();
        if (!refreshing.add(k)) { if (!pulled) swipe.setRefreshing(false); return; }
        if (!VideoCache.has(k)) { spinner.setVisibility(View.VISIBLE); empty.setVisibility(View.GONE); }
        final int s0 = session;
        final String which = list, cat = cat(), etag = VideoCache.ifNoneMatch(k, System.currentTimeMillis());
        final Account ac = acct;
        new Thread(() -> {
            try {
                Account.Reply r = ac.videosPage1(which, cat, etag);
                a.runOnUiThread(() -> {
                    if (s0 != session) return;
                    refreshing.remove(k);
                    boolean wasCached = VideoCache.has(k), here = k.equals(key()) && k.equals(adapter.key);
                    boolean atTop = !here || gl.findFirstVisibleItemPosition() <= 0;
                    int added = VideoCache.page1(k, r.status, r.json, r.etag, System.currentTimeMillis());
                    if (k.equals(key())) {
                        draw(k);
                        if (here && wasCached && added > 0) {
                            if (atTop) rv.scrollToPosition(0);          // at the top: just show them
                            else { newChip.setText(Lang.str(a, R.string.vid_new_n, added)); newChip.setVisibility(View.VISIBLE); }
                        }
                    }
                });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(a, e);
                a.runOnUiThread(() -> {
                    if (s0 != session) return;
                    refreshing.remove(k);
                    if (!k.equals(key())) return;
                    spinner.setVisibility(View.GONE);
                    swipe.setRefreshing(false);
                    if (!acct.signedIn()) { onSessionChanged(); return; }
                    if (adapter.items.isEmpty()) { empty.setText(msg); empty.setVisibility(View.VISIBLE); }
                    else if (pulled) android.widget.Toast.makeText(a, msg, android.widget.Toast.LENGTH_LONG).show();
                });
            }
        }, "videos").start();
    }

    /** The next page, when the member scrolls near the end. */
    private void loadMore() {
        String k = key();
        VideoCache.Entry e = VideoCache.get(k);
        if (e == null || !e.more() || refreshing.contains(k) || !paging.add(k)) return;
        final int s0 = session;
        final String which = list, cat = cat(), from = e.cursor;
        final Account ac = acct;
        new Thread(() -> {
            try {
                JSONObject r = ac.videos(which, cat, from);
                a.runOnUiThread(() -> {
                    if (s0 != session) return;
                    paging.remove(k);
                    VideoCache.Entry now = VideoCache.get(k);
                    if (now != null && from.equals(now.cursor)) VideoCache.append(k, VideoCache.items(r), VideoCache.nextCursor(r));
                });
            } catch (Account.ApiError ex) {
                a.runOnUiThread(() -> { if (s0 == session) paging.remove(k); });
            }
        }, "videos-more").start();
    }

    // ---------------------------------------------------------------- disk copy of page 1

    /**
     * The disk copies of the signed-in account (a folder per session, "anon" signed out): a new
     * account never reads the last one's lists, even before the old folder is deleted.
     */
    static String accountDir(android.content.Context c) {
        String t = Session.get(c).token();
        if (t == null) return "anon";
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(t.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(String.format(java.util.Locale.ROOT, "%02x", h[i]));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException e) { return "acct"; }
    }

    private static java.io.File diskFile(android.content.Context c, String key) {
        return new java.io.File(new java.io.File(new java.io.File(c.getFilesDir(), "videos"), accountDir(c)), key.replace(':', '_') + ".json");
    }

    static String readDisk(android.content.Context c, String key) {
        java.io.File f = diskFile(c, key);
        if (!f.isFile()) return null;
        try { return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8); }
        catch (java.io.IOException e) { return null; }
    }

    private final java.util.Set<String> diskDue = new java.util.HashSet<>();

    /** Writes the list's first DISK_ITEMS videos (no signed addresses) a moment after it changes. */
    private void saveDiskSoon(String key) {
        if (!diskDue.add(key)) return;
        final int s0 = session;
        MAIN.postDelayed(() -> {
            diskDue.remove(key);
            if (s0 != session) return;
            String text = VideoCache.toDisk(key, DISK_ITEMS);
            if (text == null) return;
            android.content.Context app = a.getApplicationContext();
            DISK.execute(() -> {
                java.io.File f = diskFile(app, key), tmp = new java.io.File(f.getPath() + ".tmp");
                f.getParentFile().mkdirs();
                try {
                    java.nio.file.Files.write(tmp.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    if (!tmp.renameTo(f)) tmp.delete();
                } catch (java.io.IOException ignored) { tmp.delete(); }
            });
        }, 1000);
    }

    private static final java.util.concurrent.ExecutorService DISK = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Sign-in, sign-out or another account: every other account's disk copies go (the current folder stays). */
    static void clearDisk(android.content.Context c) {
        java.io.File dir = new java.io.File(c.getFilesDir(), "videos");
        String keep = accountDir(c);
        DISK.execute(() -> deleteAllBut(dir, keep));
    }

    private static void deleteAllBut(java.io.File dir, String keep) {
        java.io.File[] fs = dir.listFiles();
        if (fs == null) return;
        for (java.io.File f : fs) {
            if (f.getName().equals(keep)) continue;
            if (f.isDirectory()) { deleteAllBut(f, null); }
            f.delete();
        }
    }

    /** Holds the tab weakly, so the static cache never keeps a finished activity alive. */
    private static final class Weak implements VideoCache.Listener {
        private final java.lang.ref.WeakReference<VideosTab> tab;
        Weak(VideosTab t) { tab = new java.lang.ref.WeakReference<>(t); }
        @Override public void onVideosChanged(String key) {
            VideosTab t = tab.get();
            if (t == null || t.a.isDestroyed()) { VideoCache.unlisten(this); return; }
            t.onCacheChanged(key);
        }
    }

    private static final class Diff extends androidx.recyclerview.widget.DiffUtil.Callback {
        private final List<JSONObject> o, n;
        Diff(List<JSONObject> o, List<JSONObject> n) { this.o = o; this.n = n; }
        @Override public int getOldListSize() { return o.size(); }
        @Override public int getNewListSize() { return n.size(); }
        @Override public boolean areItemsTheSame(int i, int j) { return VideoCache.id(o.get(i)).equals(VideoCache.id(n.get(j))); }
        @Override public boolean areContentsTheSame(int i, int j) { return o.get(i).toString().equals(n.get(j).toString()); }
    }

    // ---------------------------------------------------------------- grid

    private static final class Holder extends RecyclerView.ViewHolder {
        final VideoCell cell;
        Holder(VideoCell c) { super(c.view); cell = c; }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        final List<JSONObject> items = new ArrayList<>();
        /** The cache key of the list drawn. */
        String key;

        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            int w = (parent.getWidth() > 0 ? parent.getWidth() : a.getResources().getDisplayMetrics().widthPixels - dp(24)) / 2 - dp(8);
            VideoCell c = VideoCell.grid(a, w);
            c.view.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new Holder(c);
        }

        @Override public void onBindViewHolder(@NonNull Holder h, int pos) { h.cell.listKey = key; h.cell.bind(items.get(pos)); }

        @Override public int getItemCount() { return items.size(); }
    }

    /** "Chalk Cage" or "Video", for the label on a video (a server without categories: Video). */
    static int categoryName(JSONObject v) { return categoryName(TempoCategory.of(v)); }

    static int categoryName(String category) {
        String c = TempoCategory.parse(category);
        return TempoCategory.CHALK_CAGE.equals(c) ? R.string.cat_chalk_cage : TempoCategory.TRIVIA.equals(c) ? R.string.cat_trivia : R.string.cat_video;
    }
}
