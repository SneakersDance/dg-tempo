package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

/** Groups phase 1: parsing the /api/v1 DTOs (website src/lib/groups/*, src/lib/notifications.ts), errors, and the bell's back-off. */
public class GroupsTest {
    private static JSONObject j(String s) throws Exception { return new JSONObject(s); }

    private static final String ME_MEMBER = "{\"role\":\"member\",\"status\":\"active\",\"canRead\":true,\"canPost\":true,\"canJoin\":false,"
            + "\"canAsk\":false,\"canModerate\":false,\"canEdit\":false,\"canOwn\":false,\"readOnly\":false,\"invited\":false,\"ownershipOffered\":false}";

    @Test public void group() throws Exception {
        GroupsApi.Group g = GroupsApi.Group.from(j("{\"id\":\"g1\",\"slug\":\"kicks-swap\",\"name\":\"Kicks swap\",\"description\":\"Trade <b>shoes</b>\","
                + "\"rules\":\"Be kind\",\"rulesUpdatedAt\":\"2026-12-01T10:00:00.000Z\",\"type\":\"invite\",\"status\":\"active\",\"members\":12,"
                + "\"createdAt\":\"2026-11-01T10:00:00.000Z\",\"owner\":{\"id\":\"u1\",\"handle\":\"kev\",\"name\":\"Kevin\",\"avatarUrl\":null,\"bio\":null,\"joinedAt\":\"2026-01-01T00:00:00.000Z\"},"
                + "\"me\":" + ME_MEMBER + ",\"unread\":3}"));
        assertEquals("kicks-swap", g.slug);
        assertEquals("Trade <b>shoes</b>", g.description);          // shown as written
        assertFalse(g.open());
        assertTrue(g.hasRules());
        assertEquals(12, g.members);
        assertEquals(3, g.unread);
        assertEquals("Kevin · @kev", g.owner.label());
        assertNull(g.owner.avatarUrl);
        assertTrue(g.me.active());
        assertTrue(g.me.canPost);
        assertFalse(g.me.owner());

        GroupsApi.Group b = GroupsApi.Group.from(j("{\"id\":\"g2\",\"slug\":\"x\",\"name\":\"X\",\"description\":\"\",\"rules\":null,"
                + "\"rulesUpdatedAt\":null,\"type\":\"open\",\"status\":\"active\",\"members\":0,\"createdAt\":\"2026-11-01T10:00:00.000Z\",\"owner\":null,"
                + "\"me\":{\"role\":null,\"status\":\"invited\",\"canRead\":true,\"canJoin\":true,\"invited\":true}}"));
        assertTrue(b.open());
        assertFalse(b.hasRules());
        assertNull(b.rules);
        assertEquals(-1, b.unread);                                  // not in "My groups"
        assertNull(b.owner);
        assertTrue(b.me.invited);
        assertNull(b.me.role);
        assertFalse(b.me.active());
    }

    @Test public void canActOnFollowsTheWebsite() throws Exception {
        GroupsApi.Me mod = GroupsApi.Me.from(j("{\"role\":\"moderator\",\"status\":\"active\",\"canModerate\":true}"));
        GroupsApi.Me owner = GroupsApi.Me.from(j("{\"role\":\"owner\",\"status\":\"active\",\"canModerate\":true,\"canEdit\":true}"));
        GroupsApi.Me admin = GroupsApi.Me.from(j("{\"role\":null,\"status\":null,\"canModerate\":true}"));
        GroupsApi.Me member = GroupsApi.Me.from(j(ME_MEMBER));
        assertTrue(mod.canActOn("member"));
        assertFalse(mod.canActOn("moderator"));
        assertFalse(mod.canActOn("owner"));
        assertTrue(owner.canActOn("moderator"));
        assertFalse(owner.canActOn("owner"));
        assertTrue(admin.siteAdmin());
        assertTrue(admin.canActOn("moderator"));
        assertFalse(admin.canActOn("owner"));
        assertFalse(member.canActOn("member"));
    }

