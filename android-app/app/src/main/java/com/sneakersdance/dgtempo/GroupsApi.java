package com.sneakersdance.dgtempo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Groups phase 1 over /api/v1 (docs/groups/app.md in the website repo): the calls, and the DTOs
 * parsed from their JSON. The parsers use org.json only (no android.*), so they are unit-tested on
 * the JVM. Every call blocks: run it off the main thread.
 */
final class GroupsApi {
    private final Account acct;

    GroupsApi(Account acct) { this.acct = acct; }

    // ================================================================ DTOs

    /** Null for a JSON null or a missing key (optString would give "null" or ""). */
    static String str(JSONObject o, String k) { return o == null || o.isNull(k) ? null : o.optString(k, null); }

    static final class Profile {
        String id, handle, name, avatarUrl;
        static Profile from(JSONObject o) {
            if (o == null) return null;
            Profile p = new Profile();
            p.id = str(o, "id"); p.handle = str(o, "handle"); p.name = o.optString("name", ""); p.avatarUrl = str(o, "avatarUrl");
            return p;
        }
        /** "Name · @handle", or the name alone. */
        String label() { return handle == null || handle.isEmpty() ? name : name + " · @" + handle; }
    }

    /** What the signed-in member may do in one group (GroupDto.me). */
    static final class Me {
        String role, status;
        boolean canRead, canPost, canJoin, canAsk, canModerate, canEdit, canOwn, readOnly, invited, ownershipOffered;
        static Me from(JSONObject o) {
            Me m = new Me();
            if (o == null) return m;
            m.role = str(o, "role"); m.status = str(o, "status");
            m.canRead = o.optBoolean("canRead"); m.canPost = o.optBoolean("canPost"); m.canJoin = o.optBoolean("canJoin");
            m.canAsk = o.optBoolean("canAsk"); m.canModerate = o.optBoolean("canModerate"); m.canEdit = o.optBoolean("canEdit");
            m.canOwn = o.optBoolean("canOwn"); m.readOnly = o.optBoolean("readOnly"); m.invited = o.optBoolean("invited");
            m.ownershipOffered = o.optBoolean("ownershipOffered");
            return m;
        }
        boolean active() { return "active".equals(status); }
        boolean requested() { return "requested".equals(status); }
        boolean owner() { return active() && "owner".equals(role); }
        /** A site admin moderates without being a member (role is null then). */
        boolean siteAdmin() { return canModerate && role == null; }

        /**
         * The website's canActOn (src/lib/groups/rules.ts), for which buttons to show: moderators
         * remove or ban members only; the owner anyone but themself; site admins anyone but the owner.
         */
        boolean canActOn(String targetRole) {
            if (!canModerate || "owner".equals(targetRole)) return false;
            if (siteAdmin() || owner()) return true;
            return "member".equals(targetRole);
        }
    }

    static final class Group {
        String id, slug, name, description, rules, rulesUpdatedAt, type, status, createdAt;
        int members, unread = -1;      // unread: only in "My groups", -1 elsewhere
        Profile owner;
        /** Null from an older server without the field; then the app asks the members list. */
        List<Profile> moderators;
        /** The pending ownership offer; only sent to the owner and site admins. */
        Profile transferTo;
        Me me;
        static Group from(JSONObject o) {
            Group g = new Group();
            g.id = str(o, "id"); g.slug = str(o, "slug"); g.name = o.optString("name", "");
            g.description = o.optString("description", ""); g.rules = str(o, "rules"); g.rulesUpdatedAt = str(o, "rulesUpdatedAt");
            g.type = o.optString("type", "open"); g.status = o.optString("status", "active"); g.createdAt = str(o, "createdAt");
            g.members = o.optInt("members"); g.unread = o.has("unread") && !o.isNull("unread") ? o.optInt("unread") : -1;
            g.owner = Profile.from(o.optJSONObject("owner"));
            JSONArray mods = o.optJSONArray("moderators");
            if (mods != null) {
                g.moderators = new ArrayList<>();
                for (int i = 0; i < mods.length(); i++) { Profile p = Profile.from(mods.optJSONObject(i)); if (p != null) g.moderators.add(p); }
            }
            g.transferTo = Profile.from(o.optJSONObject("transferTo"));
            g.me = Me.from(o.optJSONObject("me"));
            return g;
        }
        boolean open() { return "open".equals(type); }
        boolean hasRules() { return rules != null && !rules.trim().isEmpty(); }
    }

