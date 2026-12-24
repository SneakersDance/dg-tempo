package com.sneakersdance.dgtempo;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;


/**
 * One sneakersdance.com account for the website and the app (docs/dg-tempo/accounts.md in the
 * website repo). The app signs in with better-auth's own endpoints and keeps the bearer session
 * token encrypted with a key that never leaves the Android Keystore. Requests send no cookies, so
 * the server's browser origin check does not apply. The token is never logged.
 */
class Account {
    static final String BASE = "https://www.sneakersdance.com";
    /** App sign-ups send this as better-auth's callbackURL: the email then links to /app/verify, an App Link back here. */
    static final String APP_CALLBACK = "/app/verified";

    /** A failed call: `code` is the server's error code (or HTTP / NETWORK), used to pick a translated message. */
    static final class ApiError extends Exception {
        final int status; final String code;
        /** The server's `detail`, e.g. {limit: "posts_per_day"} for LIMIT or {field: "name"} for INVALID; may be null. */
        final JSONObject detail;
        ApiError(int status, String code, String message) { this(status, code, message, null); }
        ApiError(int status, String code, String message, JSONObject detail) { super(message); this.status = status; this.code = code; this.detail = detail; }

        /** From an error answer: `{ error: { code, message, detail? } }` (better-auth answers `{ code, message }`). */
        static ApiError from(int status, JSONObject j) {
            JSONObject err = j == null ? null : j.optJSONObject("error");
            if (err != null) return new ApiError(status, err.optString("code", "HTTP_" + status), err.optString("message", ""), err.optJSONObject("detail"));
            return new ApiError(status, j == null ? "HTTP_" + status : j.optString("code", "HTTP_" + status), j == null ? "" : j.optString("message", ""));
        }

        /** detail[key] as text, or null. */
        String detail(String key) { return detail == null || detail.isNull(key) ? null : detail.optString(key, null); }
    }

    private final Context ctx;
    private final Session session;      // the app's one sign-in, shared by every Account

    Account(Context c) { this(c == null ? null : c.getApplicationContext(), Session.get(c)); }

    /** Tests: no Context (nothing here touches it unless push or Lang is reached). */
    Account(Context appCtx, Session s) { ctx = appCtx; session = s; }

    boolean signedIn() { return session.signedIn(); }

    String token() { return session.token(); }

    void store(String t) { session.store(t); }

    void clear() { session.clear(); }

    Session session() { return session; }

    // ---------------------------------------------------------------- HTTP

    static final class Reply {
        final int status; final JSONObject json; final String authToken;
        /** The answer's ETag (weak or strong, as sent), or null. */
        final String etag;
        Reply(int s, JSONObject j, String t) { this(s, j, t, null); }
        Reply(int s, JSONObject j, String t, String e) { status = s; json = j; authToken = t; etag = e; }
        boolean notModified() { return status == 304; }
    }

    /** Blocking JSON call. Throws ApiError with the server's code on any non-2xx answer. */
    Reply call(String method, String path, JSONObject body) throws ApiError { return call(method, path, body, null); }

