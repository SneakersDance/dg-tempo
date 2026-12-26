package com.sneakersdance.dgtempo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The pure rules behind profile details, swipe photos and Discover (website docs/social/discover.md):
 * the limits, the 16 MBTI types, the zodiac keys and their strings, age from a birthday, metric and
 * imperial units, tag cleaning, the 9:16 crop and the swipe thresholds. No android.* (R ints only), so
 * it is unit-tested on the JVM (ProfileTest).
 */
final class ProfileFacts {
    private ProfileFacts() {}

    static final int MAX_PHOTOS = 6, MAX_INTERESTS = 10, MAX_PROFESSIONS = 3;
    static final int INTEREST_LEN = 24, PROFESSION_LEN = 40, CITY_MAX = 60;
    static final int AGE_MIN = 18, AGE_MAX = 100;
    static final int HEIGHT_MIN = 100, HEIGHT_MAX = 250, WEIGHT_MIN = 30, WEIGHT_MAX = 300;

    static final String[] MBTI = {
            "INTJ", "INTP", "ENTJ", "ENTP", "INFJ", "INFP", "ENFJ", "ENFP",
            "ISTJ", "ISFJ", "ESTJ", "ESFJ", "ISTP", "ISFP", "ESTP", "ESFP"};

    static final String[] ZODIAC = {"aries", "taurus", "gemini", "cancer", "leo", "virgo", "libra", "scorpio",
            "sagittarius", "capricorn", "aquarius", "pisces"};
    private static final int[] ZODIAC_RES = {R.string.pf_z_aries, R.string.pf_z_taurus, R.string.pf_z_gemini,
            R.string.pf_z_cancer, R.string.pf_z_leo, R.string.pf_z_virgo, R.string.pf_z_libra, R.string.pf_z_scorpio,
            R.string.pf_z_sagittarius, R.string.pf_z_capricorn, R.string.pf_z_aquarius, R.string.pf_z_pisces};
    private static final String[] ZODIAC_SIGN = {"♈", "♉", "♊", "♋", "♌", "♍", "♎", "♏", "♐", "♑", "♒", "♓"};

    // ---------------------------------------------------------------- zodiac and MBTI

    /** The string for a zodiac key from the server, or 0 for an unknown one (a newer server: not shown). */
    static int zodiacRes(String key) {
        int i = zodiacIndex(key);
        return i < 0 ? 0 : ZODIAC_RES[i];
    }

    /** ♌ for "leo"; "" for an unknown key. */
    static String zodiacSymbol(String key) {
        int i = zodiacIndex(key);
        return i < 0 ? "" : ZODIAC_SIGN[i];
    }

