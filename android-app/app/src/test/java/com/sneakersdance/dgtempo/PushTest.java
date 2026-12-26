package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.io.File;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.BeforeClass;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Push notifications: what a push from the site (src/lib/push.ts, data-only) shows and where a tap
 * leads. The strings are the real English ones from res/values/strings.xml.
 */
public class PushTest {
    private static final Map<Integer, String> EN = new HashMap<>();

    /** English strings.xml by R.string id, as Android would resolve them (\' unescaped). */
    @BeforeClass public static void english() throws Exception {
        Map<String, String> byName = new HashMap<>();
        NodeList l = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/values/strings.xml")).getElementsByTagName("string");
        for (int i = 0; i < l.getLength(); i++) {
            Element e = (Element) l.item(i);
            byName.put(e.getAttribute("name"), e.getTextContent().replace("\\'", "'").replace("\\\"", "\""));
        }
        for (Field f : R.string.class.getFields()) if (byName.containsKey(f.getName())) EN.put(f.getInt(null), byName.get(f.getName()));
    }

    private static final PushText.Strings S = res -> {
        String s = EN.get(res);
        if (s == null) throw new AssertionError("no English string for " + res);
        return s;
    };

    private static Map<String, String> data(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    @Test public void messagePushShowsWhoButNeverText() {
        PushText p = PushText.from(data("type", "message", "conversationId", "c1", "messageId", "m1",
                "actorHandle", "ann", "actorName", "Ann",
                "body", "secret words", "text", "secret words", "preview", "secret words"), S);   // even if a future site sent it
        assertNotNull(p);
        assertEquals("New message from Ann · @ann", p.title);
        assertEquals("Open DG Tempo to read it.", p.text);
        assertFalse(p.title.contains("secret") || p.text.contains("secret"));
        assertEquals(PushText.CH_MESSAGES, p.channel);
        assertEquals("c:c1", p.tag);
        assertEquals(PushText.Route.CONVERSATION, p.route());
        assertEquals("c1", p.extras().get(PushText.X_CONVERSATION));
        for (String v : p.extras().values()) assertFalse(v.contains("secret"));
    }

    @Test public void messagePushWithoutAName() {
        PushText p = PushText.from(data("type", "message", "conversationId", "c1"), S);
        assertEquals("New message from Someone", p.title);
        assertEquals("New message from @kev", PushText.from(data("type", "message", "conversationId", "c1", "actorHandle", "kev"), S).title);
        assertNull("a message push with no conversation", PushText.from(data("type", "message"), S));
    }

    @Test public void commentPush() {
        PushText p = PushText.from(data("type", "notification", "kind", "comment", "notificationId", "n1",
                "actorName", "Kevin", "actorHandle", "kev", "groupSlug", "kicks", "groupName", "Kicks", "postId", "p1", "commentId", "k1"), S);
        assertEquals("Kicks", p.title);
        assertEquals("Kevin · @kev commented on your post in Kicks.", p.text);
        assertEquals(PushText.CH_GROUPS, p.channel);
        assertEquals("p:p1", p.tag);
        assertEquals(PushText.Route.POST, p.route());
        assertEquals("p1", p.extras().get(PushText.X_POST));
        assertNull(p.extras().get(PushText.X_CONVERSATION));
    }

    @Test public void groupPushWithoutPostOpensNotifications() {
        PushText p = PushText.from(data("type", "notification", "kind", "join_approved", "notificationId", "n9", "groupName", "Kicks"), S);
        assertEquals("Your request to join Kicks was approved.", p.text);
        assertEquals("n:n9", p.tag);
        assertEquals(PushText.Route.NOTIFICATIONS, p.route());
        assertEquals("1", p.extras().get(PushText.X_PUSH));
        assertEquals(1, p.extras().size());
    }

    @Test public void noGroupNameFallsBack() {
        PushText p = PushText.from(data("type", "notification", "kind", "post_removed", "notificationId", "n2"), S);
        assertEquals("Groups", p.title);
        assertEquals("A moderator removed your post in a group.", p.text);
    }

    @Test public void messageRequestGoesToTheConversation() {
        PushText p = PushText.from(data("type", "notification", "kind", "message_request", "notificationId", "n3",
                "actorName", "Ann", "conversationId", "c7"), S);
        assertEquals("Messages", p.title);
        assertEquals("Ann sent you a message request.", p.text);
        assertEquals(PushText.CH_MESSAGES, p.channel);
        assertEquals("c:c7", p.tag);
        assertEquals(PushText.Route.CONVERSATION, p.route());
    }

    @Test public void everyKindHasItsOwnSentence() {
        String[] kinds = {"join_approved", "join_refused", "invited", "join_requested", "comment", "reply", "post_removed",
                "comment_removed", "post_taken_down", "comment_taken_down", "made_moderator", "ownership_offered",
                "ownership_accepted", "group_hidden", "listing_confirm", "listing_confirmed", "listing_declined",
                "listing_withdrawn", "message_request", "followed", "following_post", "following_listing", "following_video",
                "chat_mention", "chat_removed"};
        String other = PushText.notificationText("something_new", "Ann", "Kicks", S);
        assertEquals("Something new in Kicks.", other);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String k : kinds) {
            String t = PushText.notificationText(k, "Ann", "Kicks", S);
            assertNotEquals(k, other, t);
            assertFalse(k, t.contains("%"));
            assertTrue(k, seen.add(t));
        }
    }

