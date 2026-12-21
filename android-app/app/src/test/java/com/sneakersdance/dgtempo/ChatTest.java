package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;

/** Group chat (docs/groups/chat.md): parsing, merging pages and polls, @mentions, badges, errors. */
public class ChatTest {
    private static GroupsApi.ChatMessage msg(String id, String at) {
        GroupsApi.ChatMessage m = new GroupsApi.ChatMessage();
        m.id = id; m.createdAt = at; m.body = "text " + id; m.status = "visible";
        return m;
    }

    private static String t(int sec) { return String.format("2026-12-21T10:00:%02d.000Z", sec); }

    private static List<GroupsApi.ChatMessage> ms(GroupsApi.ChatMessage... m) { return new ArrayList<>(Arrays.asList(m)); }

    private static String ids(ChatLogic.Timeline tl) {
        StringBuilder b = new StringBuilder();
        for (GroupsApi.ChatMessage m : tl.items) b.append(m.id);
        return b.toString();
    }

    @Test public void parsesAPage() throws Exception {
        JSONObject o = new JSONObject("{\"group\":{\"id\":\"g1\",\"slug\":\"kicks\",\"name\":\"Kicks\",\"chatEnabled\":true},"
                + "\"canSend\":true,\"canModerate\":false,\"hasOlder\":true,\"serverTime\":\"2026-12-21T10:00:00.000Z\","
                + "\"items\":[{\"id\":\"m1\",\"sender\":{\"id\":\"u1\",\"handle\":\"ann\",\"name\":\"Ann\",\"avatarUrl\":null},\"mine\":false,"
                + "\"body\":\"hi @bob\",\"status\":\"visible\",\"replyTo\":{\"id\":\"m0\",\"senderName\":\"Bob\",\"excerpt\":null},"
                + "\"media\":[{\"id\":\"x\",\"kind\":\"image\",\"status\":\"ready\"}],\"canDelete\":false,\"canRemove\":false,\"canRestore\":false,"
                + "\"createdAt\":\"2026-12-21T09:59:00.000Z\"},"
                + "{\"id\":\"m2\",\"sender\":null,\"mine\":false,\"body\":null,\"status\":\"removed\",\"replyTo\":null,\"media\":[],"
                + "\"canDelete\":false,\"canRemove\":false,\"canRestore\":false,\"createdAt\":\"2026-12-21T09:59:30.000Z\"}],"
                + "\"changed\":[]}");
        GroupsApi.ChatPage p = GroupsApi.ChatPage.from(o);
        assertEquals("kicks", p.state.slug);
        assertTrue(p.state.chatEnabled);
        assertTrue(p.state.canSend);
        assertFalse(p.state.canModerate);
        assertTrue(p.hasOlder);
        assertEquals("2026-12-21T10:00:00.000Z", p.serverTime);
        assertEquals(2, p.items.size());
        GroupsApi.ChatMessage a = p.items.get(0);
        assertEquals("ann", a.sender.handle);
        assertTrue(a.isReply());
        assertEquals("Bob", a.replyName);
        assertNull("a deleted quote has no excerpt", a.replyExcerpt);
        assertEquals(1, a.media.size());
        GroupsApi.ChatMessage b = p.items.get(1);
        assertNull(b.sender);
        assertTrue(b.gone());
        assertTrue(b.removed());
        assertFalse(b.isReply());
        assertTrue(p.changed.isEmpty());
    }

    @Test public void groupHasChatFields() throws Exception {
        GroupsApi.Group g = GroupsApi.Group.from(new JSONObject("{\"id\":\"g\",\"slug\":\"s\",\"name\":\"N\",\"chatEnabled\":true,\"chatUnread\":100}"));
        assertTrue(g.chatEnabled);
        assertEquals(100, g.chatUnread);
        GroupsApi.Group old = GroupsApi.Group.from(new JSONObject("{\"id\":\"g\",\"slug\":\"s\",\"name\":\"N\"}"));
        assertFalse(old.chatEnabled);
        assertEquals(-1, old.chatUnread);
    }

    @Test public void chatPath() {
        assertEquals("/api/v1/groups/kicks/chat", GroupsApi.chatPath("kicks", null, null, null));
        assertEquals("/api/v1/groups/kicks/chat?after=m9&since=2026-12-21T10%3A00%3A00.000Z",
                GroupsApi.chatPath("kicks", "m9", null, "2026-12-21T10:00:00.000Z"));
        assertEquals("/api/v1/groups/kicks/chat?before=m1", GroupsApi.chatPath("kicks", null, "m1", null));
    }

    @Test public void appendsDedupesAndKeepsTimeOrder() {
        ChatLogic.Timeline tl = new ChatLogic.Timeline();
        assertEquals(Arrays.asList(0, 1), tl.append(ms(msg("a", t(1)), msg("b", t(2)))));
        assertEquals("a", tl.firstId());
        assertEquals("b", tl.lastId());
        // the poll brings b again and c: only c is new
        assertEquals(Arrays.asList(2), tl.append(ms(msg("b", t(2)), msg("c", t(3)))));
        assertEquals("abc", ids(tl));
        // my sent message e is shown; a poll that raced it brings d (older) and e again
        tl.append(ms(msg("e", t(5))));
        assertEquals(Arrays.asList(3), tl.append(ms(msg("d", t(4)), msg("e", t(5)))));
        assertEquals("abcde", ids(tl));
        assertTrue(tl.append(null).isEmpty());
    }

