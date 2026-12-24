package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The Videos tab's kept lists, their optimistic changes, 304s, the shared badge counts and the stills' disk cache (docs/fix-plans/2-videos-tab-cache.md). */
public class VideoCacheTest {
    private final List<String> heard = new ArrayList<>();
    private final VideoCache.Listener listener = heard::add;

    @Before public void setUp() { VideoCache.clear(); VideoCache.notifier = Runnable::run; VideoCache.listen(listener); Badges.clear(); }
    @After public void tearDown() { VideoCache.unlisten(listener); VideoCache.clear(); Badges.clear(); }

    private static JSONObject v(String id) throws Exception { return v(id, "t-" + id); }
    private static JSONObject v(String id, String title) throws Exception {
        return new JSONObject().put("id", id).put("title", title).put("status", "ready").put("saved", false)
                .put("thumbnailUrl", "https://img.example/" + id + "?token=secret");
    }
    private static List<JSONObject> vs(String... ids) throws Exception {
        List<JSONObject> l = new ArrayList<>();
        for (String id : ids) l.add(v(id));
        return l;
    }
    private static List<String> ids(String key) {
        List<String> out = new ArrayList<>();
        VideoCache.Entry e = VideoCache.get(key);
        if (e != null) for (JSONObject o : e.items) out.add(VideoCache.id(o));
        return out;
    }
    private static JSONObject page(String cursor, String... ids) throws Exception {
        JSONArray a = new JSONArray();
        for (String id : ids) a.put(v(id));
        return new JSONObject().put("items", a).put("nextCursor", cursor == null ? JSONObject.NULL : cursor);
    }

    // ---------------------------------------------------------------- keys and staleness

    @Test public void keysSplitTheFeedByCategoryOnly() {
        assertEquals("feed", VideoCache.key("feed", null));
        assertEquals("feed:chalk_cage", VideoCache.key("feed", "chalk_cage"));
        assertEquals("saved", VideoCache.key("saved", "chalk_cage"));
        assertEquals("feed", VideoCache.listOf("feed:video"));
    }

    @Test public void firstLoadFillsTheEntry() throws Exception {
        assertNull(VideoCache.get("feed"));
        assertTrue(VideoCache.needsRefresh("feed", 0));
        int added = VideoCache.merge("feed", vs("a", "b", "c"), "c1", null, "W/\"1\"", 1000);
        assertEquals(0, added);                                       // nothing is "new" on a first load
        assertEquals(Arrays.asList("a", "b", "c"), ids("feed"));
        assertEquals("c1", VideoCache.get("feed").cursor);
        assertEquals(Arrays.asList("feed"), heard);
    }

    @Test public void stalenessByAgeAndByFlag() throws Exception {
        VideoCache.merge("mine", vs("a"), null, null, null, 1000);
        assertFalse(VideoCache.needsRefresh("mine", 1000 + VideoCache.MAX_AGE_MS - 1));
        assertTrue(VideoCache.needsRefresh("mine", 1000 + VideoCache.MAX_AGE_MS));
        VideoCache.markStale("mine");
        assertTrue(VideoCache.needsRefresh("mine", 1001));
        VideoCache.merge("mine", vs("a"), null, null, null, 2000);
        assertFalse(VideoCache.needsRefresh("mine", 2001));
    }

    @Test public void markStaleCoversEveryFeedCategory() throws Exception {
        VideoCache.merge("feed", vs("a"), null, null, null, 1000);
        VideoCache.merge("feed:chalk_cage", vs("a"), null, null, null, 1000);
        VideoCache.merge("saved", vs("a"), null, null, null, 1000);
        VideoCache.markStale("feed");
        assertTrue(VideoCache.needsRefresh("feed", 1001));
        assertTrue(VideoCache.needsRefresh("feed:chalk_cage", 1001));
        assertFalse(VideoCache.needsRefresh("saved", 1001));
    }

    @Test public void clearEmptiesEverything() throws Exception {
        VideoCache.merge("feed", vs("a"), null, null, null, 1000);
        VideoCache.merge("mine", vs("b"), null, null, null, 1000);
        VideoCache.clear();
        assertNull(VideoCache.get("feed"));
        assertNull(VideoCache.get("mine"));
        assertTrue(VideoCache.needsRefresh("feed", 1001));
    }

