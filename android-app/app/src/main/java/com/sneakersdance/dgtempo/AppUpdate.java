package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Updates the app from inside the app (2026-12-27). On launch, when sneakersdance.com has a newer
 * version than this one (UpdateCheck), a modal offers Update or Skip this version. Update downloads
 * the APK into the app's cache with a progress bar, checks that the file is DG Tempo and newer than
 * what is installed, and hands it to Android's installer, which asks the member to confirm (and, the
 * first time, to allow installs from this app). Android itself refuses an APK signed with another
 * key, so only our own builds can replace the app. Sends nothing about the phone.
 */
final class AppUpdate {
    private AppUpdate() {}

    static final String APK = "https://www.sneakersdance.com/dg-tempo/latest.apk";
    private static final String PREFS = "app_update", SKIPPED = "skipped_version";

    /** Local builds (1.0.0-dev) are signed with another key than the releases: never nag them. */
    static boolean isDevBuild(String mine) { return mine == null || mine.isEmpty() || mine.contains("-"); }

    /** The launch modal is shown for a version only until the member skips it. */
    static boolean shouldPrompt(Context c, String latest, String mine) {
        if (latest == null || isDevBuild(mine) || !UpdateCheck.newer(latest, mine)) return false;
        return !latest.equals(prefs(c).getString(SKIPPED, null));
    }

    /** The modal: Update, or Skip this version (back / outside = ask again next launch). */
    static void prompt(Activity a, String latest, String mine, Busy busy) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a)
                .setTitle(R.string.upd_title)
                .setMessage(Lang.str(a, R.string.upd_body, latest, mine))
                .setPositiveButton(R.string.upd_now, (d, w) -> start(a, busy))
                .setNegativeButton(R.string.upd_skip, (d, w) -> prefs(a).edit().putString(SKIPPED, latest).apply())
                .show();
    }

    /** Whether a session is running: installing closes the app, so it waits until STOP. */
    interface Busy { boolean now(); }

    /** Downloads with a progress dialog, then opens Android's installer. */
    static void start(Activity a, Busy busy) {
        if (busy != null && busy.now()) { Toast.makeText(a, R.string.upd_stop_first, Toast.LENGTH_LONG).show(); return; }
        int pad = (int) (20 * a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setMax(100);
        TextView pct = new TextView(a);
        box.addView(bar);
        box.addView(pct);
        boolean[] cancelled = {false};
        AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle(R.string.upd_downloading)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton(android.R.string.cancel, (d, w) -> cancelled[0] = true)
                .show();
        Handler ui = new Handler(Looper.getMainLooper());
        File f = new File(new File(a.getCacheDir(), "update"), "dg-tempo.apk");
        String from = myVersion(a);
        String token = Session.get(a).token();
        new Thread(() -> {
            int res = download(f, from, token, cancelled, (done, total) -> ui.post(() -> {
                if (total <= 0) { pct.setText(mb(done)); return; }
                bar.setIndeterminate(false);
                int p = (int) (done * 100 / total);
                bar.setProgress(p);
                pct.setText(p + "% · " + mb(done) + " / " + mb(total));
            }));
            if (res == OK && !isNewerSelf(a, f)) res = BAD;
            int r = res;
            ui.post(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                try { dlg.dismiss(); } catch (RuntimeException ignored) {}
                if (r == CANCELLED) { f.delete(); return; }
                if (r != OK) { f.delete(); Toast.makeText(a, r == BAD ? R.string.upd_bad : R.string.upd_failed, Toast.LENGTH_LONG).show(); return; }
                install(a, f);
            });
        }, "app-update").start();
    }

    private static final int OK = 0, FAILED = 1, CANCELLED = 2, BAD = 3;
    interface Progress { void on(long done, long total); }

    /** This build's version name, sent with the download so the website counts "updated from". */
    private static String myVersion(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return null; }
    }

    /**
     * The website counts each download in its analytics as an in-app update: ?from= is this version, the
     * bearer token (when signed in) says who. Android drops the Authorization header on the redirect to the Blob host.
     */
    private static int download(File f, String from, String token, boolean[] cancelled, Progress p) {
        HttpURLConnection c = null;
        File dir = f.getParentFile();
        if (dir != null) dir.mkdirs();
        try {
            String url = APK + (from == null ? "" : "?from=" + java.net.URLEncoder.encode(from, "UTF-8"));
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10_000); c.setReadTimeout(30_000);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(true);                    // latest.apk → the Blob file, https to https
            c.setRequestProperty("User-Agent", "DGTempo");
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            if (c.getResponseCode() != 200) return FAILED;
            long total = c.getContentLengthLong(), done = 0, shown = -1;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(f)) {
                byte[] b = new byte[64 * 1024];
                for (int n; (n = in.read(b)) > 0; ) {
                    if (cancelled[0]) return CANCELLED;
                    out.write(b, 0, n);
                    done += n;
                    long step = done >> 18;                         // every 256 KB
                    if (step != shown) { shown = step; p.on(done, total); }
                }
            }
            if (cancelled[0]) return CANCELLED;
            return total > 0 && done != total ? FAILED : OK;
        } catch (IOException | RuntimeException e) {
            return cancelled[0] ? CANCELLED : FAILED;
        } finally { if (c != null) c.disconnect(); }
    }

    /** The file is an APK of this app with a higher version code than the installed one. */
    private static boolean isNewerSelf(Context c, File f) {
        try {
            PackageManager pm = c.getPackageManager();
            PackageInfo got = pm.getPackageArchiveInfo(f.getPath(), 0);
            PackageInfo mine = pm.getPackageInfo(c.getPackageName(), 0);
            return got != null && c.getPackageName().equals(got.packageName)
                    && PackageInfoCompat.getLongVersionCode(got) > PackageInfoCompat.getLongVersionCode(mine);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) { return false; }
    }

    /** A download waiting for "Allow from this source" (see install). */
    private static File waiting;

    /**
     * Android's own "not allowed to install unknown apps" detour returns to the app on some phones
     * without installing. So when installs aren't allowed yet, we open that setting ourselves and
     * carry on from MainActivity.onResume (resume) once the member allowed it.
     */
    private static void install(Activity a, File f) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            waiting = f;
            Toast.makeText(a, R.string.upd_allow, Toast.LENGTH_LONG).show();
            try {
                a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
                return;
            } catch (android.content.ActivityNotFoundException e) { waiting = null; }  // no such screen: let the installer ask
        }
        open(a, f);
    }

    /** Back from the setting: install the waiting download if the member allowed it. */
    static void resume(Activity a) {
        File f = waiting;
        if (f == null) return;
        waiting = null;
        if (f.exists() && a.getPackageManager().canRequestPackageInstalls()) open(a, f);
    }

    private static void open(Activity a, File f) {
        Uri uri = FileProvider.getUriForFile(a, a.getPackageName() + ".files", f);
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try { a.startActivity(i); }
        catch (android.content.ActivityNotFoundException e) { Toast.makeText(a, R.string.upd_failed, Toast.LENGTH_LONG).show(); }
    }

    private static String mb(long n) { return String.format(java.util.Locale.ROOT, "%.1f MB", n / 1_048_576.0); }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
}
