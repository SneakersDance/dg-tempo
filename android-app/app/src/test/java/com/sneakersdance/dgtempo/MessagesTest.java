package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

/**
 * Community phase 2: parsing listings and messages from /api/v1 (website src/lib/groups/listings.ts,
 * src/lib/messages/conversations.ts), the listing form's checks, and the conversation's polling.
 */
public class MessagesTest {
    private static JSONObject j(String s) throws Exception { return new JSONObject(s); }

    private static final String LISTING_POST = "{\"id\":\"p1\",\"group\":{\"id\":\"g1\",\"slug\":\"kicks\",\"name\":\"Kicks\"},"
            + "\"author\":{\"id\":\"u2\",\"handle\":\"ann\",\"name\":\"Ann\"},\"kind\":\"listing\",\"body\":\"Worn twice\",\"pinned\":false,"
            + "\"status\":\"visible\",\"editedAt\":null,\"createdAt\":\"2026-12-20T10:00:00.000Z\",\"comments\":0,\"likes\":1,\"liked\":false,"
            + "\"mine\":false,\"canEdit\":false,\"canModerate\":false,"
            + "\"listing\":{\"type\":\"trade\",\"category\":\"sneakers\",\"title\":\"Air Max 90\",\"size\":\"EU 43\",\"condition\":\"like_new\","
            + "\"country\":\"DE\",\"city\":\"Berlin\",\"handover\":\"either\",\"lookingFor\":\"Jordans\",\"status\":\"done\","
            + "\"statusChangedAt\":\"2026-12-21T10:00:00.000Z\",\"other\":{\"id\":\"u1\",\"handle\":\"kev\",\"name\":\"Kevin\"},"
            + "\"otherConfirmed\":false,\"otherDeclined\":false,\"awaitingMyConfirmation\":true},"
            + "\"authorTrust\":{\"memberSince\":\"2026-03-01T00:00:00.000Z\",\"handovers\":2,\"groups\":3,\"warning\":true,\"newAccount\":false}}";

    @Test public void postWithListing() throws Exception {
        GroupsApi.Post p = GroupsApi.Post.from(j(LISTING_POST));
        assertTrue(p.isListing());
        GroupsApi.Listing l = p.listing;
        assertEquals("trade", l.type);
        assertEquals("Air Max 90", l.title);
        assertEquals("EU 43", l.size);
        assertEquals("like_new", l.condition);
        assertEquals("DE", l.country);
        assertEquals("Jordans", l.lookingFor);
        assertTrue(l.done() && l.closed());
        assertEquals("Kevin · @kev", l.other.label());
        assertTrue(l.awaitingMyConfirmation);
        assertFalse(l.canReserve() || l.canReopen() || l.canWithdraw() || l.canMarkDone());   // done is final
        assertEquals(2, p.authorTrust.handovers);
        assertEquals(3, p.authorTrust.groups);
        assertTrue(p.authorTrust.warning);
        assertFalse(p.authorTrust.newAccount);
        assertEquals("2026-03-01T00:00:00.000Z", p.authorTrust.memberSince);

        GroupsApi.Post plain = GroupsApi.Post.from(j("{\"id\":\"p2\",\"kind\":\"post\",\"body\":\"hi\",\"listing\":null,\"authorTrust\":null}"));
        assertFalse(plain.isListing());
        assertNull(plain.authorTrust);

        GroupsApi.Listing open = GroupsApi.Listing.from(j("{\"type\":\"giveaway\",\"category\":\"toys\",\"title\":\"x\",\"size\":null,"
                + "\"condition\":null,\"country\":null,\"city\":null,\"handover\":\"shipping\",\"lookingFor\":null,\"status\":\"open\",\"other\":null}"));
        assertNull(open.size); assertNull(open.condition); assertNull(open.other);
        assertTrue(open.canReserve() && open.canWithdraw() && open.canMarkDone());
        assertFalse(open.canReopen());
        GroupsApi.Listing withdrawn = GroupsApi.Listing.from(j("{\"status\":\"withdrawn\"}"));
        assertTrue(withdrawn.canReopen());
        assertFalse(withdrawn.canMarkDone() || withdrawn.canWithdraw());
    }

