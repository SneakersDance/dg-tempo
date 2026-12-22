package com.sneakersdance.dgtempo;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Groups home: My groups (invitations first, with Accept / Decline; unread counts; pending requests),
 * Browse (search, open / invite-only, paging), Home (posts across my groups), New group, and All
 * listings (listings across every group I can read), and Following (posts, listings and shared videos
 * from the members I follow, docs/follows.md).
 */
final class GroupsHome extends GroupsScreen {
    private static final int MINE = 0, BROWSE = 1, FEED = 2, FOLLOWING = 3;
    private int mode = MINE;
    private String query = "", type = null;

    GroupsHome(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.tab_groups); }

    @Override void load() {
        LinearLayout top = new LinearLayout(a);
        top.setPadding(0, ui.dp(4), 0, ui.dp(6));
        int[] names = {R.string.gr_mine, R.string.gr_browse, R.string.gr_home_feed, R.string.fo_feed};
        Button[] seg = new Button[names.length];
        for (int i = 0; i < names.length; i++) {
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setText(names[i]); b.setAllCaps(false);
            b.setMaxLines(2); b.setPadding(ui.dp(4), 0, ui.dp(4), 0);   // four in a row: long words wrap
            final int m = i;
            b.setOnClickListener(v -> { mode = m; reload(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(44), 1);
            if (i > 0) lp.setMarginStart(ui.dp(5));
            top.addView(b, lp);
            seg[i] = b;
        }
        ui.choose(seg, mode);
        body.addView(top);
        LinearLayout list = ui.vertical();
        if (mode == MINE) mine(list);
        else if (mode == BROWSE) browse(list);
        else if (mode == FOLLOWING) following(list);
        else feed(list);
        body.addView(list);
    }

    // ---------------------------------------------------------------- My groups

    private void mine(LinearLayout list) {
        LinearLayout top = new LinearLayout(a);
        android.widget.Button ng = new android.widget.Button(a, null, 0, R.style.BtnAccent);
        ng.setText(R.string.gr_new_group); ng.setAllCaps(false);
        ng.setOnClickListener(v -> open(new GroupsCreate(tab)));
        top.addView(ng, new LinearLayout.LayoutParams(0, ui.dp(46), 1));
        android.widget.Button al = new android.widget.Button(a, null, 0, R.style.BtnGhost);
        al.setText(R.string.li_all); al.setAllCaps(false);
        al.setOnClickListener(v -> open(new GroupsListings(tab)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(46), 1);
        lp.setMarginStart(ui.dp(8));
        top.addView(al, lp);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = ui.dp(8);
        list.addView(top, tlp);
        View sp = spinner(list);
        run(api::mine, groups -> {
            list.removeView(sp);
            List<GroupsApi.Group> invited = new ArrayList<>(), active = new ArrayList<>(), requested = new ArrayList<>();
            for (GroupsApi.Group g : groups) {
                if (g.me.invited) invited.add(g);
                else if (g.me.active()) active.add(g);
                else if (g.me.requested()) requested.add(g);
            }
            if (!invited.isEmpty()) {
                ui.section(list, a.getString(R.string.gr_invitations));
                for (GroupsApi.Group g : invited) inviteRow(list, g);
            }
            ui.section(list, a.getString(R.string.gr_mine));
            if (active.isEmpty()) empty(list, R.string.gr_mine_empty);
            for (GroupsApi.Group g : active) groupRow(list, g);
            if (!requested.isEmpty()) {
                ui.section(list, a.getString(R.string.gr_requests_sent));
                for (GroupsApi.Group g : requested) requestRow(list, g);
            }
        }, e -> failed(list, e));
    }

    /** A group in a list: name, type and size, unread count; opens the group. */
    void groupRow(LinearLayout list, GroupsApi.Group g) { groupRow(this, list, g); }

    /** The same row on any screen (Search). */
    static void groupRow(GroupsScreen s, LinearLayout list, GroupsApi.Group g) {
        GroupsUi ui = s.ui;
        android.app.Activity a = s.a;
        LinearLayout card = ui.tapCard(list, v -> s.open(new GroupsGroup(s.tab, g.slug, g.name)));
        LinearLayout c = card;
        if (g.coverUrl != null) {              // the cover as a small square to the left of the name
            card.setOrientation(LinearLayout.HORIZONTAL);
            c = ui.vertical();
            card.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
            GroupsMedia.cover(ui, card, g, true);
        }
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = ui.text(null, g.name, 16, ui.cText);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        if (g.unread > 0) ui.tag(line, ui.s(R.string.gr_unread_n, g.unread), ui.cAccent);
        if (g.chatUnread > 0 && g.chatEnabled) ui.tag(line, ui.s(R.string.ch_chat_n, ChatLogic.badge(g.chatUnread)), ui.cAccent);
        if (g.me.ownershipOffered) ui.tag(line, a.getString(R.string.gr_ownership_offered_tag), ui.cAccent);
        if (g.me.active() && !"member".equals(g.me.role)) ui.tag(line, ui.roleLabel(g.me.role), ui.cMuted);
        c.addView(line);
        ui.muted(c, ui.meta(g));
        if (!g.description.isEmpty()) {
            TextView d = ui.text(c, g.description, 13, ui.cText);
            d.setMaxLines(2); d.setEllipsize(TextUtils.TruncateAt.END);
        }
    }

    private void inviteRow(LinearLayout list, GroupsApi.Group g) {
        LinearLayout c = ui.tapCard(list, v -> open(new GroupsGroup(tab, g.slug, g.name)));
        TextView name = ui.text(c, g.name, 16, ui.cText);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        ui.muted(c, ui.meta(g));
        ui.text(c, a.getString(R.string.gr_invited_you), 13, ui.cAccent);
        LinearLayout b = ui.buttons(c);
        ui.button(b, R.string.gr_accept, true, v -> ui.withRules(g, R.string.gr_accept,
                agree -> act(() -> api.acceptInvite(g.slug, agree), null)));
        ui.button(b, R.string.gr_decline, false, v -> act(() -> api.declineInvite(g.slug), null));
    }

    private void requestRow(LinearLayout list, GroupsApi.Group g) {
        LinearLayout c = ui.tapCard(list, v -> open(new GroupsGroup(tab, g.slug, g.name)));
        TextView name = ui.text(c, g.name, 16, ui.cText);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        ui.muted(c, a.getString(R.string.gr_request_pending));
        LinearLayout b = ui.buttons(c);
        ui.button(b, R.string.gr_cancel_request, false, v -> act(() -> api.leave(g.slug), null));
    }

    // ---------------------------------------------------------------- Browse

    private void browse(LinearLayout list) {
        LinearLayout searchRow = new LinearLayout(a);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText q = ui.field(null, R.string.gr_search_hint, false, 60, query);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchRow.addView(q, new LinearLayout.LayoutParams(0, -2, 1));
        Runnable search = () -> { query = q.getText().toString().trim(); reload(); };
        q.setOnEditorActionListener((v, id, ev) -> { if (id == EditorInfo.IME_ACTION_SEARCH) { search.run(); return true; } return false; });
        Button go = ui.button(searchRow, R.string.gr_search, true, v -> search.run());
        ((LinearLayout.LayoutParams) go.getLayoutParams()).setMarginStart(ui.dp(8));
        list.addView(searchRow);

        LinearLayout filter = ui.buttons(list);
        String[] types = {null, "open", "invite"};
        int[] names = {R.string.gr_filter_all, R.string.gr_type_open, R.string.gr_type_invite};
        Button[] seg = new Button[3];
        int on = 0;
        for (int i = 0; i < 3; i++) {
            final String t = types[i];
            seg[i] = ui.button(filter, names[i], false, v -> { type = t; reload(); });
            if (TextUtils.equals(t, type)) on = i;
        }
        ui.choose(seg, on);
        LinearLayout results = ui.vertical();
        results.setPadding(0, ui.dp(8), 0, 0);
        list.addView(results);
        final String qq = query, tt = type;
        pages(results, c -> api.browse(qq, tt, c), this::groupRow, null, R.string.gr_browse_empty);
    }

    // ---------------------------------------------------------------- Home feed

    /** Home: posts and listings together, newest first; null = both, "post" or "listing". */
    private String homeKind = null;

    private void feed(LinearLayout list) {
        LinearLayout filter = ui.buttons(list);
        String[] kinds = {null, "post", "listing"};
        int[] names = {R.string.gr_filter_all, R.string.gr_posts, R.string.li_listings};
        Button[] seg = new Button[3];
        int on = 0;
        for (int i = 0; i < 3; i++) {
            final String k = kinds[i];
            seg[i] = ui.button(filter, names[i], false, v -> { if (!TextUtils.equals(k, homeKind)) { homeKind = k; reload(); } });
            if (TextUtils.equals(k, homeKind)) on = i;
        }
        ui.choose(seg, on);
        LinearLayout results = ui.vertical();
        results.setPadding(0, ui.dp(8), 0, 0);
        list.addView(results);
        final String kind = homeKind;
        pages(results, c -> api.home(c, kind), (l, p) -> GroupsGroup.postCard(this, l, p, true), null, R.string.gr_feed_empty);
    }

    // ---------------------------------------------------------------- Following feed

    private void following(LinearLayout list) {
        pages(list, api::followingFeed, (l, item) -> {
            if (item.isVideo()) videoRow(this, l, item.video);
            else GroupsGroup.postCard(this, l, item.post, true);
        }, null, R.string.fo_feed_empty);
    }

    /** A shared video as a card in a list of posts; opens WatchActivity. */
    static void videoRow(GroupsScreen s, LinearLayout list, org.json.JSONObject v) {
        VideoCell c = VideoCell.row(s.a);
        c.view.setBackgroundResource(R.drawable.bg_card);           // like ui.tapCard, so it sits among the posts
        c.view.setForeground(androidx.core.content.ContextCompat.getDrawable(s.a, android.R.drawable.list_selector_background));
        c.view.setPadding(s.ui.dp(14), s.ui.dp(12), s.ui.dp(14), s.ui.dp(12));
        c.bind(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = s.ui.dp(10);
        list.addView(c.view, lp);
    }
}