    @Test public void feedPageWithPinned() throws Exception {
        String post = "{\"id\":\"p%d\",\"group\":{\"id\":\"g1\",\"slug\":\"kicks\",\"name\":\"Kicks\"},\"author\":{\"id\":\"u2\",\"handle\":null,\"name\":\"Ann\"},"
                + "\"kind\":\"post\",\"body\":\"see https://example.com\",\"pinned\":%b,\"status\":\"visible\",\"editedAt\":null,"
                + "\"createdAt\":\"2026-12-20T10:00:00.000Z\",\"comments\":2,\"likes\":5,\"liked\":true,\"mine\":false,\"canEdit\":false,\"canModerate\":true}";
        GroupsApi.Page<GroupsApi.Post> p = GroupsApi.Page.from(j("{\"pinned\":[" + String.format(post, 1, true) + "],\"items\":["
                + String.format(post, 2, false) + "," + String.format(post, 3, false) + "],\"nextCursor\":\"2026-12-20T10:00:00.000Z~p3\"}"), GroupsApi.Post::from);
        assertEquals(1, p.pinned.size());
        assertTrue(p.pinned.get(0).pinned);
        assertEquals(2, p.items.size());
        assertEquals("2026-12-20T10:00:00.000Z~p3", p.nextCursor);
        GroupsApi.Post a = p.items.get(0);
        assertEquals("kicks", a.groupSlug);
        assertEquals("Ann", a.author.label());                      // no handle
        assertEquals(5, a.likes);
        assertTrue(a.liked && a.canModerate && a.visible());
        assertNull(a.editedAt);
        assertNull(a.removedReason);

        GroupsApi.Page<GroupsApi.Post> last = GroupsApi.Page.from(j("{\"items\":[],\"nextCursor\":null}"), GroupsApi.Post::from);
        assertNull(last.nextCursor);
        assertTrue(last.pinned.isEmpty());
    }

    @Test public void removedPostKeepsItsReason() throws Exception {
        GroupsApi.Post p = GroupsApi.Post.from(j("{\"id\":\"p\",\"group\":{\"id\":\"g\",\"slug\":\"s\",\"name\":\"n\"},\"author\":{\"id\":\"me\",\"name\":\"Me\"},"
                + "\"body\":\"x\",\"status\":\"removed\",\"removedReason\":\"Off topic\",\"mine\":true}"));
        assertFalse(p.visible());
        assertEquals("Off topic", p.removedReason);
        assertTrue(p.mine);
    }

    @Test public void commentTree() throws Exception {
        GroupsApi.PostThread t = GroupsApi.PostThread.from(j("{\"post\":{\"id\":\"p\",\"body\":\"hi\",\"status\":\"visible\"},\"comments\":["
                + "{\"id\":\"c1\",\"parentId\":null,\"author\":null,\"body\":null,\"status\":\"deleted\",\"likes\":0,\"liked\":false,\"mine\":false,\"canModerate\":false,"
                + "\"replies\":[{\"id\":\"c2\",\"parentId\":\"c1\",\"author\":{\"id\":\"u\",\"handle\":\"b\",\"name\":\"B\"},\"body\":\"reply\",\"status\":\"visible\","
                + "\"likes\":1,\"liked\":true,\"mine\":true,\"canModerate\":false,\"replies\":[]}]},"
                + "{\"id\":\"c3\",\"parentId\":null,\"author\":{\"id\":\"u\",\"name\":\"C\"},\"body\":\"mine, removed\",\"status\":\"removed\","
                + "\"removedReason\":\"Rude\",\"editedAt\":\"2026-12-20T11:00:00.000Z\",\"likes\":0,\"mine\":true,\"replies\":[]}]}"));
        assertEquals("hi", t.post.body);
        assertEquals(2, t.comments.size());
        GroupsApi.Comment c1 = t.comments.get(0);
        assertTrue(c1.gone());                                      // "Comment deleted", kept for its reply
        assertNull(c1.author);
        assertEquals(2, c1.size());
        GroupsApi.Comment c2 = c1.replies.get(0);
        assertEquals("c1", c2.parentId);
        assertTrue(c2.visible() && c2.liked && c2.mine);
        assertEquals("B · @b", c2.author.label());
        GroupsApi.Comment c3 = t.comments.get(1);
        assertTrue(c3.removed());
        assertEquals("Rude", c3.removedReason);
        assertNotNull(c3.editedAt);
        assertTrue(c3.replies.isEmpty());
    }

