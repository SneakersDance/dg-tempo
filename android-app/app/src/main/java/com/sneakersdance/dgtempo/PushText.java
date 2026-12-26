package com.sneakersdance.dgtempo;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Turns one push (FCM data message from sneakersdance.com, src/lib/push.ts) into what the phone
 * shows: title, text, channel, tag, and where a tap leads. Pure Java, no Android, so it is unit
 * tested (PushTest). Pushes are data-only and never carry message text; a message push shows only
 * who wrote.
 *
 * Data: `type` "notification" (kind, notificationId, actorHandle, actorName, groupSlug, groupName,
 * postId, commentId, conversationId, tempoVideoId; any may be absent) or "message" (conversationId,
 * messageId, actorHandle, actorName).
 */
final class PushText {
    static final String CH_MESSAGES = "push_messages", CH_GROUPS = "push_groups", CH_NEWS = "push_news";

    /** Intent extras for MainActivity (a tapped push). */
    static final String X_PUSH = "push", X_CONVERSATION = "pushConversation", X_POST = "pushPost",
            X_VIDEO = "pushVideo", X_PROFILE = "pushProfile", X_CHAT = "pushChat", X_CHAT_NAME = "pushChatName",
            X_MOMENT = "pushMoment", X_COMMENTS = "pushComments";

    /** Likes, comments and moments (website docs/social/api.md). */
    static final String[] SOCIAL_KINDS = {"video_comment", "moment_comment", "comment_reply", "video_like", "moment_like", "followed_moment"};

    static boolean isSocial(String kind) { for (String k : SOCIAL_KINDS) if (k.equals(kind)) return true; return false; }

    /** The kinds that open the item with its comments showing. */
    static boolean opensComments(String kind) { return "video_comment".equals(kind) || "moment_comment".equals(kind) || "comment_reply".equals(kind); }

    /** Where a tapped push (or a row of the bell's list) leads. */
    enum Route { CONVERSATION, POST, VIDEO, PROFILE, CHAT, MOMENT, NOTIFICATIONS }

    /** The app's strings: Context.getString in the app, the English strings.xml in tests. */
    interface Strings { String get(int res); }

    final String title, text, channel, tag;
    final String conversationId, postId;
    /** A shared video (following_video), and a member's handle (followed: whose profile opens). */
    final String videoId, profileHandle;
    /** A group chat (chat_mention, chat_removed): the group's slug and name, which a tap opens. */
    final String chatSlug, chatName;
    /** The kind of a notification push ("" for a message). */
    final String kind;
    /** A moment (moment_comment, moment_like, followed_moment, a reply on a moment), which a tap opens. */
    String momentId;
    /** Open the item with its comments (a comment or a reply). */
    boolean comments;

    private PushText(String title, String text, String channel, String tag, String conversationId, String postId,
                     String videoId, String profileHandle) {
        this(title, text, channel, tag, conversationId, postId, videoId, profileHandle, null, null, "");
    }

    private PushText(String title, String text, String channel, String tag, String conversationId, String postId,
                     String videoId, String profileHandle, String chatSlug, String chatName, String kind) {
        this.title = title; this.text = text; this.channel = channel; this.tag = tag;
        this.conversationId = conversationId; this.postId = postId; this.videoId = videoId; this.profileHandle = profileHandle;
        this.chatSlug = chatSlug; this.chatName = chatName; this.kind = kind;
    }

    /** What a tap opens: a conversation, else a post, else a video, else a profile, else a group chat, else the notifications list. */
    Route route() { return route(conversationId, postId, videoId, profileHandle, chatSlug, momentId); }

    static Route route(String conversationId, String postId, String videoId, String profileHandle, String chatSlug, String momentId) {
        if (!empty(momentId) && empty(conversationId) && empty(postId)) return Route.MOMENT;
        return route(conversationId, postId, videoId, profileHandle, chatSlug);
    }

    static Route route(String conversationId, String postId) { return route(conversationId, postId, null, null, null); }

    static Route route(String conversationId, String postId, String videoId, String profileHandle) {
        return route(conversationId, postId, videoId, profileHandle, null);
    }

    static Route route(String conversationId, String postId, String videoId, String profileHandle, String chatSlug) {
        if (!empty(conversationId)) return Route.CONVERSATION;
        if (!empty(postId)) return Route.POST;
        if (!empty(videoId)) return Route.VIDEO;
        if (!empty(profileHandle)) return Route.PROFILE;
        if (!empty(chatSlug)) return Route.CHAT;
        return Route.NOTIFICATIONS;
    }

    /** The group chat a notification opens: its group's, only for the chat kinds. */
    static String chatFor(String kind, String groupSlug) {
        return isChat(kind) ? blankToNull(groupSlug) : null;
    }

