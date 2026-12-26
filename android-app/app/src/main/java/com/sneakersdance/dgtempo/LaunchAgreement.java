package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Context;
import android.text.method.LinkMovementMethod;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.text.HtmlCompat;

/**
 * The first-launch screen, like the website's age gate (2026-12-27): the person confirms they are
 * 18 or older and agrees to the Terms and the Privacy Policy, analytics included. Asked once per
 * install; "Leave" closes the app. Accepting is what lets Analytics collect for everyone, signed
 * in or not.
 */
final class LaunchAgreement {
    private LaunchAgreement() {}

    private static final String PREFS = "app", KEY = "launch_agreed_at";

    static boolean agreed(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY, 0) > 0;
    }

    /** Shows the screen if this install hasn't agreed yet; `then` runs once they have. */
    static void ask(Activity a, Runnable then) {
        if (agreed(a)) { then.run(); return; }
        TextView body = new TextView(a);
        int pad = Math.round(22 * a.getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad / 2, pad, 0);
        body.setTextSize(15);
        body.setText(HtmlCompat.fromHtml(a.getString(R.string.launch_agree_body,
                Account.BASE + "/terms", Account.BASE + "/privacy"), HtmlCompat.FROM_HTML_MODE_COMPACT));
        body.setMovementMethod(LinkMovementMethod.getInstance());
        new AlertDialog.Builder(a)
                .setTitle(R.string.launch_agree_title)
                .setView(body)
                .setCancelable(false)
                .setPositiveButton(R.string.launch_agree_enter, (d, w) -> {
                    a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY, System.currentTimeMillis()).apply();
                    then.run();
                })
                .setNegativeButton(R.string.launch_agree_leave, (d, w) -> a.finishAffinity())
                .show();
    }
}
