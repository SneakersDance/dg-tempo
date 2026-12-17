package com.sneakersdance.dgtempo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Header chip of one connected box: its tag, the level being sent, and its last 3 s of output. Tap opens its dials. */
public final class DeviceChipView extends View {
    private BleDevice d;
    private int pos, color;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp = getResources().getDisplayMetrics().density;

    public DeviceChipView(Context c) {
        super(c);
        setClickable(true); setFocusable(true);
        p.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD));
    }

    public void set(BleDevice d, int histPos, int color) { this.d = d; this.pos = histPos; this.color = color; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        if (d == null) return;
        int w = getWidth(), h = getHeight();
        boolean on = d.cfg.enabled;
        p.setColor(0xFF12151E);
        c.drawRoundRect(0, 0, w, h, 8 * dp, 8 * dp, p);
        float y0 = h - 4 * dp, hh = h - 24 * dp, x0 = 8 * dp, bw = (w - 16 * dp) / BleDevice.HIST_SLOTS;
        p.setColor(0xFF1C2231);
        c.drawRect(x0, y0 - dp, w - 8 * dp, y0, p);
        p.setColor(on ? color : 0xFF5A6577);
        for (int i = 0; i < BleDevice.HIST_SLOTS; i++) {
            float v = d.hist[(pos + i) % BleDevice.HIST_SLOTS];
            if (v > 0) c.drawRect(x0 + i * bw, y0 - v * hh, x0 + (i + 1) * bw, y0, p);
        }
        p.setTextSize(13 * dp);
        c.drawText(d.cfg.tag(), x0, 15 * dp, p);
        String lv = !on ? "off" : d.cfg.second && !d.cfg.link ? Math.max(0, d.strength) + "/" + Math.max(0, d.strengthB) : String.valueOf(Math.max(0, d.strength));
        p.setColor(on ? 0xFFE8EEF8 : 0xFF8B97AB);
        c.drawText(lv, w - 8 * dp - p.measureText(lv), 15 * dp, p);
    }
}
