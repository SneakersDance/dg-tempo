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
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Sends recordings straight to Cloudflare Stream with the tus protocol, in 5 MiB chunks, using the
 * one-time address the server handed out (the website never sees the bytes). One upload at a time;
 * others wait in a queue kept in preferences, so nothing is lost when the app or phone restarts.
 *
 * Resuming (docs/dg-tempo/app-navigation.md): a lost connection waits for the network and carries on
 * from the last byte Cloudflare confirmed; an expired address is replaced by a fresh one from the
 * server and the upload starts again from 0. Progress is published to listeners (Upload screen,
 * My videos) and to the notification, as a percentage.
 *
 * The same queue sends community videos (docs/groups/app.md, "Uploading media from the app"): a job
 * with target "media" belongs to a group post or message, not to the share section. Its address
 * can't be renewed, and cancelling it has no share-section row to delete.
 */
public final class UploadService extends Service {
    static final String CHANNEL = "dgtempo_upload", PREFS = "upload";
    static final String ACTION_CANCEL = "com.sneakersdance.dgtempo.UPLOAD_CANCEL";
    static final String TARGET_SHARE = "share", TARGET_MEDIA = "media";
    private static final int NOTE = 7301, CHUNK = 5 * 1024 * 1024;    // a multiple of 256 KiB, as Cloudflare asks
    private static final int SLICE = 64 * 1024;                         // progress moves while a chunk is sent

    // ---------------------------------------------------------------- state everyone reads

    /** One queued or running upload, as saved in preferences. */
    static final class Job {
        String id, url, file, title, state = UploadProgress.QUEUED, error;
        /** "share" (a shared recording, id = video id) or "media" (a community video, id = media id). */
        String target = TARGET_SHARE;
        /** For the Videos tab's placeholder once it is uploaded: "public", "uploaders" or "private"; "chalk_cage" or "video". */
        String visibility, category;
        long size, confirmed, sent;            // sent = confirmed + bytes of the chunk now in flight
        boolean restarted;

        int percent() { return UploadProgress.percent(sent, size); }
        boolean media() { return TARGET_MEDIA.equals(target); }

        JSONObject json() throws JSONException {
            return new JSONObject().put("id", id).put("url", url).put("file", file).put("title", title)
                    .put("state", state).put("error", error == null ? JSONObject.NULL : error)
                    .put("size", size).put("confirmed", confirmed).put("restarted", restarted).put("target", target)
                    .put("visibility", visibility == null ? JSONObject.NULL : visibility)
                    .put("category", category == null ? JSONObject.NULL : category);
        }

        static Job of(JSONObject o) {
            Job j = new Job();
            j.id = o.optString("id"); j.url = o.optString("url"); j.file = o.optString("file"); j.title = o.optString("title");
            j.state = o.optString("state", UploadProgress.QUEUED); j.error = o.isNull("error") ? null : o.optString("error", null);
            j.size = o.optLong("size"); j.confirmed = o.optLong("confirmed"); j.sent = j.confirmed;
            j.restarted = o.optBoolean("restarted");
            j.target = o.optString("target", TARGET_SHARE);
            j.visibility = o.isNull("visibility") ? null : o.optString("visibility", null);
            j.category = o.isNull("category") ? null : o.optString("category", null);
            return j;
        }
    }

    interface Listener { void onUploadsChanged(); }
    private static final Set<Listener> listeners = new CopyOnWriteArraySet<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Live byte counts of the running job (preferences only hold confirmed bytes). */
    private static final ConcurrentHashMap<String, Long> liveSent = new ConcurrentHashMap<>();
    private static final Set<String> cancelled = ConcurrentHashMap.newKeySet();
    private static final Object lock = new Object();

    static volatile boolean active = false;               // the service thread is running in this process

