package com.sneakersdance.dgtempo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The app's unread counts in one call (docs/fix-plans/2-videos-tab-cache.md, plan 4): GET
 * /api/v1/badges answers {notifications, messages, chat}, each part the same JSON as
 * /api/v1/notifications/count, /api/v1/messages/count and /api/v1/chat/unread. The bell (Groups tab)
 * and the Messages badge poll through here every 30 s while the app is in front; an answer younger
 * than the poll interval is shared, so both together cost one request per interval.
 *
 * A server without the endpoint (404) is remembered, and the old single calls are used from then on.
 * A part that is missing, null or {error:{code}} (that feature is off for the member) fails for the
 * caller that needs it with that code, as the single call would. Pure logic, tested in VideoCacheTest.
 */
final class Badges {
    private Badges() {}

    static final String PATH = "/api/v1/badges",
            NOTIFICATIONS = "/api/v1/notifications/count", MESSAGES = "/api/v1/messages/count", CHAT = "/api/v1/chat/unread";
    /** A poll at most this long after the last answer uses it instead of asking again. */
    static final long SHARE_MS = 25_000;

    interface Fetcher { JSONObject get(String path) throws Account.ApiError; }

    /** One answer: each part is a value or the code it failed with. */
    static final class Snapshot {
        int notifications = -1; String notificationsError;
        GroupsApi.Counts messages; String messagesError;
        Map<String, Integer> chat; String chatError;

        static Snapshot from(JSONObject o) {
            Snapshot s = new Snapshot();
            JSONObject n = part(o, "notifications");
            s.notificationsError = error(o, "notifications", "GROUPS_CLOSED");
            if (s.notificationsError == null) s.notifications = Math.max(0, n.optInt("unread"));
            JSONObject m = part(o, "messages");
            s.messagesError = error(o, "messages", "MESSAGES_CLOSED");
            if (s.messagesError == null) s.messages = GroupsApi.Counts.from(m);
            JSONObject c = part(o, "chat");
            s.chatError = error(o, "chat", "GROUPS_CLOSED");
            if (s.chatError == null) s.chat = Badges.chat(c);
            return s;
        }

        int notifications() throws Account.ApiError { if (notificationsError != null) throw fail(notificationsError); return notifications; }
        GroupsApi.Counts messages() throws Account.ApiError { if (messagesError != null) throw fail(messagesError); return messages; }
        Map<String, Integer> chat() throws Account.ApiError { if (chatError != null) throw fail(chatError); return chat; }

        private static Account.ApiError fail(String code) { return new Account.ApiError(403, code, ""); }
    }

    private static JSONObject part(JSONObject o, String k) { return o == null ? null : o.optJSONObject(k); }

    private static String error(JSONObject o, String k, String closed) {
        JSONObject p = part(o, k);
        if (p == null) return closed;
        JSONObject e = p.optJSONObject("error");
        return e == null ? null : e.optString("code", closed);
    }

    /** {groups:[{groupId, unread}]} → group id → unread (only groups with any). */
    static Map<String, Integer> chat(JSONObject o) {
        Map<String, Integer> m = new LinkedHashMap<>();
        JSONArray a = o == null ? null : o.optJSONArray("groups");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject g = a.optJSONObject(i);
            String id = g == null || g.isNull("groupId") ? null : g.optString("groupId", null);
            if (id != null && !id.isEmpty()) m.put(id, Math.max(0, g.optInt("unread")));
        }
        return Collections.unmodifiableMap(m);
    }

    // ---------------------------------------------------------------- shared answer

    private static Snapshot last;
    private static long lastAt;
    /** The server answered 404 for /badges: use the single calls. */
    private static boolean unsupported = false;

    /** Forget the shared answer: the next poll asks (something was read, or another account). */
    static synchronized void invalidate() { last = null; }

    /** Sign-out / another account. */
    static synchronized void clear() { last = null; unsupported = false; }

    static synchronized boolean unsupported() { return unsupported; }

    /** The answer for the bell: unread notifications. maxAgeMs 0 asks the server in any case. */
    static int notifications(Fetcher f, long maxAgeMs, long now) throws Account.ApiError {
        Snapshot s = shared(f, maxAgeMs, now);
        if (s != null) return s.notifications();
        return Math.max(0, f.get(NOTIFICATIONS).optInt("unread"));
    }

    /** The answer for the Messages badge: unread messages and open requests. */
    static GroupsApi.Counts messages(Fetcher f, long maxAgeMs, long now) throws Account.ApiError {
        Snapshot s = shared(f, maxAgeMs, now);
        if (s != null) return s.messages();
        return GroupsApi.Counts.from(f.get(MESSAGES));
    }

    /** Unread group-chat messages per group id. */
    static Map<String, Integer> chat(Fetcher f, long maxAgeMs, long now) throws Account.ApiError {
        Snapshot s = shared(f, maxAgeMs, now);
        if (s != null) return s.chat();
        return chat(f.get(CHAT));
    }

    /**
     * The shared answer, fetched if older than maxAgeMs; null when the server has no /badges (the
     * caller then makes its own single call). Callers wait for each other, so two polls at once
     * make one request.
     */
    private static synchronized Snapshot shared(Fetcher f, long maxAgeMs, long now) throws Account.ApiError {
        if (unsupported) return null;
        if (last != null && maxAgeMs > 0 && now - lastAt >= 0 && now - lastAt < maxAgeMs) return last;
        try {
            last = Snapshot.from(f.get(PATH));
            lastAt = now;
            return last;
        } catch (Account.ApiError e) {
            if (e.status == 404) { unsupported = true; last = null; return null; }
            throw e;
        }
    }
}