    // ---------------------------------------------------------------- merge

    @Test public void mergeAddsNewOnTopUpdatesInPlaceAndDropsVanished() throws Exception {
        VideoCache.merge("feed", vs("a", "b", "c", "d"), "c1", null, null, 1000);
        // page 1 again: x and y are new, b changed title, c is gone; d is still the last of page 1
        List<JSONObject> p = new ArrayList<>(Arrays.asList(v("x"), v("y"), v("a"), v("b", "new title"), v("d")));
        int added = VideoCache.merge("feed", p, "c2", null, null, 2000);
        assertEquals(2, added);
        assertEquals(Arrays.asList("x", "y", "a", "b", "d"), ids("feed"));
        assertEquals("new title", VideoCache.get("feed").items.get(3).optString("title"));
        assertEquals("c2", VideoCache.get("feed").cursor);           // nothing loaded past page 1: the server's cursor
    }

    @Test public void mergeKeepsLaterPagesAndTheirCursor() throws Exception {
        VideoCache.merge("feed", vs("a", "b", "c"), "p2", null, null, 1000);
        VideoCache.append("feed", vs("d", "e", "f"), "p3");
        assertEquals("p3", VideoCache.get("feed").cursor);
        int added = VideoCache.merge("feed", vs("n", "a", "b"), "x2", null, null, 2000);
        assertEquals(1, added);
        // c fell to page 2 on the server: it stays (it is after the last page-1 match), as do d, e, f
        assertEquals(Arrays.asList("n", "a", "b", "c", "d", "e", "f"), ids("feed"));
        assertEquals("p3", VideoCache.get("feed").cursor);           // the cursor to page 4 still holds
    }

    @Test public void mergeWithNoOverlapReplaces() throws Exception {
        VideoCache.merge("feed", vs("a", "b"), "old", null, null, 1000);
        int added = VideoCache.merge("feed", vs("x", "y"), "new", null, null, 2000);
        assertEquals(2, added);
        assertEquals(Arrays.asList("x", "y"), ids("feed"));
        assertEquals("new", VideoCache.get("feed").cursor);
    }

    @Test public void mergeOfTheSameListIsSilent() throws Exception {
        VideoCache.merge("feed", vs("a", "b"), null, null, null, 1000);
        heard.clear();
        VideoCache.merge("feed", vs("a", "b"), null, null, null, 2000);
        assertTrue(heard.isEmpty());                                   // nothing to redraw
        assertFalse(VideoCache.needsRefresh("feed", 2001));
    }

    @Test public void mergeKeepsTheNotices() throws Exception {
        JSONObject body = page(null, "a").put("qualifies", false);
        VideoCache.page1("feed", 200, body, "W/\"e\"", 1000);
        assertFalse(VideoCache.get("feed").meta.optBoolean("qualifies", true));
        assertFalse(VideoCache.get("feed").meta.has("items"));
    }

    @Test public void appendSkipsDuplicates() throws Exception {
        VideoCache.merge("feed", vs("a", "b"), "p2", null, null, 1000);
        VideoCache.append("feed", vs("b", "c"), null);
        assertEquals(Arrays.asList("a", "b", "c"), ids("feed"));
        assertFalse(VideoCache.get("feed").more());
    }

    // ---------------------------------------------------------------- 304

    @Test public void notModifiedKeepsTheListAndConfirmsItFresh() throws Exception {
        VideoCache.page1("feed", 200, page("c1", "a", "b"), "W/\"abc\"", 1000);
        assertEquals("W/\"abc\"", VideoCache.ifNoneMatch("feed", 2000));
        heard.clear();
        int added = VideoCache.page1("feed", 304, new JSONObject(), null, 1000 + VideoCache.MAX_AGE_MS + 5);
        assertEquals(0, added);
        assertEquals(Arrays.asList("a", "b"), ids("feed"));           // an empty 304 body never empties the list
        assertEquals("c1", VideoCache.get("feed").cursor);
        assertFalse(VideoCache.needsRefresh("feed", 1000 + VideoCache.MAX_AGE_MS + 6));
        assertTrue(heard.isEmpty());
    }

