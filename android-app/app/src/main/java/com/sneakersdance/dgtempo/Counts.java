package com.sneakersdance.dgtempo;

/**
 * Like, comment and view counts as the rail and the cards show them (website docs/social/engagement.md):
 * the number itself below 1,000, then 1.2K, 12K, 123K, 1.2M, 1.2B. Rounded down, so 999,999 is "999K"
 * and never "1000K". Pure Java (CountsTest).
 */
final class Counts {
    private Counts() {}

    static String brief(long n) {
        if (n < 0) n = 0;
        if (n < 1_000) return Long.toString(n);
        if (n < 1_000_000) return scaled(n, 1_000, "K");
        if (n < 1_000_000_000) return scaled(n, 1_000_000, "M");
        return scaled(n, 1_000_000_000, "B");
    }

    /** One decimal below 10 of the unit ("1.2K", "1K" for 1,000–1,099), whole units above ("12K"). */
    private static String scaled(long n, long unit, String suffix) {
        long tenths = n * 10 / unit;
        if (tenths < 100) {
            long whole = tenths / 10, dec = tenths % 10;
            return dec == 0 ? whole + suffix : whole + "." + dec + suffix;
        }
        return (n / unit) + suffix;
    }
}