    @Test public void chatMentionOpensTheGroupChat() {
        PushText p = PushText.from(data("type", "notification", "kind", "chat_mention", "notificationId", "n9",
                "actorHandle", "ann", "actorName", "Ann", "groupSlug", "kicks", "groupName", "Kicks"), S);
        assertNotNull(p);
        assertEquals("Ann · @ann mentioned you in the Kicks chat.", p.text);
        assertEquals("Kicks", p.title);
        assertEquals(PushText.CH_GROUPS, p.channel);
        assertEquals("n:n9", p.tag);
        assertEquals(PushText.Route.CHAT, p.route());
        assertEquals("kicks", p.extras().get(PushText.X_CHAT));
        assertEquals("Kicks", p.extras().get(PushText.X_CHAT_NAME));
        assertEquals("chat_mention", p.kind);
    }

    @Test public void chatRemovedOpensTheGroupChat() {
        PushText p = PushText.from(data("type", "notification", "kind", "chat_removed", "notificationId", "n10",
                "groupSlug", "kicks", "groupName", "Kicks"), S);
        assertNotNull(p);
        assertEquals("A moderator removed your message in the Kicks chat.", p.text);
        assertEquals(PushText.Route.CHAT, p.route());
        // other kinds with a group still go to the bell's list, not to the chat
        PushText q = PushText.from(data("type", "notification", "kind", "join_approved", "notificationId", "n11",
                "groupSlug", "kicks", "groupName", "Kicks"), S);
        assertEquals(PushText.Route.NOTIFICATIONS, q.route());
        assertNull(q.extras().get(PushText.X_CHAT));
        // a chat push without its group: the list
        PushText r = PushText.from(data("type", "notification", "kind", "chat_mention", "notificationId", "n12"), S);
        assertEquals(PushText.Route.NOTIFICATIONS, r.route());
    }

    @Test public void unknownPushesShowNothing() {
        assertNull(PushText.from(data("type", "promo"), S));
        assertNull(PushText.from(data(), S));
        assertNull(PushText.from(null, S));
    }

    @Test public void routes() {
        assertEquals(PushText.Route.CONVERSATION, PushText.route("c1", "p1"));
        assertEquals(PushText.Route.POST, PushText.route(null, "p1"));
        assertEquals(PushText.Route.POST, PushText.route("  ", "p1"));
        assertEquals(PushText.Route.NOTIFICATIONS, PushText.route(null, null));
        assertEquals(PushText.Route.NOTIFICATIONS, PushText.route("", ""));
    }

    @Test public void tapsDoNotShareARequestCode() {
        PushText a = PushText.from(data("type", "message", "conversationId", "c1"), S);
        PushText b = PushText.from(data("type", "message", "conversationId", "c2"), S);
        PushText c = PushText.from(data("type", "notification", "kind", "comment", "postId", "c1"), S);
        assertNotEquals(a.requestCode(), b.requestCode());
        assertNotEquals(a.requestCode(), c.requestCode());        // "c:c1" vs "p:c1"
        assertEquals(a.requestCode(), PushText.from(data("type", "message", "conversationId", "c1", "messageId", "m2"), S).requestCode());
    }

    // ---------------------------------------------------------------- following (docs/follows.md)

    @Test public void followedOpensTheFollowersProfile() {
        PushText p = PushText.from(data("type", "notification", "kind", "followed", "notificationId", "n5",
                "actorName", "Ann", "actorHandle", "ann"), S);
        assertEquals("Followers", p.title);
        assertEquals("Ann · @ann started following you.", p.text);
        assertEquals(PushText.CH_GROUPS, p.channel);
        assertEquals("n:n5", p.tag);
        assertEquals(PushText.Route.PROFILE, p.route());
        assertEquals("ann", p.extras().get(PushText.X_PROFILE));
        assertNull(p.extras().get(PushText.X_POST));
        // no handle: nothing to open but the bell's list
        PushText q = PushText.from(data("type", "notification", "kind", "followed", "notificationId", "n6", "actorName", "Ann"), S);
        assertEquals(PushText.Route.NOTIFICATIONS, q.route());
    }

    @Test public void followingPostAndListingOpenThePost() {
        PushText p = PushText.from(data("type", "notification", "kind", "following_post", "notificationId", "n7",
                "actorName", "Kevin", "actorHandle", "kev", "groupSlug", "kicks", "groupName", "Kicks", "postId", "p9"), S);
        assertEquals("Kicks", p.title);
        assertEquals("Kevin · @kev posted in Kicks.", p.text);
        assertEquals("p:p9", p.tag);
        assertEquals(PushText.Route.POST, p.route());
        assertNull("only followed opens a profile", p.extras().get(PushText.X_PROFILE));
        PushText l = PushText.from(data("type", "notification", "kind", "following_listing", "actorName", "Kevin",
                "groupName", "Kicks", "postId", "p10"), S);
        assertEquals("Kevin published a listing in Kicks.", l.text);
        assertEquals(PushText.Route.POST, l.route());
    }

