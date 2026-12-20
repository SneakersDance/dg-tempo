package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;

/**
 * Community phase 3: parsing media from /api/v1 (website src/lib/groups/media.ts, MediaDto; the
 * consent route; ConversationDto's media flags), and the client's "up to 10 pictures or 1 video"
 * check, which mirrors attachProblem in src/lib/groups/media-rules.ts.
 */
public class MediaTest {
    private static JSONObject j(String s) throws Exception { return new JSONObject(s); }

    private static final String IMAGE = "{\"id\":\"m1\",\"kind\":\"image\",\"status\":\"ready\",\"width\":1600,\"height\":1200,"
            + "\"durationSec\":null,\"thumbUrl\":\"https://imagedelivery.net/h/img1/thumb?sig=1\",\"url\":\"https://imagedelivery.net/h/img1/full?sig=1\"}";
    private static final String VIDEO_READY = "{\"id\":\"m2\",\"kind\":\"video\",\"status\":\"ready\",\"width\":1080,\"height\":1920,"
            + "\"durationSec\":42,\"thumbUrl\":\"https://customer.example/t/thumbnails/thumbnail.jpg\",\"url\":\"https://customer.example/t/manifest/video.m3u8\"}";
    private static final String VIDEO_PROCESSING = "{\"id\":\"m3\",\"kind\":\"video\",\"status\":\"processing\",\"width\":null,\"height\":null,"
            + "\"durationSec\":12,\"thumbUrl\":null,\"url\":null}";

    @Test public void imageMedia() throws Exception {
        GroupsApi.Media m = GroupsApi.Media.from(j(IMAGE));
        assertEquals("m1", m.id);
        assertFalse(m.video());
        assertFalse(m.processing());
        assertEquals(1600, m.width);
        assertEquals(1200, m.height);
        assertEquals(0, m.durationSec, 0);
        assertTrue(m.thumbUrl.endsWith("thumb?sig=1"));
        assertTrue(m.url.endsWith("full?sig=1"));
        assertEquals("m1:thumb", m.key("thumb"));
    }

    @Test public void videoStates() throws Exception {
        GroupsApi.Media ready = GroupsApi.Media.from(j(VIDEO_READY));
        assertTrue(ready.video() && ready.playable() && !ready.processing());
        assertEquals(42, ready.durationSec, 0);
        assertTrue(ready.url.endsWith(".m3u8"));

        GroupsApi.Media proc = GroupsApi.Media.from(j(VIDEO_PROCESSING));
        assertTrue(proc.video() && !proc.playable() && proc.processing());
        assertNull(proc.url);
        assertNull(proc.thumbUrl);
        assertEquals(0, proc.width);

        GroupsApi.Media up = GroupsApi.Media.from(j("{\"id\":\"m4\",\"kind\":\"video\",\"status\":\"uploading\"}"));
        assertTrue(up.processing());
        GroupsApi.Media err = GroupsApi.Media.from(j("{\"id\":\"m5\",\"kind\":\"video\",\"status\":\"error\"}"));
        assertTrue(err.failed() && !err.processing() && !err.playable());
    }

    @Test public void postWithMedia() throws Exception {
        GroupsApi.Post p = GroupsApi.Post.from(j("{\"id\":\"p1\",\"kind\":\"post\",\"body\":\"\",\"status\":\"visible\",\"mine\":true,"
                + "\"media\":[" + VIDEO_PROCESSING + "," + IMAGE + "]}"));
        assertEquals("", p.body);
        assertEquals(2, p.media.size());
        assertEquals("m3", p.media.get(0).id);                  // order kept
        assertEquals("m1", p.firstPicture().id);                 // a picture before a video without a still
    }

    @Test public void postWithoutMedia() throws Exception {
        GroupsApi.Post p = GroupsApi.Post.from(j("{\"id\":\"p1\",\"kind\":\"post\",\"body\":\"Hi\"}"));
        assertNotNull(p.media);
        assertTrue(p.media.isEmpty());
        assertNull(p.firstPicture());
    }

    @Test public void messageWithMedia() throws Exception {
        GroupsApi.Message m = GroupsApi.Message.from(j("{\"id\":\"x1\",\"mine\":false,\"body\":\"\",\"status\":\"visible\","
                + "\"media\":[" + VIDEO_READY + "],\"createdAt\":\"2026-12-21T10:00:00.000Z\"}"));
        assertFalse(m.gone());
        assertEquals(1, m.media.size());
        assertTrue(m.media.get(0).playable());
        GroupsApi.Message deleted = GroupsApi.Message.from(j("{\"id\":\"x2\",\"body\":null,\"status\":\"deleted\"}"));
        assertTrue(deleted.gone());
        assertTrue(deleted.media.isEmpty());
    }

    @Test public void conversationMediaFlags() throws Exception {
        GroupsApi.Conversation c = GroupsApi.Conversation.from(j("{\"id\":\"c1\",\"myStatus\":\"accepted\",\"canSend\":true,\"sendState\":\"send\","
                + "\"canSendMedia\":true,\"mediaConsent\":true}"));
        assertTrue(c.canSendMedia);
        assertTrue(c.mediaConsent);
        GroupsApi.Conversation r = GroupsApi.Conversation.from(j("{\"id\":\"c2\",\"myStatus\":\"request\",\"canSend\":true,\"sendState\":\"accept_and_send\"}"));
        assertFalse(r.canSendMedia);                             // an older server, or a request: no media
        assertFalse(r.mediaConsent);
    }