    static void listen(Listener l) { listeners.add(l); }
    static void unlisten(Listener l) { listeners.remove(l); }
    private static void changed() { main.post(() -> { for (Listener l : listeners) l.onUploadsChanged(); }); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, MODE_PRIVATE); }

    /** The queue, running job first. Also converts a job saved by the first version (single keys). */
    static List<Job> jobs(Context c) {
        synchronized (lock) {
            SharedPreferences p = prefs(c);
            List<Job> out = new ArrayList<>();
            if (p.getString("id", null) != null) {                     // version 1 kept one job in plain keys
                Job j = new Job();
                j.id = p.getString("id", null); j.url = p.getString("url", null); j.file = p.getString("file", null);
                j.title = p.getString("title", ""); j.size = j.file == null ? 0 : new File(j.file).length();
                out.add(j);
                p.edit().remove("id").remove("url").remove("file").remove("title").apply();
                save(c, out);
            }
            try {
                JSONArray a = new JSONArray(p.getString("jobs", "[]"));
                for (int i = 0; i < a.length(); i++) out.add(Job.of(a.getJSONObject(i)));
            } catch (JSONException ignored) {}
            for (Job j : out) { Long s = liveSent.get(j.id); if (s != null && s >= j.confirmed) j.sent = s; }
            return out;
        }
    }

    private static void save(Context c, List<Job> js) {
        synchronized (lock) {
            JSONArray a = new JSONArray();
            for (Job j : js) try { a.put(j.json()); } catch (JSONException ignored) {}
            prefs(c).edit().putString("jobs", a.toString()).apply();
        }
        changed();
    }

    private static void update(Context c, Job job) {
        synchronized (lock) {
            List<Job> js = jobs(c);
            for (int i = 0; i < js.size(); i++) if (js.get(i).id.equals(job.id)) js.set(i, job);
            save(c, js);
        }
    }

    private static void remove(Context c, String id) {
        synchronized (lock) {
            List<Job> js = jobs(c);
            js.removeIf(j -> j.id.equals(id));
            save(c, js);
        }
        liveSent.remove(id);
    }

    /** The last finished or failed upload, for the Upload screen: {title, state, error}. */
    static JSONObject last(Context c) {
        try { return new JSONObject(prefs(c).getString("last", "{}")); } catch (JSONException e) { return new JSONObject(); }
    }

    private static void setLast(Context c, Job j) {
        try {
            prefs(c).edit().putString("last", new JSONObject().put("id", j.id).put("title", j.title).put("state", j.state)
                    .put("error", j.error == null ? JSONObject.NULL : j.error).toString()).apply();
        } catch (JSONException ignored) {}
        changed();
    }

    /**
     * Community videos whose upload failed for good (most recent last, up to 50): a post that has one
     * says so instead of "Processing…" forever. Kept beyond `last`, which only holds one upload.
     */
    static boolean mediaFailed(Context c, String mediaId) {
        if (mediaId == null) return false;
        if (job(c, mediaId) != null) return false;                       // queued or running again
        return UploadProgress.failedMedia(prefs(c).getString("failedMedia", "[]")).contains(mediaId);
    }

    private static void markMediaFailed(Context c, String id) {
        synchronized (lock) {
            SharedPreferences p = prefs(c);
            p.edit().putString("failedMedia", UploadProgress.addFailedMedia(p.getString("failedMedia", "[]"), id, 50)).apply();
        }
    }

    static void clearLast(Context c) { prefs(c).edit().remove("last").apply(); changed(); }

    /** Files that a queued upload still needs (the 7-day clean-up keeps them). */
    static Set<String> filesInUse(Context c) {
        Set<String> s = new java.util.HashSet<>();
        for (Job j : jobs(c)) s.add(j.file);
        return s;
    }

    // ---------------------------------------------------------------- commands

    /** Queues one upload and starts the service. */
    static void start(Context c, String videoId, String uploadUrl, File file, String title) { start(c, videoId, uploadUrl, file, title, TARGET_SHARE); }

    /** target: TARGET_SHARE or TARGET_MEDIA (a community video; id is then its media id). */
    static void start(Context c, String id, String uploadUrl, File file, String title, String target) {
        start(c, id, uploadUrl, file, title, target, null, null);
    }

    /** A shared recording with its visibility and category, so the Videos tab can show it as soon as it is uploaded. */
    static void start(Context c, String id, String uploadUrl, File file, String title, String target, String visibility, String category) {
        Job j = new Job();
        j.id = id; j.url = uploadUrl; j.file = file.getAbsolutePath(); j.title = title; j.size = file.length(); j.target = target;
        j.visibility = visibility; j.category = category;
        if (!j.media()) VideoCache.markStale(VideoCache.MINE);          // the server lists it as "uploading" already
        synchronized (lock) { List<Job> js = jobs(c); js.add(j); save(c, js); }
        resume(c);
    }

    static boolean pending(Context c) { return !jobs(c).isEmpty(); }

    /** The queued or running job with this id, or null (finished, failed or cancelled). */
    static Job job(Context c, String id) {
        for (Job j : jobs(c)) if (j.id.equals(id)) return j;
        return null;
    }

    /** Starts (or wakes) the service when something is queued. */
    static void resume(Context c) {
        if (!pending(c)) return;
        androidx.core.content.ContextCompat.startForegroundService(c, new Intent(c, UploadService.class));
    }

    /** Re-checks the network rule of a waiting upload (the Wi-Fi-only option changed). */
    static void nudge(Context c) { synchronized (wake) { wake.notifyAll(); } }
    private static final Object wake = new Object();

    /** Cancels a queued or running upload; the server's row is deleted too. */
    static void cancel(Context c, String id) {
        cancelled.add(id);
        Context app = c.getApplicationContext();
        boolean running = active && !jobs(c).isEmpty() && jobs(c).get(0).id.equals(id);
        Job j = job(c, id);
        boolean media = j != null && j.media();
        if (!running) { remove(app, id); cancelled.remove(id); if (j != null) dropCopy(j); }
        if (!media) VideoCache.remove(id);                                // its card (placeholder or "uploading") goes at once
        // A community video that is never attached is purged by the server after 24 hours.
        if (!media) new Thread(() -> { try { new Account(app).deleteVideo(id); } catch (Account.ApiError ignored) {} }, "upload-cancel").start();
        nudge(c);
    }

    // ---------------------------------------------------------------- service

    private volatile boolean busy = false;
    private long lastNote = 0;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, Lang.str(this, R.string.up_channel), NotificationManager.IMPORTANCE_LOW));
        List<Job> js = jobs(this);
        Notification n = note(js.isEmpty() ? null : js.get(0), true);
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTE, n);
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) cancel(this, intent.getStringExtra("id"));
        if (!busy) { busy = true; active = true; new Thread(this::run, "tus-upload").start(); }
        return START_NOT_STICKY;
    }

    private Notification note(Job j, boolean ongoing) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, UploadActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat).setContentTitle(j == null ? Lang.str(this, R.string.up_title) : j.title)
                .setOnlyAlertOnce(true).setContentIntent(open).setOngoing(ongoing);
        if (j == null) return b.setContentText(Lang.str(this, R.string.up_title)).build();
        b.setContentText(UploadProgress.label(this, j.state, j.percent(), j.error));
        if (ongoing) {
            b.setProgress(100, j.percent(), false);
            PendingIntent cancel = PendingIntent.getService(this, j.id.hashCode(),
                    new Intent(this, UploadService.class).setAction(ACTION_CANCEL).putExtra("id", j.id),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(0, Lang.str(this, R.string.up_cancel), cancel);
        }
        return b.build();
    }

    private void show(Job j, boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastNote < 500) return;                       // the system drops faster updates anyway
        lastNote = now;
        getSystemService(NotificationManager.class).notify(NOTE, note(j, true));
    }

    private static final class Cancelled extends Exception {}
    private static final class Expired extends Exception {}

    /** A 4xx from Cloudflare other than 404/410: the address may be dead in a way tus does not name. */
    private static final class Rejected extends IOException { Rejected(String m) { super(m); } }

    private void run() {
        long backoff = 2000;
        int rejects = 0;                                   // 4xx answers in a row; 3 → treat the address as expired
        while (true) {
            List<Job> js = jobs(this);
            if (js.isEmpty()) break;
            Job j = js.get(0);
            try {
                if (cancelled.remove(j.id)) throw new Cancelled();
                if (rejects >= 3) { rejects = 0; throw new Expired(); }
                File f = new File(j.file);
                if (!f.exists()) {
                    j.state = UploadProgress.FAILED; j.error = Lang.str(this, R.string.up_err_file);
                    finish(j);
                    if (!j.media()) try { new Account(this).deleteVideo(j.id); } catch (Account.ApiError ignored) {}
                    continue;
                }
                if (j.size <= 0) j.size = f.length();
                waitForNetwork(j);
                j.state = UploadProgress.UPLOADING; update(this, j); show(j, true);
                send(j, f);
                j.state = UploadProgress.PROCESSING; j.sent = j.confirmed = j.size;
                if (!j.media()) try { new Account(this).refresh(j.id); } catch (Account.ApiError ignored) {}    // the webhook does it too
                finish(j);
                backoff = 2000; rejects = 0;
            } catch (Cancelled c) {
                rejects = 0;
                remove(this, j.id);
                dropCopy(j);
            } catch (Expired e) {
                if (j.media()) {                     // no renewal for community videos: pick it again
                    j.state = UploadProgress.FAILED; j.error = Lang.str(this, R.string.cm_err_expired);
                    finish(j);
                    continue;
                }
                try {
                    JSONObject r = new Account(this).renewUploadUrl(j.id, j.size, new File(j.file).getName());
                    j.url = r.getString("uploadUrl"); j.confirmed = 0; j.sent = 0; j.restarted = true;
                    liveSent.remove(j.id);
                    update(this, j);
                } catch (Account.ApiError ae) {
                    if ("ALREADY_UPLOADED".equals(ae.code)) { j.state = UploadProgress.PROCESSING; finish(j); }
                    else if (ae.status == 0 || ae.status >= 500) { sleep(backoff); backoff = Math.min(backoff * 2, 60_000); }
                    else { j.state = UploadProgress.FAILED; j.error = AccountActivity.errorText(this, ae); finish(j); }
                } catch (JSONException je) { sleep(backoff); backoff = Math.min(backoff * 2, 60_000); }
            } catch (IOException e) {
                rejects = e instanceof Rejected ? rejects + 1 : 0;
                android.util.Log.w("UploadService", "chunk failed, will retry: " + e.getMessage());
                j.sent = j.confirmed; liveSent.put(j.id, j.confirmed);           // back to what Cloudflare confirmed
                j.state = UploadProgress.WAITING_NET; update(this, j); show(j, true);
                sleep(backoff);
                backoff = Math.min(backoff * 2, 60_000);
            }
        }
        busy = false; active = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    /** Removes the job, remembers how it ended and leaves a notification that can be swiped away. */
    private void finish(Job j) {
        remove(this, j.id);
        dropCopy(j);
        if (j.media() && UploadProgress.FAILED.equals(j.state)) markMediaFailed(this, j.id);
        if (!j.media() && UploadProgress.PROCESSING.equals(j.state))      // on top of Mine (and the feed if public) at once
            VideoCache.uploaded(VideoCache.placeholder(j.id, j.title, j.visibility, j.category, System.currentTimeMillis()));
        setLast(this, j);
        getSystemService(NotificationManager.class).notify(NOTE + 1, note(j, false));
    }

    /**
     * Videos picked from the phone are copied into files/community (community posts) or files/picked
     * (the share section) for the upload; the copy goes once it is done. Chalk Cage recordings stay.
     */
    static final String PICKED_DIR = "picked";

    static void dropCopy(Job j) {
        File f = new File(j.file);
        File dir = f.getParentFile();
        if (dir != null && ("community".equals(dir.getName()) || PICKED_DIR.equals(dir.getName()))) f.delete();
    }

    private void sleep(long ms) {
        synchronized (wake) { try { wake.wait(ms); } catch (InterruptedException ignored) {} }
    }

    private boolean wifiOnly() { return RecordController.prefs(this).getBoolean("wifiOnly", false); }

    /** Blocks until there is a network the job may use; shows "Waiting for connection / Wi-Fi". */
    private void waitForNetwork(Job j) throws Cancelled {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { synchronized (wake) { wake.notifyAll(); } }
            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { synchronized (wake) { wake.notifyAll(); } }
        };
        boolean registered = false;
        try {
            while (true) {
                if (cancelled.remove(j.id)) throw new Cancelled();
                NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
                boolean online = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                boolean allowed = online && (!wifiOnly() || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
                if (allowed) return;
                String st = online ? UploadProgress.WAITING_WIFI : UploadProgress.WAITING_NET;
                if (!st.equals(j.state)) { j.state = st; update(this, j); show(j, true); }
                if (!registered) { cm.registerDefaultNetworkCallback(cb); registered = true; }
                sleep(30_000);
            }
        } finally { if (registered) try { cm.unregisterNetworkCallback(cb); } catch (Exception ignored) {} }
    }

    private long offset(String url) throws IOException, Expired {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("HEAD");
            c.setRequestProperty("Tus-Resumable", "1.0.0");
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            int st = c.getResponseCode();
            if (UploadProgress.expired(st)) throw new Expired();
            if (st >= 400 && st < 500) throw new Rejected("tus HEAD " + st);
            if (st >= 400) throw new IOException("tus HEAD " + st);
            String o = c.getHeaderField("Upload-Offset");
            return o == null ? 0 : Long.parseLong(o);
        } finally { c.disconnect(); }
    }

    private void send(Job j, File f) throws IOException, Expired, Cancelled {
        long size = j.size, off = offset(j.url);
        j.confirmed = j.sent = off; liveSent.put(j.id, off); update(this, j);
        byte[] buf = new byte[CHUNK];
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            while (off < size) {
                in.seek(off);
                int n = (int) Math.min(CHUNK, size - off);
                in.readFully(buf, 0, n);
                HttpURLConnection c = (HttpURLConnection) new URL(j.url).openConnection();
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
                    try (OutputStream o = c.getOutputStream()) {
                        for (int w = 0; w < n; w += SLICE) {
                            if (cancelled.remove(j.id)) throw new Cancelled();
                            int len = Math.min(SLICE, n - w);
                            o.write(buf, w, len);
                            j.sent = off + w + len; liveSent.put(j.id, j.sent);
                            changed(); show(j, false);
                        }
                    }
                    int st = c.getResponseCode();
                    if (UploadProgress.expired(st)) throw new Expired();
                    if (st == 409 || st == 423) throw new IOException("tus " + st);    // offset mismatch or locked: HEAD again
                    if (st >= 400 && st < 500) throw new Rejected("tus " + st);
                    if (st != 204 && st != 200) throw new IOException("tus " + st);
                    String next = c.getHeaderField("Upload-Offset");
                    off = next != null ? Long.parseLong(next) : off + n;
                } finally { c.disconnect(); }
                j.confirmed = j.sent = off; liveSent.put(j.id, off);
                update(this, j); show(j, false);
            }
        }
    }
}
