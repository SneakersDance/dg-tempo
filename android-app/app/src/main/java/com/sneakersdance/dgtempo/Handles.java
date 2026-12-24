package com.sneakersdance.dgtempo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Handle rules on the phone (docs/fix-plans/1-sign-up-verify-handles.md §3): the same format and
 * reserved-word checks as the server's handleProblem (src/lib/tempo/rules.ts), and which message
 * each problem or error code shows under the handle field. The reserved words come from
 * /api/v1/features, so the list lives in one place.
 */
final class Handles {
    private Handles() {}

    static final String FORMAT = "format", RESERVED = "reserved", TAKEN = "taken";
    private static final Pattern OK = Pattern.compile("[a-z0-9_]{3,20}");

    /** What the member typed, as the server stores it: no spaces or leading @, lowercase. */
    static String normalize(String raw) {
        String h = raw == null ? "" : raw.trim();
        while (h.startsWith("@")) h = h.substring(1);
        return h.toLowerCase(Locale.ROOT);
    }

    /** null when fine, else FORMAT or RESERVED (taken needs the server). */
    static String problem(String raw, Collection<String> reserved) {
        String h = normalize(raw);
        if (!OK.matcher(h).matches()) return FORMAT;
        if (reserved != null && reserved.contains(h)) return RESERVED;
        return null;
    }

    /** A handle error from the server (or its problem word): the string to show, or 0 when it is not about the handle. */
    static int messageRes(String codeOrProblem) {
        if (codeOrProblem == null) return 0;
        switch (codeOrProblem) {
            case "HANDLE_FORMAT": case FORMAT: return R.string.acct_err_handle_format;
            case "HANDLE_RESERVED": case RESERVED: return R.string.acct_err_handle_reserved;
            case "HANDLE_TAKEN": case TAKEN: return R.string.acct_err_handle_taken;
            default: return 0;
        }
    }

    /** The message for a failed save, or 0 when the error is not about the handle (an older server says INVALID + field handle). */
    static int messageRes(Account.ApiError e) {
        int r = messageRes(e.code);
        if (r != 0) return r;
        return "INVALID".equals(e.code) && "handle".equals(e.detail("field")) ? R.string.acct_err_handle_format : 0;
    }

    /** detail.suggestions / suggestions: free handles the server offers instead of a taken one. */
    static List<String> suggestions(JSONObject o) {
        List<String> out = new ArrayList<>();
        JSONArray a = o == null ? null : o.optJSONArray("suggestions");
        if (a != null) for (int i = 0; i < a.length(); i++) { String s = a.optString(i, ""); if (!s.isEmpty()) out.add(s); }
        return out;
    }

    /** /api/v1/features → reservedHandles, lowercased. */
    static List<String> reserved(JSONObject features) {
        List<String> out = new ArrayList<>();
        JSONArray a = features == null ? null : features.optJSONArray("reservedHandles");
        if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.optString(i, "").toLowerCase(Locale.ROOT));
        return out;
    }
}