    @Test public void followingVideoOpensTheVideo() {
        PushText p = PushText.from(data("type", "notification", "kind", "following_video", "notificationId", "n8",
                "actorName", "Kevin", "actorHandle", "kev", "tempoVideoId", "v1"), S);
        assertEquals("Videos", p.title);
        assertEquals("Kevin · @kev shared a new video.", p.text);
        assertEquals("v:v1", p.tag);                   // the site's collapse key
        assertEquals(PushText.Route.VIDEO, p.route());
        assertEquals("v1", p.extras().get(PushText.X_VIDEO));
        assertNull(p.extras().get(PushText.X_PROFILE));
    }

    @Test public void routeOrder() {
        assertEquals(PushText.Route.POST, PushText.route(null, "p1", "v1", "ann"));
        assertEquals(PushText.Route.VIDEO, PushText.route(null, null, "v1", "ann"));
        assertEquals(PushText.Route.PROFILE, PushText.route(null, null, " ", "ann"));
        assertEquals(PushText.Route.NOTIFICATIONS, PushText.route(null, null, null, ""));
        assertEquals("ann", PushText.profileFor("followed", "ann"));
        assertNull(PushText.profileFor("following_post", "ann"));
        assertNull(PushText.profileFor("followed", " "));
    }

    @Test public void adminPushShowsItsOwnTitleAndText() {
        PushText p = PushText.from(data("type", "admin", "pushId", "a1", "title", "New feature", "body", "Group chat is live."), S);
        assertNotNull(p);
        assertEquals("New feature", p.title);
        assertEquals("Group chat is live.", p.text);
        assertEquals(PushText.CH_NEWS, p.channel);
        assertEquals("a:a1", p.tag);
        assertTrue("a tap just opens the app", p.extras().isEmpty());
    }

    @Test public void adminPushNeedsTitleAndTextAndIsClipped() {
        assertNull(PushText.from(data("type", "admin", "title", "Only a title"), S));
        assertNull(PushText.from(data("type", "admin", "body", "Only text"), S));
        PushText p = PushText.from(data("type", "admin", "title", "x".repeat(100), "body", "y".repeat(500)), S);
        assertEquals(65, p.title.length());
        assertEquals(240, p.text.length());
    }

    @Test public void videoCommentOpensTheVideoWithItsComments() {
        PushText p = PushText.from(data("type", "notification", "kind", "video_comment", "actorName", "Ann", "actorHandle", "ann",
                "targetKind", "tempo", "targetId", "v1", "commentId", "c1"), S);
        assertNotNull(p);
        assertEquals("Ann · @ann commented on your video.", p.text);
        assertEquals(PushText.Route.VIDEO, p.route());
        assertEquals("v1", p.extras().get(PushText.X_VIDEO));
        assertEquals("1", p.extras().get(PushText.X_COMMENTS));
    }

    @Test public void socialKindAsTheType() {
        PushText p = PushText.from(data("type", "moment_like", "actorName", "Ann", "actorCount", "5", "targetKind", "moments", "targetId", "m1"), S);
        assertNotNull("api.md: data.type uses the kind names", p);
        assertEquals("Ann and 4 others liked your moment.", p.text);
        assertEquals(PushText.Route.MOMENT, p.route());
        assertEquals("m1", p.extras().get(PushText.X_MOMENT));
        assertNull("a like opens the moment, not its comments", p.extras().get(PushText.X_COMMENTS));
        assertEquals("l:m1", p.tag);
    }

    @Test public void groupedLikeSentences() {
        assertEquals("Ann liked your video.", PushText.notificationText("video_like", "Ann", "", 1, S));
        assertEquals("Ann and 1 other liked your video.", PushText.notificationText("video_like", "Ann", "", 2, S));
        assertEquals("Ann and 9 others liked your video.", PushText.notificationText("video_like", "Ann", "", 10, S));
        assertEquals("Ann posted a new moment.", PushText.notificationText("followed_moment", "Ann", "g", S));
        assertEquals("Ann replied to your comment.", PushText.notificationText("comment_reply", "Ann", "g", S));
    }

    @Test public void replyOnAMomentAndBadTargets() {
        PushText p = PushText.from(data("type", "notification", "kind", "comment_reply", "targetKind", "moments", "targetId", "m9"), S);
        assertEquals(PushText.Route.MOMENT, p.route());
        assertEquals("1", p.extras().get(PushText.X_COMMENTS));
        assertNull("no target: nothing to open", PushText.from(data("type", "notification", "kind", "video_like"), S));
        assertNull("an id goes into a path", PushText.from(data("type", "video_like", "targetKind", "tempo", "targetId", "../x"), S));
    }
}
