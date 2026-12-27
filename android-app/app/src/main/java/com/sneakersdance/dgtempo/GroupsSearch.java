package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Search (GET /api/v1/search) from the header of the Groups and Messages tabs: one field, and
 * chips for All · Members · Groups · Posts · Listings (only the sections the site has open for me).
 * It searches once typing pauses (400 ms) or on the keyboard's search key, from 2 characters.
 * "All" shows the first few of each section with "See all"; one type pages with "Load more".
 * Answers to an older query are dropped (SearchQuery.Guard). Taps open the usual screens.
 */
final class GroupsSearch extends GroupsScreen {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SearchQuery.Guard guard = new SearchQuery.Guard();
    private final Runnable debounced = this::go;
    private EditText field;
    private LinearLayout chipRow;
    private ScrollView scroll;
    private String type = SearchQuery.ALL;
    /** The sections of the last answer; null until one came (then every chip shows). */
    private GroupsApi.SearchResult sections;

    /** Members only, no chips (the Messages tab's magnifier, 2026-12-27: find someone to talk to). */
    private final boolean membersOnly;

    GroupsSearch(GroupsTab t) { this(t, false); }

    GroupsSearch(GroupsTab t, boolean membersOnly) {
        super(t);
        this.membersOnly = membersOnly;
        if (membersOnly) type = SearchQuery.MEMBERS;
    }

    @Override CharSequence title() { return a.getString(membersOnly ? R.string.gr_members : R.string.gr_search); }

