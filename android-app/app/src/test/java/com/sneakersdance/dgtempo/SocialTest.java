package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.util.Arrays;

import org.json.JSONObject;
import org.junit.Test;

/** Likes, comments, views, Moments and Nearby: parsing the DTOs of website docs/social/api.md, and the request bodies. */
public class SocialTest {
    private static JSONObject j(String s) throws Exception { return new JSONObject(s); }

    private static final String PROFILE = "{\"id\":\"u1\",\"handle\":\"ann\",\"name\":\"Ann\",\"avatarUrl\":null,\"bio\":\"Dancer\\nHong Kong\",\"joinedAt\":\"2026-01-01T00:00:00.000Z\"}";

    @Test public void videoEngagement() throws Exception {
        JSONObject v = j("{\"id\":\"v1\",\"likes\":12,\"liked\":false,\"comments\":3,\"views\":140,\"commentsEnabled\":true}");
        assertTrue(SocialApi.Engagement.present(v));
        SocialApi.Engagement e = SocialApi.Engagement.of(v);
        assertEquals(12, e.likes); assertFalse(e.liked); assertEquals(3, e.comments); assertEquals(140, e.views); assertTrue(e.commentsEnabled);
        JSONObject old = j("{\"id\":\"v1\"}");
        assertFalse("an older server: no counts", SocialApi.Engagement.present(old));
        assertTrue("comments on unless said", SocialApi.Engagement.of(old).commentsEnabled);
        assertEquals("♥ 12  👁 140", VideoCell.countsLine(v));
        assertNull(VideoCell.countsLine(old));
    }

    @Test public void likesAndViews() throws Exception {
        SocialApi.Likes l = SocialApi.Likes.from(j("{\"likes\":13,\"liked\":true}"));
        assertEquals(13, l.likes); assertTrue(l.liked);
        SocialApi.Viewed v = SocialApi.Viewed.from(j("{\"views\":141,\"counted\":false}"));
        assertEquals(141, v.views); assertFalse(v.counted);
    }

    @Test public void commentPageWithReplies() throws Exception {
        SocialApi.CommentPage p = SocialApi.CommentPage.from(j("{\"items\":[{\"id\":\"c1\",\"parentId\":null,\"author\":" + PROFILE + ",\"body\":\"Nice\","
                + "\"status\":\"visible\",\"createdAt\":\"2026-12-26T10:00:00.000Z\",\"mine\":false,\"canDelete\":true,\"replyCount\":5,"
                + "\"replies\":[{\"id\":\"r1\",\"parentId\":\"c1\",\"author\":" + PROFILE + ",\"body\":\"Thanks\",\"status\":\"visible\",\"createdAt\":\"2026-12-26T10:01:00.000Z\",\"mine\":true,\"canDelete\":true,\"replyCount\":0}],"
                + "\"replyCursor\":\"abc\"},"
                + "{\"id\":\"c2\",\"parentId\":null,\"author\":null,\"body\":null,\"status\":\"deleted\",\"createdAt\":\"2026-12-26T09:00:00.000Z\",\"mine\":false,\"canDelete\":false,\"replyCount\":1,\"replies\":[]}],"
                + "\"nextCursor\":\"n2\",\"commentsEnabled\":true,\"canModerate\":true}"));
        assertEquals(2, p.items.size());
        assertEquals("n2", p.nextCursor);
        assertTrue(p.commentsEnabled); assertTrue(p.canModerate);
        SocialApi.Comment c = p.items.get(0);
        assertEquals("c1", c.id); assertNull(c.parentId); assertEquals("ann", c.author.handle); assertEquals("Nice", c.body);
        assertTrue(c.visible()); assertFalse(c.gone()); assertTrue(c.canDelete); assertFalse(c.mine);
        assertEquals(1, c.replies.size()); assertEquals("c1", c.replies.get(0).parentId); assertTrue(c.replies.get(0).mine);
        assertEquals("abc", c.replyCursor);
        assertEquals(4, c.moreReplies());
        SocialApi.Comment gone = p.items.get(1);
        assertTrue(gone.gone()); assertNull(gone.author); assertEquals(1, gone.moreReplies());
        SocialApi.CommentPage off = SocialApi.CommentPage.from(j("{\"items\":[],\"nextCursor\":null,\"commentsEnabled\":false,\"canModerate\":false}"));
        assertFalse(off.commentsEnabled); assertNull(off.nextCursor);
    }

    @Test public void hiddenCommentShownToItsAuthor() throws Exception {
        SocialApi.Comment c = SocialApi.Comment.from(j("{\"id\":\"c3\",\"author\":" + PROFILE + ",\"body\":\"x\",\"status\":\"hidden\",\"mine\":true}"));
        assertTrue(c.hidden()); assertFalse(c.visible()); assertFalse(c.gone());
    }