    static final class Post {
        String id, groupId, groupSlug, groupName, kind, body, status, removedReason, editedAt, createdAt;
        Profile author;
        boolean pinned, liked, mine, canEdit, canModerate, appealed;
        int comments, likes;
        static Post from(JSONObject o) {
            Post p = new Post();
            p.id = str(o, "id");
            JSONObject g = o.optJSONObject("group");
            if (g != null) { p.groupId = str(g, "id"); p.groupSlug = str(g, "slug"); p.groupName = g.optString("name", ""); }
            p.author = Profile.from(o.optJSONObject("author"));
            p.kind = o.optString("kind", "post"); p.body = o.optString("body", ""); p.pinned = o.optBoolean("pinned");
            p.status = o.optString("status", "visible"); p.removedReason = str(o, "removedReason");
            p.editedAt = str(o, "editedAt"); p.createdAt = str(o, "createdAt");
            p.comments = o.optInt("comments"); p.likes = o.optInt("likes"); p.liked = o.optBoolean("liked");
            p.mine = o.optBoolean("mine"); p.canEdit = o.optBoolean("canEdit"); p.canModerate = o.optBoolean("canModerate");
            p.appealed = o.optBoolean("appealed");
            return p;
        }
        boolean visible() { return "visible".equals(status); }
    }

    static final class Comment {
        String id, parentId, body, status, removedReason, editedAt, createdAt;
        Profile author;            // null when deleted or removed and kept only for its replies
        boolean liked, mine, canModerate;
        int likes;
        final List<Comment> replies = new ArrayList<>();
        static Comment from(JSONObject o) {
            Comment c = new Comment();
            c.id = str(o, "id"); c.parentId = str(o, "parentId");
            c.author = Profile.from(o.optJSONObject("author")); c.body = str(o, "body");
            c.status = o.optString("status", "visible"); c.removedReason = str(o, "removedReason");
            c.editedAt = str(o, "editedAt"); c.createdAt = str(o, "createdAt");
            c.likes = o.optInt("likes"); c.liked = o.optBoolean("liked"); c.mine = o.optBoolean("mine");
            c.canModerate = o.optBoolean("canModerate");
            JSONArray r = o.optJSONArray("replies");
            if (r != null) for (int i = 0; i < r.length(); i++) c.replies.add(from(r.optJSONObject(i)));
            return c;
        }
        boolean visible() { return "visible".equals(status); }
        /** Only a placeholder for its replies ("Comment deleted"). */
        boolean gone() { return body == null; }
        /** Removed or taken down, and shown to its author or a moderator. */
        boolean removed() { return body != null && ("removed".equals(status) || "taken_down".equals(status)); }
        /** This comment and its replies, in reading order. */
        int size() { return 1 + replies.size(); }
    }

    static final class Member {
        Profile user;
        String role, status, joinedAt, requestNote, createdAt;
        static Member from(JSONObject o) {
            Member m = new Member();
            m.user = Profile.from(o.optJSONObject("user"));
            m.role = o.optString("role", "member"); m.status = o.optString("status", "active");
            m.joinedAt = str(o, "joinedAt"); m.requestNote = str(o, "requestNote"); m.createdAt = str(o, "createdAt");
            return m;
        }
    }

