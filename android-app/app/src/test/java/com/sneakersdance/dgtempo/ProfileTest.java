package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Profile details, swipe photos and Discover (website docs/social/discover.md): DTOs from the doc's JSON, and the pure rules. */
public class ProfileTest {
    private static final String DETAILS = "{\"age\":29,\"zodiac\":\"leo\",\"heightCm\":180,\"weightKg\":75,\"mbti\":\"ENTJ\","
            + "\"interests\":[\"climbing\",\"jazz\"],\"professions\":[\"designer\"],\"homeCity\":\"Hong Kong\","
            + "\"lastActiveAt\":\"2026-12-27T10:00:00.000Z\"}";
    private static final String PHOTO = "{\"id\":\"m1\",\"url\":\"https://img/x1\",\"width\":1080,\"height\":1920}";
    private static final String PROFILE = "{\"id\":\"u1\",\"handle\":\"ann\",\"name\":\"Ann\",\"avatarUrl\":null,\"bio\":\"hi\"}";

    // ---------------------------------------------------------------- DTOs

    @Test public void details() throws Exception {
        ProfileApi.Details d = ProfileApi.Details.from(new JSONObject(DETAILS));
        assertEquals(Integer.valueOf(29), d.age);
        assertEquals("leo", d.zodiac);
        assertEquals(Integer.valueOf(180), d.heightCm);
        assertEquals(Integer.valueOf(75), d.weightKg);
        assertEquals("ENTJ", d.mbti);
        assertEquals(Arrays.asList("climbing", "jazz"), d.interests);
        assertEquals(Arrays.asList("designer"), d.professions);
        assertEquals("Hong Kong", d.homeCity);
        assertEquals("2026-12-27T10:00:00.000Z", d.lastActiveAt);
        assertFalse(d.lineEmpty());
    }

    @Test public void detailsUnset() throws Exception {
        ProfileApi.Details d = ProfileApi.Details.from(new JSONObject("{\"age\":null,\"zodiac\":null,\"heightCm\":null,\"weightKg\":null,"
                + "\"mbti\":null,\"interests\":[],\"professions\":[],\"homeCity\":null,\"lastActiveAt\":null}"));
        assertNull(d.age); assertNull(d.zodiac); assertNull(d.heightCm); assertNull(d.weightKg); assertNull(d.mbti);
        assertNull(d.homeCity); assertNull(d.lastActiveAt);
        assertTrue(d.interests.isEmpty()); assertTrue(d.professions.isEmpty());
        assertTrue(d.lineEmpty());
        ProfileApi.Details none = ProfileApi.Details.from(null);
        assertTrue("an older server without details", none.lineEmpty());
        assertTrue(none.interests.isEmpty());
        assertNull("not one of the 16 types", ProfileApi.Details.from(new JSONObject("{\"mbti\":\"ABCD\"}")).mbti);
        assertEquals("upper case", "INFP", ProfileApi.Details.from(new JSONObject("{\"mbti\":\"infp\"}")).mbti);
    }

    @Test public void photo() throws Exception {
        ProfileApi.Photo p = ProfileApi.Photo.from(new JSONObject(PHOTO));
        assertEquals("m1", p.id); assertEquals("https://img/x1", p.url);
        assertEquals(1080, p.width); assertEquals(1920, p.height);
        assertEquals("pphoto:m1", p.key());
        assertEquals("no url: dropped", 1, ProfileApi.photos(new org.json.JSONArray("[" + PHOTO + ",{\"id\":\"m2\",\"url\":null}]")).size());
    }

    @Test public void memberProfileGainsDetailsAndPhotos() throws Exception {
        GroupsApi.MemberProfile m = GroupsApi.MemberProfile.from(new JSONObject("{\"profile\":" + PROFILE + ",\"blocked\":false,"
                + "\"details\":" + DETAILS + ",\"photos\":[" + PHOTO + "]}"));
        assertEquals("ann", m.profile.handle);
        assertEquals(Integer.valueOf(29), m.details.age);
        assertEquals(1, m.photos.size());
        GroupsApi.MemberProfile old = GroupsApi.MemberProfile.from(new JSONObject("{\"profile\":" + PROFILE + "}"));
        assertTrue(old.photos.isEmpty());
        assertNull(old.details.age);
    }

