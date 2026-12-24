package com.sneakersdance.dgtempo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The question bank's pure parts (tested in TriviaGameTest): reading the API's question objects, merging a
 * `?since=` sync into the local copy, the offline edit queue, the limits, and picking the next question without
 * repeats. The API (website): GET/POST /api/v1/trivia/questions, PATCH/DELETE /api/v1/trivia/questions/{id}.
 */
final class TriviaStore {
    private TriviaStore() {}

    static final String[] TOPICS = {"science", "technology", "engineering", "math", "other"};
    /** What the player can choose to play: the four STEM topics and their own questions. */
    static final String[] PLAY_TOPICS = {"science", "technology", "engineering", "math", "mine"};
    static final String[] DIFFICULTIES = {"easy", "medium", "hard"};
    static final String ANY = "any";
    static final int MAX_QUESTION = 300, MAX_ANSWER = 120, MAX_EXPLANATION = 300, MAX_OWN = 1000;
    /** Bundled built-ins (assets/trivia/builtin.json) have ids like this; the first full sync replaces them. */
    static final String BUNDLED = "bundled-";
    static final String LOCAL = "local-";

    /** "zh" for the Chinese app languages, else "en": the bank has these two for now. */
    /** Question languages, the same list as the server's TRIVIA_LOCALES (src/lib/trivia/rules.ts). */
    static final String[] LOCALES = {"en", "zh", "zh-Hant", "ar", "bn", "de", "es", "fa", "fil", "fr", "ha", "hi", "id", "it",
            "ja", "ko", "mr", "pa", "pt", "ru", "sw", "ta", "te", "th", "tr", "ur", "vi"};

    /** The question language for an app language tag (zh-CN → zh, zh-TW / zh-HK → zh-Hant, in → id); English otherwise. */
    static String locale(String appTag) {
        String t = appTag == null ? "" : appTag.replace('_', '-').toLowerCase(java.util.Locale.ROOT);
        if (t.matches("zh-(tw|hk|mo|hant).*")) return "zh-Hant";
        String base = t.split("-")[0];
        if (base.equals("in")) return "id";
        if (base.equals("tl")) return "fil";
        for (String l : LOCALES) if (l.equals(base)) return l;
        return "en";
    }

    /** Chinese and Japanese: full-width punctuation and a slower reading estimate. */
    static boolean cjk(String loc) { return loc != null && (loc.startsWith("zh") || loc.equals("ja")); }

    /** The speech engine's language for a question language. */
    static java.util.Locale ttsLocale(String loc) {
        if ("zh".equals(loc)) return java.util.Locale.SIMPLIFIED_CHINESE;
        if ("zh-Hant".equals(loc)) return java.util.Locale.TRADITIONAL_CHINESE;
        if (loc == null || "en".equals(loc)) return java.util.Locale.US;
        return java.util.Locale.forLanguageTag(loc);
    }

    static boolean mine(JSONObject o) { return "me".equals(o.optString("owner")); }

    /** A question for the game, or null if the object is deleted or not usable. */
    static TriviaGame.Q parse(JSONObject o) {
        if (o == null || o.optBoolean("deleted")) return null;
        JSONArray ch = o.optJSONArray("choices");
        int c = o.optInt("correct", -1);
        String q = o.optString("question", "").trim();
        if (ch == null || ch.length() != 3 || c < 0 || c > 2 || q.isEmpty()) return null;
        String[] choices = new String[3];
        for (int i = 0; i < 3; i++) { choices[i] = ch.optString(i, "").trim(); if (choices[i].isEmpty()) return null; }
        String ex = o.isNull("explanation") ? null : o.optString("explanation", "").trim();
        return new TriviaGame.Q(o.optString("id"), o.optString("topic", "other"), o.optString("difficulty", "medium"),
                o.optString("locale", "en"), q, choices, c, ex == null || ex.isEmpty() ? null : ex);
    }

    /** The local copy after a sync: changed questions replace theirs, deleted ones go. Order: as before, new ones last. */
    static List<JSONObject> merge(Collection<JSONObject> local, JSONArray incoming) {
        Map<String, JSONObject> m = new LinkedHashMap<>();
        for (JSONObject o : local) m.put(o.optString("id"), o);
        if (incoming != null) for (int i = 0; i < incoming.length(); i++) {
            JSONObject o = incoming.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id");
            if (o.optBoolean("deleted")) m.remove(id); else m.put(id, o);
        }
        return new ArrayList<>(m.values());
    }

