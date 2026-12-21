package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

/** Following members: parsing the /api/v1 follow DTOs (website src/lib/follows/*) and the shared rules (Follows). */
public class FollowsTest {
    private static JSONObject j(String s) throws Exception { return new JSONObject(s); }

    @Test public void followState() throws Exception {
        GroupsApi.FollowState f = GroupsApi.FollowState.from(j("{\"isFollowing\":true,\"notify\":true,\"followsYou\":false,\"followerCount\":12,\"followingCount\":3}"));
        assertTrue(f.isFollowing);
        assertTrue(f.notify);
        assertFalse(f.followsYou);
        assertEquals(12, f.followerCount);
        assertEquals(3, f.followingCount);
        GroupsApi.FollowState off = GroupsApi.FollowState.from(j("{\"isFollowing\":false,\"notify\":true,\"followsYou\":true,\"followerCount\":-1}"));
        assertFalse("no bell without following", off.notify);
        assertTrue(off.followsYou);
        assertEquals(0, off.followerCount);
        assertEquals(0, off.followingCount);
        assertNull(GroupsApi.FollowState.from(null));
    }

    @Test public void profileCarriesFollow() throws Exception {
        GroupsApi.MemberProfile m = GroupsApi.MemberProfile.from(j("{\"profile\":{\"id\":\"u2\",\"handle\":\"ann\",\"name\":\"Ann\",\"bio\":\"hi\"},"
                + "\"trust\":null,\"blocked\":false,\"follow\":{\"isFollowing\":false,\"notify\":false,\"followsYou\":true,\"followerCount\":5,\"followingCount\":7}}"));
        assertEquals("ann", m.profile.handle);
        assertNotNull(m.follow);
        assertTrue(m.follow.followsYou);
        assertEquals(7, m.follow.followingCount);
        GroupsApi.MemberProfile old = GroupsApi.MemberProfile.from(j("{\"profile\":{\"id\":\"u2\",\"name\":\"Ann\"},\"blocked\":false}"));
        assertNull("a site without follows", old.follow);
    }

    @Test public void followList() throws Exception {
        GroupsApi.Page<GroupsApi.FollowMember> p = GroupsApi.Page.from(j("{\"items\":["
                + "{\"id\":\"u1\",\"handle\":\"kev\",\"name\":\"Kevin\",\"avatarUrl\":null,\"bio\":\"dancer\",\"joinedAt\":\"2026-01-01T00:00:00.000Z\",\"isFollowing\":true},"
                + "{\"id\":\"u3\",\"handle\":null,\"name\":\"Zed\",\"bio\":null,\"isFollowing\":false}],"
                + "\"nextCursor\":\"2026-12-20T10:00:00.000Z~u3\"}"), GroupsApi.FollowMember::from);
        assertEquals(2, p.items.size());
        assertEquals("kev", p.items.get(0).profile.handle);
        assertEquals("dancer", p.items.get(0).bio);
        assertTrue(p.items.get(0).isFollowing);
        assertNull(p.items.get(1).profile.handle);
        assertNull(p.items.get(1).bio);
        assertFalse(p.items.get(1).isFollowing);
        assertEquals("2026-12-20T10:00:00.000Z~u3", p.nextCursor);
        assertNull(GroupsApi.Page.from(j("{\"items\":[],\"nextCursor\":null}"), GroupsApi.FollowMember::from).nextCursor);
    }

