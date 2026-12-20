package com.sneakersdance.dgtempo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Draws the cage box over the camera preview and lets the user drag a new one (when unlocked).
 * Coordinates are normalised to the camera picture, which is what the detector measures. The preview fits it inside the
 * view with bars beside it (FIT_CENTER), so everything tied to the picture goes through area().
 */
public final class CageOverlayView extends View {
    public interface Listener { void onBox(RectF normalized); }
    public RectF box = new RectF(0.2f, 0.1f, 0.8f, 0.9f);
    public float aspect = 0;                              // width / height of the upright camera picture, 0 = not known yet
    public boolean locked = false;
    public int state = CageLogic.IDLE;
    public boolean detected = false, inside = true;
    public double shockLeft = 0;
    public double motion = 0, motionMin = 0.15;           // camera-measured movement and the "dancing" threshold
    public double motionFull = 0.6;                       // movement that fills the meter (camera: 60% silhouette change; buttons: 1)
    /** PawPrints buttons judging the dance, one chip each (moving / still / lost); null or empty = none. */
    public java.util.List<BeatService.PawChip> chips;
    public float chipsTop = 62;                           // full screen: below the corner status text
    public boolean showMotion = false;
    public boolean danceMode = false, danceShock = false;  // dance rule on / currently shocking for stillness
    public double stillS = 0, graceS = 3;
    public float cx = -1, cy = -1;
    Gesture gesture;                                      // follow-the-gestures: the one to copy now, null = none
    String gestName = ""; double gestLeft = 0, gestShare = 0; int gestMatch = -1; boolean gestRight = false, gestDone = false, gestShock = false;
    private final Paint pGest = new Paint(Paint.ANTI_ALIAS_FLAG);
    public android.graphics.Bitmap mask;                  // debug: translucent person mask
    private final Paint pMask = new Paint(Paint.FILTER_BITMAP_FLAG);
    public Listener listener;
    public Runnable onTap;                                   // a tap (not a drag) anywhere, locked or not
    private float tapX, tapY; private long tapAt;
    private float sx, sy; private boolean dragging;
    private final Paint pBox = new Paint(Paint.ANTI_ALIAS_FLAG), pFill = new Paint(), pDot = new Paint(Paint.ANTI_ALIAS_FLAG), pText = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CageOverlayView(Context c) { super(c); init(); }
    public CageOverlayView(Context c, AttributeSet a) { super(c, a); init(); }
    private void init() {
        pBox.setStyle(Paint.Style.STROKE); pBox.setStrokeWidth(6f);
        pText.setTextSize(34f); pText.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); pText.setColor(0xFFFFFFFF);
        pText.setShadowLayer(6f, 0, 0, 0xFF000000);
    }

    /** Where the camera picture is inside this view. */
    private RectF area() { return fit(getWidth(), getHeight(), aspect); }
    static RectF fit(float w, float h, float aspect) {
        if (aspect <= 0 || w <= 0 || h <= 0) return new RectF(0, 0, w, h);
        float pw = Math.min(w, h * aspect), ph = pw / aspect;
        return new RectF((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2);
    }

    // drag modes
    private static final int NONE = 0, DRAW = 1, MOVE = 2, RESIZE = 3;
    private int mode = NONE;
    private boolean dragL, dragT, dragR, dragB;
    private RectF start;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { tapX = e.getX(); tapY = e.getY(); tapAt = System.currentTimeMillis(); }
        if (e.getActionMasked() == MotionEvent.ACTION_UP && onTap != null
                && Math.hypot(e.getX() - tapX, e.getY() - tapY) < 24 * getResources().getDisplayMetrics().density
                && System.currentTimeMillis() - tapAt < 400) { onTap.run(); if (locked) return true; }
        if (locked) return true;                          // consume so the tap above can be detected
        RectF pic = area();
        float x = (e.getX() - pic.left) / pic.width(), y = (e.getY() - pic.top) / pic.height();
        float grab = 28f * getResources().getDisplayMetrics().density;        // finger-sized handle zone
        float gx = grab / pic.width(), gy = grab / pic.height();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);      // keep the ScrollView out of it
                sx = x; sy = y; start = new RectF(box);
                dragL = Math.abs(x - box.left) < gx && y > box.top - gy && y < box.bottom + gy;
                dragR = Math.abs(x - box.right) < gx && y > box.top - gy && y < box.bottom + gy;
                dragT = Math.abs(y - box.top) < gy && x > box.left - gx && x < box.right + gx;
                dragB = Math.abs(y - box.bottom) < gy && x > box.left - gx && x < box.right + gx;
                if (dragL || dragR || dragT || dragB) mode = RESIZE;
                else if (box.contains(x, y)) mode = MOVE;
                else mode = DRAW;
                dragging = true;
                return true;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                float dx = x - sx, dy = y - sy;
                if (mode == DRAW) {
                    box = new RectF(clamp(Math.min(sx, x)), clamp(Math.min(sy, y)), clamp(Math.max(sx, x)), clamp(Math.max(sy, y)));
                } else if (mode == MOVE) {
                    float w = start.width(), h = start.height();
                    float l = Math.max(0, Math.min(1 - w, start.left + dx)), t = Math.max(0, Math.min(1 - h, start.top + dy));
                    box = new RectF(l, t, l + w, t + h);
                } else {
                    RectF r = new RectF(start);
                    if (dragL) r.left = clamp(start.left + dx);
                    if (dragR) r.right = clamp(start.right + dx);
                    if (dragT) r.top = clamp(start.top + dy);
                    if (dragB) r.bottom = clamp(start.bottom + dy);
                    if (r.right - r.left < 0.05f) { if (dragL) r.left = r.right - 0.05f; else r.right = r.left + 0.05f; }
                    if (r.bottom - r.top < 0.05f) { if (dragT) r.top = r.bottom - 0.05f; else r.bottom = r.top + 0.05f; }
                    box = r;
                }
                if (e.getActionMasked() != MotionEvent.ACTION_MOVE) {
                    dragging = false; mode = NONE;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    if (box.width() < 0.05f || box.height() < 0.05f) box = new RectF(0.2f, 0.1f, 0.8f, 0.9f);
                    if (listener != null) listener.onBox(box);
                }
                invalidate();
                return true;
        }
        return false;
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    /** Shrink the paint's text size until `text` fits in maxWidth (never above `maxSize`). */
    private static void fit(Paint p, String text, float maxWidth, float maxSize) {
        float size = maxSize;
        p.setTextSize(size);
        while (size > 10f && p.measureText(text) > maxWidth) { size -= 2f; p.setTextSize(size); }
    }

    /** One chip per button under the status line: its colour, name and a mark (▲ moving, ■ still, ✕ lost). Wraps to more rows. */
    private void drawChips(Canvas c, int w, int h) {
        java.util.List<BeatService.PawChip> l = chips;
        if (l == null || l.isEmpty() || !locked) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float ch = Math.max(30f, Math.min(48f, h * 0.035f)), gap = 8f, x = 20, y = chipsTop, maxX = w * 0.64f;
        float ts = ch * 0.55f;
        p.setTextSize(ts);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        for (BeatService.PawChip k : l) {
            String mark = k.state == BeatService.PawChip.MOVING ? "▲" : k.state == BeatService.PawChip.STILL ? "■" : "✕";
            String name = k.name.length() > 14 ? k.name.substring(0, 13) + "…" : k.name;
            float tw = p.measureText(name + " " + mark), cw = ch * 0.9f + tw + 16;
            if (x + cw > maxX && x > 20) { x = 20; y += ch + gap; }
            int bg = k.state == BeatService.PawChip.MOVING ? 0xCC1B5E20 : k.state == BeatService.PawChip.STILL ? 0xCC7A4F00 : 0xCC3A0A12;
            p.setColor(bg);
            c.drawRoundRect(x, y, x + cw, y + ch, ch / 2, ch / 2, p);
            p.setColor(k.color);
            c.drawCircle(x + ch / 2, y + ch / 2, ch * 0.22f, p);
            p.setColor(k.state == BeatService.PawChip.MOVING ? 0xFF4DFF88 : k.state == BeatService.PawChip.STILL ? 0xFFFFE082 : 0xFFFF8A9A);
            c.drawText(name + " " + mark, x + ch * 0.9f, y + ch / 2 + ts * 0.36f, p);
            x += cw + gap;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        RectF pic = area();
        android.graphics.Bitmap m = mask;
        if (m != null) c.drawBitmap(m, null, pic, pMask);
        // box colour = where the player IS (green inside / red outside / amber in the warning), label = what is happening
        int col = !locked ? 0xFF00E5FF : state == CageLogic.SHOCK ? 0xFFFF2A4A : state == CageLogic.WARNING ? 0xFFFFB300 : !detected ? 0xFF8B97AB : inside ? 0xFF4DFF88 : 0xFFFF2A4A;
        pBox.setColor(col);
        pFill.setColor((col & 0x00FFFFFF) | 0x22000000);
        RectF r = new RectF(pic.left + box.left * pic.width(), pic.top + box.top * pic.height(), pic.left + box.right * pic.width(), pic.top + box.bottom * pic.height());
        c.drawRect(r, pFill);
        c.drawRect(r, pBox);
        if (!locked) {                                            // corner + edge handles while editing
            pDot.setColor(col);
            float hs = 12f;
            float[] hx = {r.left, r.right, r.left, r.right, r.centerX(), r.centerX(), r.left, r.right};
            float[] hy = {r.top, r.top, r.bottom, r.bottom, r.top, r.bottom, r.centerY(), r.centerY()};
            for (int i = 0; i < hx.length; i++) c.drawCircle(hx[i], hy[i], hs, pDot);
        }
        if (cx >= 0) {
            pDot.setColor(detected ? col : 0xFF8B97AB);
            c.drawCircle(pic.left + cx * pic.width(), pic.top + cy * pic.height(), 14f, pDot);
        }
        String where = getContext().getString(!detected ? R.string.cage_st_none : inside ? R.string.ov_inside : R.string.ov_outside);
        String t = !locked ? getContext().getString(R.string.ov_draw) : state == CageLogic.SHOCK ? Lang.str(getContext(), R.string.ov_shock, shockLeft) : state == CageLogic.WARNING ? "⚠ " + where : where;
        fit(pText, t, w * 0.6f, 34f);                            // clear of the movement meter
        c.drawText(t, 20, 46, pText);
        pText.setTextSize(34f);
        if (showMotion && detected) {
            boolean moving = motion >= motionMin;
            // big dancer / keep-dancing cue, top centre: obvious from across the room
            Paint pc = new Paint(Paint.ANTI_ALIAS_FLAG);
            pc.setTextAlign(Paint.Align.CENTER);
            pc.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            float bannerW = w * 0.84f, bx0 = (w - bannerW) / 2f, bx1 = bx0 + bannerW;
            if (danceShock) {
                String txt = getContext().getString(gestShock && stillS < graceS ? R.string.gest_fail : R.string.ov_not_dancing);      // both wrong: the line above the picture names the gesture
                pc.setColor(0xDDB3001E);
                c.drawRoundRect(bx0, h * 0.10f, bx1, h * 0.24f, 20, 20, pc);
                pc.setColor(0xFFFFFFFF); fit(pc, txt, bannerW - 32, h * 0.06f);
                c.drawText(txt, w / 2f, h * 0.19f, pc);
            } else if (moving) {
                String txt = getContext().getString(R.string.ov_dancing);
                pc.setTextSize(h * 0.13f);
                c.drawText(((System.currentTimeMillis() / 400) % 2 == 0) ? "💃" : "🕺", w / 2f, h * 0.22f, pc);
                pc.setColor(0xFF4DFF88); pc.setShadowLayer(6f, 0, 0, 0xFF000000); fit(pc, txt, bannerW, h * 0.045f);
                c.drawText(txt, w / 2f, h * 0.27f, pc);
                postInvalidateDelayed(200);
            } else if (danceMode) {
                String txt = Lang.str(getContext(), R.string.ov_keep_dancing, stillS, graceS);
                pc.setColor(0xDD7A4F00);
                c.drawRoundRect(bx0, h * 0.10f, bx1, h * 0.24f, 20, 20, pc);
                pc.setColor(0xFFFFE082); fit(pc, txt, bannerW - 32, h * 0.055f);
                c.drawText(txt, w / 2f, h * 0.19f, pc);
                postInvalidateDelayed(200);
            }
            // movement meter top-right: bar with the dancing threshold, badge MOVING / STILL
            float bw = w * 0.32f, bh = 18f, bx = w - 20 - bw, by = 24;
            Paint pb = new Paint(Paint.ANTI_ALIAS_FLAG);
            pb.setColor(0xAA000000); c.drawRoundRect(bx - 8, by - 8, bx + bw + 8, by + bh + 36, 10, 10, pb);
            pb.setColor(0xFF1C2231); c.drawRoundRect(bx, by, bx + bw, by + bh, 9, 9, pb);
            pb.setColor(moving ? 0xFF4DFF88 : 0xFFFFB300);
            float lv = (float) Math.min(1, motion / motionFull);
            c.drawRoundRect(bx, by, bx + bw * Math.max(0.03f, lv), by + bh, 9, 9, pb);
            pb.setColor(0xFFFFFFFF);
            float tx = bx + bw * (float) Math.min(1, motionMin / motionFull);
            c.drawRect(tx - 2, by - 4, tx + 2, by + bh + 4, pb);
            pText.setTextSize(26f);
            pText.setColor(moving ? 0xFF4DFF88 : 0xFFFFB300);
            String badge = Lang.str(getContext(), moving ? R.string.ov_moving : R.string.ov_still, motion * 100);
            fit(pText, badge, bw + 8, 26f);
            c.drawText(badge, bx, by + bh + 26, pText);
            pText.setTextSize(34f); pText.setColor(0xFFFFFFFF);
        }
        drawChips(c, w, h);
        if (gesture != null) {
            // top right: the figure, its name, and the time left; lower down when the dance meter and banner need the top
            float z = Math.min(w * 0.40f, h * 0.36f), x = w - z - 14, y = showMotion ? h * 0.30f : 14;
            int gc = gestRight ? 0xFF4DFF88 : gestShock ? 0xFFFF2A4A : 0xFFFFB300;
            pGest.reset(); pGest.setAntiAlias(true); pGest.setColor(0xCC0A0C12);
            c.drawRoundRect(x, y, x + z, y + z * 1.40f, 18, 18, pGest);
            GestureFigure.draw(c, gesture.lm, x + z * .06f, y + z * .02f, z * .88f, 0xFFFFFFFF, pGest);
            pGest.setAntiAlias(true); pGest.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); pGest.setTextAlign(Paint.Align.CENTER); pGest.setColor(gc);
            fit(pGest, gestName, z * .92f, z * .12f);
            c.drawText(gestName, x + z / 2, y + z * 1.04f, pGest);
            pGest.setColor(0xFF1C2231); c.drawRoundRect(x + z * .06f, y + z * 1.27f, x + z * .94f, y + z * 1.34f, 9, 9, pGest);
            pGest.setColor(gc); c.drawRoundRect(x + z * .06f, y + z * 1.27f, x + z * (.06f + .88f * (float) Math.max(.04, gestShare)), y + z * 1.34f, 9, 9, pGest);
            String say = gestDone ? "✓" : gestLeft > 0 && !gestRight ? String.format(java.util.Locale.ROOT, "%.0f", Math.ceil(gestLeft)) : gestMatch >= 0 ? gestMatch + "%" : "";
            pGest.setTextSize(z * .17f);
            c.drawText(say, x + z / 2, y + z * 1.22f, pGest);
        }
        if (state == CageLogic.SHOCK && inside && detected) {
            // the player is back: say so loudly on screen while the punishment runs out
            Paint ban = new Paint(Paint.ANTI_ALIAS_FLAG);
            ban.setColor(0xDD1B5E20);
            c.drawRoundRect(14, h - 86, w - 14, h - 14, 18, 18, ban);
            pText.setColor(0xFF4DFF88);
            String rt = Lang.str(getContext(), R.string.ov_returned, shockLeft);
            fit(pText, rt, w - 60, 34f);
            c.drawText(rt, 30, h - 38, pText);
            pText.setTextSize(34f); pText.setColor(0xFFFFFFFF);
            postInvalidateDelayed(200);
        }
    }
}
