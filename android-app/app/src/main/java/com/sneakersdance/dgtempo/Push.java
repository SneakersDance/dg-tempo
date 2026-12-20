package com.sneakersdance.dgtempo;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.concurrent.TimeUnit;

/**
 * Push notifications (Firebase Cloud Messaging). The phone's FCM token is registered for the
 * signed-in member at sign-in, at app start, and when Firebase rotates it (PushService); it is
 * removed at sign-out (before the session ends) and when the member switches push off in the
 * Messages settings or the Groups notifications screen. Deleting the account removes it on the
 * server, so the phone only forgets it (forget()).
 *
 * A build without app/google-services.json has no Firebase app: available() is false and every
 * call here does nothing.
 */
final class Push {
    private Push() {}
    private static final String PREFS = "push", TAG = "Push";
    static final int REQ_PERMISSION = 7;

    /** Firebase is configured in this build (google-services.json was present). */
    static boolean available(Context c) {
        try { return !FirebaseApp.getApps(c.getApplicationContext()).isEmpty(); }
        catch (Throwable t) { return false; }
    }

    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** The member's switch (on unless switched off). */
    static boolean enabled(Context c) { return prefs(c).getBoolean("on", true); }

    /** The switch: off removes this phone from the member's account, on adds it again. */
    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("on", on).apply();
        if (on) register(c);
        else {
            Context app = c.getApplicationContext();
            new Thread(() -> unregister(app, new Account(app)), "push-off").start();
        }
    }

    /** Signed in with push on: fetch the token and send it to the site (in the background). */
    static void register(Context c) {
        Context app = c.getApplicationContext();
        if (!available(app) || !enabled(app) || !new Account(app).signedIn()) return;
        try {
            FirebaseMessaging.getInstance().getToken().addOnCompleteListener(t -> {
                if (!t.isSuccessful() || t.getResult() == null) { Log.w(TAG, "no FCM token"); return; }
                String token = t.getResult();
                new Thread(() -> send(app, token), "push-register").start();
            });
        } catch (Throwable e) { Log.w(TAG, "FCM unavailable"); }
    }

    /** Blocking: POST the token. From PushService.onNewToken (already off the main thread) and register(). */
    static void send(Context c, String token) {
        Context app = c.getApplicationContext();
        Account acct = new Account(app);
        if (token == null || !enabled(app) || !acct.signedIn()) return;
        try {
            acct.registerPushDevice(token);
            prefs(app).edit().putString("token", token).apply();
        } catch (Account.ApiError e) { Log.w(TAG, "register failed: " + e.code); }
    }

    /**
     * Blocking, best effort: DELETE this phone's token while `acct` still has its session (sign-out
     * calls this first). Never throws; a failure only means the site may push once more until FCM
     * tells it the token is gone.
     */
    static void unregister(Context c, Account acct) {
        Context app = c.getApplicationContext();
        String token = prefs(app).getString("token", null);
        if (token == null && available(app)) {
            try { token = com.google.android.gms.tasks.Tasks.await(FirebaseMessaging.getInstance().getToken(), 5, TimeUnit.SECONDS); }
            catch (Throwable ignored) {}
        }
        if (token == null || !acct.signedIn()) return;
        try {
            acct.unregisterPushDevice(token);
            prefs(app).edit().remove("token").apply();
        } catch (Account.ApiError e) { Log.w(TAG, "unregister failed: " + e.code); }
    }

    /** The session ended on the server (account deletion), which already removed this phone: forget the sent token, no call. */
    static void forget(Context c) { prefs(c).edit().remove("token").apply(); }

    /** Android 13+: ask once for the notification permission (first visit to Groups or Messages while signed in). */
    static void askPermissionOnce(Activity a) {
        if (Build.VERSION.SDK_INT < 33 || !available(a) || !enabled(a) || !new Account(a).signedIn()) return;
        if (prefs(a).getBoolean("asked", false)) return;
        prefs(a).edit().putBoolean("asked", true).apply();
        if (ContextCompat.checkSelfPermission(a, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        ActivityCompat.requestPermissions(a, new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERMISSION);
    }

    /** The two channels, named in the member's language (re-created to follow a language change). */
    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        Context l = Lang.localized(c);
        nm.createNotificationChannel(new NotificationChannel(PushText.CH_MESSAGES, l.getString(R.string.tab_messages), NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel(PushText.CH_GROUPS, l.getString(R.string.tab_groups), NotificationManager.IMPORTANCE_DEFAULT));
    }

    /** The on/off switch with its explanation; nothing in a build without Firebase. */
    static void addSwitch(GroupsUi ui, android.view.ViewGroup box) {
        Activity a = ui.a;
        if (!available(a)) return;
        androidx.appcompat.widget.SwitchCompat sw = new androidx.appcompat.widget.SwitchCompat(a);
        sw.setText(R.string.push_switch);
        sw.setTextColor(ui.cText);
        sw.setTextSize(15);
        sw.setChecked(enabled(a));
        sw.setOnCheckedChangeListener((b, on) -> {
            setEnabled(a, on);
            if (on && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(a, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                ActivityCompat.requestPermissions(a, new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERMISSION);
        });
        box.addView(sw);
        ui.muted(box, a.getString(R.string.push_switch_help));
    }
}
