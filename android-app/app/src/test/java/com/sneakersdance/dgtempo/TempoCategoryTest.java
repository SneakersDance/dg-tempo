package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

/** Video categories, the upload limits and the feed address (docs/dg-tempo/sharing.md). */
public class TempoCategoryTest {
    @Test public void parsesAndDefaultsToVideo() {
        assertEquals(TempoCategory.CHALK_CAGE, TempoCategory.parse("chalk_cage"));
        assertEquals(TempoCategory.VIDEO, TempoCategory.parse("video"));
        assertEquals(TempoCategory.TRIVIA, TempoCategory.parse("trivia"));
        assertEquals(TempoCategory.VIDEO, TempoCategory.parse("TRIVIA"));
        assertEquals(TempoCategory.VIDEO, TempoCategory.parse(null));
        assertEquals(TempoCategory.VIDEO, TempoCategory.parse(""));
        assertEquals(TempoCategory.VIDEO, TempoCategory.parse("CHALK_CAGE"));
        assertEquals(TempoCategory.VIDEO, TempoCategory.parse("something_new"));
    }

    @Test public void readsTheCategoryOfAVideo() throws Exception {
        assertEquals(TempoCategory.CHALK_CAGE, TempoCategory.of(new JSONObject().put("category", "chalk_cage")));
        assertEquals(TempoCategory.VIDEO, TempoCategory.of(new JSONObject().put("category", "video")));
        assertEquals(TempoCategory.TRIVIA, TempoCategory.of(new JSONObject().put("category", "trivia")));
        assertEquals(TempoCategory.VIDEO, TempoCategory.of(new JSONObject()));                       // old server
        assertEquals(TempoCategory.VIDEO, TempoCategory.of(new JSONObject().put("category", JSONObject.NULL)));
        assertEquals(TempoCategory.VIDEO, TempoCategory.of(null));
    }

    @Test public void limitsMatchTheServer() {
        long min = 60_000, hour = 60 * min, gb = 1024L * 1024 * 1024;
        assertNull(TempoCategory.limitBroken(2 * hour, 5 * gb));                     // long, big videos are fine now
        assertNull(TempoCategory.limitBroken(6 * hour, 30 * gb));                    // exactly at Cloudflare's ceilings
        assertNull(TempoCategory.limitBroken(0, 5 * gb));                            // unknown length: the server decides
        assertEquals("duration", TempoCategory.limitBroken(6 * hour + 1, gb));
        assertEquals("size", TempoCategory.limitBroken(min, 30 * gb + 1));
        assertEquals("duration", TempoCategory.limitBroken(7 * hour, 31 * gb));      // the server checks length first too
    }

    @Test public void labelsSizes() {
        long mb = 1024 * 1024;
        assertEquals("30 GB", TempoCategory.sizeLabel(TempoCategory.MAX_BYTES));
        assertEquals("1 GB", TempoCategory.sizeLabel(1024L * 1024 * 1024));
        assertEquals("1.1 GB", TempoCategory.sizeLabel(1024L * 1024 * 1024 + 1));   // just over never reads as "1 GB"
        assertEquals("1.4 GB", TempoCategory.sizeLabel(1400 * mb));
        assertEquals("350 MB", TempoCategory.sizeLabel(350 * mb));
        assertEquals("1 MB", TempoCategory.sizeLabel(10));
    }

    @Test public void buildsListAddresses() {
        assertEquals("/api/v1/tempo/feed", TempoCategory.listPath("feed", null, null));
        assertEquals("/api/v1/tempo/feed?category=chalk_cage", TempoCategory.listPath("feed", "chalk_cage", null));
        assertEquals("/api/v1/tempo/feed?category=trivia", TempoCategory.listPath("feed", "trivia", null));
        assertEquals("/api/v1/tempo/feed?category=video&cursor=abc", TempoCategory.listPath("feed", "video", "abc"));
        assertEquals("/api/v1/tempo/feed?cursor=a%2Fb%3D%20c", TempoCategory.listPath("feed", null, "a/b= c"));
        assertEquals("/api/v1/tempo/saved?cursor=x", TempoCategory.listPath("saved", "video", "x"));    // only the feed filters
        assertEquals("/api/v1/tempo/mine", TempoCategory.listPath("mine", "chalk_cage", null));
        assertEquals("/api/v1/tempo/feed?category=video", TempoCategory.listPath("feed", "bogus", null));
    }
}