    @Test public void listingInput() throws Exception {
        GroupsApi.ListingInput in = new GroupsApi.ListingInput();
        in.type = "giveaway"; in.category = "sneakers"; in.title = "  Air Max  "; in.handover = "meetup";
        in.size = ""; in.lookingFor = "should be dropped"; in.country = "DE"; in.body = "Free";
        assertNull(in.problem());
        JSONObject c = in.createJson();
        assertEquals("listing", c.getString("kind"));
        assertEquals("Free", c.getString("body"));
        JSONObject l = c.getJSONObject("listing");
        assertEquals("Air Max", l.getString("title"));
        assertTrue(l.isNull("size"));
        assertTrue(l.isNull("lookingFor"));          // only for trade and swap
        assertEquals("DE", l.getString("country"));
        in.type = "swap";
        assertEquals("should be dropped", in.listingJson().getString("lookingFor"));
        assertEquals("Free", in.patchJson().getString("body"));

        in.country = "de"; assertEquals("country", in.problem());
        in.country = null; in.type = "sale"; assertEquals("type", in.problem());
        in.type = "trade"; in.title = " "; assertEquals("title", in.problem());
        in.title = new String(new char[101]).replace('\0', 'x'); assertEquals("title", in.problem());
        in.title = "ok"; in.size = new String(new char[31]).replace('\0', 'x'); assertEquals("size", in.problem());
        in.size = null; in.condition = "broken"; assertEquals("condition", in.problem());
        in.condition = "worn"; in.handover = null; assertEquals("handover", in.problem());
    }

    @Test public void listingFilter() {
        GroupsApi.ListingFilter f = new GroupsApi.ListingFilter();
        f.type = "swap"; f.status = "any"; f.country = "FR";
        String[] q = f.query();
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (int i = 0; i < q.length; i += 2) m.put(q[i], q[i + 1]);
        assertEquals("swap", m.get("type"));
        assertEquals("any", m.get("status"));
        assertEquals("FR", m.get("country"));
        assertNull(m.get("category"));               // null is left out of the query
    }

    private static final String CONVERSATION = "{\"id\":\"c1\",\"other\":{\"id\":\"u2\",\"handle\":\"ann\",\"name\":\"Ann\"},"
            + "\"otherTrust\":{\"memberSince\":\"2026-12-15T00:00:00.000Z\",\"handovers\":0,\"groups\":1,\"warning\":false,\"newAccount\":true},"
            + "\"myStatus\":\"request\",\"canSend\":true,\"sendState\":\"accept_and_send\","
            + "\"listing\":{\"postId\":\"p1\",\"title\":\"Air Max 90\",\"status\":\"open\",\"type\":\"trade\",\"group\":{\"slug\":\"kicks\",\"name\":\"Kicks\"}},"
            + "\"lastMessage\":{\"body\":null,\"mine\":false,\"status\":\"deleted\",\"createdAt\":\"2026-12-20T10:00:00.000Z\"},"
            + "\"unread\":2,\"lastMessageAt\":\"2026-12-20T10:00:00.000Z\"}";

    @Test public void conversation() throws Exception {
        GroupsApi.Conversation c = GroupsApi.Conversation.from(j(CONVERSATION));
        assertEquals("c1", c.id);
        assertTrue(c.request());
        assertTrue(c.canSend);
        assertEquals("accept_and_send", c.sendState);
        assertEquals("Ann · @ann", c.other.label());
        assertTrue(c.otherTrust.newAccount);
        assertEquals("p1", c.listing.postId);
        assertEquals("kicks", c.listing.groupSlug);
        assertEquals("Kicks", c.listing.groupName);
        assertTrue(c.hasLast);
        assertNull(c.lastBody);                      // deleted: "Message deleted"
        assertEquals("deleted", c.lastStatus);
        assertEquals(2, c.unread);

        GroupsApi.Conversation gone = GroupsApi.Conversation.from(j("{\"id\":\"c2\",\"other\":null,\"otherTrust\":null,\"myStatus\":\"accepted\","
                + "\"canSend\":false,\"sendState\":\"blocked\",\"listing\":null,\"lastMessage\":null,\"unread\":0,\"lastMessageAt\":\"2026-12-20T10:00:00.000Z\"}"));
        assertNull(gone.other);
        assertNull(gone.listing);
        assertFalse(gone.hasLast);
        assertFalse(gone.request());
        assertFalse(gone.canSend);

        GroupsApi.Page<GroupsApi.Conversation> page = GroupsApi.Page.from(j("{\"items\":[" + CONVERSATION + "],\"nextCursor\":\"2026-12-20T10:00:00.000Z~c1\"}"),
                GroupsApi.Conversation::from);
        assertEquals(1, page.items.size());
        assertEquals("2026-12-20T10:00:00.000Z~c1", page.nextCursor);
    }

