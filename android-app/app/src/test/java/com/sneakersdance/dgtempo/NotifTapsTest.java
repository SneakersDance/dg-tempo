package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

/** Notifications: who did it (website docs/social/api.md, 2026-12-27): the new fields, the liker DTO, and what each tap opens. */
public class NotifTapsTest {
    private static final String ANN = "{\"id\":\"u1\",\"handle\":\"ann\",\"name\":\"Ann\",\"avatarUrl\":null}";
    private static final String BOB = "{\"id\":\"u2\",\"handle\":\"bob\",\"name\":\"Bob\",\"avatarUrl\":\"https://x/b.jpg\"}";
    private static final String CY = "{\"id\":\"u3\",\"handle\":\"cy\",\"name\":\"Cy\"}";
    private static final String DEE = "{\"id\":\"u4\",\"handle\":\"dee\",\"name\":\"Dee\"}";

    private static GroupsApi.Notification n(String json) throws Exception { return GroupsApi.Notification.from(new JSONObject(json)); }

    @Test public void recentActorsAndFollowingActor() throws Exception {
        GroupsApi.Notification l = n("{\"id\":\"n1\",\"kind\":\"video_like\",\"actor\":" + ANN + ",\"actorCount\":4,"
                + "\"recentActors\":[" + ANN + "," + BOB + "," + CY + "],\"followingActor\":true,\"target\":{\"kind\":\"tempo\",\"id\":\"v1\"}}");
        assertEquals(3, l.recentActors.size());
        assertEquals("ann", l.recentActors.get(0).handle);
        assertEquals("https://x/b.jpg", l.recentActors.get(1).avatarUrl);
        assertTrue(l.followingActor);

        GroupsApi.Notification f = n("{\"id\":\"n2\",\"kind\":\"followed\",\"actor\":" + ANN + ",\"recentActors\":[" + ANN + "],\"followingActor\":false}");
        assertEquals(1, f.recentActors.size());
        assertFalse(f.followingActor);

        GroupsApi.Notification none = n("{\"id\":\"n3\",\"kind\":\"join_approved\",\"actor\":null,\"recentActors\":[],\"followingActor\":false}");
        assertTrue(none.recentActors.isEmpty());
    }

    @Test public void olderServerWithoutTheFields() throws Exception {
        GroupsApi.Notification f = n("{\"id\":\"n1\",\"kind\":\"followed\",\"actor\":" + ANN + "}");
        assertEquals("missing recentActors: [actor]", 1, f.recentActors.size());
        assertEquals("ann", f.recentActors.get(0).handle);
        assertFalse("missing followingActor: false", f.followingActor);
        GroupsApi.Notification g = n("{\"id\":\"n2\",\"kind\":\"join_approved\"}");
        assertTrue("no actor: []", g.recentActors.isEmpty());
        assertFalse(g.followingActor);
    }

    @Test public void likerDto() throws Exception {
        GroupsApi.Page<SocialApi.Liker> p = GroupsApi.Page.from(new JSONObject("{\"items\":["
                + "{\"profile\":" + ANN + ",\"likedAt\":\"2026-12-27T10:00:00.000Z\",\"isFollowing\":true,\"isMe\":false},"
                + "{\"profile\":" + BOB + ",\"likedAt\":\"2026-12-27T09:00:00.000Z\",\"isFollowing\":false,\"isMe\":true},"
                + "{\"profile\":" + CY + "}],\"nextCursor\":\"c2\"}"), SocialApi.Liker::from);
        assertEquals(3, p.items.size());
        assertEquals("c2", p.nextCursor);
        SocialApi.Liker a = p.items.get(0), b = p.items.get(1), c = p.items.get(2);
        assertEquals("ann", a.profile.handle); assertEquals("2026-12-27T10:00:00.000Z", a.likedAt);
        assertTrue(a.isFollowing); assertFalse(a.isMe);
        assertTrue(b.isMe); assertFalse(b.isFollowing);
        assertNull(c.likedAt); assertFalse(c.isFollowing); assertFalse(c.isMe);
        assertNull(GroupsApi.Page.from(new JSONObject("{\"items\":[]}"), SocialApi.Liker::from).nextCursor);
        assertEquals("/api/v1/moments/m1/likes?cursor=c2", SocialApi.withCursor(SocialApi.item(SocialApi.MOMENTS, "m1") + "/likes", "c2"));
    }

    @Test public void followedOpensTheFollowerFirst() throws Exception {
        // even with fields that would otherwise catch it further down
        GroupsApi.Notification f = n("{\"id\":\"n1\",\"kind\":\"followed\",\"actor\":" + ANN + ",\"tempoVideoId\":\"v9\",\"postId\":\"p1\",\"group\":{\"slug\":\"g\",\"name\":\"G\"}}");
        assertEquals(NotifTaps.Open.PROFILE, NotifTaps.row(f));
        assertEquals(NotifTaps.Open.PROFILE, NotifTaps.avatars(f));
        assertEquals(NotifTaps.Open.NONE, NotifTaps.others(f));
        assertTrue(NotifTaps.followBack(f));
        GroupsApi.Notification noHandle = n("{\"id\":\"n2\",\"kind\":\"followed\",\"actor\":{\"id\":\"u1\",\"name\":\"Ann\"}}");
        // an older account without a handle opens by user id ("adj started following you")
        assertEquals(NotifTaps.Open.PROFILE, NotifTaps.row(noHandle));
        assertEquals(NotifTaps.Open.PROFILE, NotifTaps.avatars(noHandle));
        assertEquals("u1", NotifTaps.actorHandle(noHandle));
        assertTrue(NotifTaps.followBack(noHandle));
        GroupsApi.Notification nobody = n("{\"id\":\"n3\",\"kind\":\"followed\"}");
        assertEquals(NotifTaps.Open.NONE, NotifTaps.row(nobody));
        assertFalse(NotifTaps.followBack(nobody));
    }