    @Test public void moment() throws Exception {
        SocialApi.Moment m = SocialApi.Moment.from(j("{\"id\":\"m1\",\"author\":" + PROFILE + ",\"body\":\"Sunset\",\"audience\":\"followers\","
                + "\"placeName\":\"Mong Kok, Hong Kong\",\"media\":[{\"id\":\"i1\",\"kind\":\"image\",\"status\":\"ready\",\"width\":800,\"height\":600,\"thumbUrl\":\"https://t\",\"url\":\"https://u\"}],"
                + "\"likes\":2,\"liked\":true,\"comments\":1,\"views\":9,\"commentsEnabled\":false,\"mine\":true,\"canEdit\":true,"
                + "\"createdAt\":\"2026-12-26T10:00:00.000Z\",\"editedAt\":null,\"status\":\"visible\"}"));
        assertEquals("m1", m.id); assertEquals("ann", m.author.handle); assertEquals("Sunset", m.body);
        assertTrue(m.followersOnly()); assertEquals("Mong Kok, Hong Kong", m.placeName);
        assertEquals(1, m.media.size()); assertFalse(m.media.get(0).video()); assertNull(m.video());
        assertEquals(2, m.likes); assertTrue(m.liked); assertEquals(1, m.comments); assertEquals(9, m.views);
        assertFalse(m.commentsEnabled); assertTrue(m.mine); assertTrue(m.canEdit); assertNull(m.editedAt); assertFalse(m.notVisible());

        SocialApi.Moment plain = SocialApi.Moment.from(j("{\"id\":\"m2\",\"author\":" + PROFILE + ",\"body\":\"\",\"audience\":\"everyone\",\"placeName\":null,"
                + "\"media\":[{\"id\":\"v1\",\"kind\":\"video\",\"status\":\"ready\",\"url\":\"https://hls\",\"thumbUrl\":\"https://t\",\"durationSec\":12.5}],"
                + "\"likes\":0,\"liked\":false,\"comments\":0,\"views\":0,\"commentsEnabled\":true,\"mine\":false,\"canEdit\":false,\"createdAt\":\"2026-12-26T10:00:00.000Z\",\"editedAt\":null}"));
        assertFalse(plain.followersOnly()); assertNull(plain.placeName); assertNull(plain.status); assertFalse(plain.notVisible());
        assertTrue(plain.video().playable());
        assertTrue(SocialApi.Moment.from(j("{\"id\":\"m3\",\"body\":\"x\",\"status\":\"hidden\"}")).notVisible());
    }

    @Test public void momentPage() throws Exception {
        GroupsApi.Page<SocialApi.Moment> p = GroupsApi.Page.from(j("{\"items\":[{\"id\":\"m1\",\"body\":\"a\"},{\"id\":\"m2\",\"body\":\"b\"}],\"nextCursor\":\"1735200000000000~m2\"}"), SocialApi.Moment::from);
        assertEquals(2, p.items.size());
        assertEquals("1735200000000000~m2", p.nextCursor);
    }

    @Test public void newMomentBody() throws Exception {
        SocialApi.MomentInput in = new SocialApi.MomentInput();
        in.body = "Hi"; in.audience = SocialApi.FOLLOWERS; in.commentsEnabled = false;
        in.mediaIds = Arrays.asList("i1", "i2"); in.consentId = "k1";
        in.placeName = " Mong Kok, Hong Kong "; in.lat = 22.319; in.lng = 114.169;
        JSONObject o = in.json();
        assertEquals("Hi", o.getString("body"));
        assertEquals("followers", o.getString("audience"));
        assertFalse(o.getBoolean("commentsEnabled"));
        assertEquals(2, o.getJSONArray("mediaIds").length());
        assertEquals("k1", o.getString("consentId"));
        JSONObject place = o.getJSONObject("place");
        assertEquals("Mong Kok, Hong Kong", place.getString("name"));
        assertEquals(22.319, place.getDouble("lat"), 1e-9);
        assertEquals(114.169, place.getDouble("lng"), 1e-9);

        SocialApi.MomentInput bare = new SocialApi.MomentInput();
        bare.body = "Just text";
        JSONObject b = bare.json();
        assertEquals("everyone", b.getString("audience"));
        assertFalse("no media, no consent", b.has("mediaIds") || b.has("consentId"));
        assertFalse("no place without a position", b.has("place"));
    }

    @Test public void momentProblems() {
        assertNull(SocialApi.momentProblem("Hi", 0, 0));
        assertNull("media alone is fine", SocialApi.momentProblem("", 3, 0));
        assertNull(SocialApi.momentProblem("", 0, 1));
        assertEquals("empty", SocialApi.momentProblem("  ", 0, 0));
        assertEquals("mixed", SocialApi.momentProblem("x", 1, 1));
        assertEquals("too_many_images", SocialApi.momentProblem("x", 10, 0));
        assertNull(SocialApi.momentProblem("x", 9, 0));
        assertEquals("too_many_videos", SocialApi.momentProblem("x", 0, 2));
        char[] big = new char[SocialApi.BODY_MAX + 1];
        Arrays.fill(big, 'a');
        assertEquals("body", SocialApi.momentProblem(new String(big), 0, 0));
    }

