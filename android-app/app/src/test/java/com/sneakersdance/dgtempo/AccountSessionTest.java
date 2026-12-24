package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import android.content.Context;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Sign-up, the app-wide session, handle errors and the verification link
 * (docs/fix-plans/1-sign-up-verify-handles.md).
 */
public class AccountSessionTest {
    /** The app's store without the Keystore. */
    static final class Mem implements Session.Store {
        String token;
        final Map<String, Boolean> flags = new HashMap<>();
        public String loadToken() { return token; }
        public void saveToken(String t) { token = t; }
        public boolean flag(String k) { return Boolean.TRUE.equals(flags.get(k)); }
        public void setFlag(String k, boolean on) { flags.put(k, on); }
    }

    private Mem mem;
    private Session session;
    private final List<Session.Change> heard = new ArrayList<>();

    @Before public void setUp() {
        mem = new Mem();
        session = new Session(mem);
        session.listen(heard::add);
        Session.install(session);
    }

    @After public void tearDown() { Session.install(null); }

    // ---------------------------------------------------------------- one session

    @Test public void accountsShareOneSession() {
        Account a = new Account((Context) null), b = new Account((Context) null);
        assertFalse(a.signedIn());
        a.store("t1");
        assertTrue(b.signedIn());
        assertEquals("t1", b.token());
        assertEquals("t1", mem.token);
        b.clear();
        assertFalse(a.signedIn());
        assertNull(mem.token);
    }

    @Test public void listenersFireOncePerChange() {
        Account a = new Account((Context) null);
        a.store("t1");
        a.store("t1");                    // the same token again: nothing changed
        a.store("t2");
        a.clear();
        a.clear();
        assertEquals(Arrays.asList(Session.Change.SIGNED_IN, Session.Change.SWITCHED, Session.Change.SIGNED_OUT), heard);
    }

    @Test public void loadsTheSavedTokenOnce() {
        mem.token = "saved";
        Session s = new Session(mem);
        assertTrue(s.signedIn());
        mem.token = "changed behind its back";
        assertEquals("saved", s.token());
    }

    @Test public void anOld401DoesNotEndANewerSession() {
        session.store("new");
        session.clearIf("old");
        assertTrue(session.signedIn());
        session.clearIf("new");
        assertFalse(session.signedIn());
    }

    @Test public void unlistenStopsCalls() {
        List<Session.Change> other = new ArrayList<>();
        Session.Listener l = other::add;
        session.listen(l);
        session.store("x");
        session.unlisten(l);
        session.clear();
        assertEquals(1, other.size());
    }

    // ---------------------------------------------------------------- sign-up

    /** An Account whose server is a map of path → answer (or error). */
    static final class Fake extends Account {
        final List<String> calls = new ArrayList<>();
        final List<JSONObject> bodies = new ArrayList<>();
        boolean termsFail = true;
        Fake(Session s) { super(null, s); }
        @Override Reply call(String method, String path, JSONObject body) throws ApiError {
            calls.add(method + " " + path);
            bodies.add(body);
            if (path.equals("/api/auth/sign-up/email")) return new Reply(200, new JSONObject(), "tok");
            if (path.equals("/api/v1/me/accept-terms")) {
                if (termsFail) throw new ApiError(500, "HTTP_500", "");
                return new Reply(200, new JSONObject(), null);
            }
            throw new ApiError(404, "NOT_FOUND", path);
        }
    }

    @Test public void failingTermsLeavesTheMemberSignedInWithTermsPending() throws Exception {
        Fake f = new Fake(session);
        f.signUp("", "jane.doe+x@example.com", "0123456789");          // no exception
        assertTrue(f.signedIn());
        assertTrue(session.flag(Session.TERMS_PENDING));
        assertTrue(session.flag(Session.HANDLE_NOTICE));
        assertEquals(Arrays.asList(Session.Change.SIGNED_IN), heard);

        JSONObject up = f.bodies.get(0);
        assertEquals("jane.doe+x", up.getString("name"));             // empty name: the email's part before @
        assertEquals("/app/verified", up.getString("callbackURL"));

        f.termsFail = false;
        assertTrue(f.retryPendingTerms());                              // the next launch
        assertFalse(session.flag(Session.TERMS_PENDING));
        int n = f.calls.size();
        assertTrue(f.retryPendingTerms());                              // nothing pending: no call
        assertEquals(n, f.calls.size());
    }

    @Test public void termsAcceptedAtSignUpLeaveNothingPending() throws Exception {
        Fake f = new Fake(session);
        f.termsFail = false;
        f.signUp("Jane", "jane@example.com", "0123456789");
        assertEquals("Jane", f.bodies.get(0).getString("name"));
        assertFalse(session.flag(Session.TERMS_PENDING));
    }

    @Test public void signOutForgetsPendingFlags() {
        session.setFlag(Session.TERMS_PENDING, true);
        session.store("t");
        session.clear();
        assertFalse(session.flag(Session.TERMS_PENDING));
    }

