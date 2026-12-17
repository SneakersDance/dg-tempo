package com.sneakersdance.dgtempo;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Asks sneakersdance.com which version is the newest. Sends nothing about the phone or the app. */
final class UpdateCheck {
    private UpdateCheck() {}
    static final String LATEST = "https://www.sneakersdance.com/dg-tempo/latest.txt", SITE = "https://www.sneakersdance.com/";

    /** Blocking. Null when offline or when the answer is not a version number (a hotel login page, for example). */
    static String fetch() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(LATEST).openConnection();
            c.setConnectTimeout(5000); c.setReadTimeout(5000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "DGTempo");        // the default one names the phone model
            if (c.getResponseCode() != 200) return null;
            byte[] b = new byte[64];
            int n = 0;
            try (InputStream in = c.getInputStream()) { for (int r; n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r; }
            return parse(new String(b, 0, n, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) { return null; }
        finally { if (c != null) c.disconnect(); }
    }

    static String parse(String s) {
        s = s.trim();
        return s.matches("\\d{1,6}(\\.\\d{1,6}){1,3}") ? s : null;
    }

    /** Compares number by number, so 1.0.10 is newer than 1.0.9. A local "1.0.0-dev" counts as 1.0.0. */
    static boolean newer(String latest, String mine) {
        String[] a = latest.split("\\."), b = mine.split("-")[0].split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = part(a, i), y = part(b, i);
            if (x != y) return x > y;
        }
        return false;
    }
    private static int part(String[] p, int i) { try { return i < p.length ? Integer.parseInt(p[i]) : 0; } catch (NumberFormatException e) { return 0; } }
}
