package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AlertDialog;

import java.util.function.Consumer;

/**
 * "Share my location" (website docs/social/location.md). Whether it is on, as the server last said
 * (/me, /me/location-sharing); turning it on (the explainer first, then the Android permission,
 * foreground only; a handle is needed); and the pings: when the app comes to the foreground, when
 * Nearby opens, and every 10 minutes while the app stays open, only while sharing is on
 * (LocationPing decides). Nothing is sent in the background.
 */
final class LocationShare {
    private LocationShare() {}

    private static final String PREFS = "location", KEY_ON = "sharing";

    static boolean isOn(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false); }

    static void setOn(Context c, boolean on) {
        boolean was = isOn(c);
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply();
        if (on && !was) schedule(c.getApplicationContext());
    }

    // ---------------------------------------------------------------- foreground and the timer

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static int started = 0;
    private static boolean registered = false;
    /** Wall clock of the last ping sent (this process). */
    private static long lastSent = 0;
    private static boolean sending = false;
    private static Context app;

    static boolean foreground() { return started > 0; }

    /** Once, from MainActivity: counts the app's started screens, so "foreground" covers all of them. */
    static void register(Application a) {
        if (registered) return;
        registered = true;
        app = a.getApplicationContext();
        a.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity x) {
                if (started++ == 0) { ping(app, LocationPing.Reason.FOREGROUND, null); schedule(app); }
            }
            @Override public void onActivityStopped(Activity x) {
                if (started > 0 && --started == 0) main.removeCallbacks(timer);
            }
            @Override public void onActivityCreated(Activity x, Bundle b) {}
            @Override public void onActivityResumed(Activity x) {}
            @Override public void onActivityPaused(Activity x) {}
            @Override public void onActivitySaveInstanceState(Activity x, Bundle b) {}
            @Override public void onActivityDestroyed(Activity x) {}
        });
    }

    private static final Runnable timer = new Runnable() {
        @Override public void run() {
            if (app == null || !foreground()) return;
            ping(app, LocationPing.Reason.TIMER, null);
            main.postDelayed(this, LocationPing.EVERY_MS);
        }
    };

    private static void schedule(Context c) {
        if (app == null) app = c.getApplicationContext();
        main.removeCallbacks(timer);
        if (!foreground() || !isOn(app)) return;
        main.postDelayed(timer, Math.max(LocationPing.SLACK_MS, LocationPing.nextDelay(lastSent, System.currentTimeMillis())));
    }

    /** Sends a position if LocationPing says so; `done` (main thread, may be null) runs either way. */
    static void ping(Context ctx, LocationPing.Reason reason, Runnable done) {
        Context c = ctx.getApplicationContext();
        Account acct = new Account(c);
        long now = System.currentTimeMillis();
        boolean go = acct.signedIn() && !sending
                && LocationPing.shouldSend(reason, isOn(c), LocationFix.permission(c), foreground(), lastSent, now);
        if (!go) { if (done != null) main.post(done); return; }
        sending = true;
        LocationFix.once(c, loc -> {
            if (loc == null) { sending = false; if (done != null) done.run(); return; }
            new Thread(() -> {
                try {
                    new SocialApi(acct).sendLocation(loc.getLatitude(), loc.getLongitude(), loc.hasAccuracy() ? loc.getAccuracy() : 0, Presence.installId(c));
                    lastSent = System.currentTimeMillis();
                } catch (Account.ApiError e) {
                    if ("SHARING_OFF".equals(e.code)) setOn(c, false);      // turned off elsewhere (the website)
                }
                main.post(() -> { sending = false; if (done != null) done.run(); });
            }, "location").start();
        });
    }

    // ---------------------------------------------------------------- turning it on and off

    /**
     * The explainer, then the Android permission, then PUT /me/location-sharing. `result` gets
     * whether sharing is on afterwards. No handle: the Account screen picks one first.
     */
    static void turnOn(GroupsScreen s, Consumer<Boolean> result) {
        Activity a = s.a;
        if (s.tab.myId != null && s.tab.myHandle == null) { SocialUi.askForHandle(a); result.accept(false); return; }
        boolean[] answered = {false};
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(R.string.so_share_location)
                .setMessage(a.getString(R.string.so_explainer_1) + "\n\n" + a.getString(R.string.so_explainer_2))
                .setPositiveButton(R.string.so_turn_on, (x, w) -> {
                    answered[0] = true;
                    LocationFix.request(a, perm -> {
                        if (perm == LocationPing.Permission.NONE) { s.ui.toast(R.string.so_location_denied_off); result.accept(false); return; }
                        SocialApi api = s.social();
                        s.run(() -> api.setSharing(true), st -> {
                            setOn(a, st.on);
                            if (st.on) ping(a, LocationPing.Reason.NEARBY, null);
                            result.accept(st.on);
                        }, e -> {
                            if ("HANDLE_REQUIRED".equals(e.code)) SocialUi.askForHandle(a);
                            else s.ui.toast(SocialUi.error(s.ui, e));
                            result.accept(false);
                        });
                    });
                })
                .setNegativeButton(R.string.up_cancel, null)
                .create();
        d.setOnDismissListener(x -> { if (!answered[0]) result.accept(false); });
        d.show();
    }

    /**
     * The "Share my location" checkbox with its help text, in `box` (Discover's Filters since
     * 2026-12-27). `changed` gets the new state after a successful switch.
     */
    static void addSwitch(GroupsScreen s, android.widget.LinearLayout box, Consumer<Boolean> changed) {
        Activity a = s.a;
        android.widget.CheckBox cb = s.ui.check(box, a.getString(R.string.so_share_location));
        if (cb.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams)
            ((android.view.ViewGroup.MarginLayoutParams) cb.getLayoutParams()).topMargin = s.ui.dp(16);
        cb.setChecked(isOn(a));
        s.ui.muted(box, a.getString(R.string.so_share_location_help));
        boolean[] quiet = {false}, state = {isOn(a)};
        Consumer<Boolean> show = on -> {
            quiet[0] = true; cb.setChecked(on); quiet[0] = false; cb.setEnabled(true);
            if (on != state[0]) { state[0] = on; if (changed != null) changed.accept(on); }
        };
        cb.setOnCheckedChangeListener((v, on) -> {
            if (quiet[0]) return;
            cb.setEnabled(false);
            if (on) turnOn(s, show); else turnOff(s, show);
        });
        SocialApi api = s.social();
        s.run(api::sharing, st -> { setOn(a, st.on); state[0] = st.on; quiet[0] = true; cb.setChecked(st.on); quiet[0] = false; }, e -> {});
    }

    /** Off at once: no more pings; the history stays for the admins. */
    static void turnOff(GroupsScreen s, Consumer<Boolean> result) {
        SocialApi api = s.social();
        s.run(() -> api.setSharing(false), st -> { setOn(s.a, st.on); result.accept(st.on); },
                e -> { s.ui.toast(SocialUi.error(s.ui, e)); result.accept(isOn(s.a)); });
    }
}
