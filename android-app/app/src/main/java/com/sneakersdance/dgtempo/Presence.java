package com.sneakersdance.dgtempo;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;

import org.json.JSONObject;

import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * "Online now" for the site's admins (docs/presence.md on the website): while
 * the app is on screen, or drives a device in the background, it pings
 * POST /api/v1/presence once a minute with a random install id and the app
 * version (and the session when signed in). No phone model, no location.
 */
final class Presence {
    private static final long EVERY_MS = 60_000;
    private static final String PREFS = "presence", KEY_ID = "install_id";

    private final Context ctx;
    private final BooleanSupplier busyInBackground;
    private final Handler h;
    private boolean visible = false, running = false;

    Presence(Context c, BooleanSupplier busyInBackground) {
        ctx = c.getApplicationContext();
        this.busyInBackground = busyInBackground;
        HandlerThread t = new HandlerThread("presence");
        t.start();
        h = new Handler(t.getLooper());
    }

    /** onStart / onStop of the main screen. */
    void setVisible(boolean on) {
        h.post(() -> {
            visible = on;
            if (!running && on) { running = true; h.post(tick); }
        });
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!visible && !busyInBackground.getAsBoolean()) { running = false; return; }
            ping();
            h.postDelayed(this, EVERY_MS);
        }
    };

    private void ping() {
        try {
            new Account(ctx).call("POST", "/api/v1/presence",
                    new JSONObject().put("installId", installId(ctx)).put("appVersion", version(ctx)));
        } catch (Exception ignored) {}                       // best effort: offline is fine
    }

    /** A random id made once per install; it identifies nothing but this copy of the app. */
    static synchronized String installId(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String id = p.getString(KEY_ID, null);
        if (id == null) { id = UUID.randomUUID().toString(); p.edit().putString(KEY_ID, id).apply(); }
        return id;
    }

    private static String version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return null; }
    }
}
