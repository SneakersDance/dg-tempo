package com.sneakersdance.dgtempo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The Videos tab's lists, kept between visits (docs/fix-plans/2-videos-tab-cache.md): one entry per
 * list and category ("feed" × category, "saved", "mine"), holding the items loaded so far, the next
 * cursor, when page 1 was last fetched and whether the app knows it is out of date. The tab draws an
 * entry at once and refreshes page 1 in the background (stale-while-revalidate); a refresh is
 * merged in, never a clear-and-reload. The app's own actions (save, delete, upload) patch every
 * entry at once and can be undone if the server says no.
 *
 * Static, so it outlives the activity; thread-safe (the upload service writes from its own thread).
 * Pure logic on org.json, tested on the plain JVM in VideoCacheTest; the disk copy and the Android
 * main-thread hop live in VideosTab / VideoCacheStore.
 */
final class VideoCache {
    private VideoCache() {}

    /** An entry older than this is refreshed when shown. */
    static final long MAX_AGE_MS = 30_000;
    /** Signed thumbnail addresses are good for about an hour: past this, ask for a full page again instead of a 304. */
    static final long URL_AGE_MS = 45 * 60_000;

    static final class Entry {
        final List<JSONObject> items = new ArrayList<>();
        String cursor;
        /** When page 1 was last confirmed by the server (0: never, e.g. read back from disk). */
        long fetchedAt;
        /** When the items' signed addresses were last handed out (a 200, not a 304). */
        long urlsAt;
        boolean stale;
        /** The server's ETag for page 1, sent back as If-None-Match. */
        String etag;
        /** Page 1 without its items: notices such as `unlocked` and `qualifies`. */
        JSONObject meta = new JSONObject();

        boolean more() { return cursor != null; }

        Entry copy() {
            Entry e = new Entry();
            e.items.addAll(items);
            e.cursor = cursor; e.fetchedAt = fetchedAt; e.urlsAt = urlsAt; e.stale = stale; e.etag = etag; e.meta = meta;
            return e;
        }
    }

    interface Listener { void onVideosChanged(String key); }

    private static final Map<String, Entry> entries = new HashMap<>();
    private static final Set<Listener> listeners = new CopyOnWriteArraySet<>();
    /** Where listeners are called; VideosTab sets the main thread. Tests run them in place. */
    static volatile Executor notifier = Runnable::run;

    static void listen(Listener l) { listeners.add(l); }
    static void unlisten(Listener l) { listeners.remove(l); }

    private static void changed(String key) {
        notifier.execute(() -> { for (Listener l : listeners) l.onVideosChanged(key); });
    }

    // ---------------------------------------------------------------- keys

    static final String FEED = "feed", SAVED = "saved", MINE = "mine";

    /** "feed", "feed:chalk_cage", "saved", "mine"; only the feed has categories. */
    static String key(String list, String category) {
        return FEED.equals(list) && category != null ? list + ":" + TempoCategory.parse(category) : list;
    }

    static String listOf(String key) { int i = key.indexOf(':'); return i < 0 ? key : key.substring(0, i); }

    // ---------------------------------------------------------------- reading

    /** A copy of the entry, or null when nothing is cached. */
    static synchronized Entry get(String key) {
        Entry e = entries.get(key);
        return e == null ? null : e.copy();
    }

    static synchronized boolean has(String key) { return entries.containsKey(key); }

    /** True when the entry must be refetched before it can be trusted: missing, marked stale or older than MAX_AGE_MS. */
    static synchronized boolean needsRefresh(String key, long now) {
        Entry e = entries.get(key);
        return e == null || e.stale || now - e.fetchedAt >= MAX_AGE_MS;
    }

    /** The ETag to send with a page-1 request, or null (nothing cached, or its signed addresses are getting old). */
    static synchronized String ifNoneMatch(String key, long now) {
        Entry e = entries.get(key);
        if (e == null || e.etag == null || e.items.isEmpty() && e.meta.length() == 0) return null;
        return now - e.urlsAt < URL_AGE_MS ? e.etag : null;
    }

    // ---------------------------------------------------------------- server answers

    /**
     * A page-1 answer: 304 keeps the list as it is (and confirms it fresh); a 200 is merged in.
     * Returns the number of videos that are new on top (for the "N new videos" chip), 0 on a 304.
     */
    static int page1(String key, int status, JSONObject body, String etag, long now) {
        if (status == 304) { notModified(key, now); return 0; }
        return merge(key, items(body), nextCursor(body), meta(body), etag, now);
    }

