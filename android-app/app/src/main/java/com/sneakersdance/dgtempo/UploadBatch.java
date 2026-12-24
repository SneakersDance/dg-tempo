package com.sneakersdance.dgtempo;

import java.util.List;

/**
 * The share form with several videos: one card per video, each with its own title, ticks and
 * limits (UploadGate decides each card). "Upload N videos" sends the cards that are complete; the
 * others stay in the form with a note of what they still need. Pure logic, tested in UploadGateTest.
 */
final class UploadBatch {
    private UploadBatch() {}

    /** At most this many videos are picked at once. */
    static final int MAX_PICK = 10;
    /** Lengths and stills are read for this many cards at a time. */
    static final int META_THREADS = 2;

    /** One card as far as the gate is concerned. */
    static final class Card {
        String video = UploadGate.CHECKING;   // UploadGate.video(...)
        int ticked;                           // of the three statements on this card
        boolean hasTitle;
        boolean sending;                      // its upload is being started
        String error;                         // the last failure, shown on the card

        Card() {}
        Card(String video, int ticked, boolean hasTitle) { this.video = video; this.ticked = ticked; this.hasTitle = hasTitle; }
    }

    /** This card can be uploaded now. */
    static boolean ready(Card c, boolean meKnown, int statements) {
        return UploadGate.canUpload(c.video, meKnown, statements, c.ticked, c.hasTitle, c.sending);
    }

    /** What the footer says: how many go with the next tap, and why the others do not. */
    static final class Footer {
        int ready;       // complete: go with "Upload N videos"
        int incomplete;  // the video is fine but a title or a tick is missing
        int unusable;    // too long, too large or unreadable: can only be removed
        int waiting;     // the video, account or statements are still loading
        boolean enabled;
    }

    static Footer footer(List<Card> cards, boolean meKnown, int statements, boolean busy) {
        Footer f = new Footer();
        boolean loaded = meKnown && statements == 3;
        for (Card c : cards) {
            if (c.sending) continue;
            if (ready(c, meKnown, statements)) f.ready++;
            else if (UploadGate.CHECKING.equals(c.video)) f.waiting++;
            else if (!UploadGate.OK.equals(c.video)) f.unusable++;
            else if (!loaded) f.waiting++;
            else f.incomplete++;
        }
        f.enabled = f.ready > 0 && !busy;
        return f;
    }

    /**
     * The handle is asked once for the whole form, not per card: it goes with each upload until one
     * has been started (the member has it from then on), and never when the member already has one.
     */
    static String handleFor(boolean memberHasHandle, boolean setThisForm, String typed) {
        if (memberHasHandle || setThisForm || typed == null) return null;
        String h = typed.trim();
        return h.isEmpty() ? null : h;
    }

    /** The photo picker's limit: more than one, at most MAX_PICK and at most what the system allows (≤ 0 = unknown). */
    static int pickMax(int systemLimit) {
        if (systemLimit <= 0) return MAX_PICK;
        return Math.max(2, Math.min(MAX_PICK, systemLimit));
    }
}