    /** After the first full sync from the server the bundled copies are not needed any more. */
    static List<JSONObject> dropBundled(Collection<JSONObject> local) {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject o : local) if (!o.optString("id").startsWith(BUNDLED)) out.add(o);
        return out;
    }

    /** The questions a game can ask, from the chosen topics ("mine" = all own questions) and difficulty ("any"). */
    static List<TriviaGame.Q> pool(Collection<JSONObject> all, Set<String> topics, String difficulty) {
        List<TriviaGame.Q> out = new ArrayList<>();
        for (JSONObject o : all) {
            TriviaGame.Q q = parse(o);
            if (q == null) continue;
            boolean own = mine(o);
            if (own ? !topics.contains("mine") : !topics.contains(q.topic)) continue;
            if (!ANY.equals(difficulty) && difficulty != null && !difficulty.equals(q.difficulty)) continue;
            out.add(q);
        }
        return out;
    }

    /** A random question not asked yet; null when every one in the pool has been asked. */
    static TriviaGame.Q next(List<TriviaGame.Q> pool, Set<String> seen, Random rng) {
        List<TriviaGame.Q> left = new ArrayList<>();
        for (TriviaGame.Q q : pool) if (!seen.contains(q.id)) left.add(q);
        return left.isEmpty() ? null : left.get(rng.nextInt(left.size()));
    }

    /** Checks a question against the server's rules: null if fine, else the field at fault (question, choices, explanation). */
    static String invalid(String question, String[] choices, String explanation) {
        if (question == null || question.trim().isEmpty() || question.trim().length() > MAX_QUESTION) return "question";
        if (choices == null || choices.length != 3) return "choices";
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String c : choices) {
            if (c == null || c.trim().isEmpty() || c.trim().length() > MAX_ANSWER) return "choices";
            if (!seen.add(c.trim().toLowerCase(java.util.Locale.ROOT))) return "choices";
        }
        if (explanation != null && explanation.trim().length() > MAX_EXPLANATION) return "explanation";
        return null;
    }

    /** The body of a create / edit. */
    static JSONObject body(String locale, String topic, String difficulty, String question, String[] choices, int correct, String explanation) {
        try {
            JSONObject b = new JSONObject().put("locale", locale).put("topic", topic).put("difficulty", difficulty)
                    .put("question", question.trim()).put("correct", correct);
            JSONArray a = new JSONArray();
            for (String c : choices) a.put(c.trim());
            b.put("choices", a);
            b.put("explanation", explanation == null || explanation.trim().isEmpty() ? JSONObject.NULL : explanation.trim());
            return b;
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    // ---- offline queue ---------------------------------------------------------------------------------

    /** One edit waiting to be sent: create (id = the local id), update or delete. */
    static final class Op {
        final String type, id; JSONObject body;
        Op(String type, String id, JSONObject body) { this.type = type; this.id = id; this.body = body; }
        JSONObject json() {
            try { return new JSONObject().put("type", type).put("id", id).put("body", body == null ? JSONObject.NULL : body); }
            catch (JSONException e) { throw new IllegalStateException(e); }
        }
        static Op from(JSONObject o) { return new Op(o.optString("type"), o.optString("id"), o.optJSONObject("body")); }
    }

    static void queueCreate(List<Op> q, String localId, JSONObject body) { q.add(new Op("create", localId, body)); }

    /** An edit: folded into a waiting create or edit of the same question; the latest edit wins. */
    static void queueUpdate(List<Op> q, String id, JSONObject body) {
        for (Op o : q) if (o.id.equals(id) && ("create".equals(o.type) || "update".equals(o.type))) { o.body = mergeBody(o.body, body); return; }
        q.add(new Op("update", id, body));
    }

    /** A delete: a question never sent just disappears from the queue; otherwise its waiting edits are dropped. */
    static void queueDelete(List<Op> q, String id) {
        boolean created = false;
        for (int i = q.size() - 1; i >= 0; i--) {
            Op o = q.get(i);
            if (!o.id.equals(id)) continue;
            if ("create".equals(o.type)) created = true;
            q.remove(i);
        }
        if (!created && !id.startsWith(LOCAL)) q.add(new Op("delete", id, null));
    }

    private static JSONObject mergeBody(JSONObject a, JSONObject b) {
        JSONObject out = new JSONObject();
        try {
            if (a != null) for (java.util.Iterator<String> k = a.keys(); k.hasNext(); ) { String key = k.next(); out.put(key, a.get(key)); }
            if (b != null) for (java.util.Iterator<String> k = b.keys(); k.hasNext(); ) { String key = k.next(); out.put(key, b.get(key)); }
        } catch (JSONException e) { throw new IllegalStateException(e); }
        return out;
    }

    /** A local question object (owner me) shown at once while its create waits. */
    static JSONObject localQuestion(String id, JSONObject body, String nowIso) {
        JSONObject o = mergeBody(body, null);
        try { o.put("id", id).put("owner", "me").put("updatedAt", nowIso).put("deleted", false); }
        catch (JSONException e) { throw new IllegalStateException(e); }
        return o;
    }
}
