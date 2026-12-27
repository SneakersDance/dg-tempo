package com.sneakersdance.dgtempo;

import android.view.View;
import android.view.Window;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Keeps composers above the keyboard (2026-12-27). With targetSdk 35, Android 15+ draws apps edge
 * to edge and adjustResize no longer shrinks the window, so the keyboard covered the comment field.
 * Here the window is edge to edge on every version and `root` is padded by the system bars, and at
 * the bottom by the keyboard while it is open, so whatever sits at the bottom of `root` (a
 * composer) moves up with the keyboard.
 */
final class Ime {
    private Ime() {}

    static void fit(Window w, View root) { fit(w, root, null); }

    /** Also hides `whileTyping` (the bottom tab bar) while the keyboard is open, so it doesn't ride on top of it. */
    static void fit(Window w, View root, View whileTyping) {
        if (w == null || root == null) return;
        WindowCompat.setDecorFitsSystemWindows(w, false);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, in) -> {
            Insets bars = in.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = in.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            if (whileTyping != null) whileTyping.setVisibility(in.isVisible(WindowInsetsCompat.Type.ime()) ? View.GONE : View.VISIBLE);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(root);
    }
}