    @Test public void defaultName() {
        assertEquals("jane.doe", Account.defaultName(" jane.doe@example.com "));
        assertEquals("dancer", Account.defaultName("@example.com"));
        assertEquals("nobody", Account.defaultName("nobody"));
    }

    // ---------------------------------------------------------------- handles

    @Test public void handleErrorCodesHaveTheirOwnMessages() throws Exception {
        assertEquals(R.string.acct_err_handle_format, Handles.messageRes("HANDLE_FORMAT"));
        assertEquals(R.string.acct_err_handle_reserved, Handles.messageRes("HANDLE_RESERVED"));
        assertEquals(R.string.acct_err_handle_taken, Handles.messageRes("HANDLE_TAKEN"));
        assertEquals(R.string.acct_err_handle_format, Handles.messageRes(Handles.FORMAT));
        assertEquals(R.string.acct_err_handle_reserved, Handles.messageRes(Handles.RESERVED));
        assertEquals(R.string.acct_err_handle_taken, Handles.messageRes(Handles.TAKEN));
        assertEquals(0, Handles.messageRes("LIMIT"));
        assertEquals(0, Handles.messageRes((String) null));
        Account.ApiError taken = Account.ApiError.from(409, new JSONObject("{\"error\":{\"code\":\"HANDLE_TAKEN\",\"message\":\"\","
                + "\"detail\":{\"field\":\"handle\",\"suggestions\":[\"dancer_7\",\"dancer2025\"]}}}"));
        assertEquals(R.string.acct_err_handle_taken, Handles.messageRes(taken));
        assertEquals(Arrays.asList("dancer_7", "dancer2025"), Handles.suggestions(taken.detail));
        // an older server: INVALID on the handle field
        Account.ApiError old = new Account.ApiError(400, "INVALID", "", new JSONObject().put("field", "handle"));
        assertEquals(R.string.acct_err_handle_format, Handles.messageRes(old));
        assertEquals(0, Handles.messageRes(new Account.ApiError(400, "INVALID", "", new JSONObject().put("field", "name"))));
    }

    @Test public void localHandleCheck() throws Exception {
        List<String> reserved = Handles.reserved(new JSONObject().put("reservedHandles", new JSONArray().put("admin").put("SneakersDance")));
        assertEquals(Handles.RESERVED, Handles.problem("admin", reserved));
        assertEquals(Handles.RESERVED, Handles.problem("@SneakersDance ", reserved));
        assertEquals(Handles.FORMAT, Handles.problem("ab", reserved));
        assertEquals(Handles.FORMAT, Handles.problem("jane.doe", reserved));
        assertEquals(Handles.FORMAT, Handles.problem("a23456789012345678901", reserved));
        assertNull(Handles.problem("Jane_Doe1", reserved));
        assertNull(Handles.problem("admin", null));                     // list not loaded yet: the server says so
        assertEquals("jane", Handles.normalize(" @@Jane "));
    }

    // ---------------------------------------------------------------- the verification link

    @Test public void verifyLinkWithToken() {
        VerifyLink l = VerifyLink.parse("https://www.sneakersdance.com/app/verify?token=abc.DEF-123");
        assertEquals(VerifyLink.Kind.TOKEN, l.kind);
        assertEquals("abc.DEF-123", l.value);
        l = VerifyLink.parse("https://sneakersdance.com/app/verify/?x=1&token=a%2Bb");
        assertEquals(VerifyLink.Kind.TOKEN, l.kind);
        assertEquals("a+b", l.value);
    }

    @Test public void verifyLinkWithError() {
        VerifyLink l = VerifyLink.parse("https://www.sneakersdance.com/app/verify?error=TOKEN_EXPIRED");
        assertEquals(VerifyLink.Kind.ERROR, l.kind);
        assertEquals("TOKEN_EXPIRED", l.value);
    }

    @Test public void verifiedInTheBrowser() {
        VerifyLink l = VerifyLink.parse("https://www.sneakersdance.com/app/verified");
        assertEquals(VerifyLink.Kind.VERIFIED, l.kind);
        assertNull(l.value);
        assertEquals(VerifyLink.Kind.VERIFIED, VerifyLink.parse("https://www.sneakersdance.com/app/verify?token=").kind);
    }

    @Test public void otherLinksAreIgnored() {
        assertNull(VerifyLink.parse(null));
        assertNull(VerifyLink.parse(""));
        assertNull(VerifyLink.parse("https://evil.example.com/app/verify?token=abc"));
        assertNull(VerifyLink.parse("https://sneakersdance.com.evil.com/app/verify?token=abc"));
        assertNull(VerifyLink.parse("http://www.sneakersdance.com/app/verify?token=abc"));
        assertNull(VerifyLink.parse("https://www.sneakersdance.com/app/verifyx?token=abc"));
        assertNull(VerifyLink.parse("https://www.sneakersdance.com/watch/abc"));
        assertNull(VerifyLink.parse("not a link"));
    }
}