    static final class Notification {
        String id, kind, groupSlug, groupName, postId, commentId, detail, createdAt;
        Profile actor;
        boolean read;
        static Notification from(JSONObject o) {
            Notification n = new Notification();
            n.id = str(o, "id"); n.kind = o.optString("kind", ""); n.actor = Profile.from(o.optJSONObject("actor"));
            JSONObject g = o.optJSONObject("group");
            if (g != null) { n.groupSlug = str(g, "slug"); n.groupName = g.optString("name", ""); }
            n.postId = str(o, "postId"); n.commentId = str(o, "commentId"); n.detail = str(o, "detail");
            n.read = o.optBoolean("read"); n.createdAt = str(o, "createdAt");
            return n;
        }
    }

    /** Open reports on one post or comment, grouped (moderators never see who reported). */
    static final class ModReport {
        String targetKind, targetId, firstAt, lastAt, status, excerpt, postId;
        int count;
        final Map<String, Integer> reasons = new LinkedHashMap<>();
        static ModReport from(JSONObject o) {
            ModReport r = new ModReport();
            r.targetKind = o.optString("targetKind"); r.targetId = o.optString("targetId");
            r.count = o.optInt("count"); r.firstAt = str(o, "firstAt"); r.lastAt = str(o, "lastAt");
            r.status = o.optString("status", "visible"); r.excerpt = o.optString("excerpt", ""); r.postId = str(o, "postId");
            JSONObject m = o.optJSONObject("reasons");
            if (m != null) for (Iterator<String> it = m.keys(); it.hasNext(); ) { String k = it.next(); r.reasons.put(k, m.optInt(k)); }
            return r;
        }
    }

    static final class LogEntry {
        String id, action, actor, target, postId, commentId, reason, createdAt;
        static LogEntry from(JSONObject o) {
            LogEntry e = new LogEntry();
            e.id = str(o, "id"); e.action = o.optString("action");
            e.actor = who(o.optJSONObject("actor")); e.target = who(o.optJSONObject("target"));
            e.postId = str(o, "postId"); e.commentId = str(o, "commentId"); e.reason = str(o, "reason"); e.createdAt = str(o, "createdAt");
            return e;
        }
        private static String who(JSONObject p) {
            if (p == null) return null;
            String h = str(p, "handle");
            return h != null ? "@" + h : p.optString("name", "");
        }
    }

    interface Parser<T> { T from(JSONObject o); }