    @Test public void messages() throws Exception {
        GroupsApi.MessagePage p = GroupsApi.MessagePage.from(j("{\"conversation\":" + CONVERSATION + ",\"hasOlder\":true,\"items\":["
                + "{\"id\":\"m1\",\"mine\":false,\"body\":\"Still there? https://example.com\",\"status\":\"visible\","
                + "\"listing\":{\"postId\":\"p1\",\"title\":\"Air Max 90\",\"status\":\"open\",\"type\":\"trade\",\"group\":{\"slug\":\"kicks\",\"name\":\"Kicks\"}},"
                + "\"canDelete\":false,\"createdAt\":\"2026-12-20T10:00:00.000Z\"},"
                + "{\"id\":\"m2\",\"mine\":true,\"body\":null,\"status\":\"deleted\",\"listing\":null,\"canDelete\":false,\"createdAt\":\"2026-12-20T10:01:00.000Z\"},"
                + "{\"id\":\"m3\",\"mine\":false,\"body\":null,\"status\":\"removed\",\"listing\":null,\"canDelete\":false,\"createdAt\":\"2026-12-20T10:02:00.000Z\"},"
                + "{\"id\":\"m4\",\"mine\":true,\"body\":\"Yes\",\"status\":\"visible\",\"listing\":null,\"canDelete\":true,\"createdAt\":\"2026-12-20T10:03:00.000Z\"}]}"));
        assertTrue(p.hasOlder);
        assertEquals("c1", p.conversation.id);
        assertEquals(4, p.items.size());
        assertEquals("m1", p.items.get(0).id);       // oldest first
        assertEquals("Air Max 90", p.items.get(0).listing.title);
        assertFalse(p.items.get(0).gone());
        assertTrue(p.items.get(1).gone());
        assertFalse(p.items.get(1).removed());
        assertTrue(p.items.get(2).gone() && p.items.get(2).removed());
        assertTrue(p.items.get(3).mine && p.items.get(3).canDelete);

        GroupsApi.Sent s = GroupsApi.Sent.from(j("{\"conversation\":" + CONVERSATION + ",\"message\":{\"id\":\"m5\",\"mine\":true,\"body\":\"Hi\","
                + "\"status\":\"visible\",\"listing\":null,\"canDelete\":true,\"createdAt\":\"2026-12-20T10:04:00.000Z\"}}"));
        assertEquals("m5", s.message.id);
        assertEquals("c1", s.conversation.id);
    }

    @Test public void changedMessagesSinceServerTime() throws Exception {
        GroupsApi.MessagePage p = GroupsApi.MessagePage.from(j("{\"conversation\":" + CONVERSATION + ",\"hasOlder\":false,"
                + "\"items\":[{\"id\":\"m9\",\"mine\":false,\"body\":\"New\",\"status\":\"visible\",\"createdAt\":\"2026-12-21T10:05:00.000Z\"}],"
                + "\"changed\":[{\"id\":\"m2\",\"mine\":false,\"body\":null,\"status\":\"deleted\",\"createdAt\":\"2026-12-21T10:01:00.000Z\"},"
                + "{\"id\":\"m3\",\"mine\":true,\"body\":\"\",\"status\":\"visible\",\"createdAt\":\"2026-12-21T10:02:00.000Z\","
                + "\"media\":[{\"id\":\"v1\",\"kind\":\"video\",\"status\":\"ready\",\"url\":\"https://x/m.m3u8\",\"thumbUrl\":\"https://x/t.jpg\"}]}],"
                + "\"serverTime\":\"2026-12-21T10:05:01.123Z\"}"));
        assertEquals(1, p.items.size());
        assertEquals(2, p.changed.size());
        assertEquals("m2", p.changed.get(0).id);
        assertTrue(p.changed.get(0).gone());
        assertTrue(p.changed.get(1).media.get(0).playable());
        assertEquals("2026-12-21T10:05:01.123Z", p.serverTime);

        // An older server: no changed, no serverTime.
        GroupsApi.MessagePage old = GroupsApi.MessagePage.from(j("{\"conversation\":" + CONVERSATION + ",\"items\":[]}"));
        assertTrue(old.changed.isEmpty());
        assertNull(old.serverTime);

        assertEquals("/api/v1/conversations/c1/messages?after=m9&since=2026-12-21T10%3A05%3A01.123Z",
                GroupsApi.messagesPath("c1", "m9", null, "2026-12-21T10:05:01.123Z"));
        assertEquals("/api/v1/conversations/c1/messages", GroupsApi.messagesPath("c1", null, null, null));
    }