    @Test public void feed() throws Exception {
        GroupsApi.Page<GroupsApi.FeedItem> p = GroupsApi.FeedItem.page(j("{\"items\":["
                + "{\"type\":\"post\",\"createdAt\":\"2026-12-21T10:00:00.000Z\",\"post\":{\"id\":\"p1\",\"group\":{\"id\":\"g\",\"slug\":\"kicks\",\"name\":\"Kicks\"},"
                + "\"author\":{\"id\":\"u1\",\"handle\":\"kev\",\"name\":\"Kevin\"},\"kind\":\"post\",\"body\":\"new kicks\",\"status\":\"visible\"}},"
                + "{\"type\":\"video\",\"createdAt\":\"2026-12-21T09:00:00.000Z\",\"video\":{\"id\":\"v1\",\"title\":\"Cage run\",\"category\":\"chalk_cage\"}},"
                + "{\"type\":\"post\",\"createdAt\":\"2026-12-21T08:00:00.000Z\",\"post\":{\"id\":\"p2\",\"kind\":\"listing\",\"body\":\"\",\"listing\":{\"type\":\"sell\",\"title\":\"AJ1\",\"status\":\"open\"}}},"
                + "{\"type\":\"poll\",\"createdAt\":\"2026-12-21T07:00:00.000Z\"},"         // a newer site's type: dropped
                + "{\"type\":\"video\",\"createdAt\":\"2026-12-21T06:00:00.000Z\",\"video\":null},"
                + "{\"type\":\"post\",\"createdAt\":\"2026-12-21T05:00:00.000Z\"}"
                + "],\"nextCursor\":\"2026-12-21T05:00:00.000000Z~p0\"}"));
        assertEquals(3, p.items.size());
        GroupsApi.FeedItem a = p.items.get(0), b = p.items.get(1), c = p.items.get(2);
        assertFalse(a.isVideo());
        assertEquals("p1", a.post.id);
        assertEquals("Kicks", a.post.groupName);
        assertFalse(a.post.isListing());
        assertTrue(b.isVideo());
        assertNull(b.post);
        assertEquals("v1", b.video.optString("id"));
        assertEquals(R.string.cat_chalk_cage, VideosTab.categoryName(b.video));
        assertTrue("listings come as posts", c.post.isListing());
        assertEquals("2026-12-21T05:00:00.000000Z~p0", p.nextCursor);
        assertTrue(p.pinned.isEmpty());
    }

    @Test public void notificationHasTheVideo() throws Exception {
        GroupsApi.Notification n = GroupsApi.Notification.from(j("{\"id\":\"n1\",\"kind\":\"following_video\",\"actor\":{\"id\":\"u1\",\"handle\":\"kev\",\"name\":\"Kevin\"},"
                + "\"group\":null,\"postId\":null,\"commentId\":null,\"conversationId\":null,\"tempoVideoId\":\"v1\",\"detail\":null,\"read\":false,\"createdAt\":\"2026-12-21T10:00:00.000Z\"}"));
        assertEquals("v1", n.tempoVideoId);
        assertEquals(PushText.Route.VIDEO, PushText.route(n.conversationId, n.postId, n.tempoVideoId, PushText.profileFor(n.kind, n.actor.handle)));
        assertNull(GroupsApi.Notification.from(j("{\"id\":\"n2\",\"kind\":\"comment\"}")).tempoVideoId);
    }

    @Test public void errors() throws Exception {
        Account.ApiError blocked = Account.ApiError.from(403, j("{\"error\":{\"code\":\"BLOCKED\",\"message\":\"Unblock this member to follow them\"}}"));
        assertEquals(R.string.fo_err_blocked, Follows.errorRes(blocked.code, blocked.detail("limit")));
        Account.ApiError max = Account.ApiError.from(429, j("{\"error\":{\"code\":\"LIMIT\",\"message\":\"x\",\"detail\":{\"limit\":\"following\",\"max\":2000}}}"));
        assertEquals(R.string.fo_err_limit, Follows.errorRes(max.code, max.detail("limit")));
        Account.ApiError rate = Account.ApiError.from(429, j("{\"error\":{\"code\":\"LIMIT\",\"message\":\"x\",\"detail\":{\"limit\":\"rate\"}}}"));
        assertEquals(R.string.fo_err_rate, Follows.errorRes(rate.code, rate.detail("limit")));
        assertEquals("other limits: the usual mapping", 0, Follows.errorRes("LIMIT", "posts_per_day"));
        assertEquals(0, Follows.errorRes("NOT_FOUND", null));
        assertEquals(0, Follows.errorRes("INVALID", null));
    }

    @Test public void whoSeesWhat() {
        assertTrue(Follows.canFollow("u2", "u1", false));
        assertFalse("myself", Follows.canFollow("u1", "u1", false));
        assertFalse("I blocked them", Follows.canFollow("u2", "u1", true));
        assertFalse(Follows.canFollow(null, "u1", false));
        assertTrue(Follows.canRemove(Follows.FOLLOWERS, true, "u2", "u1"));
        assertFalse("someone else's list", Follows.canRemove(Follows.FOLLOWERS, false, "u2", "u1"));
        assertFalse("following list", Follows.canRemove(Follows.FOLLOWING, true, "u2", "u1"));
        assertFalse("myself", Follows.canRemove(Follows.FOLLOWERS, true, "u1", "u1"));
    }
}
