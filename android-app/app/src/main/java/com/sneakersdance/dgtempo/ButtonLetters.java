package com.sneakersdance.dgtempo;

import java.util.ArrayList;
import java.util.List;

/**
 * Which PawPrints button is A, B and C in Multiple Choice Trivia. Pure, tested in ButtonLettersTest.
 *
 * By default the first three connected buttons in the device list are A, B, C. The player can set a letter to a
 * button (saved per address; a button already on another letter swaps with it), swap two letters, or reset to list
 * order. A set letter whose button is not connected is filled from the list like an unset one. Fewer than three
 * connected buttons: answers are tapped on screen.
 */
public final class ButtonLetters {
    public static final int A = 0, B = 1, C = 2;
    public static final String NAMES = "ABC";
    /** Light colours: A red, B green, C blue (PawProtocol values). */
    public static final int[] COLORS = {PawProtocol.RED, PawProtocol.GREEN, PawProtocol.BLUE};

    private final String[] set = new String[3];      // chosen address per letter, null = list order

    public static char name(int letter) { return NAMES.charAt(letter); }

    /** Address per letter for these connected buttons (in device-list order); null where there is none. */
    public String[] resolve(List<String> connected) {
        String[] out = new String[3];
        List<String> used = new ArrayList<>();
        for (int i = 0; i < 3; i++) if (set[i] != null && connected.contains(set[i]) && !used.contains(set[i])) { out[i] = set[i]; used.add(set[i]); }
        int k = 0;
        for (int i = 0; i < 3; i++) {
            if (out[i] != null) continue;
            while (k < connected.size() && used.contains(connected.get(k))) k++;
            if (k < connected.size()) { out[i] = connected.get(k); used.add(out[i]); }
        }
        return out;
    }

    /** At least three buttons: answers come from the buttons. Otherwise from the screen. */
    public static boolean buttons(List<String> connected) { return connected.size() >= 3; }

    /** The letter of a button, -1 = not used (a fourth button, or fewer than three connected). */
    public int letterOf(String addr, List<String> connected) {
        if (!buttons(connected)) return -1;
        String[] r = resolve(connected);
        for (int i = 0; i < 3; i++) if (addr.equals(r[i])) return i;
        return -1;
    }

    /** This button is the letter now; if it had another letter, the two swap. Takes the current mapping as the start. */
    public void assign(int letter, String addr, List<String> connected) {
        String[] r = resolve(connected);
        System.arraycopy(r, 0, set, 0, 3);
        for (int i = 0; i < 3; i++) if (i != letter && addr.equals(set[i])) set[i] = set[letter];
        set[letter] = addr;
    }

    public void swap(int x, int y, List<String> connected) {
        String[] r = resolve(connected);
        System.arraycopy(r, 0, set, 0, 3);
        String t = set[x]; set[x] = set[y]; set[y] = t;
    }

    public void reset() { set[0] = set[1] = set[2] = null; }

    /** "addrA|addrB|addrC", empty for unset. */
    public String save() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 3; i++) b.append(i == 0 ? "" : "|").append(set[i] == null ? "" : set[i]);
        return b.toString();
    }

    public static ButtonLetters load(String s) {
        ButtonLetters l = new ButtonLetters();
        if (s == null) return l;
        String[] p = s.split("\\|", -1);
        for (int i = 0; i < 3 && i < p.length; i++) l.set[i] = p[i].isEmpty() ? null : p[i];
        return l;
    }
}
