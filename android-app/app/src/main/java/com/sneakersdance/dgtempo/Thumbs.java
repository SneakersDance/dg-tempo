package com.sneakersdance.dgtempo;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads thumbnails (signed, short-lived image addresses from the API) with a small memory cache and
 * a ~50 MB disk cache (DiskLru in the app's cache folder), both keyed by video id, so stills survive
 * a restart and a list read back from disk (which has no addresses) still has its pictures.
 */
final class Thumbs {
    private Thumbs() {}

    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private static final ExecutorService pool = Executors.newFixedThreadPool(3);
    private static final Handler main = new Handler(Looper.getMainLooper());
    static final long DISK_BYTES = 50L * 1024 * 1024;
    private static volatile DiskLru disk;

    private static DiskLru disk(android.content.Context c) {
        if (disk == null) synchronized (Thumbs.class) {
            if (disk == null) disk = new DiskLru(new java.io.File(c.getApplicationContext().getCacheDir(), "thumbs"), DISK_BYTES);
        }
        return disk;
    }

    /** Sign-out: another member's stills don't stay on the phone. */
    static void clear(android.content.Context c) {
        cache.evictAll(); big.evictAll();
        DiskLru d = disk(c);
        pool.execute(d::clear);
    }

    /** Shows the picture for `key` (e.g. the video id; signed addresses change each time) from `url`; memory cache only. */
    static void load(ImageView v, String key, String url) { load(v, key, url, false); }

    /**
     * Shared-video stills: also kept on disk under `key`, and shown from there even without an
     * address (a list read back from disk has none until its refresh).
     */
    static void loadKept(ImageView v, String key, String url) { load(v, key, url, true); }

    private static void load(ImageView v, String key, String url, boolean keep) {
        v.setTag(key);
        Bitmap b = cache.get(key);
        v.setImageBitmap(b);
        boolean noUrl = url == null || url.isEmpty();
        if (b != null || noUrl && !keep) return;
        DiskLru d = keep ? disk(v.getContext()) : null;
        pool.execute(() -> {
            byte[] bytes = d == null ? null : d.get(key);
            if (bytes == null && !noUrl) { bytes = download(url); if (bytes != null && d != null) d.put(key, bytes); }
            if (bytes == null && !noUrl) { bytes = download(url); if (bytes != null) d.put(key, bytes); }
            Bitmap got = decode(bytes);
            if (got == null) return;
            cache.put(key, got);
            main.post(() -> { if (key.equals(v.getTag())) v.setImageBitmap(got); });
        });
    }

    /** Full-screen pictures: a separate cache so they don't push out every thumbnail; decoded no larger than maxPx. */
    private static final LruCache<String, Bitmap> big = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    static void loadBig(ImageView v, String key, String url, int maxPx) {
        v.setTag(key);
        Bitmap b = big.get(key);
        v.setImageBitmap(b);
        if (b != null || url == null || url.isEmpty()) return;
        pool.execute(() -> {
            Bitmap got = fetchScaled(url, maxPx);
            if (got == null) return;
            big.put(key, got);
            main.post(() -> { if (key.equals(v.getTag())) v.setImageBitmap(got); });
        });
    }

    private static Bitmap fetchScaled(String url, int maxPx) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "DGTempo");
            if (c.getResponseCode() != 200) return null;
            byte[] bytes;
            try (InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int r; (r = in.read(buf)) > 0; ) o.write(buf, 0, r);
                bytes = o.toByteArray();
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2;
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, d);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        } finally { if (c != null) c.disconnect(); }
    }

    private static byte[] download(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "DGTempo");
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int r; (r = in.read(buf)) > 0; ) o.write(buf, 0, r);
                return o.toByteArray();
            }
        } catch (Exception e) {
            return null;
        } finally { if (c != null) c.disconnect(); }
    }

    private static Bitmap decode(byte[] bytes) {
        if (bytes == null) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        } catch (OutOfMemoryError e) { return null; }
    }
}
