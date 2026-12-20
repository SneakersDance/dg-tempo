package com.sneakersdance.dgtempo;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * A small red count drawn over a bottom-bar item (the Messages tab's unread + requests), in the
 * item's overlay so the bar's layout never moves. Nothing is drawn for 0.
 */
final class CountBadge extends Drawable {
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private String text = "";

    private CountBadge(View host, int color, int textColor) {
        density = host.getResources().getDisplayMetrics().density;
        bg.setColor(color);
        fg.setColor(textColor);
        fg.setTextSize(10 * host.getResources().getDisplayMetrics().scaledDensity);
        fg.setTypeface(Typeface.DEFAULT_BOLD);
        fg.setTextAlign(Paint.Align.CENTER);
    }

    /** Adds a badge to `host`, placed just right of the top of its centred icon. */
    static CountBadge on(View host, int color, int textColor) {
        CountBadge b = new CountBadge(host, color, textColor);
        host.getOverlay().add(b);
        host.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> b.place(v));
        b.place(host);
        return b;
    }

    void set(int n) {
        text = n <= 0 ? "" : n > 99 ? "99+" : String.valueOf(n);
        place(null);
        invalidateSelf();
    }

    private View host;

    private void place(View v) {
        if (v != null) host = v;
        if (host == null) return;
        float h = 16 * density, w = Math.max(h, fg.measureText(text) + 8 * density);
        int cx = host.getWidth() / 2, top = Math.round(6 * density);
        int left = Math.round(cx + 4 * density);
        setBounds(left, top, Math.round(left + w), Math.round(top + h));
        host.invalidate();
    }

    @Override public void draw(Canvas c) {
        if (text.isEmpty()) return;
        RectF r = new RectF(getBounds());
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, bg);
        Paint.FontMetrics fm = fg.getFontMetrics();
        c.drawText(text, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2, fg);
    }

    @Override public void setAlpha(int a) { bg.setAlpha(a); fg.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { fg.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
