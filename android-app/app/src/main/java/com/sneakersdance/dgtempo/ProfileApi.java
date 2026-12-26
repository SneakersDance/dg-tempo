package com.sneakersdance.dgtempo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Profile details, swipe photos and Discover over /api/v1 (website docs/social/discover.md, the
 * contract): the calls, and the DTOs parsed from their JSON. org.json only, no android.*, so the
 * parsing is unit-tested on the JVM (ProfileTest). Every call blocks: run it off the main thread.
 */
final class ProfileApi {
    static final String LIKE = "like", PASS = "pass";
    static final String INTEREST = "interest", PROFESSION = "profession";

    private final Account acct;

    ProfileApi(Account acct) { this.acct = acct; }

    private static String str(JSONObject o, String k) { return GroupsApi.str(o, k); }

    /** A whole number, or null for a JSON null / missing key. */
    static Integer num(JSONObject o, String k) {
        if (o == null || o.isNull(k) || !o.has(k)) return null;
        Object v = o.opt(k);
        return v instanceof Number ? Integer.valueOf(((Number) v).intValue()) : null;
    }

    static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) {
            String s = a.isNull(i) ? null : a.optString(i, null);
            if (s != null && !s.trim().isEmpty()) out.add(s);
        }
        return out;
    }

    // ================================================================ DTOs

    /** ProfileDetails: unset fields are null, the lists empty. */
    static final class Details {
        Integer age, heightCm, weightKg;
        String zodiac, mbti, homeCity, lastActiveAt;
        List<String> interests = new ArrayList<>(), professions = new ArrayList<>();

        static Details from(JSONObject o) {
            Details d = new Details();
            if (o == null) return d;
            d.age = num(o, "age"); d.heightCm = num(o, "heightCm"); d.weightKg = num(o, "weightKg");
            d.zodiac = str(o, "zodiac"); d.mbti = ProfileFacts.mbti(str(o, "mbti"));
            d.homeCity = str(o, "homeCity"); d.lastActiveAt = str(o, "lastActiveAt");
            if (d.homeCity != null && d.homeCity.trim().isEmpty()) d.homeCity = null;
            d.interests = strings(o.optJSONArray("interests")); d.professions = strings(o.optJSONArray("professions"));
            return d;
        }

        /** Nothing to show in the details line. */
        boolean lineEmpty() { return age == null && ProfileFacts.zodiacRes(zodiac) == 0 && heightCm == null && weightKg == null && mbti == null && homeCity == null; }
    }

    /** ProfilePhoto: one swipe photo (or fallback picture), a signed image address. */
    static final class Photo {
        String id, url;
        int width, height;
        static Photo from(JSONObject o) {
            Photo p = new Photo();
            p.id = str(o, "id"); p.url = str(o, "url");
            p.width = Math.max(0, o.optInt("width")); p.height = Math.max(0, o.optInt("height"));
            return p;
        }
        /** Cache key: the media id (addresses are signed and change). */
        String key() { return "pphoto:" + (id != null ? id : url == null ? "" : String.valueOf(url.hashCode())); }
    }

    static List<Photo> photos(JSONArray a) {
        List<Photo> out = new ArrayList<>();
        for (Photo p : GroupsApi.list(a, Photo::from)) if (p.url != null) out.add(p);
        return out;
    }

    /** GET / PATCH /me/profile. */
    static final class Mine {
        GroupsApi.Profile profile;
        String bio;
        Details details = new Details();
        String birthday;
        boolean hideLastActive, discoverHidden;
        List<Photo> photos = new ArrayList<>();
        static Mine from(JSONObject o) {
            Mine m = new Mine();
            JSONObject p = o.optJSONObject("profile");
            m.profile = GroupsApi.Profile.from(p); m.bio = str(p, "bio");
            m.details = Details.from(o.optJSONObject("details"));
            m.birthday = ProfileFacts.parseDate(str(o, "birthday")) == null ? null : str(o, "birthday");
            m.hideLastActive = o.optBoolean("hideLastActive"); m.discoverHidden = o.optBoolean("discoverHidden");
            m.photos = photos(o.optJSONArray("photos"));
            return m;
        }
    }

    /** DiscoverCard: one member in the deck. */
    static final class Card {
        GroupsApi.Profile profile;
        String bio;
        Details details = new Details();
        List<Photo> photos = new ArrayList<>();
        boolean photosAreFallback, followsYou;
        Double distanceKm;
        static Card from(JSONObject o) {
            Card c = new Card();
            JSONObject p = o.optJSONObject("profile");
            c.profile = GroupsApi.Profile.from(p); c.bio = str(p, "bio");
            c.details = Details.from(o.optJSONObject("details"));
            c.photos = photos(o.optJSONArray("photos"));
            c.photosAreFallback = o.optBoolean("photosAreFallback"); c.followsYou = o.optBoolean("followsYou");
            c.distanceKm = o.isNull("distanceKm") || !o.has("distanceKm") ? null : o.optDouble("distanceKm");
            if (c.distanceKm != null && c.distanceKm.isNaN()) c.distanceKm = null;
            return c;
        }
        String id() { return profile == null ? null : profile.id; }
    }

    /** One page of the deck, and the seed to send back with the cursor. */
    static final class Deck {
        List<Card> items = new ArrayList<>();
        String nextCursor, seed;
        static Deck from(JSONObject o) {
            Deck d = new Deck();
            for (Card c : GroupsApi.list(o.optJSONArray("items"), Card::from)) if (c.id() != null) d.items.add(c);
            d.nextCursor = str(o, "nextCursor"); d.seed = str(o, "seed");
            return d;
        }
    }

    /** The cards of `next` whose member isn't in `seen` yet (by user id), in order; adds them to `seen`. */
    static List<Card> fresh(java.util.Set<String> seen, List<Card> next) {
        List<Card> out = new ArrayList<>();
        for (Card c : next) if (seen.add(c.id())) out.add(c);
        return out;
    }

    /** The answer to a swipe: the follow state after a like (null after a pass). */
    static final class Swiped {
        boolean ok;
        GroupsApi.FollowState follow;
        static Swiped from(JSONObject o) {
            Swiped s = new Swiped();
            s.ok = o.optBoolean("ok"); s.follow = GroupsApi.FollowState.from(o.optJSONObject("follow"));
            return s;
        }
    }

    /** What the editor sends: only the fields set here; JSONObject.NULL clears one. */
    static final class Patch {
        final JSONObject body = new JSONObject();
        Patch put(String k, Object v) {
            try { body.put(k, v == null ? JSONObject.NULL : v); } catch (JSONException ignored) {}
            return this;
        }
        Patch text(String k, String v) { return put(k, v == null || v.trim().isEmpty() ? null : v.trim()); }
        Patch list(String k, List<String> v) { return put(k, new JSONArray(v == null ? new ArrayList<String>() : v)); }
    }

    // ================================================================ calls

    private JSONObject get(String path) throws Account.ApiError { return acct.call("GET", path, null).json; }
    private JSONObject send(String method, String path, JSONObject body) throws Account.ApiError {
        return acct.call(method, path, body == null && !"DELETE".equals(method) ? new JSONObject() : body).json;
    }

    static String query(String path, String... kv) {
        StringBuilder b = new StringBuilder(path);
        char sep = '?';
        for (int i = 0; i < kv.length; i += 2) {
            if (kv[i + 1] == null || kv[i + 1].isEmpty()) continue;
            b.append(sep).append(kv[i]).append('=').append(SocialApi.enc(kv[i + 1]));
            sep = '&';
        }
        return b.toString();
    }

    Mine mine() throws Account.ApiError { return Mine.from(get("/api/v1/me/profile")); }

    Mine save(Patch p) throws Account.ApiError { return Mine.from(send("PATCH", "/api/v1/me/profile", p.body)); }

    List<Photo> addPhoto(String mediaId) throws Account.ApiError {
        JSONObject b = new Patch().put("mediaId", mediaId).body;
        return photos(send("POST", "/api/v1/me/profile-photos", b).optJSONArray("photos"));
    }

    List<Photo> deletePhoto(String mediaId) throws Account.ApiError {
        return photos(send("DELETE", "/api/v1/me/profile-photos/" + SocialApi.enc(mediaId), null).optJSONArray("photos"));
    }

    List<Photo> orderPhotos(List<String> ids) throws Account.ApiError {
        JSONObject b = new Patch().put("ids", new JSONArray(ids)).body;
        return photos(send("PUT", "/api/v1/me/profile-photos/order", b).optJSONArray("photos"));
    }

    /** Tags others use most that start with / contain `q`. */
    List<String> tags(String kind, String q) throws Account.ApiError {
        return strings(get(query("/api/v1/profile-tags", "kind", kind, "q", q)).optJSONArray("items"));
    }

    static String deckPath(int ageMin, int ageMax, int maxKm, String seed, String cursor) {
        return query("/api/v1/discover",
                "ageMin", ageMin > 0 ? String.valueOf(ageMin) : null, "ageMax", ageMax > 0 ? String.valueOf(ageMax) : null,
                "maxKm", maxKm > 0 ? String.valueOf(maxKm) : null, "seed", seed, "cursor", cursor);
    }

    Deck deck(int ageMin, int ageMax, int maxKm, String seed, String cursor) throws Account.ApiError {
        return Deck.from(get(deckPath(ageMin, ageMax, maxKm, seed, cursor)));
    }

    Swiped swipe(String userId, String direction) throws Account.ApiError {
        return Swiped.from(send("POST", "/api/v1/discover/swipe", new Patch().put("userId", userId).put("direction", direction).body));
    }

    /** Undoes my last swipe: the member's id. NOT_FOUND when there is nothing to undo. */
    String undo() throws Account.ApiError { return str(send("DELETE", "/api/v1/discover/swipe", null), "userId"); }
}