    static boolean isChat(String kind) { return "chat_mention".equals(kind) || "chat_removed".equals(kind); }

    /** The profile a notification opens: the actor's, only for "followed" (other kinds point at their post or group). */
    static String profileFor(String kind, String actorHandle) {
        return "followed".equals(kind) ? blankToNull(actorHandle) : null;
    }

    /** The extras MainActivity reads (PushService copies them into the tap's Intent). */
    Map<String, String> extras() {
        Map<String, String> m = new HashMap<>();
        if ("admin".equals(kind)) return m;            // an announcement: a tap just opens the app
        m.put(X_PUSH, "1");
        if (!empty(conversationId)) m.put(X_CONVERSATION, conversationId);
        if (!empty(postId)) m.put(X_POST, postId);
        if (!empty(videoId)) m.put(X_VIDEO, videoId);
        if (!empty(profileHandle)) m.put(X_PROFILE, profileHandle);
        if (!empty(chatSlug)) { m.put(X_CHAT, chatSlug); if (!empty(chatName)) m.put(X_CHAT_NAME, chatName); }
        if (!empty(momentId)) m.put(X_MOMENT, momentId);
        if (comments) m.put(X_COMMENTS, "1");
        return m;
    }

    private static String clip(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }

    /** A unique PendingIntent request code per tag, so two pushes don't share one tap's extras. */
    int requestCode() { return tag.hashCode(); }

    /** Null when the push is not one we know (an older app meeting a newer site): show nothing. */
    static PushText from(Map<String, String> d, Strings s) {
        if (d == null) return null;
        String type = d.get("type");
        String conv = blankToNull(d.get("conversationId")), post = blankToNull(d.get("postId"));
        String who = who(d, s);
        if ("message".equals(type)) {
            if (conv == null) return null;
            // never the message itself: the site does not send it, and we would not show it if it did
            return new PushText(fmt(s, R.string.push_msg_title, who), s.get(R.string.push_msg_text), CH_MESSAGES, "c:" + conv, conv, null, null, null);
        }
        if ("admin".equals(type)) {
            // Written by the site's admins (/admin/push) and shown as written; the only push with its own text.
            String title = blankToNull(d.get("title")), body = blankToNull(d.get("body"));
            if (title == null || body == null) return null;
            String id = blankToNull(d.get("pushId"));
            return new PushText(clip(title, 65), clip(body, 240), CH_NEWS, "a:" + (id != null ? id : title.hashCode()), null, null, null, null, null, null, "admin");
        }
        boolean socialType = isSocial(type);                 // api.md: "data.type uses the same kind names"
        if (!"notification".equals(type) && !socialType) return null;
        String kind = socialType ? type : d.get("kind") == null ? "" : d.get("kind");
        if (isSocial(kind)) return social(d, kind, who, s);
        String grpName = blankToNull(d.get("groupName"));
        String grp = grpName != null ? grpName : s.get(R.string.gr_a_group);
        String video = blankToNull(d.get("tempoVideoId")), profile = profileFor(kind, d.get("actorHandle"));
        String chat = chatFor(kind, d.get("groupSlug"));
        String text = notificationText(kind, who, grp, s);
        boolean message = "message_request".equals(kind);
        String title = message ? s.get(R.string.tab_messages)
                : "followed".equals(kind) ? s.get(R.string.fo_followers)
                : "following_video".equals(kind) ? s.get(R.string.tab_videos)
                : grpName != null ? grpName : s.get(R.string.tab_groups);
        // the same collapse keys as the site (src/lib/notifications.ts): c:, p:, v:
        String tag = conv != null ? "c:" + conv : post != null ? "p:" + post : video != null ? "v:" + video
                : "n:" + (blankToNull(d.get("notificationId")) != null ? d.get("notificationId") : kind + ":" + grp);
        return new PushText(title, text, message ? CH_MESSAGES : CH_GROUPS, tag, conv, post, video, profile, chat, grpName, kind);
    }

    /** A like, comment, reply or new moment: what it says, and the video or moment a tap opens. */
    private static PushText social(Map<String, String> d, String kind, String who, Strings s) {
        String tk = blankToNull(d.get("targetKind")), tid = blankToNull(d.get("targetId"));
        if (tid == null || !tid.matches("[A-Za-z0-9_-]{1,64}")) return null;
        boolean moment = "moments".equals(tk) || (tk == null && kind.startsWith("moment")) || "followed_moment".equals(kind);
        int count = 1;
        try { if (d.get("actorCount") != null) count = Math.max(1, Integer.parseInt(d.get("actorCount").trim())); } catch (NumberFormatException ignored) {}
        String text = notificationText(kind, who, "", count, s);
        String title = s.get(moment ? R.string.so_moments : R.string.tab_videos);
        boolean like = kind.endsWith("_like");
        // likes collapse into one notification per item, as the site groups them
        String tag = (like ? "l:" : moment ? "m:" : "v:") + tid;
        PushText p = new PushText(title, text, CH_GROUPS, tag, null, null, moment ? null : tid, null, null, null, kind);
        if (moment) p.momentId = tid;
        p.comments = opensComments(kind);
        return p;
    }

