package com.sneakersdance.dgtempo;

import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Moment cards (website docs/social/moments.md, "App") for the feed, a profile's Moments tab and the
 * moment's own screen: avatar, name and @handle (the profile), when, 📍 place, the text (6 lines, then
 * "Show more"), the media, and ♥ · 💬 · 👁. Double-tap the media to like it. A card half on screen for
 * 1 s sends its view; a moment's video plays muted inline while it is mostly on screen (one player
 * for the whole screen). The owning screen calls start / stop / release from its lifecycle.
 */
final class MomentCards {
    private final GroupsScreen s;
    private final GroupsUi ui;
    private final SocialApi api;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final List<Card> cards = new ArrayList<>();
    private final Rect r = new Rect();
    private boolean running;
    private ExoPlayer player;
    private Card playing;
    /** Changed something (deleted, edited): the screen reloads. */
    Runnable onChanged;

    MomentCards(GroupsScreen s) { this.s = s; ui = s.ui; api = s.social(); }

    private final class Card {
        final SocialApi.Moment m;
        final View root;
        final ViewPing ping = ViewPing.moment();
        TextView like, comments, views;
        FrameLayout video;
        PlayerView pv;
        Card(SocialApi.Moment m, View root) { this.m = m; this.root = root; }
    }

    // ---------------------------------------------------------------- a card

    /** `detail`: the moment's own screen (the whole text, 💬 goes to the composer). */
    View card(LinearLayout parent, SocialApi.Moment m, boolean detail, Runnable onComments) {
        LinearLayout c = ui.card(parent);
        Card k = new Card(m, c);
        cards.add(k);

        LinearLayout head = new LinearLayout(s.a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        View av = SocialUi.avatar(ui, m.author, 40);
        LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) av.getLayoutParams();
        alp.setMarginEnd(ui.dp(10));
        head.addView(av, alp);
        LinearLayout who = ui.vertical();
        TextView name = ui.text(who, m.author == null ? s.a.getString(R.string.gr_someone) : m.author.name, 15, ui.cText);
        name.setTypeface(null, Typeface.BOLD);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
        String handle = m.author == null || m.author.handle == null ? "" : "@" + m.author.handle + " · ";
        TextView meta = ui.text(who, handle + ui.ago(m.createdAt) + (m.editedAt != null ? " · " + s.a.getString(R.string.gr_edited) : ""), 12, ui.cMuted);
        meta.setSingleLine(true); meta.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        if (m.author != null && m.author.handle != null && !m.author.handle.isEmpty()) {
            View.OnClickListener prof = v -> s.open(new GroupsMemberProfile(s.tab, m.author.handle));
            av.setOnClickListener(prof); who.setOnClickListener(prof);
        }
        TextView more = ui.text(null, "⋯", 22, ui.cMuted);
        more.setPadding(ui.dp(12), 0, ui.dp(4), 0);
        more.setBackgroundResource(android.R.drawable.list_selector_background);
        more.setContentDescription(s.a.getString(R.string.so_more));
        more.setOnClickListener(v -> menu(m));
        head.addView(more, new LinearLayout.LayoutParams(-2, -2));
        c.addView(head);

        if (m.followersOnly()) ui.tag(c, s.a.getString(R.string.so_followers_only), ui.cMuted);
        if (m.notVisible()) ui.text(c, s.a.getString(R.string.so_moment_hidden), 13, ui.cDanger);
        if (m.placeName != null) {
            TextView place = ui.text(c, "📍 " + m.placeName, 13, ui.cAccent);
            place.setPadding(0, ui.dp(6), 0, 0);
            place.setOnClickListener(v -> SocialUi.openPlace(s.a, m.placeName));
        }
        if (!m.body.trim().isEmpty()) {
            TextView t = ui.userText(c, m.body, 15);
            t.setPadding(0, ui.dp(6), 0, ui.dp(2));
            if (!detail) expandable(c, t);
        }
        media(c, k);

        LinearLayout row = new LinearLayout(s.a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ui.dp(4), 0, 0);
        k.like = SocialUi.action(ui, row, "♥", m.likes, m.liked, m.liked ? R.string.so_rail_liked : R.string.so_rail_like, v -> setLiked(k, !k.m.liked));
        k.comments = SocialUi.action(ui, row, "💬", m.comments, false, R.string.so_rail_comments,
                v -> { if (onComments != null) onComments.run(); else s.open(new MomentDetail(s.tab, m.id, true)); });
        k.views = SocialUi.action(ui, row, "👁", m.views, false, R.string.so_rail_views, null);
        c.addView(row);
        if (!detail) c.setOnClickListener(v -> s.open(new MomentDetail(s.tab, m.id, false)));
        if (running) h.post(tick);
        return c;
    }

