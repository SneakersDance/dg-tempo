package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Views for profile details and swipe photos (docs/social/discover.md), shared by the member profile,
 * the editor and Discover: the details line (age · 星座 · height · weight · MBTI · home city), tag
 * chips that wrap, "Active 3 hours ago", and a photo pager whose left / right half steps back and
 * forward, with indicator bars on top.
 */
final class ProfileUi {
    private ProfileUi() {}

    /** Whether this phone shows ft-in and lb (American English), else cm and kg. */
    static boolean imperial(Context c) {
        return ProfileFacts.imperial(Lang.tag(c), java.util.Locale.getDefault().getCountry());
    }

    static String height(Context c, int cm, boolean imperial) {
        if (!imperial) return Lang.str(c, R.string.pf_cm_n, cm);
        int[] fi = ProfileFacts.cmToFtIn(cm);
        return Lang.str(c, R.string.pf_ftin_n, fi[0], fi[1]);
    }

    static String weight(Context c, int kg, boolean imperial) {
        return imperial ? Lang.str(c, R.string.pf_lb_n, ProfileFacts.kgToLb(kg)) : Lang.str(c, R.string.pf_kg_n, kg);
    }

    /** "29 · ♌ Leo · 180 cm · 75 kg · ENTJ · 📍 Hong Kong"; "" when nothing is set. */
    static String line(Context c, ProfileApi.Details d, boolean withCity) {
        List<String> parts = new ArrayList<>();
        boolean imp = imperial(c);
        if (d.age != null) parts.add(Lang.str(c, R.string.pf_age_n, d.age));
        int z = ProfileFacts.zodiacRes(d.zodiac);
        if (z != 0) parts.add(ProfileFacts.zodiacSymbol(d.zodiac) + " " + c.getString(z));
        if (d.heightCm != null) parts.add(height(c, d.heightCm, imp));
        if (d.weightKg != null) parts.add(weight(c, d.weightKg, imp));
        if (d.mbti != null) parts.add(d.mbti);
        if (withCity && d.homeCity != null) parts.add("📍 " + d.homeCity);
        return android.text.TextUtils.join(" · ", parts);
    }

    /** "Active 3 hours ago" (or "Active now"), or null when hidden / unknown. */
    static String active(Context c, String iso) {
        long at = WatchActivity.parseTime(iso);
        if (at <= 0) return null;
        long now = System.currentTimeMillis();
        if (now - at < 5 * 60_000L) return c.getString(R.string.pf_active_now);
        CharSequence ago = android.text.format.DateUtils.getRelativeTimeSpanString(at, now, android.text.format.DateUtils.MINUTE_IN_MILLIS);
        return Lang.str(c, R.string.pf_active_ago, ago.toString());
    }

    /** All the details on a profile or card: the line, professions and interests as chips, last active. */
    static void details(GroupsUi ui, ViewGroup parent, ProfileApi.Details d) {
        String l = line(ui.a, d, true);
        if (!l.isEmpty()) ui.text(parent, l, 14, ui.cText).setPadding(0, ui.dp(6), 0, ui.dp(2));
        if (!d.professions.isEmpty()) chips(ui, parent, d.professions, ui.cAccent, null);
        if (!d.interests.isEmpty()) chips(ui, parent, d.interests, ui.cMuted, null);
        String act = active(ui.a, d.lastActiveAt);
        if (act != null) ui.muted(parent, act).setPadding(0, ui.dp(4), 0, 0);
    }

    interface OnTag { void tapped(String tag); }

    /** Tags as small rounded chips that wrap onto more lines; with `remove` each has an ✕. */
    static Flow chips(GroupsUi ui, ViewGroup parent, List<String> tags, int color, OnTag remove) {
        Flow f = new Flow(ui.a, ui.dp(6));
        for (String t : tags) f.addView(chip(ui, remove == null ? t : t + "  ✕", color, remove == null ? null : v -> remove.tapped(t)));
        if (parent != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = ui.dp(6);
            parent.addView(f, lp);
        }
        return f;
    }