    @Test public void groupCover() throws Exception {
        GroupsApi.Group g = GroupsApi.Group.from(j("{\"id\":\"g1\",\"slug\":\"kicks\",\"name\":\"Kicks\",\"coverUrl\":\"https://imagedelivery.net/h/c1/thumb?exp=1&sig=2\"}"));
        assertEquals("https://imagedelivery.net/h/c1/thumb?exp=1&sig=2", g.coverUrl);
        assertNull(GroupsApi.Group.from(j("{\"id\":\"g2\",\"coverUrl\":null}")).coverUrl);
    }

    @Test public void consentText() throws Exception {
        GroupsApi.ConsentText t = GroupsApi.ConsentText.from(j("{\"version\":\"2026-12-21\",\"context\":\"message\","
                + "\"statements\":[{\"id\":\"ownership\",\"text\":\"I made this media\"},{\"id\":\"distribution\",\"text\":\"to the person I'm messaging\"},"
                + "{\"id\":\"people\",\"text\":\"Everyone is 18 or older\"}],"
                + "\"peopleChoices\":[{\"id\":\"adults\",\"text\":\"Everyone is 18 or older\"},{\"id\":\"none\",\"text\":\"There are no people in it.\"}]}"));
        assertEquals("2026-12-21", t.version);
        assertEquals("message", t.context);
        assertEquals(3, t.statements.size());
        assertEquals("I made this media", t.text("ownership"));
        assertEquals("to the person I'm messaging", t.text("distribution"));
        assertEquals("", t.text("missing"));
        assertEquals(2, t.peopleChoices.size());
        assertEquals("There are no people in it.", t.peopleText("none"));
    }

    @Test public void consentResponseAndBody() throws Exception {
        GroupsApi.Consent c = GroupsApi.Consent.from(j("{\"consentId\":\"11111111-1111-1111-1111-111111111111\",\"version\":\"2026-12-21\","
                + "\"statements\":[{\"id\":\"ownership\",\"text\":\"A\"},{\"id\":\"distribution\",\"text\":\"B\"},{\"id\":\"people\",\"text\":\"C\"}]}"));
        assertEquals("11111111-1111-1111-1111-111111111111", c.consentId);
        assertEquals(Arrays.asList("A", "B", "C"), c.statements);

        JSONObject post = GroupsApi.Consent.body("2026-12-21", "post", "none", null);
        assertEquals("post", post.getString("context"));
        assertTrue(post.getBoolean("ownership") && post.getBoolean("distribution"));
        assertEquals("none", post.getString("people"));
        assertFalse(post.has("conversationId"));
        JSONObject msg = GroupsApi.Consent.body("2026-12-21", "message", "adults", "c1");
        assertEquals("c1", msg.getString("conversationId"));
    }

    @Test public void uploadResponse() throws Exception {
        GroupsApi.Upload u = GroupsApi.Upload.from(j("{\"mediaId\":\"m9\",\"uploadUrl\":\"https://upload.imagedelivery.net/x\"}"));
        assertEquals("m9", u.mediaId);
        assertEquals("https://upload.imagedelivery.net/x", u.uploadUrl);
    }

    @Test public void mediaIdsInBody() throws Exception {
        JSONObject none = GroupsApi.withMedia(new JSONObject().put("body", "x"), null);
        assertFalse(none.has("mediaIds"));
        assertFalse(GroupsApi.withMedia(new JSONObject(), Arrays.asList()).has("mediaIds"));
        JSONObject two = GroupsApi.withMedia(new JSONObject().put("body", ""), Arrays.asList("b", "a"));
        assertEquals("b", two.getJSONArray("mediaIds").getString(0));     // order kept
        assertEquals("a", two.getJSONArray("mediaIds").getString(1));
    }

    @Test public void tenPicturesOrOneVideo() {
        assertNull(GroupsApi.mediaProblem(0, 0));
        assertNull(GroupsApi.mediaProblem(1, 0));
        assertNull(GroupsApi.mediaProblem(10, 0));
        assertNull(GroupsApi.mediaProblem(0, 1));
        assertEquals("too_many_images", GroupsApi.mediaProblem(11, 0));
        assertEquals("too_many_videos", GroupsApi.mediaProblem(0, 2));
        assertEquals("mixed", GroupsApi.mediaProblem(1, 1));
        assertEquals("mixed", GroupsApi.mediaProblem(10, 1));

        assertEquals(10, GroupsApi.picturesLeft(0, 0));
        assertEquals(3, GroupsApi.picturesLeft(7, 0));
        assertEquals(0, GroupsApi.picturesLeft(10, 0));
        assertEquals(0, GroupsApi.picturesLeft(0, 1));                   // a video: no pictures next to it
        assertTrue(GroupsApi.videoFits(0, 0));
        assertFalse(GroupsApi.videoFits(1, 0));
        assertFalse(GroupsApi.videoFits(0, 1));
    }

    @Test public void videoLimits() {
        assertNull(GroupsApi.videoTooBig(50_000_000, 120));
        assertNull(GroupsApi.videoTooBig(1024L * 1024 * 1024, 600));
        assertEquals("size", GroupsApi.videoTooBig(1024L * 1024 * 1024 + 1, 60));
        assertEquals("size", GroupsApi.videoTooBig(0, 60));
        assertEquals("duration", GroupsApi.videoTooBig(1000, 600.5));
        assertEquals("duration", GroupsApi.videoTooBig(1000, 0));
    }

    @Test public void downscaleTo2048() {
        assertArrayEquals(new int[]{2048, 1536}, GroupsApi.scaledSize(4000, 3000, 2048));
        assertArrayEquals(new int[]{1152, 2048}, GroupsApi.scaledSize(2160, 3840, 2048));
        assertArrayEquals(new int[]{800, 600}, GroupsApi.scaledSize(800, 600, 2048));      // never enlarged
        assertArrayEquals(new int[]{2048, 1}, GroupsApi.scaledSize(100000, 10, 2048));     // at least 1 px
    }
}
