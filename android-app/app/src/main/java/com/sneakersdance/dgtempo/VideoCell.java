package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import org.json.JSONObject;

/**
 * One shared video as the app shows it in a list: the still (3:4) with its duration, status badge
 * and category, the title, and "@uploader · 2 hours ago"; a tap opens WatchActivity. `grid` is the
 * Videos tab's cell; `row` is the same pieces side by side, for the Following feed.
 */
final class VideoCell {
    final LinearLayout view;
    private final Activity a;
    private final ImageView thumb;
    private final TextView dur, badge, cat, title, meta, counts;
    private final int cText, cMuted;
    /** The VideoCache list this cell is drawn in (Watch then swipes through it), or null. */
    String listKey;

    private VideoCell(Activity a, boolean row, int thumbW) {
        this.a = a;
        cText = ContextCompat.getColor(a, R.color.text); cMuted = ContextCompat.getColor(a, R.color.muted);
        view = new LinearLayout(a);
        view.setOrientation(row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        view.setBackgroundResource(android.R.drawable.list_selector_background);
        FrameLayout box = new FrameLayout(a);
        box.setBackgroundResource(R.drawable.bg_card);
        box.setClipToOutline(true);
        thumb = new ImageView(a);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(thumb, new FrameLayout.LayoutParams(-1, -1));
        dur = tag(Gravity.BOTTOM | Gravity.END);
        dur.setTypeface(Typeface.MONOSPACE);
        box.addView(dur, dur.getLayoutParams());
        badge = tag(Gravity.TOP | Gravity.START);
        box.addView(badge, badge.getLayoutParams());
        counts = tag(Gravity.TOP | Gravity.END);
        box.addView(counts, counts.getLayoutParams());
        title = new TextView(a);
        title.setTextColor(cText); title.setTextSize(row ? 15 : 14); title.setMaxLines(2); title.setEllipsize(TextUtils.TruncateAt.END);
        meta = new TextView(a);
        meta.setTextColor(cMuted); meta.setTextSize(12); meta.setMaxLines(1); meta.setEllipsize(TextUtils.TruncateAt.END);
        if (row) {
            // too narrow for two tags on the still: the category goes under the title
            cat = new TextView(a);
            cat.setTextColor(cMuted); cat.setTextSize(12);
            view.addView(box, new LinearLayout.LayoutParams(thumbW, Math.round(thumbW * 4f / 3f)));
            LinearLayout text = new LinearLayout(a);
            text.setOrientation(LinearLayout.VERTICAL);
            text.setPadding(dp(12), dp(2), 0, 0);
            text.addView(title); text.addView(meta); text.addView(cat);
            view.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            cat = tag(Gravity.BOTTOM | Gravity.START);
            box.addView(cat, cat.getLayoutParams());
            view.addView(box, new LinearLayout.LayoutParams(-1, Math.round(thumbW * 4f / 3f)));
            title.setPadding(0, dp(6), 0, 0);
            view.addView(title);
            view.addView(meta);
        }
    }

    /** The Videos tab's grid cell, `width` px wide. */
    static VideoCell grid(Activity a, int width) {
        VideoCell c = new VideoCell(a, false, width);
        c.view.setPadding(c.dp(4), c.dp(4), c.dp(4), c.dp(8));
        return c;
    }

    /** A full-width row (still on the start side), for lists of mixed things. */
    static VideoCell row(Activity a) {
        VideoCell c = new VideoCell(a, true, Math.round(96 * a.getResources().getDisplayMetrics().density));
        c.view.setPadding(c.dp(10), c.dp(10), c.dp(10), c.dp(10));
        return c;
    }

    private int dp(int v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    private TextView tag(int gravity) {
        TextView t = new TextView(a);
        t.setTextColor(cText); t.setTextSize(11);
        t.setBackgroundColor(0xCC0A0C12);
        t.setPadding(dp(6), dp(2), dp(6), dp(2));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, gravity);
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        t.setLayoutParams(lp);
        return t;
    }

    void bind(JSONObject v) {
        String id = v.optString("id");
        Thumbs.loadKept(thumb, thumbKey(v), v.isNull("thumbnailUrl") ? null : v.optString("thumbnailUrl"));
        int sec = v.isNull("durationSec") ? -1 : (int) Math.round(v.optDouble("durationSec"));
        dur.setText(sec < 0 ? "" : DateUtils.formatElapsedTime(sec));
        dur.setVisibility(sec < 0 ? View.GONE : View.VISIBLE);
        String b = badge(v);
        badge.setText(b);
        badge.setVisibility(b == null ? View.GONE : View.VISIBLE);
        String n = countsLine(v);
        counts.setText(n);
        counts.setVisibility(n == null ? View.GONE : View.VISIBLE);
        String c = a.getString(VideosTab.categoryName(v));
        cat.setText(c);
        title.setText(v.optString("title"));
        JSONObject up = v.optJSONObject("uploader");
        String who = up == null ? "" : up.isNull("handle") ? up.optString("name") : "@" + up.optString("handle");
        long at = WatchActivity.parseTime(v.optString("createdAt"));
        meta.setText(at <= 0 ? who : who + " · " + DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));
        view.setContentDescription(v.optString("title") + ", " + c + ", " + who);
        view.setOnClickListener(x -> WatchActivity.open(a, v, listKey));
    }

    /** "♥ 12  👁 1.2K" on the still, or null when the server sent no counts. */
    static String countsLine(JSONObject v) {
        if (!SocialApi.Engagement.present(v)) return null;
        SocialApi.Engagement e = SocialApi.Engagement.of(v);
        return "♥ " + Counts.brief(e.likes) + "  👁 " + Counts.brief(e.views);
    }

    /**
     * The still's cache key: the video id once it is ready. Before that the still may be a
     * placeholder, so it is kept under its own key and the real one is fetched when the video is ready.
     */
    static String thumbKey(JSONObject v) {
        String id = v.optString("id"), status = v.optString("status", "ready");
        return "ready".equals(status) || status.isEmpty() ? id : id + "-" + status;
    }

    /** Status shown on your own videos: processing, hidden, private… */
    private String badge(JSONObject v) {
        if (!v.optBoolean("mine")) return null;
        String status = v.optString("status"), mod = v.optString("moderation", "");
        if ("hidden".equals(mod)) return a.getString(R.string.vid_badge_hidden);
        if ("under_review".equals(mod)) return a.getString(R.string.vid_badge_review);
        if ("uploading".equals(status)) return a.getString(R.string.vid_badge_uploading);
        if ("processing".equals(status)) return a.getString(R.string.vid_badge_processing);
        if ("error".equals(status)) return a.getString(R.string.vid_badge_error);
        if ("private".equals(v.optString("visibility"))) return a.getString(R.string.vid_badge_private);
        return null;
    }
}