    @Test public void noIfNoneMatchWithoutACopyOrWithOldAddresses() throws Exception {
        assertNull(VideoCache.ifNoneMatch("feed", 0));
        VideoCache.page1("feed", 200, page(null, "a"), null, 1000);
        assertNull(VideoCache.ifNoneMatch("feed", 1001));            // the server sent no ETag
        VideoCache.page1("feed", 200, page(null, "a"), "W/\"1\"", 1000);
        assertNull(VideoCache.ifNoneMatch("feed", 1000 + VideoCache.URL_AGE_MS));   // signed addresses getting old: a full page
        VideoCache.page1("feed", 304, new JSONObject(), null, 1000 + VideoCache.URL_AGE_MS - 10);
        assertNull(VideoCache.ifNoneMatch("feed", 1000 + VideoCache.URL_AGE_MS));   // a 304 hands out no new addresses
    }

    @Test public void notModifiedWithNothingCachedDoesNothing() {
        VideoCache.page1("feed", 304, new JSONObject(), null, 1000);
        assertNull(VideoCache.get("feed"));
    }

    // ---------------------------------------------------------------- the app's own changes

    @Test public void patchChangesEveryListAndUndoes() throws Exception {
        VideoCache.merge("feed", vs("a", "b"), null, null, null, 1000);
        VideoCache.merge("feed:video", vs("b"), null, null, null, 1000);
        VideoCache.Undo u = VideoCache.patch("b", o -> { try { o.put("title", "X"); } catch (Exception ignored) {} });
        assertEquals("X", VideoCache.get("feed").items.get(1).optString("title"));
        assertEquals("X", VideoCache.get("feed:video").items.get(0).optString("title"));
        u.undo();
        assertEquals("t-b", VideoCache.get("feed").items.get(1).optString("title"));
        assertEquals("t-b", VideoCache.get("feed:video").items.get(0).optString("title"));
    }

    @Test public void removeTakesItOutEverywhereAndUndoPutsItBack() throws Exception {
        VideoCache.merge("mine", vs("a", "b", "c"), null, null, null, 1000);
        VideoCache.merge("feed", vs("b", "z"), null, null, null, 1000);
        VideoCache.Undo u = VideoCache.remove("b");
        assertEquals(Arrays.asList("a", "c"), ids("mine"));
        assertEquals(Arrays.asList("z"), ids("feed"));
        u.undo();
        assertEquals(Arrays.asList("a", "b", "c"), ids("mine"));
        assertEquals(Arrays.asList("b", "z"), ids("feed"));
        u.undo();                                                      // twice is harmless: no duplicates
        assertEquals(Arrays.asList("a", "b", "c"), ids("mine"));
    }

    @Test public void prependGoesOnTopReplacingTheOldCopy() throws Exception {
        VideoCache.merge("mine", vs("a", "b"), null, null, null, 1000);
        VideoCache.Undo u = VideoCache.prepend("mine", v("b", "fresh"));
        assertEquals(Arrays.asList("b", "a"), ids("mine"));
        assertEquals("fresh", VideoCache.get("mine").items.get(0).optString("title"));
        u.undo();
        assertEquals(Arrays.asList("a", "b"), ids("mine"));
        assertEquals("t-b", VideoCache.get("mine").items.get(1).optString("title"));
        VideoCache.prepend("saved", v("q"));                           // a list not kept is left to its fetch
        assertNull(VideoCache.get("saved"));
    }

    @Test public void saveFlipsTheFlagAndFillsSaved() throws Exception {
        VideoCache.merge("feed", vs("a", "b"), null, null, null, 1000);
        VideoCache.merge("saved", vs("z"), null, null, null, 1000);
        VideoCache.setSaved(v("b"), true);
        assertTrue(VideoCache.get("feed").items.get(1).optBoolean("saved"));
        assertEquals(Arrays.asList("b", "z"), ids("saved"));
        assertTrue(VideoCache.get("saved").items.get(0).optBoolean("saved"));
    }

