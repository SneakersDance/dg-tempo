package com.sneakersdance.dgtempo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Likes, comments and views on shared videos and moments, Moments, and location sharing and Nearby
 * (website docs/social/api.md, the contract): the calls, and the DTOs parsed from their JSON. org.json
 * only, no android.*, so the parsing is unit-tested on the JVM (SocialTest). Every call blocks: run it
 * off the main thread.
 *
 * `kind` is "tempo" for a shared video and "moments" for a moment, as in the paths.
 */
final class SocialApi {
    static final String TEMPO = "tempo", MOMENTS = "moments";
    /** The audience of a moment. */
    static final String EVERYONE = "everyone", FOLLOWERS = "followers";
    static final int MAX_IMAGES = 9, BODY_MAX = 2000, COMMENT_MAX = 1000, PLACE_MAX = 80;

    private final Account acct;

    SocialApi(Account acct) { this.acct = acct; }

    private static String str(JSONObject o, String k) { return GroupsApi.str(o, k); }

    // ================================================================ DTOs

    /** {likes, liked} after a like or unlike. */
    static final class Likes {
        final int likes; final boolean liked;
        Likes(int n, boolean l) { likes = Math.max(0, n); liked = l; }
        static Likes from(JSONObject o) { return new Likes(o.optInt("likes"), o.optBoolean("liked")); }
    }

    /** {views, counted} after a view ping. */
    static final class Viewed {
        final int views; final boolean counted;
        Viewed(int n, boolean c) { views = Math.max(0, n); counted = c; }
        static Viewed from(JSONObject o) { return new Viewed(o.optInt("views"), o.optBoolean("counted")); }
    }

    /** The engagement fields of a video (TempoVideoDto) or a moment: absent ones read as 0 / false / on. */
    static final class Engagement {
        int likes, comments, views; boolean liked, commentsEnabled = true;
        static Engagement of(JSONObject o) {
            Engagement e = new Engagement();
            if (o == null) return e;
            e.likes = Math.max(0, o.optInt("likes")); e.comments = Math.max(0, o.optInt("comments"));
            e.views = Math.max(0, o.optInt("views")); e.liked = o.optBoolean("liked");
            e.commentsEnabled = o.optBoolean("commentsEnabled", true);
            return e;
        }
        /** Whether the server sent the counts at all (an older server: the rail shows no numbers). */
        static boolean present(JSONObject o) { return o != null && o.has("likes"); }
    }

    /** LikerDto: one member who liked a video or moment (api.md, "Notifications: who did it"). */
    static final class Liker {
        GroupsApi.Profile profile;
        String likedAt;
        /** I follow them. */
        boolean isFollowing;
        /** It is me: no Follow button. */
        boolean isMe;
        static Liker from(JSONObject o) {
            Liker l = new Liker();
            l.profile = GroupsApi.Profile.from(o.optJSONObject("profile"));
            l.likedAt = str(o, "likedAt");
            l.isFollowing = o.optBoolean("isFollowing"); l.isMe = o.optBoolean("isMe");
            return l;
        }
    }

    /** SocialCommentDto: a comment or a reply (one level). */
    static final class Comment {
        String id, parentId, body, status, createdAt, replyCursor;
        /** Null when deleted or removed but kept for its replies. */
        GroupsApi.Profile author;
        boolean mine, canDelete;
        int replyCount;
        final List<Comment> replies = new ArrayList<>();
        static Comment from(JSONObject o) {
            Comment c = new Comment();
            c.id = str(o, "id"); c.parentId = str(o, "parentId");
            c.author = GroupsApi.Profile.from(o.optJSONObject("author"));
            c.body = str(o, "body"); c.status = o.optString("status", "visible");
            c.createdAt = str(o, "createdAt");
            c.mine = o.optBoolean("mine"); c.canDelete = o.optBoolean("canDelete");
            c.replyCount = Math.max(0, o.optInt("replyCount"));
            c.replyCursor = str(o, "replyCursor");
            JSONArray r = o.optJSONArray("replies");
            if (r != null) for (int i = 0; i < r.length(); i++) { JSONObject x = r.optJSONObject(i); if (x != null) c.replies.add(from(x)); }
            return c;
        }
        boolean visible() { return "visible".equals(status); }
        /** Deleted or removed: only a placeholder for its replies. */
        boolean gone() { return body == null; }
        /** Hidden after reports, shown to its author (and admins) with a note. */
        boolean hidden() { return "hidden".equals(status) && body != null; }
        /** Replies not shown yet: "View replies (N)". */
        int moreReplies() { return Math.max(0, replyCount - replies.size()); }
    }

