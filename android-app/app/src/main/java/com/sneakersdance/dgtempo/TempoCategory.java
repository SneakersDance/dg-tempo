package com.sneakersdance.dgtempo;

import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * The kinds of shared video (docs/dg-tempo/sharing.md): recordings made in Chalk Cage mode
 * ("chalk_cage"), recordings of Multiple Choice Trivia ("trivia") and any other video from the phone ("video"). Also the server's upload limits
 * (src/lib/tempo/rules.ts on the website) and the feed address. Pure logic, tested in TempoCategoryTest.
 */
final class TempoCategory {
    private TempoCategory() {}

    static final String CHALK_CAGE = "chalk_cage", TRIVIA = "trivia", VIDEO = "video";

    /**
     * LIMITS on the website: no count limits (2026-12-26), only Cloudflare Stream's ceilings of 6 hours
     * and 30 GiB per video. The server checks too; this only warns first.
     */
    static final long MAX_DURATION_MS = 6 * 3600 * 1000L;
    static final long MAX_BYTES = 30L * 1024 * 1024 * 1024;

    /** "chalk_cage", "trivia" or "video"; anything else (missing, unknown, old server) counts as "video". */
    static String parse(String s) { return CHALK_CAGE.equals(s) ? CHALK_CAGE : TRIVIA.equals(s) ? TRIVIA : VIDEO; }

    /** The category of a video from the API. */
    static String of(JSONObject v) {
        return v == null || v.isNull("category") ? VIDEO : parse(v.optString("category", VIDEO));
    }

    /** "duration", "size" or null when the video fits. Duration 0 (unknown) is left to the server. */
    static String limitBroken(long durationMs, long sizeBytes) {
        if (durationMs > MAX_DURATION_MS) return "duration";
        if (sizeBytes > MAX_BYTES) return "size";
        return null;
    }

    /** A size in the units the limit is set in (binary), rounded up: "1 GB", "1.4 GB", "350 MB". */
    static String sizeLabel(long bytes) {
        double gb = bytes / (1024.0 * 1024 * 1024);
        if (gb >= 1) {
            String s = String.format(java.util.Locale.ROOT, "%.1f", Math.ceil(gb * 10 - 1e-9) / 10);
            return (s.endsWith(".0") ? s.substring(0, s.length() - 2) : s) + " GB";
        }
        return Math.max(1, Math.round(bytes / (1024.0 * 1024))) + " MB";
    }

    /**
     * The address of one page of a list: "feed", "saved" or "mine". The category filter (null: all)
     * only applies to the feed, the one list the server filters.
     */
    static String listPath(String list, String category, String cursor) {
        StringBuilder q = new StringBuilder("/api/v1/tempo/").append(list);
        char sep = '?';
        if (category != null && "feed".equals(list)) { q.append(sep).append("category=").append(parse(category)); sep = '&'; }
        if (cursor != null) q.append(sep).append("cursor=").append(encode(cursor));
        return q.toString();
    }

    private static String encode(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
        catch (UnsupportedEncodingException e) { throw new IllegalStateException(e); }
    }
}
