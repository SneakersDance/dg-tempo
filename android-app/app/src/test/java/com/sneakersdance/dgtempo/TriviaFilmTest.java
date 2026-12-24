package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

/** Filming in Multiple Choice Trivia: record / flip controls, auto-record, full screen with and without the camera. */
public class TriviaFilmTest {
    @Test public void filmOffMeansNoCameraNoRecordNoFlip() {
        TriviaFilm.Controls c = TriviaFilm.controls(false, false);
        assertFalse(c.camera); assertFalse(c.record); assertFalse(c.flip); assertFalse(c.recordStops);
        assertFalse("a stray busy flag shows no STOP without filming", TriviaFilm.controls(false, true).recordStops);
    }

    @Test public void filmOnShowsCameraRecordAndFlip() {
        TriviaFilm.Controls idle = TriviaFilm.controls(true, false);
        assertTrue(idle.camera); assertTrue(idle.record); assertTrue(idle.flip);
        assertFalse("not recording: the button starts one", idle.recordStops);
        assertTrue("recording or starting: the button stops it", TriviaFilm.controls(true, true).recordStops);
    }

    @Test public void startingTheGameRecordsWhenFilmingUnlessAlreadyRecording() {
        assertTrue(TriviaFilm.autoRecord(true, false));
        assertFalse("a recording started by hand is kept, not doubled", TriviaFilm.autoRecord(true, true));
        assertFalse(TriviaFilm.autoRecord(false, false));
    }

    @Test public void onlyTheGamesOwnRecordingEndsWithTheGame() {
        assertTrue(TriviaFilm.stopAtGameEnd(true, true));
        assertFalse("started by hand: runs until stopped", TriviaFilm.stopAtGameEnd(true, false));
        assertFalse(TriviaFilm.stopAtGameEnd(false, true));
    }

    @Test public void flippingWhileRecordingStopsItFirstAsChalkCageDoes() {
        assertEquals(TriviaFilm.Flip.REBIND, TriviaFilm.flip(false));
        assertEquals(TriviaFilm.Flip.STOP_THEN_REBIND, TriviaFilm.flip(true));
    }
}
