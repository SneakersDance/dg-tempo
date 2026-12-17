package com.sneakersdance.dgtempo;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Draws a gesture as a plain figure, mirrored: the player copies it like their own reflection. */
final class GestureFigure {
    private GestureFigure() {}

    /** {head x, y, radius}, then the strokes as x,y,x,y...: torso, legs, arms. All 0..1, already mirrored. */
    static float[][] lines(float[] lm) {
        int[][] s = {{PoseMatch.L_SHOULDER, PoseMatch.R_SHOULDER, PoseMatch.R_HIP, PoseMatch.L_HIP, PoseMatch.L_SHOULDER},
                {PoseMatch.L_HIP, PoseMatch.L_KNEE, PoseMatch.L_ANKLE}, {PoseMatch.R_HIP, PoseMatch.R_KNEE, PoseMatch.R_ANKLE},
                {PoseMatch.L_SHOULDER, PoseMatch.L_ELBOW, PoseMatch.L_WRIST}, {PoseMatch.R_SHOULDER, PoseMatch.R_ELBOW, PoseMatch.R_WRIST}};
        float[][] out = new float[s.length + 1][];
        double torso = Math.hypot(lm[33] + lm[36] - lm[69] - lm[72], lm[34] + lm[37] - lm[70] - lm[73]) / 2;
        out[0] = new float[]{1 - lm[0], lm[1], (float) (torso / .30 * Gesture.HEAD)};
        for (int i = 0; i < s.length; i++) {
            out[i + 1] = new float[s[i].length * 2];
            for (int k = 0; k < s[i].length; k++) { out[i + 1][k * 2] = 1 - lm[s[i][k] * 3]; out[i + 1][k * 2 + 1] = lm[s[i][k] * 3 + 1]; }
        }
        return out;
    }

    static void draw(Canvas c, float[] lm, float x, float y, float size, int color, Paint p) {
        float[][] l = lines(lm);
        p.reset(); p.setAntiAlias(true); p.setColor(color);
        c.drawCircle(x + l[0][0] * size, y + l[0][1] * size, l[0][2] * size, p);
        p.setStrokeWidth(size * .045f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        for (int i = 1; i < l.length; i++) {
            Path path = new Path();
            for (int k = 0; k < l[i].length; k += 2) if (k == 0) path.moveTo(x + l[i][0] * size, y + l[i][1] * size); else path.lineTo(x + l[i][k] * size, y + l[i][k + 1] * size);
            p.setStyle(i == 1 ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
            if (i >= 4) {                                   // an arm in front of the body needs an edge to be seen
                p.setColor(0xFF121620); p.setStrokeWidth(size * .085f); c.drawPath(path, p);
                p.setColor(color); p.setStrokeWidth(size * .045f);
            }
            c.drawPath(path, p);
        }
        p.reset();
    }
}
