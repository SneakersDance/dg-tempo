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
 * Groups (phase 1), listings and messages (phase 2) and their pictures and video (phase 3) over /api/v1 (docs/groups/app.md in the website
 * repo): the calls, and the DTOs parsed from their JSON. The parsers use org.json only (no android.*), so they are unit-tested on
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
        /** What /api/v1/users/{…} takes: the handle, or the user id for a member without one. */
        String key() { return handle != null && !handle.isEmpty() ? handle : id; }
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
        /** Signed address of the cover picture (short-lived), or null. */
        String coverUrl;
        int members, unread = -1;      // unread: only in "My groups", -1 elsewhere
        /** Unread chat messages (capped at 100 = "99+"): only in "My groups" for active members, -1 elsewhere. */
        int chatUnread = -1;
        /** The group chat is on (docs/groups/chat.md); an older server without the field: off. */
        boolean chatEnabled;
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
            g.coverUrl = str(o, "coverUrl");
            g.type = o.optString("type", "open"); g.status = o.optString("status", "active"); g.createdAt = str(o, "createdAt");
            g.members = o.optInt("members"); g.unread = o.has("unread") && !o.isNull("unread") ? o.optInt("unread") : -1;
            g.chatUnread = o.has("chatUnread") && !o.isNull("chatUnread") ? Math.max(0, o.optInt("chatUnread")) : -1;
            g.chatEnabled = o.optBoolean("chatEnabled");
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
        boolean archived() { return "archived".equals(status); }
        boolean hasRules() { return rules != null && !rules.trim().isEmpty(); }
    }

    static final class Post {
        String id, groupId, groupSlug, groupName, kind, body, status, removedReason, editedAt, createdAt;
        Profile author;
        boolean pinned, liked, mine, canEdit, canModerate, appealed;
        int comments, likes;
        /** Only for kind "listing". */
        Listing listing;
        /** The author's trust facts (listings.md); sent with listings, may be null. */
        Trust authorTrust;
        /** Pictures (up to 10) or one video, in order; empty when none. */
        List<Media> media = new ArrayList<>();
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
            p.listing = Listing.from(o.optJSONObject("listing"));
            p.authorTrust = Trust.from(o.optJSONObject("authorTrust"));
            p.media = list(o.optJSONArray("media"), Media::from);
            return p;
        }
        boolean visible() { return "visible".equals(status); }
        boolean isListing() { return listing != null; }
        /** The first picture (or the video's still), for cards. */
        Media firstPicture() { return Media.first(media); }
    }

    /** One picture or video of a post, message or cover (website src/lib/groups/media.ts, MediaDto). */
    static final class Media {
        String id, kind, status, thumbUrl, url;
        int width, height;
        double durationSec;
        static Media from(JSONObject o) {
            Media m = new Media();
            m.id = str(o, "id"); m.kind = o.optString("kind", "image"); m.status = o.optString("status", "ready");
            m.width = o.optInt("width"); m.height = o.optInt("height"); m.durationSec = o.optDouble("durationSec", 0);
            if (Double.isNaN(m.durationSec)) m.durationSec = 0;
            m.thumbUrl = str(o, "thumbUrl"); m.url = str(o, "url");
            return m;
        }
        boolean video() { return "video".equals(kind); }
        /** A video plays once Stream has it ready (url is then the HLS manifest). */
        boolean playable() { return video() && "ready".equals(status) && url != null; }
        boolean failed() { return "error".equals(status); }
        /** Video still uploading or processing: "Processing…" in its place. */
        boolean processing() { return video() && !playable() && !failed(); }
        /** Signed addresses change on every answer; this stays the same for one picture and size. */
        String key(String variant) { return id + ":" + variant; }

        static Media first(List<Media> ms) {
            if (ms == null) return null;
            for (Media m : ms) if (!m.video() && m.thumbUrl != null) return m;
            for (Media m : ms) if (m.thumbUrl != null) return m;
            return null;
        }
    }

    static final int MAX_IMAGES = 10, MAX_VIDEOS = 1;
    static final long VIDEO_MAX_BYTES = 1024L * 1024 * 1024;
    static final int VIDEO_MAX_SEC = 10 * 60;

    /**
     * The website's attachProblem count rule (src/lib/groups/media-rules.ts): up to 10 pictures or 1
     * video, not both. Returns its problem name, or null when the mix is fine.
     */
    static String mediaProblem(int images, int videos) {
        if (videos > 0 && images > 0) return "mixed";
        if (videos > MAX_VIDEOS) return "too_many_videos";
        if (images > MAX_IMAGES) return "too_many_images";
        return null;
    }

    /** How many more pictures fit next to what is attached (0 once there is a video). */
    static int picturesLeft(int images, int videos) { return videos > 0 ? 0 : Math.max(0, MAX_IMAGES - images); }

    /** Whether a video can still be added (nothing attached yet). */
    static boolean videoFits(int images, int videos) { return images == 0 && videos == 0; }

    /** "size", "duration" or null: the video limits (10 minutes, 1 GB), like recordings. */
    static String videoTooBig(long bytes, double seconds) {
        if (bytes <= 0 || bytes > VIDEO_MAX_BYTES) return "size";
        if (!(seconds > 0) || seconds > VIDEO_MAX_SEC) return "duration";
        return null;
    }

    /** Width and height scaled to fit `max` on the long side (never enlarged, at least 1 px). */
    static int[] scaledSize(int w, int h, int max) {
        if (w <= 0 || h <= 0) return new int[]{Math.max(1, w), Math.max(1, h)};
        if (Math.max(w, h) <= max) return new int[]{w, h};
        double k = (double) max / Math.max(w, h);
        return new int[]{Math.max(1, (int) Math.round(w * k)), Math.max(1, (int) Math.round(h * k))};
    }

    /** GET /community/consent: the binding statements, in English, for one place and people choice. */
    static final class ConsentText {
        String version, context;
        final List<String[]> statements = new ArrayList<>();     // {id, text}
        final List<String[]> peopleChoices = new ArrayList<>();  // {id, text}
        static ConsentText from(JSONObject o) {
            ConsentText c = new ConsentText();
            c.version = str(o, "version"); c.context = o.optString("context", "post");
            JSONArray st = o.optJSONArray("statements");
            if (st != null) for (int i = 0; i < st.length(); i++) {
                JSONObject s = st.optJSONObject(i);
                if (s != null) c.statements.add(new String[]{s.optString("id"), s.optString("text")});
            }
            JSONArray pc = o.optJSONArray("peopleChoices");
            if (pc != null) for (int i = 0; i < pc.length(); i++) {
                JSONObject s = pc.optJSONObject(i);
                if (s != null) c.peopleChoices.add(new String[]{s.optString("id"), s.optString("text")});
            }
            return c;
        }
        /** The statement with this id ("ownership", "distribution", "people"), or "". */
        String text(String id) { for (String[] s : statements) if (s[0].equals(id)) return s[1]; return ""; }
        String peopleText(String id) { for (String[] s : peopleChoices) if (s[0].equals(id)) return s[1]; return ""; }
    }

    /** POST /community/consent: the id uploads refer to. */
    static final class Consent {
        String consentId, version;
        final List<String> statements = new ArrayList<>();
        static Consent from(JSONObject o) {
            Consent c = new Consent();
            c.consentId = str(o, "consentId"); c.version = str(o, "version");
            JSONArray st = o.optJSONArray("statements");
            if (st != null) for (int i = 0; i < st.length(); i++) { JSONObject s = st.optJSONObject(i); if (s != null) c.statements.add(s.optString("text")); }
            return c;
        }
        /** The body: every statement ticked, the people choice, and the conversation for messages. */
        static JSONObject body(String version, String context, String people, String conversationId) {
            return obj("version", version, "context", context, "ownership", true, "distribution", true, "people", people,
                    "conversationId", conversationId);
        }
    }

    /** POST /media/image-upload | video-upload: {mediaId, uploadUrl}. */
    static final class Upload {
        final String mediaId, uploadUrl;
        Upload(String m, String u) { mediaId = m; uploadUrl = u; }
        static Upload from(JSONObject o) { return new Upload(str(o, "mediaId"), str(o, "uploadUrl")); }
    }

    /** Trust facts, no ratings (listings.md, "Trust facts"). */
    static final class Trust {
        String memberSince;
        int handovers, groups;
        boolean warning, newAccount;
        static Trust from(JSONObject o) {
            if (o == null) return null;
            Trust t = new Trust();
            t.memberSince = str(o, "memberSince"); t.handovers = o.optInt("handovers"); t.groups = o.optInt("groups");
            t.warning = o.optBoolean("warning"); t.newAccount = o.optBoolean("newAccount");
            return t;
        }
    }

    static final String[] LISTING_TYPES = {"giveaway", "trade", "swap", "wanted"};
    static final String[] LISTING_CATEGORIES = {"sneakers", "clothing", "toys", "other"};
    static final String[] LISTING_CONDITIONS = {"new", "like_new", "worn", "well_worn"};
    static final String[] LISTING_HANDOVERS = {"shipping", "meetup", "either"};
    static final String[] LISTING_STATUSES = {"open", "reserved", "done", "withdrawn"};
    static final int TITLE_MAX = 100, SIZE_MAX = 30, CITY_MAX = 80, LOOKING_FOR_MAX = 300, LISTING_BODY_MAX = 10000, MESSAGE_MAX = 4000;

    /** The listing fields of a post (website src/lib/groups/listings.ts, ListingDto). */
    static final class Listing {
        String type, category, title, size, condition, country, city, handover, lookingFor, status, statusChangedAt;
        /** Who it went to (done) or is reserved for; shown to the author, that member and moderators. */
        Profile other;
        boolean otherConfirmed, otherDeclined, awaitingMyConfirmation;
        static Listing from(JSONObject o) {
            if (o == null) return null;
            Listing l = new Listing();
            l.type = o.optString("type", "giveaway"); l.category = o.optString("category", "other"); l.title = o.optString("title", "");
            l.size = str(o, "size"); l.condition = str(o, "condition"); l.country = str(o, "country"); l.city = str(o, "city");
            l.handover = o.optString("handover", "either"); l.lookingFor = str(o, "lookingFor");
            l.status = o.optString("status", "open"); l.statusChangedAt = str(o, "statusChangedAt");
            l.other = Profile.from(o.optJSONObject("other"));
            l.otherConfirmed = o.optBoolean("otherConfirmed"); l.otherDeclined = o.optBoolean("otherDeclined");
            l.awaitingMyConfirmation = o.optBoolean("awaitingMyConfirmation");
            return l;
        }
        boolean open() { return "open".equals(status); }
        boolean reserved() { return "reserved".equals(status); }
        boolean done() { return "done".equals(status); }
        boolean withdrawn() { return "withdrawn".equals(status); }
        /** Done or withdrawn: readable, greyed out, no comments. */
        boolean closed() { return done() || withdrawn(); }

        /** The author's possible moves (website statusChangeAllowed): open↔reserved, →withdrawn, withdrawn→open, →done. */
        boolean canReserve() { return open(); }
        boolean canReopen() { return reserved() || withdrawn(); }
        boolean canWithdraw() { return open() || reserved(); }
        boolean canMarkDone() { return open() || reserved(); }
    }

    /** What a new or edited listing sends (POST /groups/{slug}/posts, PATCH /posts/{id}/listing). */
    static final class ListingInput {
        String type, category, title, size, condition, country, city, handover, lookingFor, body;

        static boolean tradeLike(String type) { return "trade".equals(type) || "swap".equals(type); }

        /** The first field the server would refuse (same names as its INVALID detail), or null. */
        String problem() {
            if (!in(LISTING_TYPES, type)) return "type";
            if (!in(LISTING_CATEGORIES, category)) return "category";
            if (title == null || title.trim().isEmpty() || title.trim().length() > TITLE_MAX) return "title";
            if (size != null && size.trim().length() > SIZE_MAX) return "size";
            if (condition != null && !condition.isEmpty() && !in(LISTING_CONDITIONS, condition)) return "condition";
            if (country != null && !country.isEmpty() && !country.matches("[A-Z]{2}")) return "country";
            if (city != null && city.trim().length() > CITY_MAX) return "city";
            if (!in(LISTING_HANDOVERS, handover)) return "handover";
            if (lookingFor != null && lookingFor.trim().length() > LOOKING_FOR_MAX) return "lookingFor";
            if (body != null && body.trim().length() > LISTING_BODY_MAX) return "body";
            return null;
        }

        private static Object opt(String s) { return s == null || s.trim().isEmpty() ? JSONObject.NULL : s.trim(); }

        /** The listing object; looking for only on trade and swap, empty optional fields as null. */
        JSONObject listingJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("type", type); o.put("category", category); o.put("title", title == null ? "" : title.trim());
                o.put("size", opt(size)); o.put("condition", opt(condition)); o.put("country", opt(country));
                o.put("city", opt(city)); o.put("handover", handover);
                o.put("lookingFor", tradeLike(type) ? opt(lookingFor) : JSONObject.NULL);
            } catch (JSONException ignored) {}
            return o;
        }

        /** New listing: {kind: "listing", body, listing: {…}}. */
        JSONObject createJson() {
            JSONObject o = new JSONObject();
            try { o.put("kind", "listing"); o.put("body", body == null ? "" : body.trim()); o.put("listing", listingJson()); } catch (JSONException ignored) {}
            return o;
        }

        /** Editing: the fields and the body in one object. */
        JSONObject patchJson() {
            JSONObject o = listingJson();
            try { o.put("body", body == null ? "" : body.trim()); } catch (JSONException ignored) {}
            return o;
        }
    }

    static boolean in(String[] all, String v) {
        if (v == null) return false;
        for (String s : all) if (s.equals(v)) return true;
        return false;
    }

    /** Listing filters (listings.md, "Filters"); null means any. Status: null = open (the server's default), "any" = all. */
    static final class ListingFilter {
        String type, category, country, city, handover, status, size;
        String[] query() {
            return new String[]{"type", type, "category", category, "country", country, "city", city,
                    "handover", handover, "status", status, "size", size};
        }
    }

    /** A listing attached to a conversation or message ("About: …"). */
    static final class ListingRef {
        String postId, title, status, type, groupSlug, groupName;
        static ListingRef from(JSONObject o) {
            if (o == null) return null;
            ListingRef r = new ListingRef();
            r.postId = str(o, "postId"); r.title = o.optString("title", ""); r.status = o.optString("status", "open"); r.type = o.optString("type", "");
            JSONObject g = o.optJSONObject("group");
            if (g != null) { r.groupSlug = str(g, "slug"); r.groupName = g.optString("name", ""); }
            return r;
        }
    }

    /** One conversation (website src/lib/messages/conversations.ts, ConversationDto). */
    static final class Conversation {
        String id, myStatus, sendState, lastBody, lastStatus, lastAt, lastMessageAt;
        Profile other;
        Trust otherTrust;
        boolean canSend, lastMine, hasLast;
        /** Pictures and video can be sent (accepted conversation); mediaConsent: I already ticked the statements here. */
        boolean canSendMedia, mediaConsent;
        /** The id of my consent in this conversation (given on any device), for uploads. */
        String mediaConsentId;
        ListingRef listing;
        int unread;
        static Conversation from(JSONObject o) {
            if (o == null) return null;
            Conversation c = new Conversation();
            c.id = str(o, "id"); c.other = Profile.from(o.optJSONObject("other")); c.otherTrust = Trust.from(o.optJSONObject("otherTrust"));
            c.myStatus = o.optString("myStatus", "accepted"); c.canSend = o.optBoolean("canSend"); c.sendState = o.optString("sendState", "send");
            c.listing = ListingRef.from(o.optJSONObject("listing"));
            JSONObject l = o.optJSONObject("lastMessage");
            if (l != null) {
                c.hasLast = true; c.lastBody = str(l, "body"); c.lastMine = l.optBoolean("mine");
                c.lastStatus = l.optString("status", "visible"); c.lastAt = str(l, "createdAt");
            }
            c.unread = o.optInt("unread"); c.lastMessageAt = str(o, "lastMessageAt");
            c.canSendMedia = o.optBoolean("canSendMedia"); c.mediaConsent = o.optBoolean("mediaConsent");
            c.mediaConsentId = str(o, "mediaConsentId");
            return c;
        }
        /** Not yet accepted by me: Accept, Delete, Block and report. */
        boolean request() { return "request".equals(myStatus); }
    }

    static final class Message {
        String id, body, status, createdAt;
        boolean mine, canDelete;
        ListingRef listing;
        List<Media> media = new ArrayList<>();
        static Message from(JSONObject o) {
            Message m = new Message();
            m.id = str(o, "id"); m.mine = o.optBoolean("mine"); m.body = str(o, "body"); m.status = o.optString("status", "visible");
            m.listing = ListingRef.from(o.optJSONObject("listing")); m.canDelete = o.optBoolean("canDelete"); m.createdAt = str(o, "createdAt");
            m.media = list(o.optJSONArray("media"), Media::from);
            return m;
        }
        /** Deleted by its sender or removed by the site: only a placeholder is shown. */
        boolean gone() { return body == null; }
        boolean removed() { return "removed".equals(status); }
    }

    /**
     * GET /conversations/{id}/messages: oldest first. `changed`: older messages deleted, removed or
     * whose video became ready since the `since` asked for (empty without it); `serverTime` is the
     * `since` for the next poll (null from an older server).
     */
    static final class MessagePage {
        final Conversation conversation; final List<Message> items; final boolean hasOlder;
        final List<Message> changed; final String serverTime;
        MessagePage(Conversation c, List<Message> m, boolean older) { this(c, m, older, new ArrayList<>(), null); }
        MessagePage(Conversation c, List<Message> m, boolean older, List<Message> ch, String t) {
            conversation = c; items = m; hasOlder = older; changed = ch; serverTime = t;
        }
        static MessagePage from(JSONObject o) {
            return new MessagePage(Conversation.from(o.optJSONObject("conversation")), list(o.optJSONArray("items"), Message::from), o.optBoolean("hasOlder"),
                    list(o.optJSONArray("changed"), Message::from), str(o, "serverTime"));
        }
    }

    /** GET /users/{handle}: the public profile, trust facts, whether I blocked them, and following (docs/follows.md). */
    static final class MemberProfile {
        Profile profile; String bio, joinedAt;
        Trust trust;
        boolean blocked;
        /** Null from a site without follows. */
        FollowState follow;
        /** Age, 星座, height, … (docs/social/discover.md); empty from an older site. */
        ProfileApi.Details details = new ProfileApi.Details();
        /** The swipe photos, by position. */
        List<ProfileApi.Photo> photos = new ArrayList<>();
        static MemberProfile from(JSONObject o) {
            MemberProfile m = new MemberProfile();
            JSONObject p = o.optJSONObject("profile");
            m.profile = Profile.from(p); m.bio = str(p, "bio"); m.joinedAt = str(p, "joinedAt");
            m.trust = Trust.from(o.optJSONObject("trust")); m.blocked = o.optBoolean("blocked");
            m.follow = FollowState.from(o.optJSONObject("follow"));
            m.details = ProfileApi.Details.from(o.optJSONObject("details"));
            m.photos = ProfileApi.photos(o.optJSONArray("photos"));
            return m;
        }
    }

    /** Me and one member (website src/lib/follows/follows.ts, FollowState): the answer to every follow call. */
    static final class FollowState {
        boolean isFollowing, notify, followsYou;
        int followerCount, followingCount;
        static FollowState from(JSONObject o) {
            if (o == null) return null;
            FollowState f = new FollowState();
            f.isFollowing = o.optBoolean("isFollowing");
            f.notify = f.isFollowing && o.optBoolean("notify");          // the bell only means something while following
            f.followsYou = o.optBoolean("followsYou");
            f.followerCount = Math.max(0, o.optInt("followerCount")); f.followingCount = Math.max(0, o.optInt("followingCount"));
            return f;
        }
    }

    /** One member in a followers / following list: their profile, and whether I follow them. */
    static final class FollowMember {
        Profile profile; String bio;
        boolean isFollowing;
        static FollowMember from(JSONObject o) {
            FollowMember m = new FollowMember();
            m.profile = Profile.from(o); m.bio = str(o, "bio"); m.isFollowing = o.optBoolean("isFollowing");
            return m;
        }
    }

    /**
     * One item of the Following feed (website src/lib/follows/feed.ts, FollowingItem): a post or listing,
     * or a shared video (the same JSON as the Videos tab, for WatchActivity). Unknown types are dropped.
     */
    static final class FeedItem {
        String type, createdAt;
        Post post;
        JSONObject video;
        static FeedItem from(JSONObject o) {
            FeedItem f = new FeedItem();
            f.type = o.optString("type"); f.createdAt = str(o, "createdAt");
            if ("post".equals(f.type)) { JSONObject p = o.optJSONObject("post"); if (p == null) return null; f.post = Post.from(p); }
            else if ("video".equals(f.type)) { f.video = o.optJSONObject("video"); if (f.video == null || str(f.video, "id") == null) return null; }
            else return null;
            return f;
        }
        boolean isVideo() { return video != null; }
        static Page<FeedItem> page(JSONObject o) {
            List<FeedItem> items = new ArrayList<>();
            for (FeedItem f : list(o.optJSONArray("items"), FeedItem::from)) if (f != null) items.add(f);
            return new Page<>(items, new ArrayList<>(), str(o, "nextCursor"));
        }
    }

    /** The answer to sending: the conversation as it is now, and the new message. */
    static final class Sent {
        final Conversation conversation; final Message message;
        Sent(Conversation c, Message m) { conversation = c; message = m; }
        static Sent from(JSONObject o) {
            JSONObject m = o.optJSONObject("message");
            return new Sent(Conversation.from(o.optJSONObject("conversation")), m == null ? null : Message.from(m));
        }
    }

    /** The Messages badge: unread messages plus open requests. */
    static final class Counts {
        final int unread, requests;
        Counts(int u, int r) { unread = u; requests = r; }
        static Counts from(JSONObject o) { return new Counts(Math.max(0, o.optInt("unread")), Math.max(0, o.optInt("requests"))); }
        int total() { return unread + requests; }
    }

    static final class Block {
        Profile profile; String blockedAt;
        static Block from(JSONObject o) { Block b = new Block(); b.profile = Profile.from(o.optJSONObject("profile")); b.blockedAt = str(o, "blockedAt"); return b; }
    }

    /** Who may send me message requests; requestsOff when the site switched my own requests off. */
    static final class MessagePrefs {
        String requestsFrom; boolean requestsOff;
        static MessagePrefs from(JSONObject o) {
            MessagePrefs p = new MessagePrefs();
            p.requestsFrom = o.optString("requestsFrom", "anyone"); p.requestsOff = o.optBoolean("requestsOff");
            return p;
        }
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
        String id, kind, groupSlug, groupName, postId, commentId, conversationId, tempoVideoId, detail, createdAt;
        /** Likes, comments and moments (docs/social/api.md): `target` {kind: tempo | moments, id}. */
        String targetKind, targetId;
        /** Grouped likes: how many members liked it ("Ann and 4 others"); 1 otherwise. */
        int actorCount = 1;
        Profile actor;
        /** Notifications: who did it (api.md, 2026-12-27): up to 3 newest likers for a like, else [actor]; an older server: [actor] or []. */
        List<Profile> recentActors = new ArrayList<>();
        /** I already follow `actor` (Follow back shows "Following"); false on an older server. */
        boolean followingActor;
        boolean read;
        static Notification from(JSONObject o) {
            Notification n = new Notification();
            n.id = str(o, "id"); n.kind = o.optString("kind", ""); n.actor = Profile.from(o.optJSONObject("actor"));
            JSONObject g = o.optJSONObject("group");
            if (g != null) { n.groupSlug = str(g, "slug"); n.groupName = g.optString("name", ""); }
            n.postId = str(o, "postId"); n.commentId = str(o, "commentId"); n.conversationId = str(o, "conversationId"); n.detail = str(o, "detail");
            n.tempoVideoId = str(o, "tempoVideoId");
            JSONObject t = o.optJSONObject("target");
            if (t != null) { n.targetKind = str(t, "kind"); n.targetId = str(t, "id"); }
            n.actorCount = Math.max(1, o.optInt("actorCount", 1));
            if ("tempo".equals(n.targetKind) && n.tempoVideoId == null) n.tempoVideoId = n.targetId;
            n.read = o.optBoolean("read"); n.createdAt = str(o, "createdAt");
            JSONArray ra = o.optJSONArray("recentActors");
            if (ra != null) { for (int i = 0; i < ra.length(); i++) { Profile p = Profile.from(ra.optJSONObject(i)); if (p != null) n.recentActors.add(p); } }
            else if (n.actor != null) n.recentActors.add(n.actor);
            n.followingActor = o.optBoolean("followingActor", false);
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

    // ---------------------------------------------------------------- group chat (docs/groups/chat.md)

    /** One chat message (website src/lib/groups/chat.ts, ChatMessageDto). */
    static final class ChatMessage {
        String id, body, status, createdAt;
        /** Null for a deleted account. */
        Profile sender;
        boolean mine, canDelete, canRemove, canRestore;
        /** The message this one answers, or null; its sender's name and the start of its text (null: deleted or removed). */
        String replyToId, replyName, replyExcerpt;
        List<Media> media = new ArrayList<>();
        static ChatMessage from(JSONObject o) {
            ChatMessage m = new ChatMessage();
            m.id = str(o, "id"); m.sender = Profile.from(o.optJSONObject("sender")); m.mine = o.optBoolean("mine");
            m.body = str(o, "body"); m.status = o.optString("status", "visible"); m.createdAt = str(o, "createdAt");
            JSONObject r = o.optJSONObject("replyTo");
            if (r != null) { m.replyToId = str(r, "id"); m.replyName = str(r, "senderName"); m.replyExcerpt = str(r, "excerpt"); }
            m.media = list(o.optJSONArray("media"), Media::from);
            m.canDelete = o.optBoolean("canDelete"); m.canRemove = o.optBoolean("canRemove"); m.canRestore = o.optBoolean("canRestore");
            return m;
        }
        boolean visible() { return "visible".equals(status); }
        boolean deleted() { return "deleted".equals(status); }
        /** Removed by a moderator, or hidden after reports. */
        boolean removed() { return "removed".equals(status) || "taken_down".equals(status); }
        /** Only a placeholder: deleted, or removed and I'm not a moderator. */
        boolean gone() { return body == null; }
        boolean isReply() { return replyToId != null; }
    }

    /** ChatState: the group, and what I may do in its chat (also the answer to switching it). */
    static final class ChatState {
        String groupId, slug, name;
        boolean chatEnabled, canSend, canModerate;
        static ChatState from(JSONObject o) {
            ChatState s = new ChatState();
            if (o == null) return s;
            JSONObject g = o.optJSONObject("group");
            if (g != null) { s.groupId = str(g, "id"); s.slug = str(g, "slug"); s.name = g.optString("name", ""); s.chatEnabled = g.optBoolean("chatEnabled"); }
            s.canSend = o.optBoolean("canSend"); s.canModerate = o.optBoolean("canModerate");
            return s;
        }
    }

    /** GET /groups/{slug}/chat: oldest first, 50 a page; `changed` with ?since=; `serverTime` is the next `since`. */
    static final class ChatPage {
        final ChatState state; final List<ChatMessage> items, changed; final boolean hasOlder; final String serverTime;
        ChatPage(ChatState st, List<ChatMessage> items, List<ChatMessage> changed, boolean older, String t) {
            state = st; this.items = items; this.changed = changed; hasOlder = older; serverTime = t;
        }
        static ChatPage from(JSONObject o) {
            return new ChatPage(ChatState.from(o), list(o.optJSONArray("items"), ChatMessage::from), list(o.optJSONArray("changed"), ChatMessage::from),
                    o.optBoolean("hasOlder"), str(o, "serverTime"));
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

    /** GET /search (website src/lib/search/search.ts, SearchResult). */
    static final class SearchResult {
        /** One member: the public profile (as GET /users/{handle}) and their trust facts (may be null). */
        static final class MemberHit {
            Profile profile; String bio;
            Trust trust;
            static MemberHit from(JSONObject o) {
                MemberHit m = new MemberHit();
                m.profile = Profile.from(o); m.bio = str(o, "bio"); m.trust = Trust.from(o.optJSONObject("trust"));
                return m;
            }
        }
        String q, nextCursor;
        List<MemberHit> members = new ArrayList<>();
        List<Group> groups = new ArrayList<>();
        List<Post> posts = new ArrayList<>(), listings = new ArrayList<>();
        /** Which sections exist for me; all true when an older answer has no `sections`. */
        boolean membersOn = true, groupsOn = true, postsOn = true, listingsOn = true;
        static SearchResult from(JSONObject o) {
            SearchResult r = new SearchResult();
            r.q = o.optString("q", ""); r.nextCursor = str(o, "nextCursor");
            r.members = list(o.optJSONArray("members"), MemberHit::from);
            r.groups = list(o.optJSONArray("groups"), Group::from);
            r.posts = list(o.optJSONArray("posts"), Post::from);
            r.listings = list(o.optJSONArray("listings"), Post::from);
            JSONObject s = o.optJSONObject("sections");
            if (s != null) {
                r.membersOn = s.optBoolean("members"); r.groupsOn = s.optBoolean("groups");
                r.postsOn = s.optBoolean("posts"); r.listingsOn = s.optBoolean("listings");
            }
            return r;
        }
        /** Whether the section of this type (SearchQuery.TYPES) exists; "all" always does. */
        boolean on(String type) {
            switch (type) {
                case SearchQuery.MEMBERS: return membersOn;
                case SearchQuery.GROUPS: return groupsOn;
                case SearchQuery.POSTS: return postsOn;
                case SearchQuery.LISTINGS: return listingsOn;
                default: return true;
            }
        }
        /** How many results came back for one type. */
        int count(String type) {
            switch (type) {
                case SearchQuery.MEMBERS: return members.size();
                case SearchQuery.GROUPS: return groups.size();
                case SearchQuery.POSTS: return posts.size();
                case SearchQuery.LISTINGS: return listings.size();
                default: return members.size() + groups.size() + posts.size() + listings.size();
            }
        }
        boolean empty() { return count(SearchQuery.ALL) == 0; }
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

    Page<Post> home(String cursor) throws Account.ApiError { return home(cursor, null); }
    /** Posts and listings from my groups, newest first; kind "post" or "listing" filters (null = both). */
    Page<Post> home(String cursor, String kind) throws Account.ApiError { return Page.from(get(q("/api/v1/groups/home", "cursor", cursor, "kind", kind)), Post::from); }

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

    /** The owner sets the cover picture (an uploaded image's media id) or removes it (null). */
    Group setCover(String slug, String mediaId) throws Account.ApiError {
        JSONObject b = new JSONObject();
        try { b.put("coverMediaId", mediaId == null ? JSONObject.NULL : mediaId); } catch (JSONException ignored) {}
        return Group.from(send("PATCH", g(slug), b));
    }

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

    Page<Post> posts(String slug, String cursor) throws Account.ApiError { return posts(slug, cursor, null); }
    /** A group's feed: pinned, then posts and listings newest first; kind "post" or "listing" filters (null = both). */
    Page<Post> posts(String slug, String cursor, String kind) throws Account.ApiError { return Page.from(get(q(g(slug) + "/posts", "cursor", cursor, "kind", kind)), Post::from); }
    Post newPost(String slug, String body) throws Account.ApiError { return newPost(slug, body, null); }
    /** A post with pictures or a video (ordered media ids); the text may be empty then. */
    Post newPost(String slug, String body, List<String> mediaIds) throws Account.ApiError {
        return Post.from(send("POST", g(slug) + "/posts", withMedia(obj("body", body), mediaIds)));
    }

    /** The author adds uploaded pictures or a video to their own post or open listing; returns the post. */
    Post addPostMedia(String postId, List<String> mediaIds) throws Account.ApiError {
        return Post.from(send("POST", p(postId) + "/media", withMedia(new JSONObject(), mediaIds)));
    }

    /** Whether the author can still add media to this post: no video on it, fewer than 10 pictures, and an open listing. */
    static boolean roomForMedia(Post p) {
        if (p == null) return false;
        if (p.listing != null && !"open".equals(p.listing.status) && !"reserved".equals(p.listing.status)) return false;
        int images = 0, videos = 0;
        if (p.media != null) for (Media m : p.media) { if (m.video()) videos++; else images++; }
        return picturesLeft(images, videos) > 0;
    }

    /** Adds `mediaIds` when there are any. */
    static JSONObject withMedia(JSONObject o, List<String> mediaIds) {
        if (mediaIds == null || mediaIds.isEmpty()) return o;
        try { o.put("mediaIds", new JSONArray(mediaIds)); } catch (JSONException ignored) {}
        return o;
    }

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
    void markAllRead() throws Account.ApiError { send("POST", "/api/v1/notifications/read", null); Badges.invalidate(); }

    /** GETs for Badges (the bell and the Messages badge share one /api/v1/badges answer). */
    Badges.Fetcher badges() { return this::get; }

    // ---------------------------------------------------------------- listings

    /** A group's listings (slug), or listings across every group I can read (slug null). */
    Page<Post> listings(String slug, ListingFilter f, String cursor) throws Account.ApiError {
        String[] fq = f == null ? new String[0] : f.query();
        String[] kv;
        String path;
        if (slug != null) {
            path = g(slug) + "/posts";
            kv = new String[fq.length + 4];
            kv[0] = "kind"; kv[1] = "listing";
            System.arraycopy(fq, 0, kv, 2, fq.length);
        } else {
            path = "/api/v1/listings";
            kv = new String[fq.length + 2];
            System.arraycopy(fq, 0, kv, 0, fq.length);
        }
        kv[kv.length - 2] = "cursor"; kv[kv.length - 1] = cursor;
        return Page.from(get(q(path, kv)), Post::from);
    }

    Post newListing(String slug, ListingInput in) throws Account.ApiError { return newListing(slug, in, null); }
    Post newListing(String slug, ListingInput in, List<String> mediaIds) throws Account.ApiError {
        return Post.from(send("POST", g(slug) + "/posts", withMedia(in.createJson(), mediaIds)));
    }
    Post editListing(String id, ListingInput in) throws Account.ApiError { return Post.from(send("PATCH", p(id) + "/listing", in.patchJson())); }

    /** status: open, reserved, withdrawn or done (done needs otherUserId; reserved may name one). */
    Post setListingStatus(String id, String status, String otherUserId) throws Account.ApiError {
        return Post.from(send("PATCH", p(id) + "/listing", obj("status", status, "otherUserId", otherUserId)));
    }

    /** People I messaged about this listing: the "Mark done" picker. */
    List<Profile> listingContacts(String id) throws Account.ApiError { return list(get(p(id) + "/listing/contacts").optJSONArray("items"), Profile::from); }

    /** The other member: "Yes, we did this handover" or "No". */
    Post confirmHandover(String id, boolean yes) throws Account.ApiError { return Post.from(send("POST", p(id) + "/listing/confirm", obj("yes", yes))); }

    // ---------------------------------------------------------------- messages

    private static String cv(String id) { return "/api/v1/conversations/" + enc(id); }

    /** box: inbox or requests. */
    Page<Conversation> conversations(String box, String cursor) throws Account.ApiError {
        return Page.from(get(q("/api/v1/conversations", "box", box, "cursor", cursor)), Conversation::from);
    }

    /** Starts a conversation with a member (by handle or id), or adds to the one we already have. */
    Sent startConversation(String handle, String userId, String listingPostId, String body) throws Account.ApiError {
        return Sent.from(send("POST", "/api/v1/conversations", obj("handle", handle, "userId", userId, "listingPostId", listingPostId, "body", body)));
    }

    Conversation conversation(String id) throws Account.ApiError { return Conversation.from(get(cv(id))); }

    /** Oldest first; `after` for polling, `before` for older ones; marks the conversation read. */
    MessagePage messages(String id, String after, String before) throws Account.ApiError { return messages(id, after, before, null); }
    /** `since`: the last answer's serverTime, so `changed` lists older messages that changed meanwhile. */
    MessagePage messages(String id, String after, String before, String since) throws Account.ApiError {
        return MessagePage.from(get(messagesPath(id, after, before, since)));
    }
    static String messagesPath(String id, String after, String before, String since) {
        return q(cv(id) + "/messages", "after", after, "before", before, "since", since);
    }

    /** Members, groups, posts and listings in one search; type all, members, groups, posts or listings (SearchQuery). */
    SearchResult search(String query, String type, String cursor) throws Account.ApiError {
        return SearchResult.from(get(SearchQuery.path(query, type, cursor)));
    }

    /** A member's profile by handle; NOT_FOUND also when they blocked me. */
    MemberProfile member(String handle) throws Account.ApiError { return MemberProfile.from(get("/api/v1/users/" + enc(handle))); }

    // ---------------------------------------------------------------- following (docs/follows.md)

    private static String u(String handle) { return "/api/v1/users/" + enc(handle); }

    /** Follow (the bell on, the server's default); following already is fine. */
    FollowState follow(String handle) throws Account.ApiError { return FollowState.from(send("POST", u(handle) + "/follow", null)); }
    FollowState unfollow(String handle) throws Account.ApiError { return FollowState.from(send("DELETE", u(handle) + "/follow", null)); }
    /** The bell for one member I follow. */
    FollowState setFollowNotify(String handle, boolean on) throws Account.ApiError {
        return FollowState.from(send("PATCH", u(handle) + "/follow", obj("notify", on)));
    }
    Page<FollowMember> followers(String handle, String cursor) throws Account.ApiError {
        return Page.from(get(q(u(handle) + "/followers", "cursor", cursor)), FollowMember::from);
    }
    Page<FollowMember> following(String handle, String cursor) throws Account.ApiError {
        return Page.from(get(q(u(handle) + "/following", "cursor", cursor)), FollowMember::from);
    }
    /** Drops a member from my followers (they aren't told). */
    FollowState removeFollower(String userId) throws Account.ApiError {
        return FollowState.from(send("DELETE", "/api/v1/me/followers/" + enc(userId), null));
    }
    /** Posts, listings and shared videos from the members I follow, newest first. */
    Page<FeedItem> followingFeed(String cursor) throws Account.ApiError { return FeedItem.page(get(q("/api/v1/following", "cursor", cursor))); }

    Sent sendMessage(String id, String body, String listingPostId) throws Account.ApiError { return sendMessage(id, body, listingPostId, null); }
    Sent sendMessage(String id, String body, String listingPostId, List<String> mediaIds) throws Account.ApiError {
        return Sent.from(send("POST", cv(id) + "/messages", withMedia(obj("body", body, "listingPostId", listingPostId), mediaIds)));
    }

    Conversation acceptConversation(String id) throws Account.ApiError { return Conversation.from(send("POST", cv(id) + "/accept", null)); }
    void declineConversation(String id) throws Account.ApiError { send("POST", cv(id) + "/decline", null); }
    void leaveConversation(String id) throws Account.ApiError { send("POST", cv(id) + "/leave", null); }

    void deleteMessage(String id) throws Account.ApiError { send("DELETE", "/api/v1/messages/" + enc(id), null); }
    void reportMessage(String id, String reason, String note) throws Account.ApiError {
        send("POST", "/api/v1/messages/" + enc(id) + "/report", obj("reason", reason, "note", note));
    }

    Counts messageCounts() throws Account.ApiError { return Counts.from(get("/api/v1/messages/count")); }

    List<Block> blocks() throws Account.ApiError { return list(get("/api/v1/blocks").optJSONArray("items"), Block::from); }
    void block(String userId, String handle) throws Account.ApiError { send("POST", "/api/v1/blocks", obj("userId", userId, "handle", handle)); }
    void unblock(String userId) throws Account.ApiError { send("DELETE", "/api/v1/blocks/" + enc(userId), null); }

    MessagePrefs messagePrefs() throws Account.ApiError { return MessagePrefs.from(get("/api/v1/me/message-prefs")); }
    /** anyone or groups. */
    MessagePrefs setMessagePrefs(String requestsFrom) throws Account.ApiError {
        return MessagePrefs.from(send("PUT", "/api/v1/me/message-prefs", obj("requestsFrom", requestsFrom)));
    }

    // ---------------------------------------------------------------- group chat

    static String chatPath(String slug, String after, String before, String since) {
        return q(g(slug) + "/chat", "after", after, "before", before, "since", since);
    }
    /** The newest page (all null), older ones (`before`), or the poll (`after` + `since`). Marks the chat read unless `before`. */
    ChatPage chat(String slug, String after, String before, String since) throws Account.ApiError {
        return ChatPage.from(get(chatPath(slug, after, before, since)));
    }
    /** Text and/or pictures or a video (uploaded with post statements); optionally a reply to a message. */
    ChatMessage sendChat(String slug, String body, String replyToId, List<String> mediaIds) throws Account.ApiError {
        return ChatMessage.from(send("POST", g(slug) + "/chat", withMedia(obj("body", body, "replyToId", replyToId), mediaIds)));
    }
    /** The owner or a moderator switches the chat on or off. */
    ChatState setChatEnabled(String slug, boolean on) throws Account.ApiError {
        return ChatState.from(send("PATCH", g(slug) + "/chat", obj("enabled", on)));
    }
    void deleteChat(String id) throws Account.ApiError { send("DELETE", "/api/v1/chat/" + enc(id), null); }
    /** A moderator removes (with an optional reason) or restores a message; returns it as it is now. */
    ChatMessage moderateChat(String id, boolean remove, String reason) throws Account.ApiError {
        return ChatMessage.from(send("POST", "/api/v1/chat/" + enc(id) + "/moderate", obj("remove", remove, "reason", reason)));
    }
    /** Unread chat messages per group id (only groups with any). */
    Map<String, Integer> chatUnread() throws Account.ApiError {
        Map<String, Integer> m = new LinkedHashMap<>();
        JSONArray a = get("/api/v1/chat/unread").optJSONArray("groups");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && str(o, "groupId") != null) m.put(str(o, "groupId"), Math.max(0, o.optInt("unread")));
        }
        return m;
    }

    // ---------------------------------------------------------------- media (phase 3)

    /** context: post, message or cover; people: adults or none. */
    ConsentText consentText(String context, String people) throws Account.ApiError {
        return ConsentText.from(get(q("/api/v1/community/consent", "context", context, "people", people)));
    }

    /** Ticks the statements: once per post or cover, once per conversation (conversationId for messages). */
    Consent giveConsent(String version, String context, String people, String conversationId) throws Account.ApiError {
        return Consent.from(send("POST", "/api/v1/community/consent", Consent.body(version, context, people, conversationId)));
    }

    Upload imageUpload(String consentId) throws Account.ApiError {
        return Upload.from(send("POST", "/api/v1/media/image-upload", obj("consentId", consentId)));
    }

    Upload videoUpload(String consentId, long sizeBytes, double durationSec, String fileName) throws Account.ApiError {
        return Upload.from(send("POST", "/api/v1/media/video-upload",
                obj("consentId", consentId, "sizeBytes", sizeBytes, "durationSec", durationSec, "fileName", fileName)));
    }

    /** The author removes one picture or the video from their own post. */
    void removePostMedia(String postId, String mediaId) throws Account.ApiError { send("DELETE", p(postId) + "/media/" + enc(mediaId), null); }

    interface Progress { void at(long sent, long total); }

    /**
     * Sends a picture to its one-time Cloudflare Images address as multipart field "file" (no
     * authorisation header: the address is the permission).
     */
    static void postImage(String uploadUrl, byte[] jpeg, Progress progress) throws Account.ApiError {
        String boundary = "dgtempo" + Long.toHexString(System.nanoTime());
        byte[] head = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"picture.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        long total = head.length + (long) jpeg.length + tail.length;
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(uploadUrl).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000); c.setReadTimeout(60000);
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", "DGTempo");
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            c.setFixedLengthStreamingMode(total);
            try (java.io.OutputStream o = c.getOutputStream()) {
                o.write(head);
                for (int at = 0; at < jpeg.length; at += 32 * 1024) {
                    int n = Math.min(32 * 1024, jpeg.length - at);
                    o.write(jpeg, at, n);
                    if (progress != null) progress.at(head.length + at + n, total);
                }
                o.write(tail);
            }
            int st = c.getResponseCode();
            if (st >= 400) throw new Account.ApiError(st, "UPSTREAM", "image upload " + st);
        } catch (java.io.IOException e) {
            throw new Account.ApiError(0, "NETWORK", e.getMessage());
        } finally { if (c != null) c.disconnect(); }
    }
}