    @Test public void mine() throws Exception {
        ProfileApi.Mine m = ProfileApi.Mine.from(new JSONObject("{\"profile\":" + PROFILE + ",\"details\":" + DETAILS
                + ",\"birthday\":\"1997-08-01\",\"hideLastActive\":true,\"discoverHidden\":false,\"photos\":[" + PHOTO + "]}"));
        assertEquals("Ann", m.profile.name);
        assertEquals("hi", m.bio);
        assertEquals("1997-08-01", m.birthday);
        assertTrue(m.hideLastActive); assertFalse(m.discoverHidden);
        assertEquals(1, m.photos.size());
        assertNull(ProfileApi.Mine.from(new JSONObject("{\"birthday\":null}")).birthday);
        assertNull("not a date", ProfileApi.Mine.from(new JSONObject("{\"birthday\":\"1997-02-30\"}")).birthday);
    }

    @Test public void deckAndCards() throws Exception {
        String card = "{\"profile\":" + PROFILE + ",\"details\":" + DETAILS + ",\"photos\":[" + PHOTO + "],"
                + "\"photosAreFallback\":true,\"distanceKm\":3,\"followsYou\":true}";
        String far = "{\"profile\":{\"id\":\"u2\",\"handle\":\"bob\",\"name\":\"Bob\"},\"details\":{},\"photos\":[],"
                + "\"photosAreFallback\":false,\"distanceKm\":null,\"followsYou\":false}";
        ProfileApi.Deck d = ProfileApi.Deck.from(new JSONObject("{\"items\":[" + card + "," + far + ",{\"profile\":null}],"
                + "\"nextCursor\":\"c2\",\"seed\":\"s1\"}"));
        assertEquals("a card without a member is dropped", 2, d.items.size());
        assertEquals("c2", d.nextCursor); assertEquals("s1", d.seed);
        ProfileApi.Card c = d.items.get(0);
        assertEquals("u1", c.id());
        assertTrue(c.photosAreFallback); assertTrue(c.followsYou);
        assertEquals(3.0, c.distanceKm, 0.001);
        assertEquals(Integer.valueOf(29), c.details.age);
        assertNull(d.items.get(1).distanceKm);
        ProfileApi.Deck last = ProfileApi.Deck.from(new JSONObject("{\"items\":[],\"nextCursor\":null,\"seed\":\"s1\"}"));
        assertNull(last.nextCursor);
        assertTrue(last.items.isEmpty());
    }

    @Test public void freshCardsOnly() throws Exception {
        ProfileApi.Card a = ProfileApi.Card.from(new JSONObject("{\"profile\":{\"id\":\"u1\"}}"));
        ProfileApi.Card b = ProfileApi.Card.from(new JSONObject("{\"profile\":{\"id\":\"u2\"}}"));
        Set<String> seen = new HashSet<>();
        assertEquals(2, ProfileApi.fresh(seen, Arrays.asList(a, b)).size());
        assertEquals("a page that repeats someone", 0, ProfileApi.fresh(seen, Arrays.asList(b)).size());
    }

    @Test public void swiped() throws Exception {
        ProfileApi.Swiped s = ProfileApi.Swiped.from(new JSONObject("{\"ok\":true,\"follow\":{\"isFollowing\":true,\"notify\":true,"
                + "\"followsYou\":false,\"followerCount\":4,\"followingCount\":2}}"));
        assertTrue(s.ok);
        assertTrue(s.follow.isFollowing);
        assertNull(ProfileApi.Swiped.from(new JSONObject("{\"ok\":true,\"follow\":null}")).follow);
    }

    @Test public void deckPath() {
        assertEquals("/api/v1/discover", ProfileApi.deckPath(0, 0, 0, null, null));
        assertEquals("/api/v1/discover?ageMin=21&ageMax=35&maxKm=25&seed=s1&cursor=c%202",
                ProfileApi.deckPath(21, 35, 25, "s1", "c 2"));
    }

    @Test public void patchClearsWithNull() throws Exception {
        ProfileApi.Patch p = new ProfileApi.Patch().put("birthday", null).put("heightCm", 180).text("homeCity", "  ")
                .list("interests", Arrays.asList("jazz"));
        assertTrue(p.body.isNull("birthday"));
        assertEquals(180, p.body.getInt("heightCm"));
        assertTrue("blank text clears", p.body.isNull("homeCity"));
        assertEquals("jazz", p.body.getJSONArray("interests").getString(0));
        assertFalse(p.body.has("mbti"));
    }

    // ---------------------------------------------------------------- zodiac, age, MBTI

