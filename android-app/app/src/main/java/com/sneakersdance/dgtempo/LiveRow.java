package com.sneakersdance.dgtempo;

/** One connected box as the mini window and the second screen show it. */
final class LiveRow {
    final String tag, title, kind, note, cap; final double ready;
    LiveRow(String tag, String title, String kind, double ready, String note, String cap) {
        this.tag = tag; this.title = title; this.kind = kind; this.ready = ready; this.note = note; this.cap = cap;
    }

    /** Not firing: the level the next pulse would use, joined with a slash ("A 98/B 75"), then why it waits. b < 0: channel B unused. */
    static String waiting(int a, int b, String why) { return "A " + a + (b < 0 ? "" : "/B " + b) + "  " + why; }

    String json() {
        return "{\"tag\":" + MirrorServer.quote(tag) + ",\"title\":" + MirrorServer.quote(title) + ",\"kind\":" + MirrorServer.quote(kind)
                + ",\"ready\":" + String.format(java.util.Locale.ROOT, "%.3f", ready) + ",\"note\":" + MirrorServer.quote(note) + ",\"cap\":" + MirrorServer.quote(cap) + "}";
    }
}
