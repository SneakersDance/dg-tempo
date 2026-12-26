package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/** The share form's Upload button while the video, account and statements load (UploadGate), and with several videos (UploadBatch). */
public class UploadGateTest {
    private static final long MIN = 60_000, MB = 1024 * 1024, GB = 1024 * MB;

    @Test public void theVideoIsCheckedUntilItsLengthIsRead() {
        assertEquals(UploadGate.CHECKING, UploadGate.video(false, 0, -1));
        assertEquals(UploadGate.CHECKING, UploadGate.video(false, 0, 5 * MB));
        assertEquals(UploadGate.SIZE, UploadGate.video(false, 0, 31 * GB));      // too big shows before the length is known
        assertEquals(UploadGate.OK, UploadGate.video(true, MIN, 5 * MB));
        assertEquals(UploadGate.DURATION, UploadGate.video(true, 361 * MIN, 5 * MB));
        assertEquals(UploadGate.SIZE, UploadGate.video(true, MIN, 30 * GB + 1));
        assertEquals(UploadGate.UNREADABLE, UploadGate.video(true, 0, 5 * MB));
        assertEquals(UploadGate.UNREADABLE, UploadGate.video(true, MIN, -1));
        assertEquals(UploadGate.OK, UploadGate.video(true, 360 * MIN, 30 * GB)); // exactly at the limits
        assertEquals(UploadGate.OK, UploadGate.video(true, 45 * MIN, 2 * GB));   // over the old 30 min / 1 GB: fine now
    }

    @Test public void uploadNeedsEverythingKnownAndTicked() {
        assertTrue(UploadGate.canUpload(UploadGate.OK, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.CHECKING, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.DURATION, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.SIZE, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.UNREADABLE, true, 3, 3, true, false));
        assertFalse(UploadGate.canUpload(UploadGate.OK, false, 3, 3, true, false));     // account not loaded yet
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 0, 0, true, false));      // statements not loaded yet
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 3, 2, true, false));      // one not ticked
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 2, 2, true, false));      // the server must send three
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 3, 3, false, false));     // no title
        assertFalse(UploadGate.canUpload(UploadGate.OK, true, 3, 3, true, true));       // already starting
    }

    @Test public void thePreviewHasSoundUntilMuted() {
        assertFalse(UploadGate.MUTED_DEFAULT);
        assertEquals("previewMuted", UploadGate.MUTED);
    }

    // ---------------------------------------------------------------- several videos (UploadBatch)

    private static UploadBatch.Card card(String video, int ticked, boolean title) { return new UploadBatch.Card(video, ticked, title); }

    @Test public void eachCardIsGatedOnItsOwn() {
        UploadBatch.Card done = card(UploadGate.OK, 3, true);
        assertTrue(UploadBatch.ready(done, true, 3));
        assertFalse(UploadBatch.ready(card(UploadGate.OK, 2, true), true, 3));      // its own ticks, not another card's
        assertFalse(UploadBatch.ready(card(UploadGate.OK, 3, false), true, 3));
        assertFalse(UploadBatch.ready(done, false, 3));                              // account not loaded yet
        assertFalse(UploadBatch.ready(done, true, 0));                               // statements not loaded yet
        done.sending = true;
        assertFalse(UploadBatch.ready(done, true, 3));                               // already being started
    }

    @Test public void theFooterCountsWhatGoesAndWhatIsMissing() {
        List<UploadBatch.Card> cards = new ArrayList<>(Arrays.asList(
                card(UploadGate.OK, 3, true),            // goes
                card(UploadGate.OK, 3, true),            // goes
                card(UploadGate.OK, 1, true),            // ticks missing
                card(UploadGate.OK, 3, false),           // title missing
                card(UploadGate.DURATION, 3, true),      // too long: only removable
                card(UploadGate.CHECKING, 0, false)));   // still being read
        UploadBatch.Footer f = UploadBatch.footer(cards, true, 3, false);
        assertEquals(2, f.ready);
        assertEquals(2, f.incomplete);
        assertEquals(1, f.unusable);
        assertEquals(1, f.waiting);
        assertTrue(f.enabled);
        assertFalse(UploadBatch.footer(cards, true, 3, true).enabled);              // a round is being started

        // Before the account and statements load nothing goes, and nothing is called incomplete yet.
        UploadBatch.Footer early = UploadBatch.footer(cards, false, 0, false);
        assertEquals(0, early.ready);
        assertEquals(0, early.incomplete);
        assertEquals(1, early.unusable);
        assertEquals(5, early.waiting);
        assertFalse(early.enabled);
    }

    @Test public void removingAndSendingCardsChangesTheCount() {
        UploadBatch.Card a = card(UploadGate.OK, 3, true), b = card(UploadGate.OK, 0, true), bad = card(UploadGate.SIZE, 3, true);
        List<UploadBatch.Card> cards = new ArrayList<>(Arrays.asList(a, b, bad));
        assertEquals(1, UploadBatch.footer(cards, true, 3, false).unusable);
        cards.remove(bad);                                                        // × on the card that cannot go
        UploadBatch.Footer f = UploadBatch.footer(cards, true, 3, false);
        assertEquals(0, f.unusable);
        assertEquals(1, f.ready);
        assertEquals(1, f.incomplete);
        a.sending = true;                                                         // being started: counted nowhere
        f = UploadBatch.footer(cards, true, 3, false);
        assertEquals(0, f.ready);
        assertEquals(1, f.incomplete);
        assertFalse(f.enabled);
        cards.remove(a);                                                          // started: it leaves the form
        b.ticked = 3;
        assertEquals(1, UploadBatch.footer(cards, true, 3, false).ready);
        cards.remove(b);
        UploadBatch.Footer none = UploadBatch.footer(cards, true, 3, false);
        assertEquals(0, none.ready + none.incomplete + none.unusable + none.waiting);
        assertFalse(none.enabled);
    }

    @Test public void theHandleIsAskedOnceForAllTheCards() {
        assertEquals("ana_b", UploadBatch.handleFor(false, false, "  ana_b "));     // the first upload carries it
        assertNull(UploadBatch.handleFor(false, true, "ana_b"));                  // later ones in the form do not
        assertNull(UploadBatch.handleFor(true, false, "ana_b"));                  // the member has one already
        assertNull(UploadBatch.handleFor(false, false, "   "));
        assertNull(UploadBatch.handleFor(false, false, null));
    }

    @Test public void thePickerAsksForASensibleNumber() {
        assertEquals(10, UploadBatch.MAX_PICK);
        assertEquals(10, UploadBatch.pickMax(0));                                 // unknown: our own limit
        assertEquals(10, UploadBatch.pickMax(100));
        assertEquals(5, UploadBatch.pickMax(5));                                  // never over the system's
        assertEquals(2, UploadBatch.pickMax(1));                                  // the contract needs more than one
        assertTrue(UploadBatch.META_THREADS >= 1 && UploadBatch.META_THREADS <= 2);
    }
}