    @Test public void failedSaveRollsBack() throws Exception {
        VideoCache.merge("feed", vs("a", "b"), null, null, null, 1000);
        VideoCache.merge("saved", vs("z"), null, null, null, 1000);
        VideoCache.Undo u = VideoCache.setSaved(v("b"), true);
        u.undo();                                                      // the server said no
        assertFalse(VideoCache.get("feed").items.get(1).optBoolean("saved"));
        assertEquals(Arrays.asList("z"), ids("saved"));
    }

    @Test public void failedUnsaveRollsBack() throws Exception {
        JSONObject b = v("b").put("saved", true);
        VideoCache.merge("feed", new ArrayList<>(Arrays.asList(v("a"), b)), null, null, null, 1000);
        VideoCache.merge("saved", new ArrayList<>(Arrays.asList(v("y"), VideoCache.copy(b), v("z"))), null, null, null, 1000);
        VideoCache.Undo u = VideoCache.setSaved(b, false);
        assertEquals(Arrays.asList("y", "z"), ids("saved"));
        assertFalse(VideoCache.get("feed").items.get(1).optBoolean("saved"));
        u.undo();
        assertEquals(Arrays.asList("y", "b", "z"), ids("saved"));      // back where it was
        assertTrue(VideoCache.get("feed").items.get(1).optBoolean("saved"));
    }

    @Test public void failedDeleteRollsBack() throws Exception {
        VideoCache.merge("mine", vs("a", "b"), null, null, null, 1000);
        VideoCache.Undo u = VideoCache.remove("a");
        assertEquals(Arrays.asList("b"), ids("mine"));
        u.undo();
        assertEquals(Arrays.asList("a", "b"), ids("mine"));
    }

    @Test public void finishedUploadShowsAPlaceholder() throws Exception {
        VideoCache.merge("mine", vs("a"), null, null, null, 1000);
        VideoCache.merge("feed", vs("a"), null, null, null, 1000);
        VideoCache.merge("feed:chalk_cage", vs("a"), null, null, null, 1000);
        VideoCache.merge("feed:video", vs("a"), null, null, null, 1000);
        JSONObject p = VideoCache.placeholder("new", "My dance", "public", "chalk_cage", 5000);
        assertEquals("processing", p.optString("status"));
        assertTrue(p.optBoolean("mine"));
        VideoCache.uploaded(p);
        assertEquals(Arrays.asList("new", "a"), ids("mine"));
        assertEquals(Arrays.asList("new", "a"), ids("feed"));
        assertEquals(Arrays.asList("new", "a"), ids("feed:chalk_cage"));
        assertEquals(Arrays.asList("a"), ids("feed:video"));          // another category
        assertTrue(VideoCache.needsRefresh("mine", 1001));             // the real card comes with the next refresh
        // the refresh replaces it with the server's copy
        VideoCache.merge("mine", new ArrayList<>(Arrays.asList(v("new", "My dance"), v("a"))), null, null, null, 6000);
        assertEquals("ready", VideoCache.get("mine").items.get(0).optString("status"));
    }

    @Test public void privateUploadStaysOutOfTheFeed() throws Exception {
        VideoCache.merge("mine", vs("a"), null, null, null, 1000);
        VideoCache.merge("feed", vs("a"), null, null, null, 1000);
        VideoCache.uploaded(VideoCache.placeholder("p", "x", "private", "video", 5000));
        assertEquals(Arrays.asList("p", "a"), ids("mine"));
        assertEquals(Arrays.asList("a"), ids("feed"));
    }

    @Test public void cancelledUploadLosesItsCard() throws Exception {
        VideoCache.merge("mine", vs("a"), null, null, null, 1000);
        VideoCache.uploaded(VideoCache.placeholder("p", "x", "uploaders", "video", 5000));
        VideoCache.remove("p");
        assertEquals(Arrays.asList("a"), ids("mine"));
    }

    // ---------------------------------------------------------------- disk copy