    @Test public void memberProfile() throws Exception {
        GroupsApi.MemberProfile m = GroupsApi.MemberProfile.from(j("{\"profile\":{\"id\":\"u2\",\"handle\":\"ann\",\"name\":\"Ann\","
                + "\"avatarUrl\":null,\"bio\":\"Sneakers\",\"joinedAt\":\"2026-03-01T00:00:00.000Z\"},"
                + "\"trust\":{\"memberSince\":\"2026-03-01T00:00:00.000Z\",\"handovers\":4,\"groups\":2,\"warning\":false,\"newAccount\":true},"
                + "\"blocked\":true,\"videos\":{\"items\":[],\"nextCursor\":null}}"));
        assertEquals("u2", m.profile.id);
        assertEquals("Ann · @ann", m.profile.label());
        assertEquals("Sneakers", m.bio);
        assertEquals(4, m.trust.handovers);
        assertTrue(m.trust.newAccount);
        assertTrue(m.blocked);
        GroupsApi.MemberProfile none = GroupsApi.MemberProfile.from(j("{\"profile\":{\"id\":\"u3\",\"handle\":\"bo\",\"name\":\"Bo\",\"bio\":null}}"));
        assertFalse(none.blocked);
        assertNull(none.trust);
        assertNull(none.bio);
    }

    @Test public void failedCommunityVideosAreRemembered() {
        String j = UploadProgress.addFailedMedia(null, "v1", 3);
        j = UploadProgress.addFailedMedia(j, "v2", 3);
        j = UploadProgress.addFailedMedia(j, "v1", 3);            // once, moved to the end
        assertEquals(java.util.Arrays.asList("v2", "v1"), UploadProgress.failedMedia(j));
        j = UploadProgress.addFailedMedia(j, "v3", 3);
        j = UploadProgress.addFailedMedia(j, "v4", 3);            // keeps the last 3
        assertEquals(java.util.Arrays.asList("v1", "v3", "v4"), UploadProgress.failedMedia(j));
        assertTrue(UploadProgress.failedMedia("not json").isEmpty());
    }

    @Test public void countsPrefsAndBlocks() throws Exception {
        GroupsApi.Counts c = GroupsApi.Counts.from(j("{\"unread\":3,\"requests\":2}"));
        assertEquals(5, c.total());
        assertEquals(0, GroupsApi.Counts.from(j("{}")).total());

        GroupsApi.MessagePrefs p = GroupsApi.MessagePrefs.from(j("{\"requestsFrom\":\"groups\",\"requestsOff\":true}"));
        assertEquals("groups", p.requestsFrom);
        assertTrue(p.requestsOff);
        assertEquals("anyone", GroupsApi.MessagePrefs.from(j("{}")).requestsFrom);

        GroupsApi.Block b = GroupsApi.Block.from(j("{\"profile\":{\"id\":\"u9\",\"handle\":null,\"name\":\"Bo\"},\"blockedAt\":\"2026-12-01T00:00:00.000Z\"}"));
        assertEquals("u9", b.profile.id);
        assertEquals("Bo", b.profile.label());

        GroupsApi.Notification n = GroupsApi.Notification.from(j("{\"id\":\"n1\",\"kind\":\"message_request\",\"actor\":{\"id\":\"u2\",\"name\":\"Ann\"},"
                + "\"group\":null,\"postId\":null,\"commentId\":null,\"conversationId\":\"c1\",\"detail\":null,\"read\":false,\"createdAt\":\"2026-12-20T10:00:00.000Z\"}"));
        assertEquals("c1", n.conversationId);
        assertNull(n.groupSlug);
    }

    @Test public void conversationPolling() {
        long t0 = 1_000_000;
        assertEquals(4_000, MessagePoll.next(true, 0, t0, 0));
        assertEquals(15_000, MessagePoll.next(false, t0, t0 + 1_000, 0));
        assertEquals(15_000, MessagePoll.next(false, t0, t0 + 9 * 60_000, 0));
        assertEquals(MessagePoll.STOP, MessagePoll.next(false, t0, t0 + 10 * 60_000, 0));   // stopped after 10 minutes
        assertEquals(4_000, MessagePoll.next(true, t0, t0 + 60 * 60_000, 0));             // back on screen: polls again
        assertEquals(8_000, MessagePoll.next(true, 0, t0, 1));                            // failures back off …
        assertEquals(30_000, MessagePoll.next(false, t0, t0, 1));
        assertEquals(MessagePoll.MAX_MS, MessagePoll.next(true, 0, t0, 30));             // … up to 2 minutes
    }

    @Test public void messageReportsNeedANoteForOther() {
        GroupsApi.Report r = new GroupsApi.Report();
        r.reason = "other";
        assertEquals(R.string.gr_report_note_needed, GroupsReport.problem(r));
        r.reason = "scam";
        assertEquals(0, GroupsReport.problem(r));
        for (String reason : GroupsReport.MESSAGE_REASONS) assertTrue(reason, GroupsApi.in(GroupsApi.REPORT_REASONS, reason));
    }
}
