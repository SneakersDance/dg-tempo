package com.sneakersdance.dgtempo;

import android.content.Context;

import com.google.firebase.analytics.FirebaseAnalytics;

/**
 * Google Analytics for Firebase (the GA4 app stream of the Firebase project in google-services.json).
 * Collection is off by default (AndroidManifest meta-data) and switched on for everyone who agreed
 * on the first-launch screen (LaunchAgreement: 18+, the Terms and the Privacy Policy, analytics
 * included; 2026-12-27), signed in or not, like the website's age gate. A signed-in member accepted
 * the Terms (§3) anyway. No advertising id is collected. Builds without
 * google-services.json have no Firebase, so every call is a no-op there.
 */
final class Analytics {
    private Analytics() {}

    /** Call on start and whenever the account changes. */
    static void apply(Context c) {
        if (!Push.available(c)) return;
        try {
            FirebaseAnalytics.getInstance(c.getApplicationContext()).setAnalyticsCollectionEnabled(LaunchAgreement.agreed(c) || new Account(c).signedIn());
        } catch (Throwable ignored) {
            // analytics must never break the app
        }
    }
}