    @Test public void groupedLikeOpensTheLikers() throws Exception {
        GroupsApi.Notification l = n("{\"id\":\"n1\",\"kind\":\"video_like\",\"actor\":" + ANN + ",\"actorCount\":3,"
                + "\"recentActors\":[" + ANN + "," + BOB + "," + CY + "," + DEE + "],\"target\":{\"kind\":\"tempo\",\"id\":\"v1\"}}");
        assertEquals(NotifTaps.Open.VIDEO, NotifTaps.row(l));
        assertEquals(NotifTaps.Open.LIKERS, NotifTaps.avatars(l));
        assertEquals(NotifTaps.Open.LIKERS, NotifTaps.others(l));
        assertEquals(SocialApi.TEMPO, NotifTaps.targetKind(l));
        assertEquals("at most 3 faces", 3, NotifTaps.avatarList(l).size());
        assertFalse(NotifTaps.followBack(l));

        GroupsApi.Notification m = n("{\"id\":\"n2\",\"kind\":\"moment_like\",\"actor\":" + ANN + ",\"actorCount\":2,\"target\":{\"kind\":\"moments\",\"id\":\"m1\"}}");
        assertEquals(NotifTaps.Open.MOMENT, NotifTaps.row(m));
        assertEquals(NotifTaps.Open.LIKERS, NotifTaps.avatars(m));
        assertEquals(SocialApi.MOMENTS, NotifTaps.targetKind(m));
        assertEquals("older server: the actor's face", 1, NotifTaps.avatarList(m).size());

        GroupsApi.Notification one = n("{\"id\":\"n3\",\"kind\":\"video_like\",\"actor\":" + ANN + ",\"actorCount\":1,\"target\":{\"kind\":\"tempo\",\"id\":\"v1\"}}");
        assertEquals("one liker: their profile", NotifTaps.Open.PROFILE, NotifTaps.avatars(one));
        assertEquals(NotifTaps.Open.NONE, NotifTaps.others(one));
    }

    @Test public void otherKindsKeepTheirTargets() throws Exception {
        assertEquals(NotifTaps.Open.MOMENT, NotifTaps.row(n("{\"kind\":\"moment_comment\",\"actor\":" + ANN + ",\"target\":{\"kind\":\"moments\",\"id\":\"m1\"}}")));
        assertEquals(NotifTaps.Open.VIDEO, NotifTaps.row(n("{\"kind\":\"video_comment\",\"actor\":" + ANN + ",\"target\":{\"kind\":\"tempo\",\"id\":\"v1\"}}")));
        assertEquals(NotifTaps.Open.VIDEO, NotifTaps.row(n("{\"kind\":\"following_video\",\"actor\":" + ANN + ",\"tempoVideoId\":\"v1\"}")));
        assertEquals(NotifTaps.Open.POST, NotifTaps.row(n("{\"kind\":\"comment\",\"actor\":" + ANN + ",\"postId\":\"p1\",\"group\":{\"slug\":\"g\",\"name\":\"G\"}}")));
        assertEquals(NotifTaps.Open.CHAT, NotifTaps.row(n("{\"kind\":\"chat_mention\",\"actor\":" + ANN + ",\"group\":{\"slug\":\"g\",\"name\":\"G\"}}")));
        assertEquals(NotifTaps.Open.CONVERSATION, NotifTaps.row(n("{\"kind\":\"message_request\",\"actor\":" + ANN + ",\"conversationId\":\"c1\"}")));
        assertEquals(NotifTaps.Open.GROUP, NotifTaps.row(n("{\"kind\":\"join_approved\",\"group\":{\"slug\":\"g\",\"name\":\"G\"}}")));
        GroupsApi.Notification c = n("{\"kind\":\"comment\",\"actor\":" + ANN + ",\"postId\":\"p1\"}");
        assertEquals("the face opens the commenter", NotifTaps.Open.PROFILE, NotifTaps.avatars(c));
        assertEquals(NotifTaps.Open.NONE, NotifTaps.avatars(n("{\"kind\":\"join_approved\"}")));
    }

    @Test public void theTappableParts() {
        String who = "Twing3313 · @3104769427";
        String en = who + " and 2 others liked your video.";
        assertArrayEquals(new int[]{0, who.length()}, NotifTaps.whoRange(en, who));
        int[] o = NotifTaps.othersRange(en, who, 3);
        assertEquals("and 2 others", en.substring(o[0], o[1]));
        String two = "Ann and 1 other liked your moment.";
        int[] t = NotifTaps.othersRange(two, "Ann", 2);
        assertEquals("and 1 other", two.substring(t[0], t[1]));
        String ja = "Annさんと他4人があなたの動画にいいねしました。";
        int[] j = NotifTaps.othersRange(ja, "Ann", 5);
        assertEquals("さんと他4人", ja.substring(j[0], j[1]));
        String de = "Ann und 12 weiteren gefällt dein Video.";
        int[] d = NotifTaps.othersRange(de, "Ann", 13);
        assertEquals("und 12 weiteren", de.substring(d[0], d[1]));
        assertNull("one like: no others", NotifTaps.othersRange("Ann liked your video.", "Ann", 1));
        assertNull("not in the sentence", NotifTaps.othersRange("Someone liked it.", "Ann", 3));
        assertNull("the number is part of a bigger one", NotifTaps.othersRange("Ann and 12 others", "Ann", 2));
    }
}