    static synchronized void notModified(String key, long now) {
        Entry e = entries.get(key);
        if (e == null) return;
        e.fetchedAt = now; e.stale = false;
    }

    /**
     * Merges a fresh page 1 into what is cached:
     * - videos the cache did not have go on top, in the server's order;
     * - videos it had are replaced by the server's copy (title, thumbnail, state);
     * - videos from the cached page-1 range that are no longer there are dropped;
     * - videos further down (pages 2+, already loaded) are kept, and so is the cursor to them.
     * No overlap at all (everything is new, or the cache was empty) replaces the list and its cursor.
     * Returns how many videos are new.
     */
    static int merge(String key, List<JSONObject> page, String nextCursor, JSONObject meta, String etag, long now) {
        int added;
        boolean differs;
        synchronized (VideoCache.class) {
            Entry e = entries.get(key);
            if (e == null) { e = new Entry(); entries.put(key, e); }
            List<JSONObject> old = new ArrayList<>(e.items);
            Map<String, Integer> oldAt = new HashMap<>();
            for (int i = 0; i < old.size(); i++) oldAt.put(id(old.get(i)), i);
            Set<String> fresh = new HashSet<>();
            int last = -1;
            added = 0;
            for (JSONObject v : page) {
                fresh.add(id(v));
                Integer at = oldAt.get(id(v));
                if (at == null) added++;
                else last = Math.max(last, at);
            }
            List<JSONObject> out = new ArrayList<>(dedupe(page));
            if (last < 0) {
                e.cursor = nextCursor;
                added = old.isEmpty() ? 0 : added;                    // a first load has nothing "new"
            } else {
                for (int i = last + 1; i < old.size(); i++) if (!fresh.contains(id(old.get(i)))) out.add(old.get(i));
                if (last + 1 >= old.size()) e.cursor = nextCursor;     // nothing loaded past page 1: the server's cursor
            }
            if (meta == null) meta = new JSONObject();
            differs = !same(old, out) || !e.meta.toString().equals(meta.toString());
            e.items.clear(); e.items.addAll(out);
            e.meta = meta;
            e.fetchedAt = now; e.urlsAt = now; e.stale = false; e.etag = etag;
        }
        if (differs) changed(key);
        return added;
    }

    /** A further page (from the cursor): appended, skipping any video already in the list. */
    static void append(String key, List<JSONObject> page, String nextCursor) {
        synchronized (VideoCache.class) {
            Entry e = entries.get(key);
            if (e == null) return;
            Set<String> have = new HashSet<>();
            for (JSONObject v : e.items) have.add(id(v));
            for (JSONObject v : page) if (have.add(id(v))) e.items.add(v);
            e.cursor = nextCursor;
        }
        changed(key);
    }

    /** Puts a copy read from disk in place, unless the memory already has one. It counts as stale: refreshed when shown. */
    static void restore(String key, List<JSONObject> items, String cursor, JSONObject meta) {
        synchronized (VideoCache.class) {
            if (entries.containsKey(key)) return;
            Entry e = new Entry();
            e.items.addAll(dedupe(items));
            e.cursor = cursor; e.meta = meta == null ? new JSONObject() : meta;
            e.stale = true;
            entries.put(key, e);
        }
        changed(key);
    }

    // ---------------------------------------------------------------- the app's own changes

    /** Takes back an optimistic change. */
    interface Undo { void undo(); }

    static final Undo NOTHING = () -> {};

    /** Marks one list (all of its categories, for the feed) out of date: refreshed when next shown. */
    static synchronized void markStale(String list) {
        for (Map.Entry<String, Entry> m : entries.entrySet()) if (listOf(m.getKey()).equals(list)) m.getValue().stale = true;
    }

    static synchronized void markAllStale() { for (Entry e : entries.values()) e.stale = true; }

