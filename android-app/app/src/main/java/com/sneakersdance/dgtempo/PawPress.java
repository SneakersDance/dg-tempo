package com.sneakersdance.dgtempo;

/**
 * A PawPrints press from the raw D0 readings (every 100 ms): the `button` byte going from released (0) to pressed
 * (anything else) is one press. Held down it counts once; a new press within 300 ms of the last one is a bounce and
 * ignored. Pure, tested in PawPrintsTest.
 *
 * Not checked on real buttons yet: the byte's values, and whether a very short press always shows up in a 100 ms
 * reading. If short presses are missed, the fallback is the protocol's key-trigger mode while Trivia runs.
 */
final class PawPress {
    static final double DEBOUNCE_S = 0.3;
    private boolean down;
    private double lastAt = Double.NEGATIVE_INFINITY;

    static boolean pressed(int button) { return button != 0; }

    /** One reading. @return true if this reading is a new press */
    boolean step(int button, double now) {
        boolean p = pressed(button), fire = false;
        if (p && !down && now - lastAt >= DEBOUNCE_S) { fire = true; lastAt = now; }
        down = p;
        return fire;
    }

    void reset() { down = false; lastAt = Double.NEGATIVE_INFINITY; }
}