    /** The same sentences as the bell's list (GroupsNotifications); `count` is how many liked it (grouped likes). */
    static String notificationText(String kind, String who, String grp, int count, Strings s) {
        switch (kind) {
            case "video_comment": return fmt(s, R.string.so_n_video_comment, who);
            case "moment_comment": return fmt(s, R.string.so_n_moment_comment, who);
            case "comment_reply": return fmt(s, R.string.so_n_comment_reply, who);
            case "video_like": return likes(s, who, count, R.string.so_n_video_like, R.string.so_n_video_like_one, R.string.so_n_video_like_more);
            case "moment_like": return likes(s, who, count, R.string.so_n_moment_like, R.string.so_n_moment_like_one, R.string.so_n_moment_like_more);
            case "followed_moment": return fmt(s, R.string.so_n_followed_moment, who);
            default: return notificationText(kind, who, grp, s);
        }
    }

    /** "Ann liked…", "Ann and 1 other liked…", "Ann and 4 others liked…". */
    private static String likes(Strings s, String who, int count, int one, int two, int more) {
        if (count <= 1) return fmt(s, one, who);
        if (count == 2) return fmt(s, two, who);
        return fmt(s, more, who, count - 1);
    }

    /** The same sentences as the bell's list (GroupsNotifications). */
    static String notificationText(String kind, String who, String grp, Strings s) {
        if (isSocial(kind)) return notificationText(kind, who, grp, 1, s);
        switch (kind) {
            case "join_approved": return fmt(s, R.string.gr_n_join_approved, grp);
            case "join_refused": return fmt(s, R.string.gr_n_join_refused, grp);
            case "invited": return fmt(s, R.string.gr_n_invited, who, grp);
            case "join_requested": return fmt(s, R.string.gr_n_join_requested, who, grp);
            case "comment": return fmt(s, R.string.gr_n_comment, who, grp);
            case "reply": return fmt(s, R.string.gr_n_reply, who, grp);
            case "post_removed": return fmt(s, R.string.gr_n_post_removed, grp);
            case "comment_removed": return fmt(s, R.string.gr_n_comment_removed, grp);
            case "post_taken_down": return fmt(s, R.string.gr_n_post_taken_down, grp);
            case "comment_taken_down": return fmt(s, R.string.gr_n_comment_taken_down, grp);
            case "made_moderator": return fmt(s, R.string.gr_n_made_moderator, who, grp);
            case "ownership_offered": return fmt(s, R.string.gr_n_ownership_offered, who, grp);
            case "ownership_accepted": return fmt(s, R.string.gr_n_ownership_accepted, who, grp);
            case "group_hidden": return fmt(s, R.string.gr_n_group_hidden, grp);
            case "listing_confirm": return fmt(s, R.string.li_n_confirm, who, grp);
            case "listing_confirmed": return fmt(s, R.string.li_n_confirmed, who, grp);
            case "listing_declined": return fmt(s, R.string.li_n_declined, who, grp);
            case "listing_withdrawn": return fmt(s, R.string.li_n_withdrawn, grp);
            case "message_request": return fmt(s, R.string.msg_n_request, who);
            case "followed": return fmt(s, R.string.fo_n_followed, who);
            case "following_post": return fmt(s, R.string.fo_n_post, who, grp);
            case "following_listing": return fmt(s, R.string.fo_n_listing, who, grp);
            case "following_video": return fmt(s, R.string.fo_n_video, who);
            case "chat_mention": return fmt(s, R.string.ch_n_mention, who, grp);
            case "chat_removed": return fmt(s, R.string.ch_n_removed, grp);
            default: return fmt(s, R.string.gr_n_other, grp);
        }
    }

    /** Like GroupsApi.Profile.label(): "Name · @handle", the name or @handle alone, else "Someone". */
    static String who(Map<String, String> d, Strings s) {
        String name = blankToNull(d.get("actorName")), handle = blankToNull(d.get("actorHandle"));
        if (name != null && handle != null) return name + " · @" + handle;
        if (name != null) return name;
        if (handle != null) return "@" + handle;
        return s.get(R.string.gr_someone);
    }

    private static String fmt(Strings s, int res, Object... args) { return String.format(Locale.ROOT, s.get(res), args); }

    private static boolean empty(String x) { return x == null || x.trim().isEmpty(); }

    private static String blankToNull(String x) { return empty(x) ? null : x; }
}
