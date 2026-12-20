package com.sneakersdance.dgtempo;

import android.content.Context;

/** Upload states and the percentage shown everywhere (Upload screen, My videos, notification). */
final class UploadProgress {
    private UploadProgress() {}

    static final String QUEUED = "queued", UPLOADING = "uploading", WAITING_NET = "waiting_net",
            WAITING_WIFI = "waiting_wifi", PROCESSING = "processing", FAILED = "failed";

    /** Whole percent of bytes sent, rounded down, 0–100. 100 only when every byte is sent. */
    static int percent(long sent, long size) {
        if (size <= 0) return 0;
        if (sent >= size) return 100;
        if (sent <= 0) return 0;
        return (int) Math.min(99, sent * 100 / size);
    }

    /** Cloudflare answers these when an upload address has expired or was removed. */
    static boolean expired(int httpStatus) { return httpStatus == 404 || httpStatus == 410; }

    static String label(Context c, String state, int pct, String error) {
        switch (state) {
            case UPLOADING: return Lang.str(c, R.string.up_progress, pct);
            case WAITING_NET: return Lang.str(c, R.string.up_st_waiting_net, pct);
            case WAITING_WIFI: return Lang.str(c, R.string.up_st_waiting_wifi, pct);
            case PROCESSING: return c.getString(R.string.up_done);
            case FAILED: return error == null || error.isEmpty() ? c.getString(R.string.up_failed) : Lang.str(c, R.string.up_st_failed, error);
            default: return c.getString(R.string.up_st_queued);
        }
    }
}