    static TextView chip(GroupsUi ui, CharSequence s, int color, View.OnClickListener l) {
        TextView t = new TextView(ui.a);
        t.setText(s); t.setTextSize(13); t.setTextColor(color);
        t.setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ui.dp(14)); bg.setStroke(ui.dp(1), color);
        t.setBackground(bg);
        if (l != null) { t.setOnClickListener(l); t.setClickable(true); }
        return t;
    }

    /** A row that wraps its children like words. */
    static final class Flow extends ViewGroup {
        private final int gap;
        Flow(Context c, int gap) { super(c); this.gap = gap; }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int max = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
            if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) max = Integer.MAX_VALUE / 2;
            int x = 0, y = 0, rowH = 0, widest = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                if (ch.getVisibility() == GONE) continue;
                ch.measure(MeasureSpec.makeMeasureSpec(Math.max(0, max), MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED);
                int w = ch.getMeasuredWidth(), h = ch.getMeasuredHeight();
                if (x > 0 && x + w > max) { y += rowH + gap; x = 0; rowH = 0; }
                x += w + gap;
                rowH = Math.max(rowH, h);
                widest = Math.max(widest, x - gap);
            }
            int width = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec) : widest + getPaddingLeft() + getPaddingRight();
            setMeasuredDimension(width, y + rowH + getPaddingTop() + getPaddingBottom());
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int max = r - l - getPaddingLeft() - getPaddingRight();
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int x = 0, y = getPaddingTop(), rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                if (ch.getVisibility() == GONE) continue;
                int w = ch.getMeasuredWidth(), h = ch.getMeasuredHeight();
                if (x > 0 && x + w > max) { y += rowH + gap; x = 0; rowH = 0; }
                int left = rtl ? r - l - getPaddingRight() - x - w : getPaddingLeft() + x;
                ch.layout(left, y, left + w, y + h);
                x += w + gap;
                rowH = Math.max(rowH, h);
            }
        }
    }

    // ---------------------------------------------------------------- the photo pager

    /**
     * Photos one at a time, cropped to fill; a tap on the left half goes back, on the right half
     * forward; thin bars on top say which one is shown. The caller sizes it (9:16 on a profile,
     * the whole card in Discover).
     */
    static final class Pager extends FrameLayout {
        private final GroupsUi ui;
        private final ImageView image;
        private final LinearLayout bars;
        private List<ProfileApi.Photo> photos = new ArrayList<>();
        int at = 0;

        Pager(GroupsUi ui) {
            super(ui.a);
            this.ui = ui;
            setBackgroundColor(0xFF111111);
            image = new ImageView(ui.a);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(image, new LayoutParams(-1, -1));
            bars = new LinearLayout(ui.a);
            bars.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), 0);
            addView(bars, new LayoutParams(-1, -2, Gravity.TOP));
            setClipToOutline(true);
        }

        void set(List<ProfileApi.Photo> ps) {
            photos = ps == null ? new ArrayList<>() : ps;
            at = Math.min(at, Math.max(0, photos.size() - 1));
            bars.removeAllViews();
            if (photos.size() > 1) for (int i = 0; i < photos.size(); i++) {
                View b = new View(ui.a);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(3), 1);
                if (i > 0) lp.setMarginStart(ui.dp(4));
                bars.addView(b, lp);
            }
            show();
        }

        /** A tap at x (in this view): one back or forward. */
        void tap(float x) {
            if (photos.size() < 2) return;
            float fromStart = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getWidth() - x : x;
            int next = ProfileFacts.step(fromStart, getWidth(), at, photos.size());
            if (next != at) { at = next; show(); }
        }

        private void show() {
            for (int i = 0; i < bars.getChildCount(); i++) {
                GradientDrawable d = new GradientDrawable();
                d.setCornerRadius(ui.dp(2));
                d.setColor(i == at ? Color.WHITE : 0x66FFFFFF);
                bars.getChildAt(i).setBackground(d);
            }
            if (photos.isEmpty()) { image.setImageDrawable(null); image.setTag(null); return; }
            ProfileApi.Photo p = photos.get(at);
            int px = 960;                                 // a 1920 px photo decodes at half size: 2 MB, so a few fit the cache
            Thumbs.loadBig(image, p.key(), p.url, px);
            image.setContentDescription(Lang.str(ui.a, R.string.pf_photo_n, at + 1, photos.size()));
            if (at + 1 < photos.size()) {                 // the next one, so stepping doesn't wait
                ProfileApi.Photo n = photos.get(at + 1);
                Thumbs.loadBig(new ImageView(ui.a), n.key(), n.url, px);
            }
        }
    }

    /** A 9:16 pager on a profile: as wide as fits, no taller than 62% of the screen, centred. */
    static Pager profilePager(GroupsUi ui, ViewGroup parent, List<ProfileApi.Photo> photos) {
        Activity a = ui.a;
        Pager p = new Pager(ui);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(ui.dp(14));
        shape.setColor(0xFF111111);
        p.setBackground(shape);
        int screenW = a.getResources().getDisplayMetrics().widthPixels - ui.dp(24);
        int h = Math.min(Math.round(screenW * 16f / 9f), Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.62f));
        int w = Math.round(h * 9f / 16f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = ui.dp(10);
        parent.addView(p, lp);
        p.set(photos);
        p.setOnTouchListener(new View.OnTouchListener() {
            float x0, y0;
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { x0 = e.getX(); y0 = e.getY(); return true; }
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP
                        && Math.abs(e.getX() - x0) < ui.dp(12) && Math.abs(e.getY() - y0) < ui.dp(12)) { p.tap(e.getX()); v.performClick(); }
                return true;
            }
        });
        return p;
    }

    /** White text with a shadow, for over a photo. */
    static TextView onPhoto(GroupsUi ui, ViewGroup parent, CharSequence s, int sp, boolean bold) {
        TextView t = new TextView(ui.a);
        t.setText(s); t.setTextSize(sp); t.setTextColor(Color.WHITE);
        t.setShadowLayer(6, 0, 1, 0xCC000000);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        if (parent != null) parent.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }
}
