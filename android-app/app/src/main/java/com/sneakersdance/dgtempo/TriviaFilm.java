package com.sneakersdance.dgtempo;

/**
 * Filming in Multiple Choice Trivia, as plain rules (no Android): which controls show, when a recording starts and
 * stops by itself, and what flipping the camera does. TriviaPage asks these for both the page and full screen.
 */
final class TriviaFilm {
    private TriviaFilm() {}

    /** What the record / flip controls look like now. */
    static final class Controls {
        /** The camera picture (and, in full screen, under the questions). Off: full screen is just the questions. */
        final boolean camera;
        /** The ● REC / ■ STOP button and the FLIP CAMERA button. */
        final boolean record, flip;
        /** The record button stops (a recording is running or about to start) rather than starts one. */
        final boolean recordStops;

        Controls(boolean camera, boolean record, boolean flip, boolean recordStops) {
            this.camera = camera; this.record = record; this.flip = flip; this.recordStops = recordStops;
        }
    }

    /**
     * @param film     "Film the player" is on
     * @param busy     a recording is running, or was asked for and is starting
     */
    static Controls controls(boolean film, boolean busy) {
        return new Controls(film, film, film, film && busy);
    }

    /** Starting the game starts a recording by itself when filming, unless one is already running (started by hand). */
    static boolean autoRecord(boolean film, boolean busy) { return film && !busy; }

    /** The game ended: a recording the game started ends with it; one started by hand runs until it is stopped. */
    static boolean stopAtGameEnd(boolean recording, boolean startedByGame) { return recording && startedByGame; }

    /** What flipping the camera does. */
    enum Flip {
        /** Not recording: just show the other camera. */
        REBIND,
        /** Recording: the recording ends (and is offered for review), as in Chalk Cage, then the other camera shows. */
        STOP_THEN_REBIND
    }

    static Flip flip(boolean busy) { return busy ? Flip.STOP_THEN_REBIND : Flip.REBIND; }
}
