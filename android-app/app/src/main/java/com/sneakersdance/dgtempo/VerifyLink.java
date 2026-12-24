package com.sneakersdance.dgtempo;

import java.net.URI;
import java.net.URLDecoder;

/**
 * The verification email's App Link (docs/fix-plans/1-sign-up-verify-handles.md §1):
 * https://www.sneakersdance.com/app/verify?token=… verifies here, and /app/verified (the browser
 * page's "Open DG Tempo" button, the email already verified there) just refreshes /me. Pure, so
 * it is unit-tested; MainActivity passes the intent's data string.
 */
final class VerifyLink {
    enum Kind { TOKEN, ERROR, VERIFIED }

    final Kind kind;
    /** The token (TOKEN) or the error code from ?error= (ERROR); null for VERIFIED. */
    final String value;

    private VerifyLink(Kind k, String v) { kind = k; value = v; }

    /** null when the link is not ours (another host, path or scheme, or no link at all). */
    static VerifyLink parse(String data) {
        if (data == null || data.isEmpty()) return null;
        URI u;
        try { u = new URI(data); } catch (Exception e) { return null; }
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
        if (!"https".equalsIgnoreCase(u.getScheme()) || !(host.equals("www.sneakersdance.com") || host.equals("sneakersdance.com"))) return null;
        String path = u.getPath() == null ? "" : u.getPath();
        while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        boolean verify = path.equals("/app/verify"), verified = path.equals("/app/verified");
        if (!verify && !verified) return null;
        String token = param(u.getRawQuery(), "token"), error = param(u.getRawQuery(), "error");
        if (error != null) return new VerifyLink(Kind.ERROR, error);
        if (token != null) return new VerifyLink(Kind.TOKEN, token);
        return new VerifyLink(Kind.VERIFIED, null);
    }

    private static String param(String query, String name) {
        if (query == null) return null;
        for (String kv : query.split("&")) {
            int eq = kv.indexOf('=');
            String k = eq < 0 ? kv : kv.substring(0, eq);
            if (!k.equals(name)) continue;
            try {
                String v = URLDecoder.decode(eq < 0 ? "" : kv.substring(eq + 1), "UTF-8").trim();
                return v.isEmpty() ? null : v;
            } catch (Exception e) { return null; }
        }
        return null;
    }
}
