package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.util.Locale;
import java.util.TimeZone;

import org.json.JSONObject;
import org.junit.Test;

/** Account deletion (GET/POST /api/v1/me/deletion, website src/lib/account/deletion.ts): the form rule, parsing, errors, the date. */
public class AccountDeletionTest {
    @Test public void buttonNeedsTheBoxAndAPassword() {
        assertFalse(AccountDeletion.canSubmit(false, ""));
        assertFalse(AccountDeletion.canSubmit(false, "secret"));
        assertFalse(AccountDeletion.canSubmit(true, ""));
        assertFalse(AccountDeletion.canSubmit(true, null));
        assertTrue(AccountDeletion.canSubmit(true, "secret"));
        assertTrue(AccountDeletion.canSubmit(true, " "));          // a space can be part of a password
    }

    @Test public void status() throws Exception {
        AccountDeletion.Status s = AccountDeletion.status(new JSONObject("{\"requestedAt\":null,\"dueAt\":null,\"blocked\":null}"));
        assertNull(s.requestedAt); assertNull(s.dueAt); assertNull(s.blocked);
        assertFalse(s.admin()); assertFalse(s.blocked());

        s = AccountDeletion.status(new JSONObject("{\"requestedAt\":null,\"dueAt\":null,\"blocked\":\"admin\"}"));
        assertTrue(s.admin()); assertTrue(s.blocked());

        s = AccountDeletion.status(new JSONObject("{\"requestedAt\":\"2026-12-21T10:00:00.000Z\",\"dueAt\":\"2027-01-20T10:00:00.000Z\",\"blocked\":\"deleted\"}"));
        assertEquals("2026-12-21T10:00:00.000Z", s.requestedAt);
        assertEquals("2027-01-20T10:00:00.000Z", s.dueAt);
        assertFalse(s.admin()); assertTrue(s.blocked());

        s = AccountDeletion.status(new JSONObject());               // missing keys read as null, never "null"
        assertNull(s.blocked); assertFalse(s.admin());
        assertNull(AccountDeletion.status(null).dueAt);
    }

    @Test public void dueAt() throws Exception {
        assertEquals("2027-01-20T10:00:00.000Z", AccountDeletion.dueAt(new JSONObject("{\"dueAt\":\"2027-01-20T10:00:00.000Z\"}")));
        assertNull(AccountDeletion.dueAt(new JSONObject("{\"dueAt\":null}")));
        assertNull(AccountDeletion.dueAt(new JSONObject()));
    }

    @Test public void failures() throws Exception {
        String wrong = "{\"error\":{\"code\":\"INVALID\",\"message\":\"That password isn't right\",\"detail\":{\"field\":\"password\"}}}";
        assertEquals(AccountDeletion.Failure.WRONG_PASSWORD, AccountDeletion.failure(Account.ApiError.from(400, new JSONObject(wrong))));
        String admin = "{\"error\":{\"code\":\"FORBIDDEN\",\"message\":\"Site admin accounts can't be deleted here.\"}}";
        assertEquals(AccountDeletion.Failure.ADMIN, AccountDeletion.failure(Account.ApiError.from(403, new JSONObject(admin))));
        String otherField = "{\"error\":{\"code\":\"INVALID\",\"message\":\"x\",\"detail\":{\"field\":\"name\"}}}";
        assertEquals(AccountDeletion.Failure.OTHER, AccountDeletion.failure(Account.ApiError.from(400, new JSONObject(otherField))));
        assertEquals(AccountDeletion.Failure.OTHER, AccountDeletion.failure(Account.ApiError.from(400, new JSONObject("{\"error\":{\"code\":\"INVALID\"}}"))));
        assertEquals(AccountDeletion.Failure.OTHER, AccountDeletion.failure(new Account.ApiError(0, "NETWORK", "offline")));
        assertEquals(AccountDeletion.Failure.OTHER, AccountDeletion.failure(Account.ApiError.from(404, new JSONObject("{\"error\":{\"code\":\"NOT_FOUND\"}}"))));
        assertEquals(AccountDeletion.Failure.OTHER, AccountDeletion.failure(null));
    }

    @Test public void dueDateInTheDeviceLocaleAndZone() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        assertEquals("January 20, 2027", AccountDeletion.formatDue("2027-01-20T10:00:00.000Z", Locale.US, utc));
        assertEquals("20. Januar 2027", AccountDeletion.formatDue("2027-01-20T10:00:00.000Z", Locale.GERMANY, utc));
        // The day it lands on where the phone is.
        assertEquals("January 21, 2027", AccountDeletion.formatDue("2027-01-20T23:30:00.000Z", Locale.US, TimeZone.getTimeZone("Asia/Tokyo")));
        assertEquals("January 19, 2027", AccountDeletion.formatDue("2027-01-20T03:00:00Z", Locale.US, TimeZone.getTimeZone("America/New_York")));
        assertNull(AccountDeletion.formatDue(null, Locale.US, utc));
        assertNull(AccountDeletion.formatDue("  ", Locale.US, utc));
        assertEquals("soon", AccountDeletion.formatDue("soon", Locale.US, utc));
    }
}