    /**
     * Like call, with If-None-Match: a 304 (no body) comes back as a Reply with status 304 and an
     * empty json, not as an error. The app keeps its own copy, so the HTTP cache stays off.
     */
    Reply call(String method, String path, JSONObject body, String ifNoneMatch) throws ApiError {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BASE + path).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "DGTempo");          // like the update check: no phone model
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Accept-Language", Lang.tag(ctx));
            String token = session.token();
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            if (ifNoneMatch != null) c.setRequestProperty("If-None-Match", ifNoneMatch);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int st = c.getResponseCode();
            if (st == 304) return new Reply(304, new JSONObject(), null, c.getHeaderField("ETag"));
            InputStream in = st >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : read(in);
            JSONObject j;
            try { j = text.isEmpty() ? new JSONObject() : new JSONObject(text); } catch (JSONException e) { j = new JSONObject(); }
            if (st == 401 && token != null && !path.startsWith("/api/auth/sign-in")) session.clearIf(token);   // session ended
            if (st >= 400) throw ApiError.from(st, j);
            return new Reply(st, j, c.getHeaderField("set-auth-token"), c.getHeaderField("ETag"));
        } catch (IOException e) {
            throw new ApiError(0, "NETWORK", e.getMessage());
        } finally { if (c != null) c.disconnect(); }
    }

    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int r; (r = in.read(buf)) > 0; ) b.write(buf, 0, r);
        return b.toString("UTF-8");
    }

    // ---------------------------------------------------------------- account

    /**
     * Never fails once the token is stored: the Terms step and push registration are best-effort,
     * and a failed Terms step is retried at the next launch (retryPendingTerms). An empty name
     * becomes the email's part before @, as the website does; the server picks the default handle.
     */
    void signUp(String name, String email, String password) throws ApiError, JSONException {
        String n = name == null || name.trim().isEmpty() ? defaultName(email) : name.trim();
        Reply r = call("POST", "/api/auth/sign-up/email", new JSONObject().put("name", n).put("email", email)
                .put("password", password).put("callbackURL", APP_CALLBACK));
        if (r.authToken == null) throw new ApiError(r.status, "NO_TOKEN", "");
        session.setFlag(Session.TERMS_PENDING, true);                      // the form had the 18+ and Terms boxes ticked
        session.setFlag(Session.HANDLE_NOTICE, true);
        store(r.authToken);
        retryPendingTerms();
        registerPush();
    }

    void signIn(String email, String password) throws ApiError, JSONException {
        Reply r = call("POST", "/api/auth/sign-in/email", new JSONObject().put("email", email).put("password", password));
        if (r.authToken == null) throw new ApiError(r.status, "NO_TOKEN", "");
        store(r.authToken);
        registerPush();
    }

    /** Blocking. Accepts the Terms if sign-up could not; true when nothing is pending any more. */
    boolean retryPendingTerms() {
        if (!signedIn() || !session.flag(Session.TERMS_PENDING)) return true;
        try { acceptTerms(); session.setFlag(Session.TERMS_PENDING, false); return true; }
        catch (ApiError e) { return false; }
    }

    private void registerPush() {
        try { if (ctx != null) Push.register(ctx); } catch (Throwable ignored) {}
    }

    /** "jane.doe@example.com" → "jane.doe": the display name when the member leaves it empty. */
    static String defaultName(String email) {
        String e = email == null ? "" : email.trim();
        int at = e.indexOf('@');
        String p = at >= 0 ? e.substring(0, at) : e;
        return p.isEmpty() ? "dancer" : p;
    }

    /** Blocking (call off the main thread). This phone stops getting pushes first, while the session still works. */
    void signOut() {
        Push.unregister(ctx, this);
        try { call("POST", "/api/auth/sign-out", new JSONObject()); } catch (ApiError ignored) {}
        clear();
    }

    /** This phone's FCM token for the signed-in member (Push). */
    void registerPushDevice(String token) throws ApiError {
        try { call("POST", "/api/v1/push/devices", new JSONObject().put("token", token)); }
        catch (JSONException e) { throw new ApiError(0, "INVALID", e.getMessage()); }
    }

    void unregisterPushDevice(String token) throws ApiError {
        try { call("DELETE", "/api/v1/push/devices", new JSONObject().put("token", token)); }
        catch (JSONException e) { throw new ApiError(0, "INVALID", e.getMessage()); }
    }

    JSONObject me() throws ApiError { return call("GET", "/api/v1/me", null).json; }

    void acceptTerms() throws ApiError { call("POST", "/api/v1/me/accept-terms", new JSONObject()); }

    void updateProfile(String name, String handle, String bio) throws ApiError, JSONException {
        JSONObject b = new JSONObject();
        if (name != null) b.put("name", name);
        if (handle != null && !handle.isEmpty()) b.put("handle", handle);
        if (bio != null) b.put("bio", bio);
        call("PATCH", "/api/v1/me", b);
    }

    void resendVerification(String email) throws ApiError, JSONException {
        call("POST", "/api/auth/send-verification-email", new JSONObject().put("email", email).put("callbackURL", APP_CALLBACK));
    }

    /** The token from an /app/verify link (VerifyLink). Errors: TOKEN_EXPIRED, TOKEN_INVALID. */
    void verifyEmail(String token) throws ApiError, JSONException {
        call("POST", "/api/v1/me/verify-email", new JSONObject().put("token", token));
    }

    /** {available, problem: null|"format"|"reserved"|"taken", suggestions?}. */
    JSONObject handleAvailability(String handle) throws ApiError {
        try { return call("GET", "/api/v1/handles/" + java.net.URLEncoder.encode(handle, "UTF-8"), null).json; }
        catch (java.io.UnsupportedEncodingException e) { throw new ApiError(0, "INVALID", e.getMessage()); }
    }

    /** The site's switches and the reserved handles: {…, reservedHandles: [...]}. */
    JSONObject features() throws ApiError { return call("GET", "/api/v1/features", null).json; }

    // ---------------------------------------------------------------- sharing

    JSONObject consent() throws ApiError { return call("GET", "/api/v1/tempo/consent", null).json; }

    /** Starts an upload: returns {id, uploadUrl}. */
    JSONObject startUpload(JSONObject body) throws ApiError { return call("POST", "/api/v1/tempo/uploads", body).json; }

    void refresh(String videoId) throws ApiError { call("POST", "/api/v1/tempo/videos/" + videoId + "/refresh", new JSONObject()); }

    /** A fresh upload address for an unfinished upload whose address expired: {id, uploadUrl}. */
    JSONObject renewUploadUrl(String videoId, long sizeBytes, String fileName) throws ApiError {
        try {
            return call("POST", "/api/v1/tempo/videos/" + videoId + "/upload-url",
                    new JSONObject().put("sizeBytes", sizeBytes).put("fileName", fileName)).json;
        } catch (JSONException e) { throw new ApiError(0, "INVALID", e.getMessage()); }
    }

    void deleteVideo(String videoId) throws ApiError { call("DELETE", "/api/v1/tempo/videos/" + videoId, null); }

    /** One page of a list: "feed", "saved" or "mine". {items, nextCursor, …}. */
    JSONObject videos(String list, String cursor) throws ApiError { return videos(list, null, cursor); }

    /** category: "chalk_cage", "video" or null (all); only the feed filters by it. */
    JSONObject videos(String list, String category, String cursor) throws ApiError {
        return call("GET", TempoCategory.listPath(list, category, cursor), null).json;
    }

    /** Page 1 of a list with the cached copy's ETag (null: none); a 304 means the cached copy is current. */
    Reply videosPage1(String list, String category, String etag) throws ApiError {
        return call("GET", TempoCategory.listPath(list, category, null), null, etag);
    }

    JSONObject video(String id) throws ApiError { return call("GET", "/api/v1/tempo/videos/" + id, null).json; }

    /** Short-lived signed HLS address. */
    String playback(String id) throws ApiError {
        return call("POST", "/api/v1/tempo/videos/" + id + "/playback", new JSONObject()).json.optString("hls", null);
    }

    void setSaved(String id, boolean saved) throws ApiError { call(saved ? "PUT" : "DELETE", "/api/v1/tempo/videos/" + id + "/save", saved ? new JSONObject() : null); }

    /** {unlocked, granted:[{title, slug, at}], pending:[…]}. */
    JSONObject unlocks() throws ApiError { return call("GET", "/api/v1/tempo/unlocks", null).json; }
}