    static <T> List<T> list(JSONArray a, Parser<T> p) {
        List<T> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null) out.add(p.from(o)); }
        return out;
    }

    /** One page of a list; `pinned` only on the first page of a group's feed. */
    static final class Page<T> {
        final List<T> items, pinned;
        final String nextCursor;
        Page(List<T> items, List<T> pinned, String next) { this.items = items; this.pinned = pinned; nextCursor = next; }
        static <T> Page<T> from(JSONObject o, Parser<T> p) {
            return new Page<>(list(o.optJSONArray("items"), p), list(o.optJSONArray("pinned"), p), str(o, "nextCursor"));
        }
    }

    static final class PostThread {
        final Post post; final List<Comment> comments;
        PostThread(Post p, List<Comment> c) { post = p; comments = c; }
        static PostThread from(JSONObject o) { return new PostThread(Post.from(o.optJSONObject("post")), list(o.optJSONArray("comments"), Comment::from)); }
    }

    static final class Moderation {
        final List<ModReport> reports; final List<Post> removed; final List<LogEntry> log;
        Moderation(List<ModReport> r, List<Post> p, List<LogEntry> l) { reports = r; removed = p; log = l; }
        static Moderation from(JSONObject o) {
            return new Moderation(list(o.optJSONArray("reports"), ModReport::from), list(o.optJSONArray("removed"), Post::from),
                    list(o.optJSONArray("log"), LogEntry::from));
        }
    }

    /** {likes, liked} after a like or unlike. */
    static final class Likes {
        final int likes; final boolean liked;
        Likes(int n, boolean l) { likes = n; liked = l; }
    }

    // ================================================================ calls

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (UnsupportedEncodingException e) { return s; }
    }

    private static String g(String slug) { return "/api/v1/groups/" + enc(slug); }

    private JSONObject get(String path) throws Account.ApiError { return acct.call("GET", path, null).json; }
    private JSONObject send(String method, String path, JSONObject body) throws Account.ApiError {
        return acct.call(method, path, body == null && !"DELETE".equals(method) ? new JSONObject() : body).json;
    }

    private static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i < kv.length; i += 2) if (kv[i + 1] != null) o.put((String) kv[i], kv[i + 1]); }
        catch (JSONException ignored) {}
        return o;
    }

    private static String q(String path, String... kv) {
        StringBuilder b = new StringBuilder(path);
        char sep = '?';
        for (int i = 0; i < kv.length; i += 2) {
            if (kv[i + 1] == null || kv[i + 1].isEmpty()) continue;
            b.append(sep).append(kv[i]).append('=').append(enc(kv[i + 1]));
            sep = '&';
        }
        return b.toString();
    }

    List<Group> mine() throws Account.ApiError { return list(get("/api/v1/groups/mine").optJSONArray("items"), Group::from); }

    /** type: null (all), "open" or "invite". */
    Page<Group> browse(String query, String type, String cursor) throws Account.ApiError {
        return Page.from(get(q("/api/v1/groups", "q", query, "type", type, "cursor", cursor)), Group::from);
    }

    Page<Post> home(String cursor) throws Account.ApiError { return Page.from(get(q("/api/v1/groups/home", "cursor", cursor)), Post::from); }

    Group create(String name, String description, String rules, String type) throws Account.ApiError {
        return Group.from(send("POST", "/api/v1/groups", obj("name", name, "description", description, "rules", rules, "type", type)));
    }

    Group group(String slug) throws Account.ApiError { return Group.from(get(g(slug))); }

    Group update(String slug, String name, String description, String rules, String type) throws Account.ApiError {
        JSONObject b = obj("name", name, "description", description, "type", type);
        try { b.put("rules", rules == null || rules.trim().isEmpty() ? JSONObject.NULL : rules); } catch (JSONException ignored) {}
        return Group.from(send("PATCH", g(slug), b));
    }

    void delete(String slug) throws Account.ApiError { send("DELETE", g(slug), null); }

    /** Open group: join. Invite-only: ask, with an optional note. */
    Group join(String slug, boolean acceptRules, String note) throws Account.ApiError {
        return Group.from(send("POST", g(slug) + "/join", obj("acceptRules", acceptRules, "note", note)));
    }

    /** Leaves, withdraws a request or declines an invite, whichever applies. */
    void leave(String slug) throws Account.ApiError { send("POST", g(slug) + "/leave", null); }

    void invite(String slug, String handle) throws Account.ApiError { send("POST", g(slug) + "/invites", obj("handle", handle)); }
    Group acceptInvite(String slug, boolean acceptRules) throws Account.ApiError {
        return Group.from(send("POST", g(slug) + "/invites/accept", obj("acceptRules", acceptRules)));
    }
    void declineInvite(String slug) throws Account.ApiError { send("POST", g(slug) + "/invites/decline", null); }

    /** status: active, requested, invited or banned (all but active are for moderators). */
    List<Member> members(String slug, String status) throws Account.ApiError {
        return list(get(q(g(slug) + "/members", "status", status)).optJSONArray("items"), Member::from);
    }

    /** approve, refuse, remove, ban, unban, promote or demote. */
    void memberAction(String slug, String userId, String action) throws Account.ApiError {
        send("POST", g(slug) + "/members/" + enc(userId), obj("action", action));
    }

    void offerOwnership(String slug, String userId) throws Account.ApiError { send("POST", g(slug) + "/transfer", obj("userId", userId)); }
    /** The owner withdraws the offer, or the offered member declines it. */
    void cancelOwnership(String slug) throws Account.ApiError { send("DELETE", g(slug) + "/transfer", null); }
    Group acceptOwnership(String slug) throws Account.ApiError { return Group.from(send("POST", g(slug) + "/transfer/accept", null)); }

    Page<Post> posts(String slug, String cursor) throws Account.ApiError { return Page.from(get(q(g(slug) + "/posts", "cursor", cursor)), Post::from); }
    Post newPost(String slug, String body) throws Account.ApiError { return Post.from(send("POST", g(slug) + "/posts", obj("body", body))); }

    private static String p(String id) { return "/api/v1/posts/" + enc(id); }
    private static String c(String id) { return "/api/v1/comments/" + enc(id); }

    PostThread post(String id) throws Account.ApiError { return PostThread.from(get(p(id))); }
    Post editPost(String id, String body) throws Account.ApiError { return Post.from(send("PATCH", p(id), obj("body", body))); }
    void deletePost(String id) throws Account.ApiError { send("DELETE", p(id), null); }
    void pin(String id, boolean on) throws Account.ApiError { send(on ? "POST" : "DELETE", p(id) + "/pin", null); }
    void removePost(String id, String reason) throws Account.ApiError { send("POST", p(id) + "/remove", obj("reason", reason)); }
    void restorePost(String id) throws Account.ApiError { send("POST", p(id) + "/restore", null); }
    void appealPost(String id, String note) throws Account.ApiError { send("POST", p(id) + "/appeal", obj("note", note)); }

    Comment comment(String postId, String body, String parentId) throws Account.ApiError {
        return Comment.from(send("POST", p(postId) + "/comments", obj("body", body, "parentId", parentId)));
    }
    void editComment(String id, String body) throws Account.ApiError { send("PATCH", c(id), obj("body", body)); }
    void deleteComment(String id) throws Account.ApiError { send("DELETE", c(id), null); }
    void removeComment(String id, String reason) throws Account.ApiError { send("POST", c(id) + "/remove", obj("reason", reason)); }
    void restoreComment(String id) throws Account.ApiError { send("POST", c(id) + "/restore", null); }
    void appealComment(String id, String note) throws Account.ApiError { send("POST", c(id) + "/appeal", obj("note", note)); }

    /** kind: post or comment. */
    Likes react(String kind, String id, boolean on) throws Account.ApiError {
        JSONObject r = send(on ? "PUT" : "DELETE", "/api/v1/reactions/" + kind + "/" + enc(id), null);
        return new Likes(r.optInt("likes"), r.optBoolean("liked"));
    }

    /** A report (safety.md). The claimant fields are for copyright only. */
    static final class Report {
        String targetKind, targetId, reason, note, claimantName, claimantEmail, claimedWork;
        boolean goodFaith;
        JSONObject json() {
            JSONObject o = obj("targetKind", targetKind, "targetId", targetId, "reason", reason, "note", note);
            if ("copyright".equals(reason)) {
                try {
                    o.put("claimantName", claimantName); o.put("claimantEmail", claimantEmail);
                    o.put("claimedWork", claimedWork); o.put("goodFaith", goodFaith);
                } catch (JSONException ignored) {}
            }
            return o;
        }
    }

    static final String[] REPORT_REASONS = {"copyright", "not_consented", "underage", "nudity", "harassment", "scam", "selling", "spam", "other"};

    /** True when the report took the item down at once. */
    boolean report(Report r) throws Account.ApiError { return send("POST", "/api/v1/reports", r.json()).optBoolean("takenDown"); }

    Moderation moderation(String slug) throws Account.ApiError { return Moderation.from(get(g(slug) + "/moderation")); }
    void closeReports(String slug, String kind, String targetId, boolean upheld) throws Account.ApiError {
        send("POST", g(slug) + "/moderation/reports", obj("kind", kind, "targetId", targetId, "upheld", upheld));
    }

    Page<Notification> notifications(String cursor) throws Account.ApiError {
        return Page.from(get(q("/api/v1/notifications", "cursor", cursor)), Notification::from);
    }
    int unreadCount() throws Account.ApiError { return get("/api/v1/notifications/count").optInt("unread"); }
    void markAllRead() throws Account.ApiError { send("POST", "/api/v1/notifications/read", null); }
}
