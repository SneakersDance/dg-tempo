package com.sneakersdance.dgtempo;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.core.content.ContextCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Showing community pictures and video (docs/groups/app.md, phase 3): a grid on posts, listings and
 * in message bubbles, the first picture on cards, a full-screen viewer that swipes between pictures,
 * and the video in the app's Media3 HLS player (as for shared videos). Videos that aren't ready say
 * "Processing…". Every address is signed and short-lived, so pictures are cached by media id.
 */
final class GroupsMedia {
    private GroupsMedia() {}

    /** Removes one picture or the video from one's own post; null where that isn't possible. */
    interface Remover { void remove(GroupsApi.Media m); }

    // ---------------------------------------------------------------- grid

    /** All media of a post or message: one large tile, or rows of three squares. */
    static void grid(GroupsUi ui, ViewGroup parent, List<GroupsApi.Media> ms, int widthPx, Remover remover) {
        grid(ui, parent, ms, widthPx, remover, ms == null ? 3 : ms.size() == 2 || ms.size() == 4 ? 2 : 3);
    }

    /** Moments: 1 large, 2–4 in a 2 × 2 grid, 5–9 in a 3 × 3 grid. */
    static int momentColumns(int n) { return n <= 1 ? 1 : n <= 4 ? 2 : 3; }