    @Test public void diskCopyHasNoSignedAddressesAndComesBackOld() throws Exception {
        JSONObject a = v("a").put("uploader", new JSONObject().put("handle", "h").put("avatarUrl", "https://x?sig=1"));
        VideoCache.merge("feed", new ArrayList<>(Arrays.asList(a, v("b"), v("c"))), "c1", new JSONObject().put("qualifies", true), "W/\"1\"", 1000);
        String text = VideoCache.toDisk("feed", 2);
        assertFalse(text.contains("secret"));
        assertFalse(text.contains("sig=1"));
        VideoCache.clear();
        assertTrue(VideoCache.fromDisk("feed", text));
        VideoCache.Entry e = VideoCache.get("feed");
        assertEquals(Arrays.asList("a", "b"), ids("feed"));
        assertNull(e.cursor);                                          // a cut list keeps no cursor
        assertEquals("h", e.items.get(0).optJSONObject("uploader").optString("handle"));
        assertTrue(e.meta.optBoolean("qualifies"));
        assertTrue(VideoCache.needsRefresh("feed", 1001));            // refreshed at once
        assertNull(VideoCache.ifNoneMatch("feed", 1001));             // and with a full page: the addresses are needed
        // the refresh brings the addresses and the cursor
        VideoCache.page1("feed", 200, page("c9", "a", "b"), "W/\"2\"", 2000);
        assertEquals("c9", VideoCache.get("feed").cursor);
        assertTrue(VideoCache.get("feed").items.get(0).has("thumbnailUrl"));
    }

    @Test public void diskCopyOfAWholeListKeepsItsCursor() throws Exception {
        VideoCache.merge("mine", vs("a"), "c1", null, null, 1000);
        String text = VideoCache.toDisk("mine", 40);
        VideoCache.clear();
        VideoCache.fromDisk("mine", text);
        assertEquals("c1", VideoCache.get("mine").cursor);
    }

    @Test public void diskCopyNeverOverwritesMemory() throws Exception {
        VideoCache.merge("mine", vs("a"), null, null, null, 1000);
        String text = VideoCache.toDisk("mine", 40);
        VideoCache.merge("mine", vs("n", "a"), null, null, null, 2000);
        VideoCache.fromDisk("mine", text);
        assertEquals(Arrays.asList("n", "a"), ids("mine"));
        assertFalse(VideoCache.fromDisk("mine", "not json"));
        assertFalse(VideoCache.fromDisk("mine", null));
    }

    // ---------------------------------------------------------------- stills on disk

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void diskLruKeepsAndDropsTheOldest() throws Exception {
        File dir = new File(tmp.getRoot(), "thumbs");
        DiskLru d = new DiskLru(dir, 100);
        d.put("a", new byte[40]);
        new File(dir, "a").setLastModified(1000);
        d.put("b", new byte[40]);
        new File(dir, "b").setLastModified(2000);
        assertEquals(40, d.get("a").length);                          // a is used again: now the newest
        d.put("c", new byte[40]);                                      // 120 > 100: trimmed to 80
        assertNull(d.get("b"));
        assertNotNull(d.get("a"));
        assertNotNull(d.get("c"));
        assertTrue(d.size() <= 100);
        d.put("huge", new byte[101]);                                  // bigger than the whole cache: not kept
        assertNull(d.get("huge"));
        d.clear();
        assertNull(d.get("a"));
        assertEquals(0, d.size());
    }

    @Test public void diskLruNamesAreSafe() {
        assertEquals("abc-DEF_1", DiskLru.name("abc-DEF_1"));
        String n = DiskLru.name("../etc/passwd");
        assertFalse(n.contains("/"));
        assertFalse(n.contains("."));
        assertNotEquals(DiskLru.name("a:b"), DiskLru.name("a:c"));
    }

    // ---------------------------------------------------------------- badges

    private static final class FakeServer implements Badges.Fetcher {
        final Map<String, JSONObject> answers = new HashMap<>();
        final Map<String, Account.ApiError> errors = new HashMap<>();
        final List<String> asked = new ArrayList<>();
        @Override public JSONObject get(String path) throws Account.ApiError {
            asked.add(path);
            if (errors.containsKey(path)) throw errors.get(path);
            JSONObject o = answers.get(path);
            if (o == null) throw new Account.ApiError(404, "NOT_FOUND", "");
            return o;
        }
    }