    /** One page of comments, with the item's switch and whether I may remove any comment on it. */
    static final class CommentPage {
        final List<Comment> items; final String nextCursor;
        final boolean commentsEnabled, canModerate;
        CommentPage(List<Comment> items, String next, boolean enabled, boolean mod) { this.items = items; nextCursor = next; commentsEnabled = enabled; canModerate = mod; }
        static CommentPage from(JSONObject o) {
            return new CommentPage(GroupsApi.list(o.optJSONArray("items"), Comment::from), str(o, "nextCursor"),
                    o.optBoolean("commentsEnabled", true), o.optBoolean("canModerate"));
        }
    }

    /** MomentDto. */
    static final class Moment {
        String id, body, audience, placeName, createdAt, editedAt, status;
        GroupsApi.Profile author;
        List<GroupsApi.Media> media = new ArrayList<>();
        int likes, comments, views;
        boolean liked, commentsEnabled, mine, canEdit;
        static Moment from(JSONObject o) {
            Moment m = new Moment();
            m.id = str(o, "id"); m.author = GroupsApi.Profile.from(o.optJSONObject("author"));
            m.body = o.optString("body", ""); if (o.isNull("body")) m.body = "";
            m.audience = FOLLOWERS.equals(o.optString("audience")) ? FOLLOWERS : EVERYONE;
            m.placeName = str(o, "placeName");
            if (m.placeName != null && m.placeName.trim().isEmpty()) m.placeName = null;
            m.media = GroupsApi.list(o.optJSONArray("media"), GroupsApi.Media::from);
            m.likes = Math.max(0, o.optInt("likes")); m.liked = o.optBoolean("liked");
            m.comments = Math.max(0, o.optInt("comments")); m.views = Math.max(0, o.optInt("views"));
            m.commentsEnabled = o.optBoolean("commentsEnabled", true);
            m.mine = o.optBoolean("mine"); m.canEdit = o.optBoolean("canEdit");
            m.createdAt = str(o, "createdAt"); m.editedAt = str(o, "editedAt");
            m.status = str(o, "status");
            return m;
        }
        boolean followersOnly() { return FOLLOWERS.equals(audience); }
        /** Hidden or removed: only the author and admins see it (with `status`). */
        boolean notVisible() { return status != null && !"visible".equals(status); }
        GroupsApi.Media video() { for (GroupsApi.Media x : media) if (x.video()) return x; return null; }
    }

    /** A new moment: POST /moments. */
    static final class MomentInput {
        String body = "", audience = EVERYONE, consentId, placeName;
        List<String> mediaIds;
        boolean commentsEnabled = true;
        /** The tagged position (exact; the server never shows it to members). NaN: no tag. */
        double lat = Double.NaN, lng = Double.NaN;

