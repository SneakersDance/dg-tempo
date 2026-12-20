package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.util.Arrays;

import org.json.JSONObject;
import org.junit.Test;

/** Search (GET /api/v1/search, website src/lib/search): the query rules, the address, the stale-answer guard, parsing. */
public class SearchTest {
    @Test public void cleanAndMinimumLength() {
        assertEquals("", SearchQuery.clean(null));
        assertEquals("air max", SearchQuery.clean("  air max \n"));
        assertFalse(SearchQuery.searchable(null));
        assertFalse(SearchQuery.searchable(""));
        assertFalse(SearchQuery.searchable("   a  "));
        assertTrue(SearchQuery.searchable(" ab "));
        assertTrue(SearchQuery.searchable("a b"));
        // Characters, not UTF-16 units: one emoji is one character.
        assertFalse(SearchQuery.searchable("\uD83D\uDC5F"));
        assertTrue(SearchQuery.searchable("\uD83D\uDC5F\uD83D\uDC5F"));
        assertTrue(SearchQuery.searchable("靴子"));
        // At most 60 characters are sent, and never half an emoji.
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 70; i++) b.append("\uD83D\uDC5F");
        String c = SearchQuery.clean(b.toString());
        assertEquals(60, c.codePointCount(0, c.length()));
        assertEquals(120, c.length());
    }

    @Test public void types() {
        assertEquals("all", SearchQuery.type(null));
        assertEquals("all", SearchQuery.type("people"));
        for (String t : SearchQuery.TYPES) assertEquals(t, SearchQuery.type(t));
    }

    @Test public void path() {
        assertEquals("/api/v1/search?q=air%20max&type=all", SearchQuery.path("  air max ", "all", null));
        assertEquals("/api/v1/search?q=air&type=all", SearchQuery.path("air", "all", "20"));            // all never pages
        assertEquals("/api/v1/search?q=%40ann&type=members", SearchQuery.path("@ann", "members", null));
        assertEquals("/api/v1/search?q=kicks&type=listings&cursor=20", SearchQuery.path("kicks", "listings", "20"));
        assertEquals("/api/v1/search?q=a%26b%3Dc&type=posts", SearchQuery.path("a&b=c", "posts", ""));
        assertEquals("/api/v1/search?q=%E9%9D%B4&type=all", SearchQuery.path("靴", "bogus", null));
    }

    @Test public void seeAllOnlyWhenTheSectionCameBackFull() {
        assertFalse(SearchQuery.seeAll(0));
        assertFalse(SearchQuery.seeAll(4));
        assertTrue(SearchQuery.seeAll(5));
    }

    @Test public void guardDropsOlderAnswers() {
        SearchQuery.Guard g = new SearchQuery.Guard();
        assertFalse(g.same("", "all"));
        int first = g.start("air", "all");
        assertTrue(g.fresh(first));
        assertTrue(g.same(" air ", "all"));         // a trailing space is no new search
        assertFalse(g.same("air", "posts"));
        int second = g.start("air max", "all");
        assertFalse(g.fresh(first));                // "air" answering late must not replace "air max"
        assertTrue(g.fresh(second));
        assertEquals(second, g.current());          // Load more for "air max" keeps its ticket
        int third = g.start("air max", "posts");
        assertFalse(g.fresh(second));               // a page of the old type is dropped too
        assertTrue(g.fresh(third));
    }

    private static final String ANSWER = "{\"q\":\"ann\","
            + "\"members\":[{\"id\":\"u2\",\"handle\":\"ann\",\"name\":\"Ann\",\"avatarUrl\":null,\"bio\":\"Sneakers\",\"joinedAt\":\"2026-03-01T00:00:00.000Z\","
            + "\"trust\":{\"memberSince\":\"2026-03-01T00:00:00.000Z\",\"handovers\":2,\"groups\":3,\"warning\":false,\"newAccount\":true}},"
            + "{\"id\":\"u3\",\"handle\":null,\"name\":\"Anna\",\"avatarUrl\":null,\"bio\":null,\"joinedAt\":\"2026-03-01T00:00:00.000Z\",\"trust\":null}],"
            + "\"groups\":[{\"id\":\"g1\",\"slug\":\"anns\",\"name\":\"Ann's kicks\",\"description\":\"\",\"type\":\"open\",\"members\":4,\"me\":{\"canRead\":true}}],"
            + "\"posts\":[{\"id\":\"p1\",\"group\":{\"id\":\"g1\",\"slug\":\"anns\",\"name\":\"Ann's kicks\"},\"kind\":\"post\",\"body\":\"hi ann\",\"listing\":null}],"
            + "\"listings\":[{\"id\":\"p2\",\"kind\":\"listing\",\"body\":\"\",\"listing\":{\"type\":\"giveaway\",\"category\":\"toys\",\"title\":\"Ann bear\",\"status\":\"open\"}}],"
            + "\"nextCursor\":null,\"sections\":{\"members\":true,\"groups\":false,\"posts\":true,\"listings\":true}}";

    @Test public void parsesTheAnswer() throws Exception {
        GroupsApi.SearchResult r = GroupsApi.SearchResult.from(new JSONObject(ANSWER));
        assertEquals("ann", r.q);
        assertNull(r.nextCursor);
        assertEquals(2, r.members.size());
        GroupsApi.SearchResult.MemberHit m = r.members.get(0);
        assertEquals("u2", m.profile.id);
        assertEquals("Ann · @ann", m.profile.label());
        assertEquals("Sneakers", m.bio);
        assertEquals(2, m.trust.handovers);
        assertTrue(m.trust.newAccount);
        assertNull(r.members.get(1).profile.handle);
        assertNull(r.members.get(1).trust);
        assertNull(r.members.get(1).bio);
        assertEquals("anns", r.groups.get(0).slug);
        assertEquals("anns", r.posts.get(0).groupSlug);
        assertFalse(r.posts.get(0).isListing());
        assertTrue(r.listings.get(0).isListing());
        assertEquals("Ann bear", r.listings.get(0).listing.title);
        assertEquals(5, r.count("all"));
        assertEquals(2, r.count("members"));
        assertFalse(r.empty());

        assertTrue(r.on("all") && r.on("members") && r.on("posts") && r.on("listings"));
        assertFalse(r.on("groups"));
        assertEquals(Arrays.asList("all", "members", "posts", "listings"), SearchQuery.shown(r));
        assertEquals(Arrays.asList(SearchQuery.TYPES), SearchQuery.shown(null));
    }

    @Test public void pagedAnswerAndMembersOnly() throws Exception {
        GroupsApi.SearchResult r = GroupsApi.SearchResult.from(new JSONObject("{\"q\":\"ann\",\"members\":[],\"groups\":[],\"posts\":[],"
                + "\"listings\":[],\"nextCursor\":\"20\",\"sections\":{\"members\":true,\"groups\":false,\"posts\":false,\"listings\":false}}"));
        assertEquals("20", r.nextCursor);
        assertTrue(r.empty());
        assertEquals(Arrays.asList("all", "members"), SearchQuery.shown(r));
        // An older answer without `sections`: every section shows.
        GroupsApi.SearchResult old = GroupsApi.SearchResult.from(new JSONObject("{\"q\":\"x\"}"));
        assertEquals(Arrays.asList(SearchQuery.TYPES), SearchQuery.shown(old));
        assertTrue(old.empty());
    }
}
