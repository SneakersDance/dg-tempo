package com.sneakersdance.dgtempo;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/**
 * Swipe photos are 9:16 (docs/social/discover.md; the server doesn't enforce it): the picture fills a
 * 9:16 window and the member drags it to choose the part to keep (centred at first), then "Use photo"
 * cuts that part out, at most 1080 × 1920.
 */
final class PhotoCrop {
    private PhotoCrop() {}

    static final int OUT_W = 1080, OUT_H = 1920;

    static void show(GroupsUi ui, Bitmap src, Consumer<Bitmap> done) {
        Dialog d = new Dialog(ui.a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout root = ui.vertical();
        root.setBackgroundColor(Color.BLACK);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(ui.dp(16), ui.dp(24), ui.dp(16), ui.dp(16));
        TextView title = ui.text(root, ui.a.getString(R.string.pf_crop_title), 18, Color.WHITE);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView hint = ui.text(root, ui.a.getString(R.string.pf_crop_hint), 13, 0xFFBBBBBB);
        hint.setGravity(Gravity.CENTER_HORIZONTAL);
        hint.setPadding(0, 0, 0, ui.dp(12));

        int screenH = ui.a.getResources().getDisplayMetrics().heightPixels, screenW = ui.a.getResources().getDisplayMetrics().widthPixels;
        int fh = Math.min(Math.round(screenH * 0.68f), Math.round((screenW - ui.dp(32)) * 16f / 9f));
        int fw = Math.round(fh * 9f / 16f);
        FrameLayout frame = new FrameLayout(ui.a);
        GradientDrawable edge = new GradientDrawable();
        edge.setStroke(ui.dp(2), Color.WHITE);
        frame.setForeground(edge);
        ImageView iv = new ImageView(ui.a);
        iv.setScaleType(ImageView.ScaleType.MATRIX);
        iv.setImageBitmap(src);
        frame.addView(iv, new FrameLayout.LayoutParams(fw, fh));
        frame.setClipChildren(true);
        root.addView(frame, new LinearLayout.LayoutParams(fw, fh));

        int bw = src.getWidth(), bh = src.getHeight();
        float scale = Math.max(fw / (float) bw, fh / (float) bh);
        float ox = bw * scale - fw, oy = bh * scale - fh;     // how far the picture overhangs the window
        float[] f = {0.5f, 0.5f};
        Runnable place = () -> {
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(-ox * f[0], -oy * f[1]);
            iv.setImageMatrix(m);
        };
        place.run();
        iv.setOnTouchListener(new View.OnTouchListener() {
            float lx, ly;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: lx = e.getRawX(); ly = e.getRawY(); return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - lx, dy = e.getRawY() - ly;
                        lx = e.getRawX(); ly = e.getRawY();
                        if (ox > 0) f[0] = ProfileFacts.clamp(f[0] - dx / ox, 0, 1);
                        if (oy > 0) f[1] = ProfileFacts.clamp(f[1] - dy / oy, 0, 1);
                        place.run();
                        return true;
                    default: return true;
                }
            }
        });

        LinearLayout row = new LinearLayout(ui.a);
        row.setPadding(0, ui.dp(14), 0, 0);
        Button cancel = new Button(ui.a, null, 0, R.style.BtnGhost);
        cancel.setText(R.string.up_cancel); cancel.setAllCaps(false);
        Button use = new Button(ui.a, null, 0, R.style.BtnAccent);
        use.setText(R.string.pf_crop_use); use.setAllCaps(false);
        row.addView(cancel, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(0, ui.dp(48), 1);
        ulp.setMarginStart(ui.dp(10));
        row.addView(use, ulp);
        root.addView(row, new LinearLayout.LayoutParams(fw, -2));
        cancel.setOnClickListener(v -> d.dismiss());
        use.setOnClickListener(v -> {
            d.dismiss();
            Bitmap out;
            try { out = cut(src, f[0], f[1]); }
            catch (OutOfMemoryError | RuntimeException e) { ui.toast(R.string.cm_err_file); return; }
            done.accept(out);
        });
        d.setContentView(root);
        d.show();
    }

    /** The 9:16 part at (fx, fy), no larger than OUT_W × OUT_H. */
    static Bitmap cut(Bitmap src, float fx, float fy) {
        int[] r = ProfileFacts.cropRect(src.getWidth(), src.getHeight(), fx, fy);
        Bitmap part = Bitmap.createBitmap(src, r[0], r[1], r[2], r[3]);
        if (r[3] <= OUT_H) return part;
        Bitmap small = Bitmap.createScaledBitmap(part, Math.max(1, Math.round(r[2] * OUT_H / (float) r[3])), OUT_H, true);
        if (small != part) part.recycle();
        return small;
    }
}