        boolean hasPlace() { return placeName != null && !placeName.trim().isEmpty() && !Double.isNaN(lat) && !Double.isNaN(lng); }

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("body", body == null ? "" : body);
                o.put("audience", FOLLOWERS.equals(audience) ? FOLLOWERS : EVERYONE);
                o.put("commentsEnabled", commentsEnabled);
                if (mediaIds != null && !mediaIds.isEmpty()) {
                    o.put("mediaIds", new JSONArray(mediaIds));
                    if (consentId != null) o.put("consentId", consentId);
                }
                if (hasPlace()) o.put("place", place(placeName, lat, lng));
            } catch (JSONException ignored) {}
            return o;
        }
    }

    static JSONObject place(String name, double lat, double lng) throws JSONException {
        String n = name.trim();
        if (n.length() > PLACE_MAX) n = n.substring(0, PLACE_MAX);
        return new JSONObject().put("name", n).put("lat", lat).put("lng", lng);
    }

    /**
     * A moment's text is required unless it has media; pictures and a video don't mix, at most 9
     * pictures (api.md, "Limits"). Returns the problem, or null.
     */
    static String momentProblem(String body, int images, int videos) {
        boolean text = body != null && !body.trim().isEmpty();
        if (body != null && body.length() > BODY_MAX) return "body";
        if (images > 0 && videos > 0) return "mixed";
        if (videos > 1) return "too_many_videos";
        if (images > MAX_IMAGES) return "too_many_images";
        if (!text && images == 0 && videos == 0) return "empty";
        return null;
    }

    /** NearbyDto. */
    static final class Nearby {
        GroupsApi.Profile profile; String bio, distance, lastSeenAt;
        double km;
        static Nearby from(JSONObject o) {
            Nearby n = new Nearby();
            JSONObject p = o.optJSONObject("profile");
            n.profile = GroupsApi.Profile.from(p); n.bio = str(p, "bio");
            n.distance = o.optString("distance", ""); n.km = o.optDouble("km", 0); if (Double.isNaN(n.km)) n.km = 0;
            n.lastSeenAt = str(o, "lastSeenAt");
            return n;
        }
        /** The bio's first non-empty line, or null. */
        String bioLine() { return firstLine(bio); }
    }

    static String firstLine(String s) {
        if (s == null) return null;
        for (String l : s.split("\\r?\\n")) if (!l.trim().isEmpty()) return l.trim();
        return null;
    }

    /** GET/PUT /me/location-sharing. */
    static final class Sharing {
        final boolean on; final String since;
        Sharing(boolean on, String since) { this.on = on; this.since = since; }
        static Sharing from(JSONObject o) { return new Sharing(o.optBoolean("on"), str(o, "since")); }
    }

    /** A page of a member's shared videos (GET /users/{handle}: `videos`), the JSON the Videos tab uses. */
    static GroupsApi.Page<JSONObject> videosPage(JSONObject profileAnswer) {
        JSONObject v = profileAnswer == null ? null : profileAnswer.optJSONObject("videos");
        List<JSONObject> items = new ArrayList<>();
        JSONArray a = v == null ? null : v.optJSONArray("items");
        if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject x = a.optJSONObject(i); if (x != null && str(x, "id") != null) items.add(x); }
        return new GroupsApi.Page<>(items, new ArrayList<>(), str(v, "nextCursor"));
    }

    // ================================================================ paths

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (UnsupportedEncodingException e) { return s; }
    }

    /**
     * Where an item's likes, views and comments live: `/api/v1/{kind}/{id}` (api.md). For videos the
     * other routes are under /tempo/videos/{id}, so that is tried too when the first answers with a
     * bare 404 (no such route; a JSON NOT_FOUND means the video itself is gone).
     */
    static String item(String kind, String id) { return "/api/v1/" + (MOMENTS.equals(kind) ? MOMENTS : TEMPO) + "/" + enc(id); }
    static String videoAlt(String id) { return "/api/v1/tempo/videos/" + enc(id); }

    static String withCursor(String path, String cursor) {
        return cursor == null || cursor.isEmpty() ? path : path + (path.indexOf('?') < 0 ? "?" : "&") + "cursor=" + enc(cursor);
    }

    /** A bare 404 from a route the server doesn't have (HTML, no error code), not a NOT_FOUND item. */
    static boolean noRoute(Account.ApiError e) { return e.status == 404 && ("HTTP_404".equals(e.code) || e.code == null); }

    // ================================================================ calls

    private JSONObject get(String path) throws Account.ApiError { return acct.call("GET", path, null).json; }
    private JSONObject send(String method, String path, JSONObject body) throws Account.ApiError {
        return acct.call(method, path, body == null && !"DELETE".equals(method) ? new JSONObject() : body).json;
    }

    /** An item route (suffix after the id), with the video fallback. */
    private JSONObject onItem(String method, String kind, String id, String suffix, JSONObject body) throws Account.ApiError {
        try {
            return "GET".equals(method) ? get(item(kind, id) + suffix) : send(method, item(kind, id) + suffix, body);
        } catch (Account.ApiError e) {
            if (!TEMPO.equals(kind) || !noRoute(e)) throw e;
            return "GET".equals(method) ? get(videoAlt(id) + suffix) : send(method, videoAlt(id) + suffix, body);
        }
    }

    Likes like(String kind, String id, boolean on) throws Account.ApiError {
        return Likes.from(onItem(on ? "POST" : "DELETE", kind, id, "/like", null));
    }

    /** Who liked it, newest first, 30 a page. */
    GroupsApi.Page<Liker> likers(String kind, String id, String cursor) throws Account.ApiError {
        return GroupsApi.Page.from(onItem("GET", kind, id, withCursor("/likes", cursor), null), Liker::from);
    }

    Viewed view(String kind, String id) throws Account.ApiError { return Viewed.from(onItem("POST", kind, id, "/view", null)); }

    CommentPage comments(String kind, String id, String cursor) throws Account.ApiError {
        return CommentPage.from(onItem("GET", kind, id, withCursor("/comments", cursor), null));
    }

    GroupsApi.Page<Comment> replies(String commentId, String cursor) throws Account.ApiError {
        return GroupsApi.Page.from(get(withCursor("/api/v1/social-comments/" + enc(commentId) + "/replies", cursor)), Comment::from);
    }

    Comment comment(String kind, String id, String body, String parentId) throws Account.ApiError {
        JSONObject b = new JSONObject();
        try { b.put("body", body); if (parentId != null) b.put("parentId", parentId); } catch (JSONException ignored) {}
        return Comment.from(onItem("POST", kind, id, "/comments", b));
    }

    void deleteComment(String id) throws Account.ApiError { send("DELETE", "/api/v1/social-comments/" + enc(id), null); }

    void reportComment(String id, String reason, String note) throws Account.ApiError {
        send("POST", "/api/v1/social-comments/" + enc(id) + "/report", report(reason, note));
    }

    static JSONObject report(String reason, String note) {
        JSONObject o = new JSONObject();
        try { o.put("reason", reason); if (note != null && !note.isEmpty()) o.put("note", note); } catch (JSONException ignored) {}
        return o;
    }

    /** The uploader's switch: PATCH the video (the existing edit route). Returns the video DTO. */
    JSONObject setVideoComments(String id, boolean on) throws Account.ApiError {
        JSONObject b = new JSONObject();
        try { b.put("commentsEnabled", on); } catch (JSONException ignored) {}
        try { return send("PATCH", videoAlt(id), b); }
        catch (Account.ApiError e) { if (!noRoute(e)) throw e; return send("PATCH", item(TEMPO, id), b); }
    }

    // ---------------------------------------------------------------- moments

    GroupsApi.Page<Moment> feed(String cursor) throws Account.ApiError {
        return GroupsApi.Page.from(get(withCursor("/api/v1/moments/feed", cursor)), Moment::from);
    }

    GroupsApi.Page<Moment> userMoments(String handle, String cursor) throws Account.ApiError {
        return GroupsApi.Page.from(get(withCursor("/api/v1/users/" + enc(handle) + "/moments", cursor)), Moment::from);
    }

    /** A member's shared videos, a page at a time (GET /users/{handle}?cursor=). */
    GroupsApi.Page<JSONObject> userVideos(String handle, String cursor) throws Account.ApiError {
        return videosPage(get(withCursor("/api/v1/users/" + enc(handle), cursor)));
    }

    Moment moment(String id) throws Account.ApiError { return Moment.from(get(item(MOMENTS, id))); }

    Moment newMoment(MomentInput in) throws Account.ApiError { return Moment.from(send("POST", "/api/v1/moments", in.json())); }

    /** Edits: any of body, audience, commentsEnabled; place: a JSONObject, JSONObject.NULL to remove, or null to keep. */
    Moment editMoment(String id, String body, String audience, Boolean commentsEnabled, Object place) throws Account.ApiError {
        JSONObject b = new JSONObject();
        try {
            if (body != null) b.put("body", body);
            if (audience != null) b.put("audience", audience);
            if (commentsEnabled != null) b.put("commentsEnabled", commentsEnabled.booleanValue());
            if (place != null) b.put("place", place);
        } catch (JSONException ignored) {}
        return Moment.from(send("PATCH", item(MOMENTS, id), b));
    }

    void deleteMoment(String id) throws Account.ApiError { send("DELETE", item(MOMENTS, id), null); }

    void reportMoment(String id, String reason, String note) throws Account.ApiError { send("POST", item(MOMENTS, id) + "/report", report(reason, note)); }

    /** The area name for a position ("Mong Kok, Hong Kong"), or null when the server has none. */
    String placeName(double lat, double lng) throws Account.ApiError {
        JSONObject b = new JSONObject();
        try { b.put("lat", lat).put("lng", lng); } catch (JSONException ignored) {}
        return str(send("POST", "/api/v1/places/name", b), "name");
    }

    // ---------------------------------------------------------------- location

    Sharing sharing() throws Account.ApiError { return Sharing.from(get("/api/v1/me/location-sharing")); }

    Sharing setSharing(boolean on) throws Account.ApiError {
        JSONObject b = new JSONObject();
        try { b.put("on", on); } catch (JSONException ignored) {}
        return Sharing.from(send("PUT", "/api/v1/me/location-sharing", b));
    }

    void sendLocation(double lat, double lng, float accuracyM, String installId) throws Account.ApiError {
        send("POST", "/api/v1/location", locationBody(lat, lng, accuracyM, installId));
    }

    static JSONObject locationBody(double lat, double lng, float accuracyM, String installId) {
        JSONObject b = new JSONObject();
        try {
            b.put("lat", lat).put("lng", lng);
            if (accuracyM > 0 && !Float.isNaN(accuracyM)) b.put("accuracyM", (double) accuracyM);
            if (installId != null) b.put("installId", installId);
        } catch (JSONException ignored) {}
        return b;
    }

    GroupsApi.Page<Nearby> nearby(String cursor) throws Account.ApiError {
        return GroupsApi.Page.from(get(withCursor("/api/v1/nearby", cursor)), Nearby::from);
    }
}
