package com.sneakersdance.dgtempo;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The one sign-in of the whole app (docs/fix-plans/1-sign-up-verify-handles.md §2). Every
 * {@link Account} reads and writes the token here, so no screen can keep a stale copy: sign up on
 * the Account screen and the Videos, Groups and Me tabs see it at once. Listeners hear about
 * sign-in, sign-out (including a session the server ended) and a switch to another account; they
 * are called on the thread that made the change.
 */
final class Session {
    enum Change { SIGNED_IN, SIGNED_OUT, SWITCHED }

    interface Listener { void onSessionChanged(Change change); }

    /** Where the token and the session's flags live: encrypted prefs in the app, memory in tests. */
    interface Store {
        String loadToken();
        /** null removes it. */
        void saveToken(String token);
        boolean flag(String key);
        void setFlag(String key, boolean on);
    }

    /** accept-terms failed after sign-up: retried at the next launch. */
    static final String TERMS_PENDING = "terms_pending";
    /** Just signed up: tell the member their handle once /me answers. */
    static final String HANDLE_NOTICE = "handle_notice";

    private static Session instance;

    static synchronized Session get(Context c) {
        if (instance == null) instance = new Session(new KeystoreStore(c.getApplicationContext()));
        return instance;
    }

    /** Tests: use this session everywhere. */
    static synchronized void install(Session s) { instance = s; }

    private final Store store;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private boolean loaded = false;
    private String token;                  // decrypted, in memory only

    Session(Store store) { this.store = store; }

    synchronized String token() {
        if (!loaded) { token = store.loadToken(); loaded = true; }
        return token;
    }

    boolean signedIn() { return token() != null; }

    /** Saves a new token (null signs out) and tells the listeners if anything changed. */
    void store(String t) {
        Change change;
        synchronized (this) {
            String was = token();
            if (t == null ? was == null : t.equals(was)) return;
            token = t;
            store.saveToken(t);
            if (t == null) { store.setFlag(TERMS_PENDING, false); store.setFlag(HANDLE_NOTICE, false); }
            change = t == null ? Change.SIGNED_OUT : was == null ? Change.SIGNED_IN : Change.SWITCHED;
        }
        for (Listener l : listeners) l.onSessionChanged(change);
    }

    void clear() { store(null); }

    /** Signs out only if `t` is still the token (a 401 to an old session must not end a newer one). */
    void clearIf(String t) {
        synchronized (this) { if (t == null || !t.equals(token())) return; }
        store(null);
    }

    boolean flag(String key) { return store.flag(key); }

    void setFlag(String key, boolean on) { store.setFlag(key, on); }

    void listen(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    void unlisten(Listener l) { listeners.remove(l); }

    // ---------------------------------------------------------------- the app's store

    /** The token encrypted with a key that never leaves the Android Keystore; flags in the same prefs. */
    static final class KeystoreStore implements Store {
        private static final String KEY_ALIAS = "dgtempo_account", PREFS = "account";
        private final Context ctx;

        KeystoreStore(Context c) { ctx = c; }

        private SharedPreferences prefs() { return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

        private SecretKey key() throws Exception {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build());
            return g.generateKey();
        }

        @Override public String loadToken() {
            String blob = prefs().getString("token", null);
            if (blob == null) return null;
            try {
                byte[] all = Base64.decode(blob, Base64.NO_WRAP);
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
                return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
            } catch (Exception e) {
                prefs().edit().remove("token").apply();      // key lost (e.g. restored backup): sign in again
                return null;
            }
        }

        @Override public void saveToken(String t) {
            if (t == null) { prefs().edit().remove("token").apply(); return; }
            try {
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, key());
                byte[] iv = c.getIV(), enc = c.doFinal(t.getBytes(StandardCharsets.UTF_8));
                byte[] all = new byte[iv.length + enc.length];
                System.arraycopy(iv, 0, all, 0, iv.length);
                System.arraycopy(enc, 0, all, iv.length, enc.length);
                prefs().edit().putString("token", Base64.encodeToString(all, Base64.NO_WRAP)).apply();
            } catch (Exception e) {
                android.util.Log.w("Account", "keystore unavailable; staying signed in for this session only");
            }
        }

        @Override public boolean flag(String key) { return prefs().getBoolean(key, false); }

        @Override public void setFlag(String key, boolean on) { prefs().edit().putBoolean(key, on).apply(); }
    }
}
