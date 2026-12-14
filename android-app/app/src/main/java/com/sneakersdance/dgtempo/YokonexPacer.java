package com.sneakersdance.dgtempo;

/**
 * Turns the app's 100 ms frames (4 x 25 ms slots) into YokoNex level changes. The box holds one level per channel
 * until told otherwise and accepts a command at most every 100 ms, so: write only on change, at the slot where the
 * change happens, never closer than MIN_GAP, and repeat the current state now and then in case a write was lost.
 * If frames stop coming the level falls to 0 - the box itself has no documented timeout.
 */
final class YokonexPacer {
    static final double MIN_GAP = 0.100, REFRESH = 0.300, STALE = 0.250;
    private double frameAt = Double.NEGATIVE_INFINITY, lastWrite = Double.NEGATIVE_INFINITY;
    private int[] a = new int[4], b = new int[4];
    private int sentA = -1, sentB = -1;              // -1 = unknown: the first call always writes

    synchronized void frame(double start, int[] levelsA, int[] levelsB) {
        frameAt = start; a = levelsA.clone(); b = levelsB.clone();
    }

    /** Levels to write now as {a, b}, or null when nothing is due. */
    synchronized int[] next(double now) {
        double age = now - frameAt;
        int slot = (int) Math.max(0, Math.min(3, Math.floor(age / Protocol.SLOT_S + 1e-6)));
        int la = age >= STALE ? 0 : a[slot], lb = age >= STALE ? 0 : b[slot];
        double since = now - lastWrite + 1e-6;
        if (since < MIN_GAP || (la == sentA && lb == sentB && since < REFRESH)) return null;
        sentA = la; sentB = lb; lastWrite = now;
        return new int[]{la, lb};
    }
}