    /** Changes video `id` in every list it is in (fn edits a copy). Undo puts each old copy back. */
    static Undo patch(String id, Consumer<JSONObject> fn) {
        Map<String, JSONObject> before = new LinkedHashMap<>();
        synchronized (VideoCache.class) {
            for (Map.Entry<String, Entry> m : entries.entrySet()) {
                List<JSONObject> items = m.getValue().items;
                for (int i = 0; i < items.size(); i++) {
                    if (!id.equals(id(items.get(i)))) continue;
                    JSONObject was = items.get(i), now = copy(was);
                    fn.accept(now);
                    items.set(i, now);
                    before.put(m.getKey(), was);
                }
            }
        }
        for (String k : before.keySet()) changed(k);
        return () -> {
            synchronized (VideoCache.class) {
                for (Map.Entry<String, JSONObject> b : before.entrySet()) {
                    Entry e = entries.get(b.getKey());
                    if (e == null) continue;
                    for (int i = 0; i < e.items.size(); i++) if (id.equals(id(e.items.get(i)))) e.items.set(i, b.getValue());
                }
            }
            for (String k : before.keySet()) changed(k);
        };
    }

    /** Takes video `id` out of every list. Undo puts it back where it was. */
    static Undo remove(String id) { return remove(id, null); }

    /** Takes video `id` out of one list (null: every list). */
    static Undo remove(String id, String onlyList) {
        Map<String, Object[]> gone = new LinkedHashMap<>();          // key → {index, item}
        synchronized (VideoCache.class) {
            for (Map.Entry<String, Entry> m : entries.entrySet()) {
                if (onlyList != null && !listOf(m.getKey()).equals(onlyList)) continue;
                List<JSONObject> items = m.getValue().items;
                for (int i = 0; i < items.size(); i++) {
                    if (!id.equals(id(items.get(i)))) continue;
                    gone.put(m.getKey(), new Object[]{i, items.remove(i)});
                    break;
                }
            }
        }
        for (String k : gone.keySet()) changed(k);
        return () -> {
            synchronized (VideoCache.class) {
                for (Map.Entry<String, Object[]> g : gone.entrySet()) {
                    Entry e = entries.get(g.getKey());
                    if (e == null || indexOf(e.items, id) >= 0) continue;
                    e.items.add(Math.min((Integer) g.getValue()[0], e.items.size()), (JSONObject) g.getValue()[1]);
                }
            }
            for (String k : gone.keySet()) changed(k);
        };
    }

    /**
     * Puts a video on top of one list entry (replacing its old copy there, if any). Nothing happens
     * to a list that is not cached: it is fetched with the video in it anyway. Undo takes it out again
     * (or puts the old copy back).
     */
    static Undo prepend(String key, JSONObject item) {
        String id = id(item);
        JSONObject[] was = {null};
        int[] wasAt = {-1};
        synchronized (VideoCache.class) {
            Entry e = entries.get(key);
            if (e == null) return NOTHING;
            int at = indexOf(e.items, id);
            if (at >= 0) { wasAt[0] = at; was[0] = e.items.remove(at); }
            e.items.add(0, item);
        }
        changed(key);
        return () -> {
            synchronized (VideoCache.class) {
                Entry e = entries.get(key);
                if (e == null) return;
                int at = indexOf(e.items, id);
                if (at >= 0) e.items.remove(at);
                if (was[0] != null) e.items.add(Math.min(wasAt[0], e.items.size()), was[0]);
            }
            changed(key);
        };
    }

    /**
     * Save or unsave (Watch screen): the `saved` flag flips in every list, and the video goes on top
     * of Saved or comes out of it. Undo reverses all of it.
     */
    static Undo setSaved(JSONObject video, boolean saved) {
        String id = id(video);
        Undo flag = patch(id, v -> put(v, "saved", saved));
        Undo list;
        if (saved) { JSONObject v = copy(video); put(v, "saved", true); list = prepend(SAVED, v); }
        else list = remove(id, SAVED);
        return () -> { list.undo(); flag.undo(); };
    }

    /**
     * An upload reached the server ("processing"): a placeholder goes on top of Mine, and of the
     * feed (all, and its own category) when it is public. The next refresh brings the real one.
     */
    static Undo uploaded(JSONObject placeholder) {
        List<Undo> us = new ArrayList<>();
        us.add(prepend(MINE, placeholder));
        if ("public".equals(placeholder.optString("visibility"))) {
            us.add(prepend(key(FEED, null), placeholder));
            us.add(prepend(key(FEED, TempoCategory.of(placeholder)), placeholder));
        }
        markStale(MINE);
        return () -> { for (Undo u : us) u.undo(); };
    }