    private static int zodiacIndex(String key) {
        if (key == null) return -1;
        String k = key.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < ZODIAC.length; i++) if (ZODIAC[i].equals(k)) return i;
        return -1;
    }

    /** The western sign for a birthday (month 1–12), as the server computes it: the key. */
    static String zodiacOf(int month, int day) {
        int md = month * 100 + day;
        if (md >= 321 && md <= 419) return "aries";
        if (md >= 420 && md <= 520) return "taurus";
        if (md >= 521 && md <= 620) return "gemini";
        if (md >= 621 && md <= 722) return "cancer";
        if (md >= 723 && md <= 822) return "leo";
        if (md >= 823 && md <= 922) return "virgo";
        if (md >= 923 && md <= 1022) return "libra";
        if (md >= 1023 && md <= 1121) return "scorpio";
        if (md >= 1122 && md <= 1221) return "sagittarius";
        if (md >= 1222 || md <= 119) return "capricorn";
        if (md <= 218) return "aquarius";
        return "pisces";
    }

    /** One of the 16 types (upper case), or null. */
    static String mbti(String s) {
        if (s == null) return null;
        String u = s.trim().toUpperCase(Locale.ROOT);
        for (String t : MBTI) if (t.equals(u)) return t;
        return null;
    }

    // ---------------------------------------------------------------- birthday and age

    /** "1997-08-01" → {1997, 8, 1}; null when it isn't a real date. */
    static int[] parseDate(String iso) {
        if (iso == null || !iso.matches("\\d{4}-\\d{2}-\\d{2}")) return null;
        int y = Integer.parseInt(iso.substring(0, 4)), m = Integer.parseInt(iso.substring(5, 7)), d = Integer.parseInt(iso.substring(8, 10));
        if (m < 1 || m > 12 || d < 1 || d > daysIn(y, m)) return null;
        return new int[]{y, m, d};
    }

    static String isoDate(int y, int m, int d) { return String.format(Locale.ROOT, "%04d-%02d-%02d", y, m, d); }

    private static int daysIn(int y, int m) {
        switch (m) {
            case 2: return (y % 4 == 0 && y % 100 != 0) || y % 400 == 0 ? 29 : 28;
            case 4: case 6: case 9: case 11: return 30;
            default: return 31;
        }
    }

    /** Whole years from the birthday to today (month 1–12). */
    static int age(int y, int m, int d, int ty, int tm, int td) {
        int a = ty - y;
        if (tm < m || (tm == m && td < d)) a--;
        return a;
    }

    /** Why the birthday can't be saved: "invalid", "under_18" (as the server's detail.reason), or null. */
    static String birthdayProblem(String iso, int ty, int tm, int td) {
        int[] b = parseDate(iso);
        if (b == null) return "invalid";
        int a = age(b[0], b[1], b[2], ty, tm, td);
        if (a < AGE_MIN) return "under_18";
        if (a > AGE_MAX) return "invalid";
        return null;
    }

    // ---------------------------------------------------------------- units

    /** ft-in and lb for American English (en-US), metric everywhere else. */
    static boolean imperial(String langTag, String region) {
        if (langTag == null) return false;
        String t = langTag.replace('_', '-');
        if (t.equalsIgnoreCase("en-US")) return true;
        return t.equalsIgnoreCase("en") && "US".equalsIgnoreCase(region);
    }

    /** {feet, inches}, rounded to the nearest inch. */
    static int[] cmToFtIn(int cm) {
        int inches = (int) Math.round(cm / 2.54);
        return new int[]{inches / 12, inches % 12};
    }

    static int ftInToCm(int ft, int in) { return (int) Math.round((ft * 12 + in) * 2.54); }

    static int kgToLb(int kg) { return (int) Math.round(kg * 2.2046226218); }

    static int lbToKg(int lb) { return (int) Math.round(lb / 2.2046226218); }

    static boolean heightOk(int cm) { return cm >= HEIGHT_MIN && cm <= HEIGHT_MAX; }

    static boolean weightOk(int kg) { return kg >= WEIGHT_MIN && kg <= WEIGHT_MAX; }

    /** A whole number typed in a field, or -1 (empty or not a number). */
    static int number(String s) {
        if (s == null) return -1;
        String t = s.trim();
        if (t.isEmpty() || t.length() > 4 || !t.matches("\\d+")) return -1;
        return Integer.parseInt(t);
    }

    /** Distance on a card: "<1" under a kilometre, else whole kilometres. Null when not known. */
    static String km(Double d) {
        if (d == null || d.isNaN() || d < 0) return null;
        if (d < 1) return "<1";
        return String.valueOf(Math.round(d));
    }

    // ---------------------------------------------------------------- tags

    /** Trimmed, inner spaces collapsed; null when empty or longer than `max`. */
    static String cleanTag(String raw, int max) {
        if (raw == null) return null;
        String t = raw.trim().replaceAll("\\s+", " ");
        if (t.startsWith("#")) t = t.substring(1).trim();
        if (t.isEmpty() || t.codePointCount(0, t.length()) > max) return null;
        return t;
    }

    static boolean hasTag(List<String> tags, String t) {
        for (String x : tags) if (x.equalsIgnoreCase(t) || x.toLowerCase(Locale.ROOT).equals(t.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    /** Adding `raw`: "ok", "full", "long" (or empty), or "dup". On "ok" the tag is appended to `tags`. */
    static String addTag(List<String> tags, String raw, int maxCount, int maxLen) {
        if (tags.size() >= maxCount) return "full";
        String t = cleanTag(raw, maxLen);
        if (t == null) return "long";
        if (hasTag(tags, t)) return "dup";
        tags.add(t);
        return "ok";
    }

    /** Suggestions not already chosen, in the server's order. */
    static List<String> freshSuggestions(List<String> suggestions, List<String> chosen) {
        List<String> out = new ArrayList<>();
        for (String s : suggestions) if (s != null && !s.trim().isEmpty() && !hasTag(chosen, s) && !hasTag(out, s)) out.add(s);
        return out;
    }

    // ---------------------------------------------------------------- photos

    /**
     * The 9:16 part of a bw × bh picture: {x, y, w, h}. `fx` / `fy` (0–1) say where along the side
     * that is too long the window sits (0.5 = the centre).
     */
    static int[] cropRect(int bw, int bh, float fx, float fy) {
        fx = clamp(fx, 0, 1); fy = clamp(fy, 0, 1);
        if ((long) bw * 16 > (long) bh * 9) {            // wider than 9:16: full height
            int w = Math.max(1, Math.min(bw, Math.round(bh * 9f / 16f)));
            return new int[]{Math.round((bw - w) * fx), 0, w, bh};
        }
        int h = Math.max(1, Math.min(bh, Math.round(bw * 16f / 9f)));
        return new int[]{0, Math.round((bh - h) * fy), bw, h};
    }

    /** The order after moving the photo at `from` by `by` (−1 left, +1 right); the same list when it can't move. */
    static List<String> moved(List<String> ids, int from, int by) {
        List<String> out = new ArrayList<>(ids);
        int to = from + by;
        if (from < 0 || from >= ids.size() || to < 0 || to >= ids.size()) return out;
        String x = out.remove(from);
        out.add(to, x);
        return out;
    }

    // ---------------------------------------------------------------- swiping

    static final int PASS = -1, NONE = 0, LIKE = 1;
    /** Past this share of the card's width, letting go decides. */
    static final float DECIDE_SHARE = 0.32f;
    /** A quick flick decides from this share on. */
    static final float FLING_SHARE = 0.08f;

    /**
     * Where a drag that was let go ends: LIKE (right), PASS (left) or NONE (back to the middle). `vx`
     * is the speed in px/s, `flingPx` the speed that counts as a flick.
     */
    static int decide(float dx, float vx, float width, float flingPx) {
        if (width <= 0) return NONE;
        if (Math.abs(dx) >= width * DECIDE_SHARE) return dx > 0 ? LIKE : PASS;
        if (Math.abs(vx) >= flingPx && Math.abs(dx) >= width * FLING_SHARE && Math.signum(vx) == Math.signum(dx)) return vx > 0 ? LIKE : PASS;
        return NONE;
    }

    /** The card's tilt while dragged, in degrees (at most 15). */
    static float tilt(float dx, float width) { return width <= 0 ? 0 : clamp(dx / width * 15f, -15, 15); }

    /** How strongly the LIKE / NOPE stamp shows (0–1). */
    static float stamp(float dx, float width) { return width <= 0 ? 0 : clamp(Math.abs(dx) / (width * DECIDE_SHARE), 0, 1); }

    /** A tap on a photo: the left half goes back, the right half forward (no wrapping). */
    static int step(float x, float width, int at, int count) {
        if (count <= 0) return 0;
        int next = x < width / 2f ? at - 1 : at + 1;
        return Math.max(0, Math.min(count - 1, next));
    }

    /** Fetch the next page once only this many cards are left. */
    static final int REFILL_AT = 5;

    static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}
