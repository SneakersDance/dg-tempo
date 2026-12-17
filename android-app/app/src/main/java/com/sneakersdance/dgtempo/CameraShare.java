package com.sneakersdance.dgtempo;

import java.security.SecureRandom;
import java.util.*;

/**
 * Who may watch the camera on the second screen, and the key its pictures are encrypted with. Lives as long as the second
 * screen is switched on. Every screen has to be allowed on the phone; switching the camera off forgets them all.
 * The key travels in the part of the link after '#', which browsers never send, so it is not seen on the network although
 * the page itself is plain HTTP.
 */
final class CameraShare {
    static final int OFF = 0, ASK = 1, YES = 2, NO = 3;
    /** After this many refusals nobody is asked about any more: a stranger cannot keep the question popping up. */
    private static final int MAX_NO = 3;

    static final class Ask {
        final String id; final int number;
        Ask(String id, int number) { this.id = id; this.number = number; }
    }

    private final SecureRandom rng = new SecureRandom();
    private final byte[] key = new byte[32];
    private final Map<String, Integer> numbers = new HashMap<>();
    private final Set<String> yes = new HashSet<>(), no = new HashSet<>();
    private boolean on;

    CameraShare() { rng.nextBytes(key); }

    String key() { return Base64.getUrlEncoder().withoutPadding().encodeToString(key); }

    synchronized boolean on() { return on; }
    synchronized void set(boolean on) { this.on = on; yes.clear(); no.clear(); numbers.clear(); }

    static boolean validId(String id) { return id.matches("[A-Za-z0-9_-]{22}"); }

    synchronized int status(String id) { return !on ? OFF : yes.contains(id) ? YES : no.contains(id) || no.size() >= MAX_NO ? NO : ASK; }

    /** Shown on both screens, so the right one gets allowed. */
    synchronized int number(String id) {
        Integer n = numbers.get(id);
        while (n == null) { int x = 10 + rng.nextInt(90); if (!numbers.containsValue(x) || numbers.size() > 50) numbers.put(id, n = x); }
        return n;
    }

    synchronized void answer(String id, boolean allow) { if (on) (allow ? yes : no).add(id); }

    /** Nonce, then the encrypted picture. */
    byte[] seal(byte[] picture) {
        byte[] nonce = new byte[12];
        rng.nextBytes(nonce);
        byte[] out = new byte[12 + picture.length];
        System.arraycopy(nonce, 0, out, 0, 12);
        System.arraycopy(picture, 0, out, 12, picture.length);
        chacha20(key, nonce, 0, out, 12);
        return out;
    }

    /** ChaCha20 (RFC 8439) over data[from..]. Written out because Android only has it from version 9 on; the page has the same in JavaScript. */
    static void chacha20(byte[] key, byte[] nonce, int counter, byte[] data, int from) {
        int[] s = new int[16], x = new int[16];
        s[0] = 0x61707865; s[1] = 0x3320646e; s[2] = 0x79622d32; s[3] = 0x6b206574;
        for (int i = 0; i < 8; i++) s[4 + i] = word(key, i * 4);
        for (int i = 0; i < 3; i++) s[13 + i] = word(nonce, i * 4);
        for (int at = from; at < data.length; at += 64) {
            s[12] = counter++;
            System.arraycopy(s, 0, x, 0, 16);
            for (int r = 0; r < 10; r++) {
                quarter(x, 0, 4, 8, 12); quarter(x, 1, 5, 9, 13); quarter(x, 2, 6, 10, 14); quarter(x, 3, 7, 11, 15);
                quarter(x, 0, 5, 10, 15); quarter(x, 1, 6, 11, 12); quarter(x, 2, 7, 8, 13); quarter(x, 3, 4, 9, 14);
            }
            for (int i = 0; i < 64 && at + i < data.length; i++) data[at + i] ^= (byte) ((x[i >> 2] + s[i >> 2]) >>> (8 * (i & 3)));
        }
    }
    private static int word(byte[] b, int i) { return b[i] & 255 | (b[i + 1] & 255) << 8 | (b[i + 2] & 255) << 16 | b[i + 3] << 24; }
    private static void quarter(int[] x, int a, int b, int c, int d) {
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] ^ x[a], 16);
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] ^ x[c], 12);
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] ^ x[a], 8);
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] ^ x[c], 7);
    }
}