    /** Six lines, then "Show more" / "Show less". */
    private void expandable(LinearLayout c, TextView t) {
        t.setMaxLines(6);
        t.setEllipsize(TextUtils.TruncateAt.END);
        TextView toggle = ui.text(c, s.a.getString(R.string.so_show_more), 13, ui.cAccent);
        toggle.setVisibility(View.GONE);
        toggle.setPadding(0, 0, 0, ui.dp(4));
        t.post(() -> {
            android.text.Layout l = t.getLayout();
            boolean cut = l != null && (t.getLineCount() > 6 || (l.getLineCount() > 0 && l.getEllipsisCount(l.getLineCount() - 1) > 0));
            toggle.setVisibility(cut ? View.VISIBLE : View.GONE);
        });
        toggle.setOnClickListener(v -> {
            boolean open = t.getMaxLines() == 6;
            t.setMaxLines(open ? Integer.MAX_VALUE : 6);
            toggle.setText(open ? R.string.so_show_less : R.string.so_show_more);
        });
    }

    /** 1 large picture, 2–4 in 2 × 2, 5–9 in 3 × 3; or the video, muted inline. Double tap likes. */
    private void media(LinearLayout c, Card k) {
        SocialApi.Moment m = k.m;
        if (m.media.isEmpty()) return;
        TapLayout tap = new TapLayout(s.a);
        LinearLayout inner = ui.vertical();
        tap.addView(inner, new FrameLayout.LayoutParams(-1, -2));
        GroupsApi.Media v = m.video();
        if (v != null && v.playable()) {
            k.video = videoBox(inner, v);
        } else {
            GroupsMedia.grid(ui, inner, m.media, 0, null, GroupsMedia.momentColumns(m.media.size()));
        }
        tap.onDouble = (x, y) -> {
            SocialUi.heartBurst(tap, x, y);
            if (!k.m.liked) setLiked(k, true);
        };
        c.addView(tap, new LinearLayout.LayoutParams(-1, -2));
    }

    private FrameLayout videoBox(LinearLayout parent, GroupsApi.Media v) {
        FrameLayout f = new FrameLayout(s.a);
        f.setBackgroundColor(Color.BLACK);
        ImageView still = new ImageView(s.a);
        still.setScaleType(ImageView.ScaleType.CENTER_CROP);
        still.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (v.thumbUrl != null) Thumbs.load(still, v.key("thumb"), v.thumbUrl);
        f.addView(still, new FrameLayout.LayoutParams(-1, -1));
        TextView badge = new TextView(s.a);
        badge.setText(v.durationSec > 0 ? "🔇 " + android.text.format.DateUtils.formatElapsedTime(Math.round(v.durationSec)) : "🔇");
        badge.setTextColor(Color.WHITE); badge.setTextSize(11);
        badge.setBackgroundColor(0x99000000);
        badge.setPadding(ui.dp(6), ui.dp(2), ui.dp(6), ui.dp(2));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        blp.setMargins(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        f.addView(badge, blp);
        f.setClickable(true);
        f.setContentDescription(s.a.getString(R.string.cm_play));
        f.setOnClickListener(x -> GroupsMedia.play(ui, v, null));
        int w = s.a.getResources().getDisplayMetrics().widthPixels - ui.dp(52);
        int hgt = v.width > 0 && v.height > 0 ? (int) Math.min(w * 1.25f, (float) w * v.height / v.width) : w * 9 / 16;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(ui.dp(140), hgt));
        lp.topMargin = ui.dp(6); lp.bottomMargin = ui.dp(4);
        parent.addView(f, lp);
        f.setTag(v);
        return f;
    }

    // ---------------------------------------------------------------- likes, menu

    private void show(Card k) {
        SocialUi.set(ui, k.like, "♥", k.m.likes, k.m.liked, k.m.liked ? R.string.so_rail_liked : R.string.so_rail_like);
        SocialUi.set(ui, k.comments, "💬", k.m.comments, false, R.string.so_rail_comments);
        SocialUi.set(ui, k.views, "👁", k.m.views, false, R.string.so_rail_views);
    }

    /** The moment's comment count changed on its screen. */
    void commentsChanged(SocialApi.Moment m, int delta) {
        m.comments = Math.max(0, m.comments + delta);
        for (Card k : cards) if (k.m == m) show(k);
    }