    @Test public void positionsAreFinalWhenSeveralGoInPlace() {
        ChatLogic.Timeline tl = new ChatLogic.Timeline();
        tl.append(ms(msg("a", t(1)), msg("z", t(9))));
        List<Integer> at = tl.append(ms(msg("c", t(3)), msg("b", t(2))));
        assertEquals("abcz", ids(tl));
        assertEquals("c went to 1, then b went before it", Arrays.asList(2, 1), at);
        for (int i = 0; i < at.size(); i++) assertSame(tl.items.get(at.get(i)), tl.get(i == 0 ? "c" : "b"));
    }

    @Test public void olderPagesGoOnTop() {
        ChatLogic.Timeline tl = new ChatLogic.Timeline();
        tl.append(ms(msg("c", t(3)), msg("d", t(4))));
        assertEquals(2, tl.prepend(ms(msg("a", t(1)), msg("b", t(2)), msg("c", t(3)))));
        assertEquals("abcd", ids(tl));
        assertEquals("a", tl.firstId());
        assertEquals("d", tl.lastId());
        assertEquals(0, tl.prepend(ms(msg("a", t(1)))));
    }

    @Test public void changedReplacesById() {
        ChatLogic.Timeline tl = new ChatLogic.Timeline();
        tl.append(ms(msg("a", t(1)), msg("b", t(2)), msg("c", t(3))));
        GroupsApi.ChatMessage gone = msg("b", t(2));
        gone.body = null; gone.status = "deleted";
        GroupsApi.ChatMessage unknown = msg("q", t(0));
        assertEquals(Arrays.asList(1), tl.replace(ms(gone, unknown)));
        assertTrue(tl.items.get(1).gone());
        assertSame(gone, tl.get("b"));
        assertEquals(3, tl.size());
        assertNull("not shown: ignored", tl.get("q"));
        assertTrue(tl.replace(null).isEmpty());
    }

    @Test public void mentionsFollowTheServersRule() {
        assertEquals(Arrays.asList("ann", "bob_2"), ChatLogic.mentions("@Ann and @bob_2, again @ann"));
        assertTrue(ChatLogic.mentions("mail me at x@ann.com").isEmpty());
        assertTrue(ChatLogic.mentions("@ab is too short, @@ann doubled").isEmpty());
        assertTrue(ChatLogic.mentions("@abcdefghijklmnopqrstu is too long").isEmpty());
        assertEquals(Arrays.asList("ann"), ChatLogic.mentions("(@ann)"));
        List<int[]> spans = ChatLogic.mentionSpans("hi @ann!");
        assertEquals(1, spans.size());
        assertArrayEquals(new int[]{3, 7}, spans.get(0));
        assertTrue(ChatLogic.mentionsMe("thanks @ANN", "ann"));
        assertTrue(ChatLogic.mentionsMe("thanks @ann", "@Ann"));
        assertFalse(ChatLogic.mentionsMe("thanks @anna", "ann"));
        assertFalse(ChatLogic.mentionsMe("thanks @ann", null));
        assertFalse(ChatLogic.mentionsMe(null, "ann"));
    }

    @Test public void unreadBadge() {
        assertEquals("", ChatLogic.badge(0));
        assertEquals("", ChatLogic.badge(-1));
        assertEquals("1", ChatLogic.badge(1));
        assertEquals("99", ChatLogic.badge(99));
        assertEquals("99+", ChatLogic.badge(100));
        assertEquals("99+", ChatLogic.badge(250));
    }

    @Test public void excerpt() {
        assertNull(ChatLogic.excerpt(null, 10));
        assertEquals("one line", ChatLogic.excerpt("one\n  line ", 80));
        assertEquals("abcde…", ChatLogic.excerpt("abcdefghij", 5));
        assertEquals("a…", ChatLogic.excerpt("a\uD83D\uDE00bc", 2));      // never half an emoji
    }

    @Test public void whyNoSend() {
        assertEquals(R.string.ch_no_send_archived, ChatLogic.whyNoSend(true, true, false));
        assertEquals(R.string.ch_no_send_off, ChatLogic.whyNoSend(false, false, true));
        assertEquals(R.string.ch_no_send_read_only, ChatLogic.whyNoSend(true, false, true));
        assertEquals(R.string.ch_no_send, ChatLogic.whyNoSend(true, false, false));
    }

    @Test public void errors() {
        assertEquals(R.string.ch_err_member, ChatLogic.errorRes("FORBIDDEN", "chat", null, false));
        assertEquals(R.string.ch_err_off, ChatLogic.errorRes("FORBIDDEN", "chat", null, true));
        assertEquals(R.string.ch_err_off, ChatLogic.errorRes("FORBIDDEN", "chat", null, null));
        assertEquals(R.string.ch_err_off, ChatLogic.errorRes("FORBIDDEN", null, null, true));
        assertEquals(0, ChatLogic.errorRes("FORBIDDEN", null, null, null));
        assertEquals(R.string.ch_no_send_read_only, ChatLogic.errorRes("READ_ONLY", null, null, true));
        assertEquals(R.string.ch_err_rate, ChatLogic.errorRes("LIMIT", null, "rate", true));
        assertEquals("other limits: the usual text", 0, ChatLogic.errorRes("LIMIT", null, "images_per_day", true));
        assertEquals(R.string.ch_err_gone, ChatLogic.errorRes("NOT_FOUND", "replyToId", null, true));
        assertEquals(0, ChatLogic.errorRes("NOT_FOUND", null, null, true));
        assertEquals(R.string.ch_err_body, ChatLogic.errorRes("INVALID", "body", null, true));
        assertEquals("media problems: the usual text", 0, ChatLogic.errorRes("INVALID", "mediaIds", null, true));
        assertEquals(0, ChatLogic.errorRes("MEDIA_NOT_READY", null, null, true));
        assertEquals(0, ChatLogic.errorRes(null, null, null, true));
    }
}
