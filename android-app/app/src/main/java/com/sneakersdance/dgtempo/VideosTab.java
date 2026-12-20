package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
 */
final class VideosTab implements UploadService.Listener {
    static final String FEED = "feed", SAVED = "saved", MINE = "mine";

    private final Activity a;
    private final Account acct;
    private final LinearLayout signedOut, signedIn;
    private final TextView notice, uploadNote, empty;
    private final Button[] lists = new Button[3];
    private final Button[] chips = new Button[3];
    private final LinearLayout chipRow;
    private static final String[] CATS = {null, TempoCategory.CHALK_CAGE, TempoCategory.VIDEO};
    private String category = null;                    // feed filter; null: all
    private final RecyclerView rv;
    private final Adapter adapter = new Adapter();
    private String list = FEED, cursor = null;
    private boolean loading = false, more = true;
    private int generation = 0;                        // drops answers for a list that is no longer shown
    private final int cText, cMuted, cAccent, cBg;

    VideosTab(Activity a, FrameLayout host) {
        this.a = a;
        acct = new Account(a);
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
        int[] catNames = {R.string.vid_cat_all, R.string.cat_chalk_cage, R.string.vid_cat_videos};
        for (int i = 0; i < 3; i++) {
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setText(catNames[i]); b.setTextSize(13); b.setAllCaps(false);
            b.setMinWidth(0); b.setMinimumWidth(0);
            b.setPadding(dp(12), 0, dp(12), 0);
            final String c = CATS[i];
            b.setOnClickListener(v -> { if (!java.util.Objects.equals(category, c)) { category = c; showChips(); load(true); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
            if (i > 0) lp.setMarginStart(dp(6));
            chipRow.addView(b, lp);
            chips[i] = b;
        }
        signedIn.addView(chipRow);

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
        GridLayoutManager gl = new GridLayoutManager(a, 2);
        rv.setLayoutManager(gl);
        rv.setAdapter(adapter);
        rv.setClipToPadding(false);
        rv.setPadding(0, dp(4), 0, dp(12));
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView r, int dx, int dy) {
                if (more && !loading && gl.findLastVisibleItemPosition() >= adapter.items.size() - 4) load(false);
            }
        });
        signedIn.addView(rv, new LinearLayout.LayoutParams(-1, 0, 1));

        signedOut = new LinearLayout(a);
        signedOut.setOrientation(LinearLayout.VERTICAL);
        signedOut.setPadding(0, dp(16), 0, 0);
        TextView why = new TextView(a);
        why.setText(R.string.vid_signed_out); why.setTextColor(cText); why.setTextSize(14);
        signedOut.addView(why);
        Button login = new Button(a, null, 0, R.style.BtnAccent);
        login.setText(R.string.me_login);
        login.setOnClickListener(v -> a.startActivity(new Intent(a, AccountActivity.class)));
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

    /** Called when the tab becomes visible (and on return to the app). */
    void onShow() {
        boolean in = acct.signedIn();
        signedIn.setVisibility(in ? View.VISIBLE : View.GONE);
        signedOut.setVisibility(in ? View.GONE : View.VISIBLE);
        UploadService.listen(this);
        onUploadsChanged();
        if (in) show(list);
    }

    void onHide() { UploadService.unlisten(this); }

    /** Picks the list the tab opens with next (Me → My videos / Saved). */
    void preselect(String which) { list = which; }

    /** Opens one list ("feed", "saved", "mine"), from the buttons or from the Me tab. */
    void show(String which) {
        list = which;
        String[] keys = {FEED, SAVED, MINE};
        for (int i = 0; i < 3; i++) {
            boolean on = keys[i].equals(which);
            lists[i].setBackgroundResource(on ? R.drawable.bg_btn_accent : R.drawable.bg_btn_ghost);
            lists[i].setTextColor(on ? cBg : cText);
            lists[i].setSelected(on);
        }
        showChips();
        if (acct.signedIn()) load(true);
    }

    private void showChips() {
        chipRow.setVisibility(FEED.equals(list) ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 3; i++) {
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

    private void load(boolean fresh) {
        if (fresh) { generation++; cursor = null; more = true; adapter.items.clear(); adapter.notifyDataSetChanged(); notice.setVisibility(View.GONE); }
        if (loading && !fresh || !more) return;
        loading = true;
        final int gen = generation;
        final String which = list, from = cursor, cat = FEED.equals(list) ? category : null;
        empty.setVisibility(View.GONE);
        new Thread(() -> {
            try {
                JSONObject r = acct.videos(which, cat, from);
                a.runOnUiThread(() -> { if (gen == generation) loaded(r); });
            } catch (Account.ApiError e) {
                String msg = AccountActivity.errorText(a, e);
                a.runOnUiThread(() -> {
                    if (gen != generation) return;
                    loading = false;
                    if (!acct.signedIn()) { onShow(); return; }
                    if (adapter.items.isEmpty()) { empty.setText(msg); empty.setVisibility(View.VISIBLE); }
                });
            }
        }, "videos").start();
    }

    private void loaded(JSONObject r) {
        loading = false;
        JSONArray items = r.optJSONArray("items");
        int start = adapter.items.size();
        if (items != null) for (int i = 0; i < items.length(); i++) adapter.items.add(items.optJSONObject(i));
        adapter.notifyItemRangeInserted(start, adapter.items.size() - start);
        cursor = r.isNull("nextCursor") ? null : r.optString("nextCursor", null);
        more = cursor != null;

        JSONObject unlocked = r.optJSONObject("unlocked");
        if (unlocked != null) {
            notice.setText(Lang.str(a, R.string.vid_unlocked, unlocked.optString("title")));
            String slug = unlocked.optString("slug");
            notice.setOnClickListener(v -> WatchActivity.openSite(a, "/watch/" + slug));
            notice.setVisibility(View.VISIBLE);
        } else if (FEED.equals(list) && r.has("qualifies") && !r.optBoolean("qualifies")) {
            notice.setText(R.string.vid_share_to_see);
            notice.setOnClickListener(null);
            notice.setVisibility(View.VISIBLE);
        }
        if (adapter.items.isEmpty()) {
            empty.setText(FEED.equals(list) && category != null ? R.string.vid_empty_cat
                    : FEED.equals(list) ? R.string.vid_empty_feed : SAVED.equals(list) ? R.string.vid_empty_saved : R.string.vid_empty_mine);
            empty.setVisibility(View.VISIBLE);
        }
    }

    // ---------------------------------------------------------------- grid

    private final class Holder extends RecyclerView.ViewHolder {
        final ImageView thumb; final TextView dur, badge, cat, title, meta;
        Holder(LinearLayout v, ImageView thumb, TextView dur, TextView badge, TextView cat, TextView title, TextView meta) {
            super(v); this.thumb = thumb; this.dur = dur; this.badge = badge; this.cat = cat; this.title = title; this.meta = meta;
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        final List<JSONObject> items = new ArrayList<>();

        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            LinearLayout cell = new LinearLayout(a);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setPadding(dp(4), dp(4), dp(4), dp(8));
            cell.setBackgroundResource(android.R.drawable.list_selector_background);
            FrameLayout box = new FrameLayout(a);
            box.setBackgroundResource(R.drawable.bg_card);
            box.setClipToOutline(true);
            ImageView img = new ImageView(a);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            box.addView(img, new FrameLayout.LayoutParams(-1, -1));
            TextView dur = tag(Gravity.BOTTOM | Gravity.END);
            dur.setTypeface(Typeface.MONOSPACE);
            box.addView(dur, dur.getLayoutParams());
            TextView badge = tag(Gravity.TOP | Gravity.START);
            box.addView(badge, badge.getLayoutParams());
            TextView cat = tag(Gravity.BOTTOM | Gravity.START);
            box.addView(cat, cat.getLayoutParams());
            int w = (parent.getWidth() > 0 ? parent.getWidth() : a.getResources().getDisplayMetrics().widthPixels - dp(24)) / 2 - dp(8);
            cell.addView(box, new LinearLayout.LayoutParams(-1, Math.round(w * 4f / 3f)));
            TextView title = new TextView(a);
            title.setTextColor(cText); title.setTextSize(14); title.setMaxLines(2); title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(0, dp(6), 0, 0);
            cell.addView(title);
            TextView meta = new TextView(a);
            meta.setTextColor(cMuted); meta.setTextSize(12); meta.setMaxLines(1); meta.setEllipsize(TextUtils.TruncateAt.END);
            cell.addView(meta);
            cell.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new Holder(cell, img, dur, badge, cat, title, meta);
        }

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

        @Override public void onBindViewHolder(@NonNull Holder h, int pos) {
            JSONObject v = items.get(pos);
            String id = v.optString("id");
            Thumbs.load(h.thumb, id, v.isNull("thumbnailUrl") ? null : v.optString("thumbnailUrl"));
            int sec = v.isNull("durationSec") ? -1 : (int) Math.round(v.optDouble("durationSec"));
            h.dur.setText(sec < 0 ? "" : DateUtils.formatElapsedTime(sec));
            h.dur.setVisibility(sec < 0 ? View.GONE : View.VISIBLE);
            String badge = badge(v);
            h.badge.setText(badge);
            h.badge.setVisibility(badge == null ? View.GONE : View.VISIBLE);
            String cat = a.getString(categoryName(v));
            h.cat.setText(cat);
            h.title.setText(v.optString("title"));
            JSONObject up = v.optJSONObject("uploader");
            String who = up == null ? "" : up.isNull("handle") ? up.optString("name") : "@" + up.optString("handle");
            long at = WatchActivity.parseTime(v.optString("createdAt"));
            h.meta.setText(at <= 0 ? who : who + " · " + DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));
            h.itemView.setContentDescription(v.optString("title") + ", " + cat + ", " + who);
            h.itemView.setOnClickListener(x -> a.startActivity(new Intent(a, WatchActivity.class).putExtra("video", v.toString())));
        }

        @Override public int getItemCount() { return items.size(); }
    }

    /** "Chalk Cage" or "Video", for the label on a video (a server without categories: Video). */
    static int categoryName(JSONObject v) {
        return TempoCategory.CHALK_CAGE.equals(TempoCategory.of(v)) ? R.string.cat_chalk_cage : R.string.cat_video;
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