    @Test public void member() throws Exception {
        GroupsApi.Member m = GroupsApi.Member.from(j("{\"user\":{\"id\":\"u9\",\"handle\":\"zed\",\"name\":\"Zed\"},\"role\":\"member\",\"status\":\"requested\","
                + "\"joinedAt\":null,\"requestNote\":\"Hi, I dance in Leeds\",\"createdAt\":\"2026-12-19T08:00:00.000Z\"}"));
        assertEquals("u9", m.user.id);
        assertEquals("requested", m.status);
        assertNull(m.joinedAt);
        assertEquals("Hi, I dance in Leeds", m.requestNote);
        GroupsApi.Member plain = GroupsApi.Member.from(j("{\"user\":{\"id\":\"u1\",\"name\":\"A\"},\"role\":\"owner\",\"status\":\"active\",\"joinedAt\":\"2026-12-01T00:00:00.000Z\",\"createdAt\":\"2026-12-01T00:00:00.000Z\"}"));
        assertNull(plain.requestNote);                              // members don't see notes
        assertEquals("owner", plain.role);
    }

    @Test public void notification() throws Exception {
        GroupsApi.Page<GroupsApi.Notification> p = GroupsApi.Page.from(j("{\"items\":["
                + "{\"id\":\"n1\",\"kind\":\"comment\",\"actor\":{\"id\":\"u\",\"handle\":\"amy\",\"name\":\"Amy\"},\"group\":{\"slug\":\"kicks\",\"name\":\"Kicks\"},"
                + "\"postId\":\"p1\",\"commentId\":\"c1\",\"detail\":null,\"read\":false,\"createdAt\":\"2026-12-20T10:00:00.000Z\"},"
                + "{\"id\":\"n2\",\"kind\":\"post_taken_down\",\"actor\":null,\"group\":null,\"postId\":\"p2\",\"commentId\":null,"
                + "\"detail\":\"Several members reported it.\",\"read\":true,\"createdAt\":\"2026-12-19T10:00:00.000Z\"}],\"nextCursor\":\"x~n2\"}"),
                GroupsApi.Notification::from);
        GroupsApi.Notification a = p.items.get(0), b = p.items.get(1);
        assertEquals("comment", a.kind);
        assertEquals("@amy", "@" + a.actor.handle);
        assertEquals("kicks", a.groupSlug);
        assertEquals("p1", a.postId);
        assertFalse(a.read);
        assertNull(a.detail);
        assertNull(b.actor);
        assertNull(b.groupSlug);
        assertEquals("Several members reported it.", b.detail);
        assertTrue(b.read);
        assertEquals("x~n2", p.nextCursor);
    }

    @Test public void moderation() throws Exception {
        GroupsApi.Moderation m = GroupsApi.Moderation.from(j("{\"reports\":[{\"targetKind\":\"comment\",\"targetId\":\"c1\",\"reasons\":{\"spam\":2,\"scam\":1},"
                + "\"count\":3,\"firstAt\":\"2026-12-19T10:00:00.000Z\",\"lastAt\":\"2026-12-20T10:00:00.000Z\",\"status\":\"visible\",\"excerpt\":\"buy now\",\"postId\":\"p1\"}],"
                + "\"removed\":[],\"log\":[{\"id\":\"l1\",\"action\":\"ban\",\"actor\":{\"id\":\"u1\",\"handle\":\"kev\",\"name\":\"Kevin\"},"
                + "\"target\":{\"id\":\"u2\",\"handle\":null,\"name\":\"Spammer\"},\"postId\":null,\"commentId\":null,\"reason\":null,\"createdAt\":\"2026-12-20T10:00:00.000Z\"}]}"));
        GroupsApi.ModReport r = m.reports.get(0);
        assertEquals(3, r.count);
        assertEquals(Integer.valueOf(2), r.reasons.get("spam"));
        assertEquals("p1", r.postId);
        assertTrue(m.removed.isEmpty());
        assertEquals("@kev", m.log.get(0).actor);
        assertEquals("Spammer", m.log.get(0).target);
    }

    @Test public void errors() throws Exception {
        Account.ApiError e = Account.ApiError.from(429, j("{\"error\":{\"code\":\"LIMIT\",\"message\":\"Too many posts today\",\"detail\":{\"limit\":\"posts_per_day\",\"max\":20}}}"));
        assertEquals(429, e.status);
        assertEquals("LIMIT", e.code);
        assertEquals("posts_per_day", e.detail("limit"));
        assertEquals("20", e.detail("max"));
        assertNull(e.detail("field"));
        Account.ApiError r = Account.ApiError.from(400, j("{\"error\":{\"code\":\"RULES_REQUIRED\",\"message\":\"Accept the group rules first\"}}"));
        assertEquals("RULES_REQUIRED", r.code);
        assertNull(r.detail);
        assertNull(r.detail("limit"));
        Account.ApiError auth = Account.ApiError.from(401, j("{\"code\":\"INVALID_EMAIL_OR_PASSWORD\",\"message\":\"Invalid\"}"));   // better-auth's shape
        assertEquals("INVALID_EMAIL_OR_PASSWORD", auth.code);
        assertEquals("HTTP_502", Account.ApiError.from(502, j("{}")).code);
        assertEquals("HTTP_500", Account.ApiError.from(500, null).code);
    }

