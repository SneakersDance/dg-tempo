package com.sneakersdance.dgtempo;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One position from the phone, through the platform LocationManager (no Play Services: the APK ships
 * from the website): a recent last known fix if there is one, else a fresh one from the network
 * provider, then GPS when precise location is allowed (LocationPing.providers). Foreground only:
 * the app never asks for background location.
 */
final class LocationFix {
    private LocationFix() {}

    private static final long TIMEOUT_MS = 20_000;
    /** If no fresh fix comes, a last known one this young is still used. */
    private static final long STALE_OK_MS = 30 * 60_000;
    private static int seq = 0;

    static LocationPing.Permission permission(Context c) {
        boolean coarse = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean fine = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        return LocationPing.permission(coarse, fine);
    }

    /** Asks for coarse and fine location (the member may allow approximate only); then `after` with what was granted. */
    static void request(Activity a, Consumer<LocationPing.Permission> after) {
        if (permission(a) != LocationPing.Permission.NONE) { after.accept(permission(a)); return; }
        if (!(a instanceof ComponentActivity)) { after.accept(LocationPing.Permission.NONE); return; }
        @SuppressWarnings("unchecked") ActivityResultLauncher<String[]>[] h = new ActivityResultLauncher[1];
        h[0] = ((ComponentActivity) a).getActivityResultRegistry().register("location_" + (seq++),
                new ActivityResultContracts.RequestMultiplePermissions(), (Map<String, Boolean> r) -> {
                    h[0].unregister();
                    if (!a.isDestroyed()) after.accept(permission(a));
                });
        h[0].launch(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION});
    }

    /** One position, on the main thread; null when there is none (no permission, location off, timed out). */
    static void once(Context ctx, Consumer<Location> got) {
        Context c = ctx.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        LocationManager lm = c.getSystemService(LocationManager.class);
        LocationPing.Permission p = permission(c);
        if (lm == null || p == LocationPing.Permission.NONE) { main.post(() -> got.accept(null)); return; }
        List<String> providers;
        try {
            providers = LocationPing.providers(p, lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER), lm.isProviderEnabled(LocationManager.GPS_PROVIDER));
        } catch (RuntimeException e) { providers = java.util.Collections.emptyList(); }
        Location best = null;
        for (String pr : providers) {
            try {
                Location l = lm.getLastKnownLocation(pr);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            } catch (SecurityException | IllegalArgumentException ignored) {}
        }
        if (best != null && LocationPing.freshEnough(best.getTime(), System.currentTimeMillis())) { Location b = best; main.post(() -> got.accept(b)); return; }
        final Location stale = best != null && System.currentTimeMillis() - best.getTime() <= STALE_OK_MS ? best : null;
        ask(c, lm, providers, 0, main, l -> got.accept(l != null ? l : stale));
    }

    private static void ask(Context c, LocationManager lm, List<String> providers, int at, Handler main, Consumer<Location> got) {
        if (at >= providers.size()) { main.post(() -> got.accept(null)); return; }
        String pr = providers.get(at);
        boolean[] done = {false};
        Consumer<Location> once = l -> {
            if (done[0]) return;
            done[0] = true;
            if (l != null) got.accept(l); else ask(c, lm, providers, at + 1, main, got);
        };
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                CancellationSignal cancel = new CancellationSignal();
                lm.getCurrentLocation(pr, cancel, ContextCompat.getMainExecutor(c), once::accept);
                main.postDelayed(() -> { if (!done[0]) { cancel.cancel(); once.accept(null); } }, TIMEOUT_MS);
            } else {
                LocationListener l = new LocationListener() {
                    @Override public void onLocationChanged(Location loc) { lm.removeUpdates(this); once.accept(loc); }
                    @Override public void onProviderDisabled(String provider) { lm.removeUpdates(this); once.accept(null); }
                    @Override public void onProviderEnabled(String provider) {}
                    @SuppressWarnings("deprecation") @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) {}
                };
                //noinspection deprecation
                lm.requestSingleUpdate(pr, l, Looper.getMainLooper());
                main.postDelayed(() -> { if (!done[0]) { lm.removeUpdates(l); once.accept(null); } }, TIMEOUT_MS);
            }
        } catch (SecurityException | IllegalArgumentException e) {
            main.post(() -> once.accept(null));
        }
    }
}
