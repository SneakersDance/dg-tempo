package com.sneakersdance.dgtempo;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * "Body hit" from PawPrints buttons (docs/dg-tempo/pawprints.md): the buttons report movement without a direction,
 * so "the phone going down" can't be detected. Instead a hit is a sharp spike on at least N chosen buttons
 * within the same 200 ms. It replaces the phone's dip for "dips vote" and "fire on every dip". Pure: unit-tested.
 */
final class HitDetector {
    static final double WINDOW_S = 0.2;        // spikes this close together are one hit
    static final double REFRACTORY_S = 0.35;   // after a hit, the same burst of spikes can't make a second one

    private final Map<String, Double> spikes = new HashMap<>();
    private double lastHit = -1;

    /** One button's readings: true on the reading that rises above its spike level (its dance level). */
    static final class Edge {
        private boolean above = false;
        boolean step(int accel, double level) {
            boolean now = accel >= level;
            boolean rising = now && !above;
            above = now;
            return rising;
        }
        void reset() { above = false; }
    }

    /**
     * A chosen button spiked at t. Returns true when this spike completes a hit.
     * @param need how many chosen buttons must spike together (the rule's N among the live buttons); 0 = no hits
     */
    synchronized boolean spike(String id, double t, Set<String> chosen, int need) {
        if (need <= 0 || !chosen.contains(id)) return false;
        spikes.put(id, t);
        if (lastHit >= 0 && t - lastHit < REFRACTORY_S) return false;
        int n = 0;
        for (Map.Entry<String, Double> e : spikes.entrySet())
            if (chosen.contains(e.getKey()) && t - e.getValue() <= WINDOW_S && e.getValue() <= t) n++;
        if (n < need) return false;
        lastHit = t;
        spikes.clear();
        return true;
    }

    synchronized void reset() { spikes.clear(); lastHit = -1; }
}