    @Test public void reportBody() throws Exception {
        GroupsApi.Report r = new GroupsApi.Report();
        r.targetKind = "post"; r.targetId = "p1"; r.reason = "other";
        assertEquals(R.string.gr_report_note_needed, GroupsReport.problem(r));
        r.note = "weird";
        assertEquals(0, GroupsReport.problem(r));
        assertFalse(r.json().has("claimantName"));
        r.reason = "copyright"; r.claimantName = "Studio"; r.claimantEmail = "not-an-email"; r.claimedWork = "My film";
        assertEquals(R.string.gr_report_copyright_needed, GroupsReport.problem(r));
        r.claimantEmail = "legal@studio.example";
        assertEquals(R.string.gr_report_copyright_needed, GroupsReport.problem(r));   // good faith not ticked
        r.goodFaith = true;
        assertEquals(0, GroupsReport.problem(r));
        JSONObject o = r.json();
        assertEquals("copyright", o.getString("reason"));
        assertTrue(o.getBoolean("goodFaith"));
        assertEquals("Studio", o.getString("claimantName"));
        assertEquals(9, GroupsApi.REPORT_REASONS.length);
    }

    @Test public void backoff() {
        PollBackoff b = new PollBackoff();
        assertEquals(30_000, b.success());
        assertEquals(60_000, b.failure());
        assertEquals(120_000, b.failure());
        assertEquals(240_000, b.failure());
        assertEquals(480_000, b.failure());
        assertEquals(600_000, b.failure());                          // capped at 10 minutes
        for (int i = 0; i < 50; i++) assertEquals(600_000, b.failure());
        assertEquals(30_000, b.success());                           // the first answer drops back to 30 s
        assertEquals(0, b.failures());
        assertEquals(60_000, b.failure());
        b.reset();
        assertEquals(60_000, b.failure());
        PollBackoff small = new PollBackoff(1000, 5000);
        assertEquals(2000, small.failure());
        assertEquals(4000, small.failure());
        assertEquals(5000, small.failure());
    }

    @Test public void roomForMediaWhenEditing() throws Exception {
        String head = "{\"id\":\"p\",\"group\":{\"id\":\"g\",\"slug\":\"s\",\"name\":\"n\"},\"author\":{\"id\":\"me\",\"name\":\"Me\"},";
        org.junit.Assert.assertTrue(GroupsApi.roomForMedia(GroupsApi.Post.from(j(head + "\"media\":[]}"))));
        org.junit.Assert.assertTrue(GroupsApi.roomForMedia(GroupsApi.Post.from(j(head + "\"media\":[{\"id\":\"m\",\"kind\":\"image\"}]}"))));
        org.junit.Assert.assertFalse(GroupsApi.roomForMedia(GroupsApi.Post.from(j(head + "\"media\":[{\"id\":\"m\",\"kind\":\"video\"}]}"))));
        StringBuilder ten = new StringBuilder();
        for (int i = 0; i < 10; i++) ten.append(i == 0 ? "" : ",").append("{\"id\":\"m").append(i).append("\",\"kind\":\"image\"}");
        org.junit.Assert.assertFalse(GroupsApi.roomForMedia(GroupsApi.Post.from(j(head + "\"media\":[" + ten + "]}"))));
        String listing = "\"kind\":\"listing\",\"listing\":{\"type\":\"giveaway\",\"category\":\"sneakers\",\"title\":\"t\",\"status\":\"";
        org.junit.Assert.assertTrue(GroupsApi.roomForMedia(GroupsApi.Post.from(j(head + listing + "open\"},\"media\":[]}"))));
        org.junit.Assert.assertFalse(GroupsApi.roomForMedia(GroupsApi.Post.from(j(head + listing + "done\"},\"media\":[]}"))));
        org.junit.Assert.assertFalse(GroupsApi.roomForMedia(null));
    }
}