    private static JSONObject badges() throws Exception {
        return new JSONObject()
                .put("notifications", new JSONObject().put("unread", 3))
                .put("messages", new JSONObject().put("unread", 2).put("requests", 1))
                .put("chat", new JSONObject().put("groups", new JSONArray()
                        .put(new JSONObject().put("groupId", "g1").put("unread", 4))
                        .put(new JSONObject().put("groupId", "g2").put("unread", -1))));
    }

    @Test public void badgesParseEveryPart() throws Exception {
        Badges.Snapshot s = Badges.Snapshot.from(badges());
        assertEquals(3, s.notifications());
        assertEquals(3, s.messages().total());
        assertEquals(4, (int) s.chat().get("g1"));
        assertEquals(0, (int) s.chat().get("g2"));                    // never below 0
    }

    @Test public void aClosedPartFailsLikeTheSingleCall() throws Exception {
        JSONObject o = badges();
        o.put("messages", new JSONObject().put("error", new JSONObject().put("code", "MESSAGES_CLOSED")));
        o.remove("notifications");
        Badges.Snapshot s = Badges.Snapshot.from(o);
        try { s.messages(); fail(); } catch (Account.ApiError e) { assertEquals("MESSAGES_CLOSED", e.code); }
        try { s.notifications(); fail(); } catch (Account.ApiError e) { assertEquals("GROUPS_CLOSED", e.code); }
        assertEquals(4, (int) s.chat().get("g1"));
    }

    @Test public void bellAndMessagesShareOneCall() throws Exception {
        FakeServer f = new FakeServer();
        f.answers.put(Badges.PATH, badges());
        assertEquals(3, Badges.notifications(f, Badges.SHARE_MS, 1000));
        assertEquals(3, Badges.messages(f, Badges.SHARE_MS, 5000).total());
        assertEquals(Arrays.asList(Badges.PATH), f.asked);             // one request for both
        Badges.messages(f, Badges.SHARE_MS, 1000 + Badges.SHARE_MS);   // old: asked again
        assertEquals(2, f.asked.size());
        Badges.messages(f, 0, 1000 + Badges.SHARE_MS + 1);             // "ask now"
        assertEquals(3, f.asked.size());
        Badges.invalidate();
        Badges.notifications(f, Badges.SHARE_MS, 1000 + Badges.SHARE_MS + 2);
        assertEquals(4, f.asked.size());
    }

    @Test public void olderServerFallsBackToTheSingleCalls() throws Exception {
        FakeServer f = new FakeServer();                               // no /badges: 404
        f.answers.put(Badges.NOTIFICATIONS, new JSONObject().put("unread", 7));
        f.answers.put(Badges.MESSAGES, new JSONObject().put("unread", 1).put("requests", 2));
        f.answers.put(Badges.CHAT, new JSONObject().put("groups", new JSONArray().put(new JSONObject().put("groupId", "g").put("unread", 5))));
        assertEquals(7, Badges.notifications(f, Badges.SHARE_MS, 1000));
        assertEquals(3, Badges.messages(f, Badges.SHARE_MS, 1001).total());
        assertEquals(5, (int) Badges.chat(f, Badges.SHARE_MS, 1002).get("g"));
        assertTrue(Badges.unsupported());
        assertEquals(Arrays.asList(Badges.PATH, Badges.NOTIFICATIONS, Badges.MESSAGES, Badges.CHAT), f.asked);   // /badges tried once only
    }

    @Test public void otherErrorsAreNotAFallback() throws Exception {
        FakeServer f = new FakeServer();
        f.errors.put(Badges.PATH, new Account.ApiError(401, "UNAUTHORIZED", ""));
        try { Badges.notifications(f, Badges.SHARE_MS, 1000); fail(); }
        catch (Account.ApiError e) { assertEquals("UNAUTHORIZED", e.code); }
        assertFalse(Badges.unsupported());
        f.errors.put(Badges.PATH, new Account.ApiError(0, "NETWORK", ""));
        try { Badges.messages(f, Badges.SHARE_MS, 1000); fail(); }
        catch (Account.ApiError e) { assertEquals("NETWORK", e.code); }
        assertEquals(Arrays.asList(Badges.PATH, Badges.PATH), f.asked);
    }
}
