package com.sneakersdance.dgtempo;

/**
 * When the share form's Upload button may be pressed, and what the form says about the video
 * meanwhile. The form opens at once; the video's length and size, the account (me) and the consent
 * statements arrive in the background, so each can still be unknown. Pure logic, tested in
 * UploadGateTest.
 */
final class UploadGate {
    private UploadGate() {}

    /** SharedPreferences ("upload") key of the preview's mute choice; sound is on until the member mutes it. */
    static final String PREF = "upload", MUTED = "previewMuted";
    static final boolean MUTED_DEFAULT = false;

    /** The video's state as far as the form knows. */
    static final String CHECKING = "checking", OK = "ok", UNREADABLE = "unreadable", DURATION = "duration", SIZE = "size";

    /**
     * From what has been read so far: `metaDone` once the background read finished. A size over the
     * limit is known before the length (it comes from the picker's row), so it shows early.
     */
    static String video(boolean metaDone, long durationMs, long sizeBytes) {
        if (sizeBytes > TempoCategory.MAX_BYTES) return SIZE;
        if (!metaDone) return CHECKING;
        if (sizeBytes <= 0 || durationMs <= 0) return UNREADABLE;
        String broken = TempoCategory.limitBroken(durationMs, sizeBytes);
        return broken == null ? OK : broken;
    }

    /**
     * Upload is on when the video is fine, the account and the statements are loaded, exactly three
     * statements are there and all ticked, there is a title, and no upload is being started.
     */
    static boolean canUpload(String video, boolean meKnown, int statements, int ticked, boolean hasTitle, boolean busy) {
        return OK.equals(video) && meKnown && statements == 3 && ticked == statements && hasTitle && !busy;
    }
}
