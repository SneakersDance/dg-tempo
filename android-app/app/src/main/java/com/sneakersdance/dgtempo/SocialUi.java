package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

/**
 * Pieces the social features share (website docs/social): the error text for the new codes, the
 * heart burst of a double tap, avatars, the "pick a handle first" question, and opening a place name
 * in Google Maps.
 */
final class SocialUi {
    private SocialUi() {}

    static final int RED = 0xFFFF3B5C;

    /** The new codes first (api.md), then the usual mapping. */
    static String error(GroupsUi ui, Account.ApiError e) {
        switch (e.code) {
            case "COMMENTS_OFF": return ui.a.getString(R.string.so_comments_off);
            case "RESTRICTED": return ui.a.getString(R.string.gr_err_read_only);
            case "MOMENTS_CLOSED": return ui.a.getString(R.string.so_err_moments_closed);
            case "NEARBY_CLOSED": return ui.a.getString(R.string.so_err_nearby_closed);
            case "SHARING_OFF": return ui.a.getString(R.string.so_err_sharing_off);
            case "HANDLE_REQUIRED": return ui.a.getString(R.string.so_handle_needed);
            case "NOT_FOUND": return ui.a.getString(R.string.gr_err_not_found);
            case "INVALID":
                if ("place".equals(e.detail("field")) || "name".equals(e.detail("field"))) return ui.a.getString(R.string.so_err_place);
                if ("body".equals(e.detail("field"))) return ui.a.getString(R.string.so_err_moment_body);
                return ui.error(e);
            default: return ui.error(e);
        }
    }

    /** HANDLE_REQUIRED: Nearby and profiles need a handle; the Account screen picks one. */
    static void askForHandle(Activity a) {
        new AlertDialog.Builder(a).setMessage(R.string.so_handle_needed)
                .setPositiveButton(R.string.so_pick_handle, (d, w) -> MainActivity.openAccount(a))
                .setNegativeButton(R.string.up_cancel, null).show();
    }

    /** A red heart that grows and fades where the finger was (x, y in `over`'s coordinates). */
    static void heartBurst(FrameLayout over, float x, float y) {
        Activity a = (Activity) over.getContext();
        float d = a.getResources().getDisplayMetrics().density;
        TextView h = new TextView(a);
        h.setText("♥");
        h.setTextColor(RED);
        h.setTextSize(84);
        h.setShadowLayer(12, 0, 0, 0x66000000);
        h.setIncludeFontPadding(false);
        h.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = Math.round(110 * d);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        h.setGravity(Gravity.CENTER);
        over.addView(h, lp);
        h.setX(x - size / 2f); h.setY(y - size / 2f);
        h.setScaleX(0.4f); h.setScaleY(0.4f);
        h.setRotation((float) (Math.random() * 30 - 15));
        h.animate().scaleX(1.2f).scaleY(1.2f).setDuration(160).setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> h.animate().alpha(0f).translationYBy(-60 * d).scaleX(1.5f).scaleY(1.5f).setDuration(420)
                        .withEndAction(() -> over.removeView(h)).start())
                .start();
    }

    /** A member's picture in a circle, or their initial. */
    static View avatar(GroupsUi ui, GroupsApi.Profile p, int sizeDp) {
        Activity a = ui.a;
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(ContextCompat.getColor(a, R.color.panel));
        circle.setStroke(ui.dp(1), ui.cDim);
        View v;
        if (p != null && p.avatarUrl != null) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(circle);
            iv.setClipToOutline(true);
            Thumbs.load(iv, "avatar:" + p.id + ":" + p.avatarUrl.hashCode(), p.avatarUrl);
            v = iv;
        } else {
            TextView t = new TextView(a);
            String n = p == null || p.name == null || p.name.trim().isEmpty() ? "?" : p.name.trim().substring(0, p.name.trim().offsetByCodePoints(0, 1));
            t.setText(n.toUpperCase(java.util.Locale.getDefault()));
            t.setTextColor(ui.cText); t.setTextSize(sizeDp / 3f); t.setTypeface(null, Typeface.BOLD);
            t.setGravity(Gravity.CENTER);
            t.setBackground(circle);
            v = t;
        }
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp)));
        return v;
    }

    /** "📍 Mong Kok, Hong Kong": Google Maps searching for the name (never coordinates; the app has none). */
    static void openPlace(Activity a, String name) {
        if (name == null || name.trim().isEmpty()) return;
        android.net.Uri u = android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=" + SocialApi.enc(name.trim()));
        try { a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, u)); }
        catch (android.content.ActivityNotFoundException e) { android.widget.Toast.makeText(a, name, android.widget.Toast.LENGTH_SHORT).show(); }
    }

    /** One action of a card's row: "♥ 12" (red when on). */
    static TextView action(GroupsUi ui, ViewGroup row, String icon, int count, boolean on, int descRes, View.OnClickListener l) {
        TextView t = new TextView(ui.a);
        t.setTextSize(14);
        t.setPadding(ui.dp(4), ui.dp(8), ui.dp(16), ui.dp(8));
        t.setBackgroundResource(android.R.drawable.list_selector_background);
        set(ui, t, icon, count, on, descRes);
        t.setOnClickListener(l);
        if (l == null) { t.setClickable(false); t.setBackground(null); }
        row.addView(t);
        return t;
    }

    /**
     * ♥ as two taps: the heart likes or unlikes, the count beside it opens who liked it. Returns
     * {heart, count}; setHeart redraws them.
     */
    static TextView[] heart(GroupsUi ui, ViewGroup row, int count, boolean on, View.OnClickListener toggle, View.OnClickListener likers) {
        TextView h = new TextView(ui.a), n = new TextView(ui.a);
        h.setTextSize(14); n.setTextSize(14);
        h.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8));
        n.setPadding(ui.dp(4), ui.dp(8), ui.dp(16), ui.dp(8));
        h.setBackgroundResource(android.R.drawable.list_selector_background);
        n.setBackgroundResource(android.R.drawable.list_selector_background);
        h.setOnClickListener(toggle); n.setOnClickListener(likers);
        row.addView(h); row.addView(n);
        TextView[] t = {h, n};
        setHeart(ui, t, count, on);
        return t;
    }

    static void setHeart(GroupsUi ui, TextView[] t, int count, boolean on) {
        t[0].setText("♥");
        t[0].setTextColor(on ? RED : ui.cMuted);
        t[0].setContentDescription(ui.s(on ? R.string.so_rail_liked : R.string.so_rail_like, Counts.brief(count)));
        t[1].setText(Counts.brief(count));
        t[1].setTextColor(on ? RED : ui.cMuted);
        t[1].setContentDescription(ui.a.getString(R.string.so_see_likers));
    }

    static void set(GroupsUi ui, TextView t, String icon, int count, boolean on, int descRes) {
        t.setText(icon + " " + Counts.brief(count));
        t.setTextColor(on ? RED : ui.cMuted);
        if (descRes != 0) t.setContentDescription(ui.s(descRes, Counts.brief(count)));
    }

    /** White on a video. */
    static final int ON_VIDEO = Color.WHITE;
}
