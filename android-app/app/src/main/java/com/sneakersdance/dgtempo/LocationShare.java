package com.sneakersdance.dgtempo;

import android.content.Context;

/** Whether "Share my location" is on for the signed-in member, as the server last said (/me, /me/location-sharing). */
final class LocationShare {
    private LocationShare() {}

    private static final String PREFS = "location", KEY_ON = "sharing";

    static boolean isOn(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false); }

    static void setOn(Context c, boolean on) { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply(); }
}
