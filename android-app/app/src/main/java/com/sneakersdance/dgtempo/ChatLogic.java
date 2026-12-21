package com.sneakersdance.dgtempo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pure parts of a group chat (docs/groups/chat.md), no Android, unit-tested (ChatTest): the
 * timeline that merges pages and polls, @mentions, the unread badge, why one can't send, and which
 * text an error gets.
 */
final class ChatLogic {
    private ChatLogic() {}

    static final int BODY_MAX = 2000;
    /** The server's unread cap: 100 means "more than 99". */
    static final int UNREAD_CAP = 100;

    // ---------------------------------------------------------------- the timeline

    /**
     * The messages on screen, oldest first, one per id. Every change says where it happened so the
     * screen can add or redraw exactly that row (the list's children are in the same order).
     */
    static final class Timeline {
        final List<GroupsApi.ChatMessage> items = new ArrayList<>();
        private final Map<String, GroupsApi.ChatMessage> byId = new HashMap<>();

        int size() { return items.size(); }
        boolean isEmpty() { return items.isEmpty(); }
        void clear() { items.clear(); byId.clear(); }
        GroupsApi.ChatMessage get(String id) { return id == null ? null : byId.get(id); }
        int indexOf(String id) {
            for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(id)) return i;
            return -1;
        }
        /** For ?before=. */
        String firstId() { return items.isEmpty() ? null : items.get(0).id; }
        /** For ?after=: the newest message shown. */
        String lastId() { return items.isEmpty() ? null : items.get(items.size() - 1).id; }

        /**
         * Adds new messages (a poll, a sent message) in time order; ones already shown are skipped.
         * Returns the positions they went to, in the order added.
         */
        List<Integer> append(List<GroupsApi.ChatMessage> in) {
            List<Integer> at = new ArrayList<>();
            if (in == null) return at;
            for (GroupsApi.ChatMessage m : in) {
                if (m == null || m.id == null || byId.containsKey(m.id)) continue;
                int i = items.size();
                // normally at the end; a message older than the last one (a poll racing a send) goes in its place
                while (i > 0 && later(items.get(i - 1).createdAt, m.createdAt)) i--;
                items.add(i, m);
                byId.put(m.id, m);
                for (int k = 0; k < at.size(); k++) if (at.get(k) >= i) at.set(k, at.get(k) + 1);
                at.add(i);
            }
            return at;
        }

        /** An older page (oldest first) on top; returns how many were new (they are now 0..n-1). */
        int prepend(List<GroupsApi.ChatMessage> older) {
            List<GroupsApi.ChatMessage> fresh = new ArrayList<>();
            if (older != null) for (GroupsApi.ChatMessage m : older)
                if (m != null && m.id != null && !byId.containsKey(m.id)) { fresh.add(m); byId.put(m.id, m); }
            items.addAll(0, fresh);
            return fresh.size();
        }

        /** Changed messages (deleted, removed, restored, video ready) take the place of the shown ones; returns their positions. Unknown ids are ignored. */
        List<Integer> replace(List<GroupsApi.ChatMessage> changed) {
            List<Integer> at = new ArrayList<>();
            if (changed == null) return at;
            for (GroupsApi.ChatMessage m : changed) {
                if (m == null || m.id == null || !byId.containsKey(m.id)) continue;
                int i = indexOf(m.id);
                items.set(i, m);
                byId.put(m.id, m);
                if (!at.contains(i)) at.add(i);
            }
            return at;
        }
    }

    /** ISO times from the server compare as text when both are full; unknown times never move a message. */
    static boolean later(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        return a.compareTo(b) > 0;
    }

    // ---------------------------------------------------------------- @mentions

    /** The server's rule (chat-rules.ts, mentions): @ and 3–20 letters, digits or _, not inside a word or e-mail. */
    private static final Pattern MENTION = Pattern.compile("(^|[^\\w@])@([a-z0-9_]{3,20})(?![a-z0-9_])", Pattern.CASE_INSENSITIVE);

    /** Where the @handles are in a text: {start, end} of each "@handle", in order. */
    static List<int[]> mentionSpans(String body) {
        List<int[]> out = new ArrayList<>();
        if (body == null) return out;
        Matcher m = MENTION.matcher(body);
        while (m.find()) out.add(new int[]{m.start(2) - 1, m.end(2)});
        return out;
    }

    /** The handles, lower-cased, first ones first, without repeats (all of them, not only the 5 that ring). */
    static List<String> mentions(String body) {
        List<String> out = new ArrayList<>();
        if (body == null) return out;
        Matcher m = MENTION.matcher(body);
        while (m.find()) {
            String h = m.group(2).toLowerCase(Locale.ROOT);
            if (!out.contains(h)) out.add(h);
        }
        return out;
    }

    /** Whether the text mentions me (my handle, any case). */
    static boolean mentionsMe(String body, String myHandle) {
        if (myHandle == null || myHandle.isEmpty()) return false;
        String h = myHandle.startsWith("@") ? myHandle.substring(1) : myHandle;
        return mentions(body).contains(h.toLowerCase(Locale.ROOT));
    }

    // ---------------------------------------------------------------- badges and excerpts

    /** The unread badge: "" for none, the number, or "99+" from the server's cap (100). */
    static String badge(int unread) {
        if (unread <= 0) return "";
        return unread >= UNREAD_CAP ? "99+" : String.valueOf(unread);
    }

    /** The start of a message for the reply bar: one line, at most `max` characters, "…" when cut. */
    static String excerpt(String body, int max) {
        if (body == null) return null;
        String t = body.replaceAll("\\s+", " ").trim();
        if (t.length() <= max) return t;
        int end = max;
        if (Character.isHighSurrogate(t.charAt(end - 1))) end--;
        return t.substring(0, end).trim() + "…";
    }

    // ---------------------------------------------------------------- what the screen says

    /** Why the composer is replaced by a note (canSend false), as a string resource. */
    static int whyNoSend(boolean chatEnabled, boolean archived, boolean readOnly) {
        if (archived) return R.string.ch_no_send_archived;
        if (!chatEnabled) return R.string.ch_no_send_off;
        if (readOnly) return R.string.ch_no_send_read_only;
        return R.string.ch_no_send;
    }

    /**
     * The text for a chat error, or 0 for the app's usual one (GroupsUi.error). FORBIDDEN with field
     * "chat" means not a member or the chat is off; `member` (null: not known) tells which.
     */
    static int errorRes(String code, String field, String limit, Boolean member) {
        if (code == null) return 0;
        switch (code) {
            case "FORBIDDEN":
                if (Boolean.FALSE.equals(member)) return R.string.ch_err_member;
                if (Boolean.TRUE.equals(member) || "chat".equals(field)) return R.string.ch_err_off;
                return 0;
            case "READ_ONLY": return R.string.ch_no_send_read_only;
            case "LIMIT": return "rate".equals(limit) ? R.string.ch_err_rate : 0;
            case "NOT_FOUND": return "replyToId".equals(field) ? R.string.ch_err_gone : 0;
            case "INVALID": return "body".equals(field) ? R.string.ch_err_body : 0;
            default: return 0;
        }
    }
}
