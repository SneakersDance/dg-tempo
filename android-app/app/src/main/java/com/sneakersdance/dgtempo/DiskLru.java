package com.sneakersdance.dgtempo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;

/**
 * A small least-recently-used file cache (Thumbs: stills by video id, ~50 MB in the app's cache
 * folder, which Android may also empty). Use is tracked by the file's modified time; going over the
 * limit drops the oldest files down to 80 % of it. Plain java.io, tested in VideoCacheTest.
 */
final class DiskLru {
    private final File dir;
    private final long max;
    private long size = -1;                   // bytes on disk, counted on first use

    DiskLru(File dir, long maxBytes) { this.dir = dir; this.max = maxBytes; }

    /** A key as a file name: ids are [A-Za-z0-9_-]; anything else is hashed. */
    static String name(String key) {
        if (key.matches("[A-Za-z0-9_-]{1,100}")) return key;
        return "h" + Integer.toHexString(key.hashCode()) + "_" + Integer.toHexString(key.length());
    }

    synchronized byte[] get(String key) {
        File f = new File(dir, name(key));
        if (!f.isFile()) return null;
        try {
            byte[] b = Files.readAllBytes(f.toPath());
            f.setLastModified(System.currentTimeMillis());
            return b;
        } catch (IOException e) { return null; }
    }

    synchronized void put(String key, byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > max) return;
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        count();
        File f = new File(dir, name(key)), tmp = new File(dir, name(key) + ".tmp");
        long had = f.isFile() ? f.length() : 0;
        try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(bytes); }
        catch (IOException e) { tmp.delete(); return; }
        if (!tmp.renameTo(f)) { tmp.delete(); return; }
        f.setLastModified(System.currentTimeMillis());
        size += bytes.length - had;
        if (size > max) trim(max * 8 / 10);
    }

    synchronized void clear() {
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        size = 0;
    }

    synchronized long size() { count(); return size; }

    private void count() {
        if (size >= 0) return;
        size = 0;
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) size += f.length();
    }

    private void trim(long to) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        Arrays.sort(fs, Comparator.comparingLong(File::lastModified));
        for (File f : fs) {
            if (size <= to) break;
            long l = f.length();
            if (f.delete()) size -= l;
        }
    }
}