    /** The placeholder for a finished upload, as the list API would show it. */
    static JSONObject placeholder(String id, String title, String visibility, String category, long now) {
        JSONObject v = new JSONObject();
        put(v, "id", id); put(v, "title", title == null ? "" : title); put(v, "status", "processing");
        put(v, "mine", true); put(v, "saved", false);
        put(v, "visibility", visibility == null ? "public" : visibility);
        put(v, "category", TempoCategory.parse(category));
        put(v, "thumbnailUrl", JSONObject.NULL);
        put(v, "createdAt", java.time.Instant.ofEpochMilli(now).toString());
        return v;
    }

    /** Sign-out or another account: everything goes. */
    static void clear() {
        List<String> keys;
        synchronized (VideoCache.class) { keys = new ArrayList<>(entries.keySet()); entries.clear(); }
        for (String k : keys) changed(k);
    }

    // ---------------------------------------------------------------- disk copy (page 1, no signed addresses)

    /** Fields that hold signed, short-lived addresses: never written to disk. */
    static final String[] SIGNED = {"thumbnailUrl", "hls", "playbackUrl", "previewUrl"};

    /** The first `n` items of an entry as JSON for the disk, with every signed address taken out. */
    static synchronized String toDisk(String key, int n) {
        Entry e = entries.get(key);
        if (e == null) return null;
        try {
            JSONArray a = new JSONArray();
            for (int i = 0; i < Math.min(n, e.items.size()); i++) a.put(unsigned(e.items.get(i)));
            // the cursor of a shortened list would skip videos: keep it only when nothing was cut
            String cursor = e.items.size() <= n ? e.cursor : null;
            boolean cut = e.items.size() > n;
            return new JSONObject().put("items", a).put("nextCursor", cursor == null ? JSONObject.NULL : cursor)
                    .put("cut", cut).put("meta", e.meta).toString();
        } catch (JSONException ex) { return null; }
    }

    /** Reads what toDisk wrote back into the cache (as old, so it is refreshed at once). */
    static boolean fromDisk(String key, String text) {
        if (text == null || text.isEmpty()) return false;
        try {
            JSONObject o = new JSONObject(text);
            List<JSONObject> items = items(o);
            // a cut list has no cursor: the first refresh's merge brings the right one
            restore(key, items, nextCursor(o), o.optJSONObject("meta"));
            return true;
        } catch (JSONException ex) { return false; }
    }

    static JSONObject unsigned(JSONObject v) {
        JSONObject c = copy(v);
        for (String f : SIGNED) c.remove(f);
        JSONObject up = c.optJSONObject("uploader");
        if (up != null) { up = copy(up); up.remove("avatarUrl"); put(c, "uploader", up); }
        return c;
    }

    // ---------------------------------------------------------------- helpers

    static String id(JSONObject v) { return v == null ? "" : v.optString("id", ""); }

    static List<JSONObject> items(JSONObject body) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = body == null ? null : body.optJSONArray("items");
        if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject v = a.optJSONObject(i); if (v != null) out.add(v); }
        return out;
    }

    static String nextCursor(JSONObject body) {
        return body == null || body.isNull("nextCursor") ? null : body.optString("nextCursor", null);
    }

    static JSONObject meta(JSONObject body) {
        JSONObject m = new JSONObject();
        if (body == null) return m;
        for (java.util.Iterator<String> it = body.keys(); it.hasNext(); ) {
            String k = it.next();
            if (!"items".equals(k) && !"nextCursor".equals(k)) put(m, k, body.opt(k));
        }
        return m;
    }

    private static List<JSONObject> dedupe(List<JSONObject> in) {
        Set<String> seen = new HashSet<>();
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject v : in) if (seen.add(id(v))) out.add(v);
        return out;
    }

    private static int indexOf(List<JSONObject> items, String id) {
        for (int i = 0; i < items.size(); i++) if (id.equals(id(items.get(i)))) return i;
        return -1;
    }

    private static boolean same(List<JSONObject> a, List<JSONObject> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).toString().equals(b.get(i).toString())) return false;
        return true;
    }

    static JSONObject copy(JSONObject v) {
        try { return new JSONObject(v.toString()); } catch (JSONException e) { return new JSONObject(); }
    }

    private static void put(JSONObject o, String k, Object v) {
        try { o.put(k, v); } catch (JSONException ignored) {}
    }
}