    @Test public void momentPictureLayout() {
        assertEquals(1, GroupsMedia.momentColumns(1));
        assertEquals(2, GroupsMedia.momentColumns(2));
        assertEquals(2, GroupsMedia.momentColumns(3));
        assertEquals(2, GroupsMedia.momentColumns(4));
        assertEquals(3, GroupsMedia.momentColumns(5));
        assertEquals(3, GroupsMedia.momentColumns(9));
    }

    @Test public void nearby() throws Exception {
        GroupsApi.Page<SocialApi.Nearby> p = GroupsApi.Page.from(j("{\"items\":[{\"profile\":" + PROFILE + ",\"distance\":\"< 1 km\",\"km\":0,\"lastSeenAt\":\"2026-12-26T09:00:00.000Z\"},"
                + "{\"profile\":{\"id\":\"u2\",\"handle\":\"bo\",\"name\":\"Bo\",\"bio\":null},\"distance\":\"300 km\",\"km\":300,\"lastSeenAt\":\"2026-12-20T09:00:00.000Z\"}],\"nextCursor\":\"300~u2\"}"),
                SocialApi.Nearby::from);
        assertEquals(2, p.items.size());
        SocialApi.Nearby a = p.items.get(0);
        assertEquals("ann", a.profile.handle); assertEquals("< 1 km", a.distance); assertEquals(0, a.km, 0);
        assertEquals("Dancer", a.bioLine());
        assertEquals("2026-12-26T09:00:00.000Z", a.lastSeenAt);
        assertNull(p.items.get(1).bioLine());
        assertEquals(300, p.items.get(1).km, 0);
        assertEquals("300~u2", p.nextCursor);
    }

    @Test public void sharingAndLocationBody() throws Exception {
        SocialApi.Sharing s = SocialApi.Sharing.from(j("{\"on\":true,\"since\":\"2026-12-26T10:00:00.000Z\"}"));
        assertTrue(s.on); assertEquals("2026-12-26T10:00:00.000Z", s.since);
        SocialApi.Sharing off = SocialApi.Sharing.from(j("{\"on\":false,\"since\":null}"));
        assertFalse(off.on); assertNull(off.since);
        JSONObject b = SocialApi.locationBody(22.3, 114.2, 35f, "install-1");
        assertEquals(22.3, b.getDouble("lat"), 1e-9); assertEquals(114.2, b.getDouble("lng"), 1e-9);
        assertEquals(35, b.getDouble("accuracyM"), 1e-6); assertEquals("install-1", b.getString("installId"));
        assertFalse(SocialApi.locationBody(1, 2, 0, null).has("accuracyM"));
    }

    @Test public void memberVideos() throws Exception {
        GroupsApi.Page<JSONObject> p = SocialApi.videosPage(j("{\"profile\":" + PROFILE + ",\"videos\":{\"items\":[{\"id\":\"v1\",\"title\":\"A\"},{\"title\":\"no id\"}],\"nextCursor\":\"c2\"}}"));
        assertEquals(1, p.items.size()); assertEquals("c2", p.nextCursor);
        assertTrue(SocialApi.videosPage(j("{\"profile\":{}}")).items.isEmpty());
    }

    @Test public void pathsAndNotifications() throws Exception {
        assertEquals("/api/v1/tempo/v1", SocialApi.item("tempo", "v1"));
        assertEquals("/api/v1/moments/m%201", SocialApi.item("moments", "m 1"));
        assertEquals("/api/v1/tempo/videos/v1", SocialApi.videoAlt("v1"));
        assertEquals("/api/v1/x/comments?cursor=a%7Eb", SocialApi.withCursor("/api/v1/x/comments", "a~b"));
        assertEquals("/api/v1/nearby", SocialApi.withCursor("/api/v1/nearby", null));
        assertTrue(SocialApi.noRoute(new Account.ApiError(404, "HTTP_404", "")));
        assertFalse("a JSON NOT_FOUND is the item, not the route", SocialApi.noRoute(new Account.ApiError(404, "NOT_FOUND", "")));
        JSONObject r = SocialApi.report("spam", "");
        assertEquals("spam", r.getString("reason")); assertFalse(r.has("note"));

        GroupsApi.Notification n = GroupsApi.Notification.from(j("{\"id\":\"n1\",\"kind\":\"video_like\",\"actor\":" + PROFILE + ",\"actorCount\":5,"
                + "\"target\":{\"kind\":\"tempo\",\"id\":\"v1\"},\"read\":false,\"createdAt\":\"2026-12-26T10:00:00.000Z\"}"));
        assertEquals("tempo", n.targetKind); assertEquals("v1", n.targetId); assertEquals(5, n.actorCount); assertEquals("v1", n.tempoVideoId);
        GroupsApi.Notification c = GroupsApi.Notification.from(j("{\"id\":\"n2\",\"kind\":\"moment_comment\",\"target\":{\"kind\":\"moments\",\"id\":\"m1\"},\"commentId\":\"c1\"}"));
        assertEquals("moments", c.targetKind); assertEquals("m1", c.targetId); assertEquals("c1", c.commentId); assertEquals(1, c.actorCount); assertNull(c.tempoVideoId);
    }
}
