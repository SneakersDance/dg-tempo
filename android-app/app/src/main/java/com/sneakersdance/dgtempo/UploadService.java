package com.sneakersdance.dgtempo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Sends a recording straight to Cloudflare Stream with the tus protocol, in 5 MiB chunks, using the
 * one-time address the server handed out (the website never sees the bytes). Interrupted uploads
 * resume from the last chunk Cloudflare confirmed, also after the app was closed: the job is kept in
 * preferences until it finishes or the player discards it.
 */
public final class UploadService extends Service {
    static final String CHANNEL = "dgtempo_upload", PREFS = "upload";
    private static final int NOTE = 7301, CHUNK = 5 * 1024 * 1024;    // a multiple of 256 KiB, as Cloudflare asks
    private volatile boolean busy = false;
    static volatile boolean active = false;               // an upload is running in this process

    /** Queues one job (only one at a time) and starts the service. */
    static void start(Context c, String videoId, String uploadUrl, File file, String title) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("id", videoId).putString("url", uploadUrl).putString("file", file.getAbsolutePath())
                .putString("title", title).apply();
        androidx.core.content.ContextCompat.startForegroundService(c, new Intent(c, UploadService.class));
    }

    /** A job left over from an earlier run, or null. */
    static String pendingTitle(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        return p.getString("id", null) == null ? null : p.getString("title", "");
    }

    static void resume(Context c) { androidx.core.content.ContextCompat.startForegroundService(c, new Intent(c, UploadService.class)); }

    static void discard(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        String f = p.getString("file", null);
        p.edit().clear().apply();
        if (f != null && f.startsWith(c.getFilesDir().getAbsolutePath())) new File(f).delete();    // only our own copy
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, Lang.str(this, R.string.up_channel), NotificationManager.IMPORTANCE_LOW));
        Notification n = note(Lang.str(this, R.string.up_progress, 0), 0, true);
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTE, n);
        if (!busy) { busy = true; active = true; new Thread(this::run, "tus-upload").start(); }
        return START_NOT_STICKY;
    }

    private Notification note(String text, int pct, boolean ongoing) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat).setContentTitle(Lang.str(this, R.string.up_title))
                .setContentText(text).setOngoing(ongoing).setOnlyAlertOnce(true).setContentIntent(open);
        if (ongoing) b.setProgress(100, pct, false);
        return b.build();
    }

    private void run() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String id = p.getString("id", null), url = p.getString("url", null), path = p.getString("file", null);
        String result;
        if (id == null || url == null || path == null || !new File(path).exists()) { p.edit().clear().apply(); result = Lang.str(this, R.string.up_failed); }
        else {
            result = null;
            for (int attempt = 0; attempt < 6 && result == null; attempt++) {
                try { send(url, new File(path)); result = ""; }
                catch (IOException e) {
                    android.util.Log.w("UploadService", "chunk failed, retrying: " + e.getMessage());
                    try { Thread.sleep(2000L << attempt); } catch (InterruptedException ie) { break; }
                }
            }
            if ("".equals(result)) {
                try { new Account(this).refresh(id); } catch (Account.ApiError ignored) {}    // the webhook does it too
                discard(this);
                result = Lang.str(this, R.string.up_done);
            } else result = Lang.str(this, R.string.up_paused);          // kept: offered again when the app opens
        }
        getSystemService(NotificationManager.class).notify(NOTE + 1, note(result, 0, false));
        busy = false; active = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private long offset(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("HEAD");
            c.setRequestProperty("Tus-Resumable", "1.0.0");
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            int st = c.getResponseCode();
            if (st == 404 || st == 410) throw new IOException("upload address expired");
            String o = c.getHeaderField("Upload-Offset");
            return o == null ? 0 : Long.parseLong(o);
        } finally { c.disconnect(); }
    }

    private void send(String url, File f) throws IOException {
        long size = f.length(), off = offset(url);
        byte[] buf = new byte[CHUNK];
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            while (off < size) {
                in.seek(off);
                int n = (int) Math.min(CHUNK, size - off);
                in.readFully(buf, 0, n);
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                try {
                    // Android's HttpURLConnection accepts PATCH (plain Java's does not); the tus override is the fallback.
                    try { c.setRequestMethod("PATCH"); }
                    catch (java.net.ProtocolException e) { c.setRequestMethod("POST"); c.setRequestProperty("X-HTTP-Method-Override", "PATCH"); }
                    c.setRequestProperty("Tus-Resumable", "1.0.0");
                    c.setRequestProperty("Upload-Offset", String.valueOf(off));
                    c.setRequestProperty("Content-Type", "application/offset+octet-stream");
                    c.setConnectTimeout(15000); c.setReadTimeout(60000);
                    c.setDoOutput(true);
                    c.setFixedLengthStreamingMode(n);
                    try (OutputStream o = c.getOutputStream()) { o.write(buf, 0, n); }
                    int st = c.getResponseCode();
                    if (st != 204 && st != 200) throw new IOException("tus " + st);
                    String next = c.getHeaderField("Upload-Offset");
                    off = next != null ? Long.parseLong(next) : off + n;
                } finally { c.disconnect(); }
                int pct = (int) (off * 100 / size);
                getSystemService(NotificationManager.class).notify(NOTE, note(Lang.str(this, R.string.up_progress, pct), pct, true));
            }
        }
    }
}