    @Override View make() {
        LinearLayout root = ui.vertical();
        LinearLayout top = ui.vertical();
        top.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), 0);
        field = ui.field(top, membersOnly ? R.string.dc_search_hint : R.string.se_hint, false, SearchQuery.MAX_CHARS, null);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setOnEditorActionListener((v, id, ev) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            h.removeCallbacks(debounced);
            hideKeyboard();
            go();
            return true;
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                h.removeCallbacks(debounced);
                if (!guard.same(s.toString(), type)) h.postDelayed(debounced, SearchQuery.DEBOUNCE_MS);
            }
        });
        chipRow = ui.vertical();
        top.addView(chipRow);
        chips();
        root.addView(top);

        scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        body = ui.vertical();
        body.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(16));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        field.requestFocus();
        field.postDelayed(() -> {
            InputMethodManager im = (InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (im != null && alive) im.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        }, 200);
        return root;
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(field.getWindowToken(), 0);
    }

    /** All, then each section the last answer says is open. */
    private void chips() {
        chipRow.removeAllViews();
        if (membersOnly) return;
        List<String> types = SearchQuery.shown(sections);
        String[] v = types.toArray(new String[0]), l = new String[v.length];
        for (int i = 0; i < v.length; i++) l[i] = label(v[i]);
        ui.chips(chipRow, v, l, type, this::show);
    }

    private String label(String t) {
        switch (t) {
            case SearchQuery.MEMBERS: return a.getString(R.string.gr_members);
            case SearchQuery.GROUPS: return a.getString(R.string.tab_groups);
            case SearchQuery.POSTS: return a.getString(R.string.gr_posts);
            case SearchQuery.LISTINGS: return a.getString(R.string.li_listings);
            default: return a.getString(R.string.gr_filter_all);
        }
    }

    /** Another chip, or "See all" on a section. */
    private void show(String t) {
        if (t.equals(type)) return;
        type = t;
        chips();
        h.removeCallbacks(debounced);
        go();
    }

    /** A new search with what is typed now (reload clears the results and calls load). */
    private void go() { if (alive) reload(); }

    @Override void onClosed() { h.removeCallbacksAndMessages(null); }

    @Override void load() {
        String q = field.getText().toString();
        final int ticket = guard.start(q, type);
        scroll.scrollTo(0, 0);
        if (!SearchQuery.searchable(q)) {
            if (!SearchQuery.clean(q).isEmpty()) empty(body, R.string.se_min_chars);
            return;
        }
        final String query = SearchQuery.clean(q), t = type;
        View sp = spinner(body);
        run(() -> api.search(query, t, null), r -> {
            if (!guard.fresh(ticket)) return;
            body.removeView(sp);
            sectionsFrom(r);
            if (!type.equals(t)) return;               // that section isn't open: chips() switched to All
            if (r.empty()) { nothing(query); return; }
            if (SearchQuery.ALL.equals(t)) all(r);
            else page(body, t, query, r, ticket);
        }, e -> {
            if (!guard.fresh(ticket)) return;
            if ("GROUPS_CLOSED".equals(e.code)) {
                body.removeAllViews();
                empty(body, R.string.se_closed);
            } else failed(body, e);
        });
    }

    /** The chips follow the answer's sections; a type that closed falls back to All. */
    private void sectionsFrom(GroupsApi.SearchResult r) {
        boolean changed = sections == null || r.membersOn != sections.membersOn || r.groupsOn != sections.groupsOn
                || r.postsOn != sections.postsOn || r.listingsOn != sections.listingsOn;
        sections = r;
        if (membersOnly) return;
        if (!r.on(type)) { type = SearchQuery.ALL; chips(); h.post(this::go); return; }
        if (changed) chips();
    }

    private void nothing(String query) {
        TextView t = ui.text(body, ui.s(R.string.se_none, query), 14, ui.cMuted);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, ui.dp(20), 0, ui.dp(20));
    }

    // ---------------------------------------------------------------- All

    private void all(GroupsApi.SearchResult r) {
        for (String t : SearchQuery.TYPES) {
            if (SearchQuery.ALL.equals(t) || !r.on(t) || r.count(t) == 0) continue;
            header(t, SearchQuery.seeAll(r.count(t)));
            items(body, t, r);
        }
    }

    /** The section's name and, when it came back full, "See all" (switches to that type). */
    private void header(String t, boolean seeAll) {
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView s = ui.section(null, label(t));
        line.addView(s, new LinearLayout.LayoutParams(0, -2, 1));
        if (seeAll) {
            TextView b = ui.text(null, a.getString(R.string.se_see_all), 13, ui.cAccent);
            b.setTypeface(null, Typeface.BOLD);
            b.setPadding(ui.dp(10), ui.dp(14), 0, ui.dp(6));
            b.setClickable(true); b.setFocusable(true);
            b.setBackgroundResource(android.R.drawable.list_selector_background);
            b.setOnClickListener(v -> show(t));
            line.addView(b, new LinearLayout.LayoutParams(-2, -2));
        }
        body.addView(line);
    }

    private void items(LinearLayout list, String t, GroupsApi.SearchResult r) {
        switch (t) {
            case SearchQuery.MEMBERS: for (GroupsApi.SearchResult.MemberHit m : r.members) member(list, m); break;
            case SearchQuery.GROUPS: for (GroupsApi.Group g : r.groups) GroupsHome.groupRow(this, list, g); break;
            case SearchQuery.POSTS: for (GroupsApi.Post p : r.posts) GroupsGroup.postCard(this, list, p, true); break;
            case SearchQuery.LISTINGS: for (GroupsApi.Post p : r.listings) GroupsListings.card(this, list, p, true); break;
            default: break;
        }
    }

    /** A member: name, @handle, the start of the bio, trust facts; opens their profile. */
    private void member(LinearLayout list, GroupsApi.SearchResult.MemberHit m) {
        GroupsApi.Profile p = m.profile;
        if (p == null) return;
        boolean hasHandle = p.handle != null && !p.handle.isEmpty();
        LinearLayout c = hasHandle ? ui.tapCard(list, v -> open(new GroupsMemberProfile(tab, p.handle))) : ui.card(list);
        TextView n = ui.text(c, p.name, 16, ui.cText);
        n.setTypeface(null, Typeface.BOLD);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        if (hasHandle) ui.muted(c, "@" + p.handle);
        if (m.bio != null && !m.bio.trim().isEmpty()) {
            TextView b = ui.text(c, m.bio.trim(), 13, ui.cText);
            b.setMaxLines(2); b.setEllipsize(TextUtils.TruncateAt.END);
        }
        ui.trust(c, m.trust);
    }

    // ---------------------------------------------------------------- one type

    /** One page of a single type, then "Load more" while there is a next cursor. */
    private void page(LinearLayout list, String t, String query, GroupsApi.SearchResult r, int ticket) {
        items(list, t, r);
        if (r.nextCursor == null) return;
        Button b = ui.wide(list, R.string.gr_load_more, false, null);
        b.setOnClickListener(v -> {
            b.setEnabled(false);
            run(() -> api.search(query, t, r.nextCursor), next -> {
                if (!guard.fresh(ticket)) return;
                list.removeView(b);
                page(list, t, query, next, ticket);
            }, e -> {
                if (!guard.fresh(ticket)) return;
                b.setEnabled(true);
                ui.toast(ui.error(e));
            });
        });
    }
}