    /** The same, with `cols` squares a row (more than one picture). */
    static void grid(GroupsUi ui, ViewGroup parent, List<GroupsApi.Media> ms, int widthPx, Remover remover, int cols) {
        if (ms == null || ms.isEmpty()) return;
        LinearLayout box = ui.vertical();
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(widthPx > 0 ? widthPx : -1, -2);
        blp.topMargin = ui.dp(6); blp.bottomMargin = ui.dp(4);
        parent.addView(box, blp);
        if (ms.size() == 1) {
            GroupsApi.Media m = ms.get(0);
            int w = widthPx > 0 ? widthPx : ui.a.getResources().getDisplayMetrics().widthPixels - ui.dp(52);
            int h = m.width > 0 && m.height > 0 ? (int) Math.min(w * 1.25f, (float) w * m.height / m.width) : w * 3 / 4;
            box.addView(tile(ui, ms, 0, remover), new LinearLayout.LayoutParams(-1, Math.max(ui.dp(120), h)));
            return;
        }
        cols = Math.max(2, cols);
        int w = widthPx > 0 ? widthPx : ui.a.getResources().getDisplayMetrics().widthPixels - ui.dp(52);
        int side = (w - ui.dp(4) * (cols - 1)) / cols;
        LinearLayout row = null;
        for (int i = 0; i < ms.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(ui.a);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, side);
                if (i > 0) rlp.topMargin = ui.dp(4);
                box.addView(row, rlp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % cols > 0) lp.setMarginStart(ui.dp(4));
            row.addView(tile(ui, ms, i, remover), lp);
        }
        for (int i = ms.size() % cols; i > 0 && i < cols; i++) {          // keep the last row's squares square
            View gap = new View(ui.a);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            lp.setMarginStart(ui.dp(4));
            row.addView(gap, lp);
        }
    }

    private static View tile(GroupsUi ui, List<GroupsApi.Media> ms, int at, Remover remover) {
        GroupsApi.Media m = ms.get(at);
        FrameLayout f = new FrameLayout(ui.a);
        f.setBackgroundColor(ContextCompat.getColor(ui.a, R.color.track));
        ImageView iv = new ImageView(ui.a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (m.thumbUrl != null) Thumbs.load(iv, m.key("thumb"), m.thumbUrl);
        if (m.video()) {
            TextView over = new TextView(ui.a);
            over.setGravity(Gravity.CENTER);
            over.setTextColor(Color.WHITE);
            over.setShadowLayer(4, 0, 0, Color.BLACK);
            if (m.playable()) {
                over.setText("▶");
                over.setTextSize(40);
            } else {
                over.setText(m.failed() ? R.string.cm_video_failed : uploadFailed(ui, m) ? R.string.cm_video_upload_failed : R.string.cm_processing);
                over.setTextSize(14);
                over.setPadding(ui.dp(8), 0, ui.dp(8), 0);
            }
            f.addView(over, new FrameLayout.LayoutParams(-1, -1));
            if (m.durationSec > 0 && m.playable()) {
                TextView d = new TextView(ui.a);
                d.setText(android.text.format.DateUtils.formatElapsedTime(Math.round(m.durationSec)));
                d.setTextColor(Color.WHITE); d.setTextSize(11);
                d.setBackgroundColor(0x99000000);
                d.setPadding(ui.dp(4), ui.dp(1), ui.dp(4), ui.dp(1));
                f.addView(d, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END));
            }
            f.setContentDescription(ui.a.getString(m.playable() ? R.string.cm_play : R.string.cm_processing));
        } else {
            f.setContentDescription(ui.s(R.string.cm_picture_n, at + 1, ms.size()));
        }
        f.setClickable(true); f.setFocusable(true);
        f.setForeground(ContextCompat.getDrawable(ui.a, android.R.drawable.list_selector_background));
        f.setOnClickListener(v -> {
            if (m.video()) { if (m.playable()) play(ui, m, remover); else if (remover != null) askRemove(ui, m, remover, null); }
            else view(ui, ms, at, remover);
        });
        return f;
    }

    /** A video still "processing" on the server whose upload from this phone failed for good. */
    static boolean uploadFailed(GroupsUi ui, GroupsApi.Media m) { return m.processing() && UploadService.mediaFailed(ui.a, m.id); }

    /** The first picture of a card, with "+N" when there are more. Taps go to the card. */
    static void cardPicture(GroupsUi ui, ViewGroup parent, List<GroupsApi.Media> ms) {
        GroupsApi.Media m = GroupsApi.Media.first(ms);
        if (m == null) {
            if (ms != null && !ms.isEmpty() && ms.get(0).video()) {        // a video without a still yet
                GroupsApi.Media v = ms.get(0);
                TextView t = ui.muted(parent, ui.a.getString(v.failed() ? R.string.cm_video_failed : uploadFailed(ui, v) ? R.string.cm_video_upload_failed : R.string.cm_processing));
                t.setPadding(0, ui.dp(4), 0, ui.dp(2));
            }
            return;
        }
        FrameLayout f = new FrameLayout(ui.a);
        f.setBackgroundColor(ContextCompat.getColor(ui.a, R.color.track));
        ImageView iv = new ImageView(ui.a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        Thumbs.load(iv, m.key("thumb"), m.thumbUrl);
        if (m.video() || ms.size() > 1) {
            TextView badge = new TextView(ui.a);
            badge.setText(m.video() ? "▶" : "+" + (ms.size() - 1));
            badge.setTextColor(Color.WHITE); badge.setTextSize(12); badge.setTypeface(null, Typeface.BOLD);
            badge.setBackgroundColor(0x99000000);
            badge.setPadding(ui.dp(6), ui.dp(2), ui.dp(6), ui.dp(2));
            f.addView(badge, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ui.dp(170));
        lp.topMargin = ui.dp(6); lp.bottomMargin = ui.dp(4);
        parent.addView(f, lp);
    }

    /** A group's cover: a wide picture at the top of the header, or a small square in a list row. */
    static ImageView cover(GroupsUi ui, ViewGroup parent, GroupsApi.Group g, boolean small) {
        if (g == null || g.coverUrl == null) return null;
        ImageView iv = new ImageView(ui.a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(ContextCompat.getColor(ui.a, R.color.track));
        iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Thumbs.load(iv, coverKey(g), g.coverUrl);
        if (small) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
            lp.setMarginEnd(ui.dp(10));
            lp.gravity = Gravity.CENTER_VERTICAL;
            parent.addView(iv, 0, lp);
        } else {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ui.dp(140));
            lp.bottomMargin = ui.dp(8);
            parent.addView(iv, 0, lp);
        }
        return iv;
    }

    /** Covers are cached by the picture behind the signed address (its path without the signature). */
    static String coverKey(GroupsApi.Group g) {
        String u = g.coverUrl;
        int q = u.indexOf('?');
        return "cover:" + g.id + ":" + (q < 0 ? u : u.substring(0, q));
    }

    // ---------------------------------------------------------------- full screen

    private static Dialog fullScreen(GroupsUi ui) {
        Dialog d = new Dialog(ui.a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        return d;
    }

    /** A bar with Close and, on one's own post, Remove. */
    private static LinearLayout bar(GroupsUi ui, Dialog d, Runnable remove) {
        LinearLayout b = new LinearLayout(ui.a);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        b.setBackgroundColor(0x88000000);
        Button close = ui.button(b, R.string.cm_close, false, v -> d.dismiss());
        close.setTextColor(Color.WHITE);
        View space = new View(ui.a);
        b.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        if (remove != null) {
            Button r = ui.button(b, R.string.cm_remove, false, v -> remove.run());
            r.setTextColor(Color.WHITE);
        }
        return b;
    }

    private static void askRemove(GroupsUi ui, GroupsApi.Media m, Remover remover, Dialog d) {
        ui.confirm(ui.a.getString(R.string.cm_remove_q), R.string.cm_remove, () -> {
            if (d != null) d.dismiss();
            remover.remove(m);
        });
    }

    /** The pictures full screen, swiping between them, starting at `at`. */
    static void view(GroupsUi ui, List<GroupsApi.Media> all, int at, Remover remover) {
        List<GroupsApi.Media> pics = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).video()) continue;
            if (i == at) start = pics.size();
            pics.add(all.get(i));
        }
        if (pics.isEmpty()) return;
        Dialog d = fullScreen(ui);
        FrameLayout root = new FrameLayout(ui.a);
        root.setBackgroundColor(Color.BLACK);
        RecyclerView rv = new RecyclerView(ui.a);
        LinearLayoutManager lm = new LinearLayoutManager(ui.a, LinearLayoutManager.HORIZONTAL, false);
        rv.setLayoutManager(lm);
        new PagerSnapHelper().attachToRecyclerView(rv);
        int maxPx = Math.max(ui.a.getResources().getDisplayMetrics().widthPixels, ui.a.getResources().getDisplayMetrics().heightPixels);
        rv.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup p, int type) {
                ImageView iv = new ImageView(ui.a);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
                return new RecyclerView.ViewHolder(iv) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
                GroupsApi.Media m = pics.get(pos);
                ImageView iv = (ImageView) h.itemView;
                iv.setContentDescription(ui.s(R.string.cm_picture_n, pos + 1, pics.size()));
                // The small one first (usually cached), then the near-original.
                Thumbs.load(iv, m.key("thumb"), m.thumbUrl);
                if (m.url != null) Thumbs.loadBig(iv, m.key("full"), m.url, maxPx);
            }
            @Override public int getItemCount() { return pics.size(); }
        });
        root.addView(rv, new FrameLayout.LayoutParams(-1, -1));
        TextView count = new TextView(ui.a);
        count.setTextColor(Color.WHITE); count.setTextSize(13);
        count.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(16));
        root.addView(count, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        Runnable showCount = () -> {
            int p = Math.max(0, lm.findFirstCompletelyVisibleItemPosition());
            count.setText(pics.size() > 1 ? (p + 1) + " / " + pics.size() : "");
        };
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(RecyclerView r, int st) { if (st == RecyclerView.SCROLL_STATE_IDLE) showCount.run(); }
        });
        Runnable remove = remover == null ? null : () -> {
            int p = Math.max(0, lm.findFirstVisibleItemPosition());
            askRemove(ui, pics.get(Math.min(p, pics.size() - 1)), remover, d);
        };
        root.addView(bar(ui, d, remove), new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        d.setContentView(root);
        d.show();
        lm.scrollToPosition(start);
        rv.post(showCount);
    }

    /** The video full screen in the Media3 HLS player; released when closed. */
    @OptIn(markerClass = UnstableApi.class)
    static void play(GroupsUi ui, GroupsApi.Media m, Remover remover) {
        if (!m.playable()) return;
        Dialog d = fullScreen(ui);
        FrameLayout root = new FrameLayout(ui.a);
        root.setBackgroundColor(Color.BLACK);
        PlayerView pv = new PlayerView(ui.a);
        pv.setBackgroundColor(Color.BLACK);
        root.addView(pv, new FrameLayout.LayoutParams(-1, -1));
        root.addView(bar(ui, d, remover == null ? null : () -> askRemove(ui, m, remover, d)), new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        ExoPlayer player = new ExoPlayer.Builder(ui.a).build();
        pv.setPlayer(player);
        player.setMediaItem(new MediaItem.Builder().setUri(m.url).setMimeType(MimeTypes.APPLICATION_M3U8).build());
        player.prepare();
        player.play();
        d.setOnDismissListener(x -> { pv.setPlayer(null); player.release(); });
        d.setContentView(root);
        d.show();
    }

    /** A rounded outline used by the composer's tiles. */
    static GradientDrawable outline(GroupsUi ui, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ui.dp(6)); bg.setStroke(ui.dp(1), color);
        return bg;
    }
}