    @Test public void zodiac() {
        assertEquals(R.string.pf_z_leo, ProfileFacts.zodiacRes("leo"));
        assertEquals(R.string.pf_z_pisces, ProfileFacts.zodiacRes("Pisces"));
        assertEquals(0, ProfileFacts.zodiacRes("ophiuchus"));
        assertEquals(0, ProfileFacts.zodiacRes(null));
        assertEquals("♌", ProfileFacts.zodiacSymbol("leo"));
        assertEquals("leo", ProfileFacts.zodiacOf(8, 1));
        assertEquals("capricorn", ProfileFacts.zodiacOf(1, 1));
        assertEquals("capricorn", ProfileFacts.zodiacOf(12, 25));
        assertEquals("aquarius", ProfileFacts.zodiacOf(1, 20));
        assertEquals("pisces", ProfileFacts.zodiacOf(3, 20));
        assertEquals("aries", ProfileFacts.zodiacOf(3, 21));
        assertEquals("sagittarius", ProfileFacts.zodiacOf(12, 21));
        for (String k : ProfileFacts.ZODIAC) assertNotEquals(k, 0, ProfileFacts.zodiacRes(k));
    }

    @Test public void ageAndBirthday() {
        assertEquals(29, ProfileFacts.age(1997, 8, 1, 2026, 12, 27));
        assertEquals(28, ProfileFacts.age(1997, 12, 28, 2026, 12, 27));
        assertEquals(29, ProfileFacts.age(1997, 12, 27, 2026, 12, 27));
        assertNull(ProfileFacts.birthdayProblem("2008-12-27", 2026, 12, 27));
        assertEquals("under_18", ProfileFacts.birthdayProblem("2008-12-28", 2026, 12, 27));
        assertEquals("invalid", ProfileFacts.birthdayProblem("1900-01-01", 2026, 12, 27));
        assertEquals("invalid", ProfileFacts.birthdayProblem("1999-02-29", 2026, 12, 27));
        assertNull(ProfileFacts.birthdayProblem("2000-02-29", 2026, 12, 27));
        assertEquals("1997-08-01", ProfileFacts.isoDate(1997, 8, 1));
        assertNull(ProfileFacts.parseDate("97-8-1"));
    }

    @Test public void mbti() {
        assertEquals(16, ProfileFacts.MBTI.length);
        assertEquals(16, new HashSet<>(Arrays.asList(ProfileFacts.MBTI)).size());
        assertEquals("ENTJ", ProfileFacts.mbti(" entj "));
        assertNull(ProfileFacts.mbti("XXXX"));
    }

    // ---------------------------------------------------------------- units

    @Test public void units() {
        assertTrue(ProfileFacts.imperial("en", "US"));
        assertTrue(ProfileFacts.imperial("en-US", "GB"));
        assertFalse(ProfileFacts.imperial("en", "GB"));
        assertFalse(ProfileFacts.imperial("es", "US"));
        assertFalse(ProfileFacts.imperial("zh-TW", "TW"));
        assertArrayEquals(new int[]{5, 11}, ProfileFacts.cmToFtIn(180));
        assertArrayEquals(new int[]{6, 0}, ProfileFacts.cmToFtIn(183));
        assertEquals(180, ProfileFacts.ftInToCm(5, 11));
        assertEquals(165, ProfileFacts.kgToLb(75));
        assertEquals(75, ProfileFacts.lbToKg(165));
        for (int cm = ProfileFacts.HEIGHT_MIN; cm <= ProfileFacts.HEIGHT_MAX; cm++) {     // ft-in rounds to the inch: within 1.3 cm
            int[] fi = ProfileFacts.cmToFtIn(cm);
            assertTrue(cm + " cm", Math.abs(ProfileFacts.ftInToCm(fi[0], fi[1]) - cm) <= 1);
        }
        for (int kg = ProfileFacts.WEIGHT_MIN; kg <= ProfileFacts.WEIGHT_MAX; kg++) assertEquals(kg + " kg", kg, ProfileFacts.lbToKg(ProfileFacts.kgToLb(kg)));
        assertTrue(ProfileFacts.heightOk(100)); assertFalse(ProfileFacts.heightOk(251));
        assertTrue(ProfileFacts.weightOk(300)); assertFalse(ProfileFacts.weightOk(29));
        assertEquals(-1, ProfileFacts.number(""));
        assertEquals(-1, ProfileFacts.number("1.8"));
        assertEquals(180, ProfileFacts.number(" 180 "));
        assertEquals("<1", ProfileFacts.km(0.4));
        assertEquals("3", ProfileFacts.km(3.0));
        assertNull(ProfileFacts.km(null));
    }

