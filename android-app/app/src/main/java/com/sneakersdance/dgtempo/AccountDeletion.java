package com.sneakersdance.dgtempo;

import org.json.JSONObject;

import java.text.DateFormat;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Account deletion (website docs/account-deletion.md, GET/POST /api/v1/me/deletion): the rules of
 * the form, the answers and the errors. No Android here, so it is unit-tested (AccountDeletionTest).
 */
final class AccountDeletion {
    private AccountDeletion() {}

    static final String PATH = "/api/v1/me/deletion";

    /** GET's answer: {requestedAt, dueAt, blocked}; blocked is "admin", "deleted" or null. */
    static final class Status {
        final String requestedAt, dueAt, blocked;
        Status(String requestedAt, String dueAt, String blocked) { this.requestedAt = requestedAt; this.dueAt = dueAt; this.blocked = blocked; }
        /** Site admins can't delete their account here: no form. */
        boolean admin() { return "admin".equals(blocked); }
        boolean blocked() { return blocked != null; }
    }

    private static String str(JSONObject j, String key) {
        if (j == null || j.isNull(key)) return null;
        String s = j.optString(key, "").trim();
        return s.isEmpty() ? null : s;
    }

    static Status status(JSONObject j) { return new Status(str(j, "requestedAt"), str(j, "dueAt"), str(j, "blocked")); }

    /** POST's answer: {dueAt}. */
    static String dueAt(JSONObject j) { return str(j, "dueAt"); }

    /** The red button works only with the box ticked and a password typed (spaces count: they can be part of it). */
    static boolean canSubmit(boolean confirmed, CharSequence password) { return confirmed && password != null && password.length() > 0; }

    enum Failure { WRONG_PASSWORD, ADMIN, OTHER }

    /** INVALID on the password field is a wrong (or empty) password; FORBIDDEN is a site admin. */
    static Failure failure(Account.ApiError e) {
        if (e == null) return Failure.OTHER;
        if ("INVALID".equals(e.code) && "password".equals(e.detail("field"))) return Failure.WRONG_PASSWORD;
        if ("FORBIDDEN".equals(e.code)) return Failure.ADMIN;
        return Failure.OTHER;
    }

    /** The due date as a long date in `locale` and `tz` (the day it lands on for this phone); the raw text if it isn't a date; null if empty. */
    static String formatDue(String iso, Locale locale, TimeZone tz) {
        if (iso == null || iso.trim().isEmpty()) return null;
        long ms;
        try { ms = Instant.parse(iso.trim()).toEpochMilli(); } catch (Exception e) { return iso.trim(); }
        DateFormat f = DateFormat.getDateInstance(DateFormat.LONG, locale);
        f.setTimeZone(tz);
        return f.format(new Date(ms));
    }
}