    /** Optimistic, as on videos. */
    private void setLiked(Card k, boolean on) {
        SocialApi.Moment m = k.m;
        if (m.liked == on) return;
        boolean was = m.liked; int had = m.likes;
        m.liked = on; m.likes = Math.max(0, had + (on ? 1 : -1));
        show(k);
        s.run(() -> api.like(SocialApi.MOMENTS, m.id, on), l -> { m.liked = l.liked; m.likes = l.likes; show(k); },
                e -> { m.liked = was; m.likes = had; show(k); ui.toast(SocialUi.error(ui, e)); });
    }

    private void menu(SocialApi.Moment m) {
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        if (m.canEdit) { labels.add(s.a.getString(R.string.gr_edit)); acts.add(() -> s.open(new MomentCompose(s.tab, m))); }
        if (m.mine || m.canEdit) {
            labels.add(s.a.getString(R.string.gr_delete));
            acts.add(() -> ui.confirm(s.a.getString(R.string.so_delete_moment_q), R.string.gr_delete,
                    () -> s.run(() -> { api.deleteMoment(m.id); return Boolean.TRUE; }, x -> { s.tab.markStale(); if (onChanged != null) onChanged.run(); },
                            e -> ui.toast(SocialUi.error(ui, e)))));
        }
        if (!m.mine) {
            labels.add(s.a.getString(R.string.gr_report));
            acts.add(() -> GroupsReport.showSimple(ui, (reason, note, ok, fail) ->
                    s.run(() -> { api.reportMoment(m.id, reason, note); return Boolean.TRUE; }, x -> ok.run(), fail)));
        }
        if (labels.isEmpty()) return;
        new AlertDialog.Builder(s.a).setItems(labels.toArray(new String[0]), (d, w) -> acts.get(w).run()).show();
    }

    // ---------------------------------------------------------------- what is on screen

    /** The screen is on show: watch the cards. */
    void start() {
        if (running) return;
        running = true;
        h.removeCallbacks(tick);
        h.post(tick);
    }

    /** Covered or left: no ticks, no video, the visits start again. */
    void stop() {
        running = false;
        h.removeCallbacks(tick);
        long now = SystemClock.elapsedRealtime();
        for (Card k : cards) k.ping.update(false, now);
        stopVideo();
    }

    /** The screen closed, or reloads: forget the cards. */
    void release() {
        stop();
        cards.clear();
        if (player != null) { player.release(); player = null; }
    }

    void clear() { stopVideo(); cards.clear(); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long now = SystemClock.elapsedRealtime();
            Card best = null; float bestF = 0;
            for (Card k : cards) {
                float f = fraction(k.root);
                if (k.ping.update(f >= 0.5f, now) && !k.m.mine) sendView(k);
                if (k.video != null) {
                    float vf = fraction(k.video);
                    if (vf >= 0.7f && vf > bestF) { best = k; bestF = vf; }
                }
            }
            if (best != playing) { stopVideo(); if (best != null) playVideo(best); }
            h.postDelayed(this, 250);
        }
    };

    private float fraction(View v) {
        if (!v.isShown() || v.getHeight() <= 0 || !v.getGlobalVisibleRect(r)) return 0;
        return r.height() / (float) v.getHeight();
    }

    private void sendView(Card k) {
        SocialApi.Moment m = k.m;
        s.run(() -> api.view(SocialApi.MOMENTS, m.id), v -> { if (v.counted) { m.views = v.views; show(k); } }, e -> {});
    }

    @OptIn(markerClass = UnstableApi.class)
    private void playVideo(Card k) {
        GroupsApi.Media v = (GroupsApi.Media) k.video.getTag();
        if (v == null || v.url == null) return;
        if (player == null) {
            player = new ExoPlayer.Builder(s.a).build();
            player.setVolume(0f);
            player.setRepeatMode(Player.REPEAT_MODE_ONE);
        }
        PlayerView pv = new PlayerView(s.a);
        pv.setUseController(false);
        pv.setClickable(false); pv.setFocusable(false);
        pv.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
        pv.setShutterBackgroundColor(Color.TRANSPARENT);
        pv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        k.video.addView(pv, 1, new FrameLayout.LayoutParams(-1, -1));
        k.pv = pv;
        pv.setPlayer(player);
        player.setMediaItem(new MediaItem.Builder().setUri(v.url).setMimeType(MimeTypes.APPLICATION_M3U8).build());
        player.prepare();
        player.play();
        playing = k;
    }

    private void stopVideo() {
        if (playing != null && playing.pv != null) {
            playing.pv.setPlayer(null);
            playing.video.removeView(playing.pv);
            playing.pv = null;
        }
        playing = null;
        if (player != null) { player.stop(); player.clearMediaItems(); }
    }
}