    // ---------------------------------------------------------------- tags

    @Test public void tags() {
        List<String> t = new ArrayList<>();
        assertEquals("ok", ProfileFacts.addTag(t, "  rock   climbing ", 3, 24));
        assertEquals("rock climbing", t.get(0));
        assertEquals("dup", ProfileFacts.addTag(t, "Rock Climbing", 3, 24));
        assertEquals("ok", ProfileFacts.addTag(t, "#jazz", 3, 24));
        assertEquals("jazz", t.get(1));
        assertEquals("long", ProfileFacts.addTag(t, "abcdefghijklmnopqrstuvwxy", 3, 24));
        assertEquals("long", ProfileFacts.addTag(t, "   ", 3, 24));
        assertEquals("ok", ProfileFacts.addTag(t, "攀岩", 3, 24));
        assertEquals("full", ProfileFacts.addTag(t, "more", 3, 24));
        assertEquals(3, t.size());
        assertEquals(Arrays.asList("hiking"), ProfileFacts.freshSuggestions(Arrays.asList("JAZZ", "hiking", "Hiking", ""), t));
    }

    // ---------------------------------------------------------------- photos

    @Test public void crop() {
        assertArrayEquals("landscape: centred, full height", new int[]{1458, 0, 1125, 2000}, ProfileFacts.cropRect(4041, 2000, 0.5f, 0.5f));
        assertArrayEquals("landscape: far left", new int[]{0, 0, 1125, 2000}, ProfileFacts.cropRect(4041, 2000, 0f, 0.5f));
        assertArrayEquals("square: full width", new int[]{0, 0, 900, 1600}, ProfileFacts.cropRect(900, 2000, 0.5f, 0f));
        assertArrayEquals("already 9:16", new int[]{0, 0, 1080, 1920}, ProfileFacts.cropRect(1080, 1920, 0.5f, 0.5f));
        int[] r = ProfileFacts.cropRect(1000, 1000, 2f, -1f);       // out of range positions are clamped
        assertEquals(1000 - 563, r[0]);
        assertTrue(r[0] + r[2] <= 1000);
    }

    @Test public void reorder() {
        List<String> ids = Arrays.asList("a", "b", "c");
        assertEquals(Arrays.asList("b", "a", "c"), ProfileFacts.moved(ids, 1, -1));
        assertEquals(Arrays.asList("a", "c", "b"), ProfileFacts.moved(ids, 1, 1));
        assertEquals("can't move the first left", ids, ProfileFacts.moved(ids, 0, -1));
        assertEquals(ids, ProfileFacts.moved(ids, 2, 1));
    }

    // ---------------------------------------------------------------- swiping

    @Test public void swipeDecision() {
        float w = 1000, fling = 1500;
        assertEquals(ProfileFacts.LIKE, ProfileFacts.decide(330, 0, w, fling));
        assertEquals(ProfileFacts.PASS, ProfileFacts.decide(-330, 0, w, fling));
        assertEquals("short and slow: back", ProfileFacts.NONE, ProfileFacts.decide(200, 300, w, fling));
        assertEquals("a quick flick", ProfileFacts.LIKE, ProfileFacts.decide(120, 2000, w, fling));
        assertEquals("flick against the drag", ProfileFacts.NONE, ProfileFacts.decide(120, -2000, w, fling));
        assertEquals("a flick needs some travel", ProfileFacts.NONE, ProfileFacts.decide(20, -3000, w, fling));
        assertEquals(ProfileFacts.NONE, ProfileFacts.decide(500, 0, 0, fling));
        assertEquals(15f, ProfileFacts.tilt(5000, w), 0.001);
        assertEquals(-7.5f, ProfileFacts.tilt(-500, w), 0.001);
        assertEquals(1f, ProfileFacts.stamp(400, w), 0.001);
        assertEquals(0.5f, ProfileFacts.stamp(-160, w), 0.001);
    }

    @Test public void photoSteps() {
        assertEquals(1, ProfileFacts.step(800, 1000, 0, 3));
        assertEquals(2, ProfileFacts.step(800, 1000, 2, 3));
        assertEquals(0, ProfileFacts.step(100, 1000, 0, 3));
        assertEquals(1, ProfileFacts.step(100, 1000, 2, 3));
        assertEquals(0, ProfileFacts.step(900, 1000, 0, 0));
    }
}
