package com.sneakersdance.dgtempo;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The phone's copy of the trivia questions, one per language (files/trivia/questions_<en|zh>.json), kept in step
 * with the server by `GET /api/v1/trivia/questions?since=`; the member's own edits (create / edit / delete) go out
 * at once, or wait in files/trivia/queue.json until the phone is online. Signed out: built-ins only. First launch
 * offline: the bundled set in assets/trivia/builtin.json. The "seen" list (no repeats until all are asked) is kept
 * in files/trivia/seen.json. Blocking calls: run off the main thread. The pure parts are in TriviaStore.
 */
final class TriviaBank {
    private final Context ctx;
    private final File dir;
    private final Object lock = new Object();
    private String locale;
    private List<JSONObject> items = new ArrayList<>();
    private String syncedAt;                         // the server's `now` of the last sync, null = never
    private final List<TriviaStore.Op> queue = new ArrayList<>();
    private final Set<String> seen = new LinkedHashSet<>();
    volatile String lastError;                       // "NETWORK", "UNAUTHORIZED", ... from the last sync / send, null = fine

    TriviaBank(Context c) {
        ctx = c.getApplicationContext();
        dir = new File(ctx.getFilesDir(), "trivia");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        loadQueue();
        loadSeen();
    }

    /** Switch to a language's copy (TriviaStore.LOCALES), loading it (or the bundled set) if needed. */
    void use(String loc) {
        synchronized (lock) {
            if (loc.equals(locale)) return;
            locale = loc;
            items = new ArrayList<>(); syncedAt = null;
            JSONObject f = readJson(file());
            if (f != null) {
                JSONArray a = f.optJSONArray("questions");
                if (a != null) for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) items.add(a.optJSONObject(i));
                syncedAt = f.isNull("syncedAt") ? null : f.optString("syncedAt", null);
            }
            if (items.isEmpty() && syncedAt == null) items = bundled(loc);
            // Only en and zh are bundled: until the first sync brings this language, play the English set.
            if (items.isEmpty() && syncedAt == null) items = bundled("en");
        }
    }

    String locale() { synchronized (lock) { return locale; } }

    private File file() { return new File(dir, "questions_" + locale + ".json"); }

    private List<JSONObject> bundled(String loc) {
        List<JSONObject> out = new ArrayList<>();
        try (InputStream in = ctx.getAssets().open("trivia/builtin.json")) {
            JSONArray a = new JSONObject(Account.read(in)).optJSONArray("questions");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && loc.equals(o.optString("locale"))) out.add(o);
            }
        } catch (Exception e) { android.util.Log.w("TriviaBank", "bundled questions", e); }
        return out;
    }

    /** Everything in this language (built-ins and own), for the game and the lists. */
    List<JSONObject> all() { synchronized (lock) { return new ArrayList<>(items); } }

    /** The member's own questions, newest edit first. */
    List<JSONObject> mine() {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject o : all()) if (TriviaStore.mine(o)) out.add(o);
        out.sort((x, y) -> y.optString("updatedAt").compareTo(x.optString("updatedAt")));
        return out;
    }

    int pending() { synchronized (lock) { return queue.size(); } }

    // ---- seen: no repeats until every chosen question has been asked

    boolean seen(String id) { synchronized (lock) { return seen.contains(id); } }
    Set<String> seenSet() { synchronized (lock) { return new LinkedHashSet<>(seen); } }
    void markSeen(String id) { synchronized (lock) { seen.add(id); } saveSeen(); }
    /** The chosen questions are used up: start over (they may repeat now). */
    void forget(List<TriviaGame.Q> pool) { synchronized (lock) { for (TriviaGame.Q q : pool) seen.remove(q.id); } saveSeen(); }

    // ---- sync

    /** Sends waiting edits, then fetches what changed since the last sync. @return true if the server answered */
    boolean sync() {
        Account acct = new Account(ctx);
        flush(acct);
        String loc, since;
        synchronized (lock) { loc = locale; since = syncedAt; }
        if (loc == null) return false;
        try {
            String path = "/api/v1/trivia/questions?locale=" + loc + (since != null ? "&since=" + java.net.URLEncoder.encode(since, "UTF-8") : "");
            JSONObject r = acct.call("GET", path, null).json;
            synchronized (lock) {
                if (!loc.equals(locale)) return true;               // language switched meanwhile: that copy syncs next time
                List<JSONObject> base = since == null ? TriviaStore.dropBundled(items) : items;
                items = TriviaStore.merge(base, r.optJSONArray("questions"));
                syncedAt = r.optString("now", syncedAt);
                save();
            }
            lastError = null;
            return true;
        } catch (Account.ApiError e) {
            lastError = e.code;
            return false;
        } catch (java.io.UnsupportedEncodingException e) { return false; }
    }

    /** Signed in or out changed: own questions of the old account must not linger. Next sync fetches everything. */
    void resetSync() {
        synchronized (lock) {
            List<JSONObject> keep = new ArrayList<>();
            for (JSONObject o : items) if (!TriviaStore.mine(o)) keep.add(o);
            items = keep; syncedAt = null; queue.clear();
            save(); saveQueue();
        }
    }

    private void flush(Account acct) {
        if (!acct.signedIn()) return;
        while (true) {
            TriviaStore.Op op;
            synchronized (lock) { if (queue.isEmpty()) return; op = queue.get(0); }
            try {
                if ("create".equals(op.type)) {
                    JSONObject q = acct.call("POST", "/api/v1/trivia/questions", op.body).json.optJSONObject("question");
                    synchronized (lock) { replace(op.id, q); renameQueued(op, q == null ? null : q.optString("id")); }
                } else if ("update".equals(op.type)) {
                    JSONObject q = acct.call("PATCH", "/api/v1/trivia/questions/" + op.id, op.body).json.optJSONObject("question");
                    synchronized (lock) { if (q != null) replace(op.id, q); }
                } else {
                    acct.call("DELETE", "/api/v1/trivia/questions/" + op.id, null);
                }
            } catch (Account.ApiError e) {
                lastError = e.code;
                if ("NETWORK".equals(e.code) || e.status >= 500 || e.status == 401 || e.status == 429) return;   // try again later
                // INVALID / NOT_FOUND / LIMIT: the server will never take it; drop it so the rest can go
                if ("create".equals(op.type)) synchronized (lock) { replace(op.id, null); }
            }
            synchronized (lock) { queue.remove(op); save(); saveQueue(); }
        }
    }

    private void replace(String id, JSONObject with) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).optString("id").equals(id)) {
            if (with == null) items.remove(i); else items.set(i, with);
            return;
        }
        if (with != null) items.add(with);
    }

    /** A create got its server id: waiting edits of the local copy now go to that id. */
    private void renameQueued(TriviaStore.Op created, String to) {
        if (to == null) return;
        for (int i = 0; i < queue.size(); i++) {
            TriviaStore.Op o = queue.get(i);
            if (o != created && o.id.equals(created.id)) queue.set(i, new TriviaStore.Op(o.type, to, o.body));
        }
    }

    // ---- own questions (queued, then sent by sync())

    String create(JSONObject body) {
        String id = TriviaStore.LOCAL + java.util.UUID.randomUUID();
        synchronized (lock) {
            items.add(TriviaStore.localQuestion(id, body, nowIso()));
            TriviaStore.queueCreate(queue, id, body);
            save(); saveQueue();
        }
        return id;
    }

    void update(String id, JSONObject body) {
        synchronized (lock) {
            for (int i = 0; i < items.size(); i++) if (items.get(i).optString("id").equals(id)) {
                JSONObject o = TriviaStore.localQuestion(id, body, nowIso());
                items.set(i, o);
            }
            TriviaStore.queueUpdate(queue, id, body);
            save(); saveQueue();
        }
    }

    void delete(String id) {
        synchronized (lock) {
            replace(id, null);
            TriviaStore.queueDelete(queue, id);
            save(); saveQueue();
        }
    }

    int ownCount() { return mine().size(); }

    private static String nowIso() {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.ROOT);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date());
    }

    // ---- files

    private void save() {
        try {
            JSONArray a = new JSONArray();
            for (JSONObject o : items) a.put(o);
            writeJson(file(), new JSONObject().put("syncedAt", syncedAt == null ? JSONObject.NULL : syncedAt).put("questions", a));
        } catch (JSONException e) { android.util.Log.w("TriviaBank", "save", e); }
    }

    private void loadQueue() {
        JSONObject f = readJson(new File(dir, "queue.json"));
        JSONArray a = f == null ? null : f.optJSONArray("ops");
        if (a != null) for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) queue.add(TriviaStore.Op.from(a.optJSONObject(i)));
    }

    private void saveQueue() {
        try {
            JSONArray a = new JSONArray();
            for (TriviaStore.Op o : queue) a.put(o.json());
            writeJson(new File(dir, "queue.json"), new JSONObject().put("ops", a));
        } catch (JSONException e) { android.util.Log.w("TriviaBank", "queue", e); }
    }

    private void loadSeen() {
        JSONObject f = readJson(new File(dir, "seen.json"));
        JSONArray a = f == null ? null : f.optJSONArray("ids");
        if (a != null) for (int i = 0; i < a.length(); i++) seen.add(a.optString(i));
    }

    private void saveSeen() {
        try {
            JSONArray a = new JSONArray();
            synchronized (lock) { for (String s : seen) a.put(s); }
            writeJson(new File(dir, "seen.json"), new JSONObject().put("ids", a));
        } catch (JSONException e) { android.util.Log.w("TriviaBank", "seen", e); }
    }

    private static JSONObject readJson(File f) {
        if (!f.exists()) return null;
        try (InputStream in = new FileInputStream(f)) { return new JSONObject(Account.read(in)); }
        catch (Exception e) { return null; }
    }

    private static void writeJson(File f, JSONObject o) {
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
        catch (Exception e) { android.util.Log.w("TriviaBank", "write " + f.getName(), e); return; }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(f);
    }
}
