package com.sneakersdance.dgtempo;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * The pure part of Search (GET /api/v1/search, website src/lib/search/rules.ts): cleaning the
 * query, the minimum length, the request's address, when to offer "See all", and the guard that
 * drops answers to an older query. No android.*, so it is unit-tested on the JVM.
 */
final class SearchQuery {
    static final String ALL = "all", MEMBERS = "members", GROUPS = "groups", POSTS = "posts", LISTINGS = "listings";
    /** In the order the chips and the sections are shown. */
    static final String[] TYPES = {ALL, MEMBERS, GROUPS, POSTS, LISTINGS};
    /** The server's SEARCH_LIMITS: minChars, maxChars, and results per section on "all". */
    static final int MIN_CHARS = 2, MAX_CHARS = 60, PREVIEW = 5;
    /** Typing pauses this long before a search starts. */
    static final long DEBOUNCE_MS = 400;

    private SearchQuery() {}

    /** The query as sent: trimmed, at most MAX_CHARS characters (code points), never null. */
    static String clean(String raw) {
        if (raw == null) return "";
        String q = raw.trim();
        if (q.codePointCount(0, q.length()) > MAX_CHARS) q = q.substring(0, q.offsetByCodePoints(0, MAX_CHARS)).trim();
        return q;
    }

    /** At least MIN_CHARS characters after trimming (an emoji counts as one). */
    static boolean searchable(String raw) {
        String q = clean(raw);
        return q.codePointCount(0, q.length()) >= MIN_CHARS;
    }

    /** A known type, else "all" (like the server's searchType). */
    static String type(String raw) {
        for (String t : TYPES) if (t.equals(raw)) return t;
        return ALL;
    }

    /** Only a single type pages; "all" never sends a cursor. */
    static String path(String rawQuery, String type, String cursor) {
        String t = type(type);
        StringBuilder b = new StringBuilder("/api/v1/search?q=").append(enc(clean(rawQuery))).append("&type=").append(t);
        if (!ALL.equals(t) && cursor != null && !cursor.isEmpty()) b.append("&cursor=").append(enc(cursor));
        return b.toString();
    }

    /** The chips for these sections, All first; every type before the first answer (null). */
    static java.util.List<String> shown(GroupsApi.SearchResult r) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String t : TYPES) if (r == null || r.on(t)) out.add(t);
        return out;
    }

    /** On "all", a section that came back full may have more: offer "See all". */
    static boolean seeAll(int shown) { return shown >= PREVIEW; }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (UnsupportedEncodingException e) { return s; }
    }

    /**
     * Drops stale answers: every new search (query or type changed) takes a new ticket, and an
     * answer is only shown while its ticket is the latest. "Load more" uses the current ticket, so
     * a page that comes back after the query changed is dropped too.
     */
    static final class Guard {
        private int latest = 0;
        private String query = null, type = null;

        /** A new search: answers for every earlier ticket are stale from now on. */
        int start(String rawQuery, String t) { query = clean(rawQuery); type = type(t); return ++latest; }

        /** The ticket of the search on show, for its next pages. */
        int current() { return latest; }

        boolean fresh(int ticket) { return ticket == latest; }

        /** Whether this query and type are the ones already searched (typing a trailing space, say). */
        boolean same(String rawQuery, String t) { return query != null && query.equals(clean(rawQuery)) && type(t).equals(type); }
    }
}
