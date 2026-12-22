package com.sneakersdance.dgtempo;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

/**
 * One group: header (name, type, members), the join / ask / invited / leave / cancel buttons, the
 * read-only explanation, then pinned posts and the feed with paging. Links to About, New post,
 * Members (and moderation) and Settings, depending on what the member may do.
 */
final class GroupsGroup extends GroupsScreen {
    private final String slug;
    private String name;
    GroupsApi.Group g;
    /** The Listings sub-tab instead of the feed. */
    /** 0 = posts and listings together (newest first), 1 = posts only, 2 = listings (with their filters). */
    private int view = 0;
    private final GroupsApi.ListingFilter filter = new GroupsApi.ListingFilter();

    GroupsGroup(GroupsTab t, String slug, String name) { super(t); this.slug = slug; this.name = name; }

    /** The "Chat" segment (members, and moderators while it is off), with the unread count. */
    private android.widget.Button chatButton;
    private int chatUnread = 0;

    private void chatLabel(int unread) {
        if (chatButton == null) return;
        String n = ChatLogic.badge(unread);
        if (!g.chatEnabled) chatButton.setText(R.string.ch_chat_off);
        else chatButton.setText(n.isEmpty() ? a.getString(R.string.ch_chat) : ui.s(R.string.ch_chat_n, n));
    }

    @Override CharSequence title() { return name == null ? a.getString(R.string.tab_groups) : name; }

    @Override void load() {
        View sp = spinner(body);
        run(() -> api.group(slug), grp -> {
            body.removeView(sp);
            g = grp; name = grp.name;
            tab.retitle(this);
            render();
        }, e -> failed(body, e));
    }

    private void render() {
        LinearLayout head = ui.card(body);
        GroupsMedia.cover(ui, head, g, false);
        ui.heading(head, g.name);
        ui.muted(head, ui.meta(g));
        if (!g.description.isEmpty()) {
            TextView d = ui.text(head, g.description, 14, ui.cText);
            d.setMaxLines(3); d.setEllipsize(TextUtils.TruncateAt.END);
            d.setPadding(0, ui.dp(6), 0, 0);
        }
        GroupsApi.Me me = g.me;
        if ("archived".equals(g.status)) ui.text(head, a.getString(R.string.gr_archived), 13, ui.cMuted);

        // Membership state and the one thing to do about it.
        LinearLayout b = ui.buttons(head);
        if (me.invited) {
            ui.text(head, a.getString(R.string.gr_invited_you), 13, ui.cAccent);
            ui.button(b, R.string.gr_accept, true, v -> ui.withRules(g, R.string.gr_accept, agree -> act(() -> api.acceptInvite(slug, agree), null)));
            ui.button(b, R.string.gr_decline, false, v -> act(() -> api.declineInvite(slug), null));
        } else if (me.requested()) {
            ui.text(head, a.getString(R.string.gr_request_pending), 13, ui.cAccent);
            ui.button(b, R.string.gr_cancel_request, false, v -> act(() -> api.leave(slug), null));
        } else if (me.canJoin) {
            ui.button(b, R.string.gr_join, true, v -> ui.withRules(g, R.string.gr_join, agree -> act(() -> api.join(slug, agree, null), null)));
        } else if (me.canAsk) {
            ui.button(b, R.string.gr_ask, true, v -> askToJoin());
        }
        if (me.active() && me.canPost) {
            if (view != 2) ui.button(b, R.string.gr_new_post, true, v -> open(new GroupsCompose(tab, g, null)));
            if (view != 1) ui.button(b, R.string.li_new, view == 2, v -> open(new GroupsListingForm(tab, g, null)));
        }
        if (me.active() || me.siteAdmin())
            ui.button(b, me.canModerate ? R.string.gr_members_mod : R.string.gr_members, false, v -> open(new GroupsMembers(tab, g)));
        if (me.canEdit || me.canOwn || me.canModerate) ui.button(b, R.string.gr_settings, false, v -> open(new GroupsSettings(tab, g)));
        ui.button(b, R.string.gr_about, false, v -> open(new GroupsAbout(tab, g)));
        if (me.active() && !me.owner()) ui.button(b, R.string.gr_leave, false,
                v -> ui.confirm(ui.s(R.string.gr_leave_q, g.name), R.string.gr_leave, () -> act(() -> api.leave(slug), tab::popToRoot)));
        ui.button(b, R.string.gr_report_group, false, v -> GroupsReport.show(this, "group", g.slug));

        if (me.ownershipOffered) {
            LinearLayout c = ui.card(body);
            ui.text(c, ui.s(R.string.gr_ownership_offered, g.name), 14, ui.cText);
            LinearLayout ob = ui.buttons(c);
            ui.button(ob, R.string.gr_accept, true, v -> act(() -> api.acceptOwnership(slug), null));
            ui.button(ob, R.string.gr_decline, false, v -> act(() -> api.cancelOwnership(slug), null));
        }
        if (me.readOnly) {
            LinearLayout c = ui.card(body);
            ui.text(c, a.getString(R.string.gr_read_only), 13, ui.cMuted);
        }

        // The chat: members only (also in open groups); while it is off, only moderators see it.
        boolean chatMember = me.active() || me.siteAdmin();
        if (!chatMember && g.chatEnabled && !"archived".equals(g.status)) ui.text(head, a.getString(R.string.ch_join), 13, ui.cMuted).setPadding(0, ui.dp(6), 0, 0);

        if (!me.canRead) {
            empty(body, R.string.gr_members_only);
            return;
        }
        boolean chat = chatMember && (g.chatEnabled || me.canModerate);
        LinearLayout seg = new LinearLayout(a);
        seg.setPadding(0, 0, 0, ui.dp(6));
        int[] names = {R.string.gr_filter_all, R.string.gr_posts, R.string.li_listings};
        android.widget.Button[] sb = new android.widget.Button[3];
        if (chat) {
            chatButton = new android.widget.Button(a, null, 0, R.style.BtnGhost);
            chatButton.setAllCaps(false);
            chatLabel(chatUnread);
            chatButton.setOnClickListener(v -> open(new GroupsChat(tab, g)));
        } else chatButton = null;
        for (int i = 0; i < 3; i++) {
            android.widget.Button x = new android.widget.Button(a, null, 0, R.style.BtnGhost);
            x.setText(names[i]); x.setAllCaps(false);
            final int which = i;
            x.setOnClickListener(v -> { if (view != which) { view = which; reload(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(42), 1);
            if (i > 0) lp.setMarginStart(ui.dp(6));
            seg.addView(x, lp);
            sb[i] = x;
        }
        ui.choose(sb, view);
        if (chatButton != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(42), 1);
            lp.setMarginStart(ui.dp(6));
            seg.addView(chatButton, lp);
            if (g.me.active()) {
                final android.widget.Button cb = chatButton;
                run(api::chatUnread, m -> {
                    Integer n = m.get(g.id);
                    chatUnread = n == null ? 0 : n;
                    if (chatButton == cb) chatLabel(chatUnread);
                }, e -> {});
            }
        }
        body.addView(seg);
        LinearLayout feed = ui.vertical();
        if (view == 2) {
            GroupsListings.filters(this, body, filter, this::reload);
            body.addView(feed);
            GroupsListings.list(this, feed, slug, filter);
            return;
        }
        body.addView(feed);
        final String kind = view == 1 ? "post" : null;
        pages(feed, c -> api.posts(slug, c, kind), (l, p) -> postCard(this, l, p, false), first -> {
            if (!first.pinned.isEmpty()) ui.section(feed, a.getString(R.string.gr_pinned));
            for (GroupsApi.Post p : first.pinned) postCard(this, feed, p, false);
            if (!first.pinned.isEmpty() && !first.items.isEmpty()) ui.section(feed, a.getString(view == 1 ? R.string.gr_posts : R.string.gr_filter_all));
        }, R.string.gr_no_posts);
    }

    /** Ask to join an invite-only group: an optional note (≤300) and, with rules, the "I agree" box. */
    private void askToJoin() {
        ScrollView[] h = new ScrollView[1];
        LinearLayout box = ui.dialogBody(h);
        ui.muted(box, a.getString(R.string.gr_ask_note_hint));
        EditText note = ui.field(box, R.string.gr_ask_note, true, 300, null);
        CheckBox agree = null;
        if (g.hasRules()) {
            ui.section(box, a.getString(R.string.gr_rules));
            ui.userText(box, g.rules, 14);
            agree = ui.check(box, a.getString(R.string.gr_rules_agree));
        }
        final CheckBox ag = agree;
        AlertDialog d = new AlertDialog.Builder(a).setTitle(ui.s(R.string.gr_ask_title, g.name)).setView(h[0])
                .setPositiveButton(R.string.gr_ask, (x, w) -> {
                    String n = note.getText().toString().trim();
                    act(() -> api.join(slug, ag != null, n.isEmpty() ? null : n), null);
                })
                .setNegativeButton(R.string.up_cancel, null).create();
        if (ag != null) d.setOnShowListener(x -> {
            android.widget.Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            ok.setEnabled(false);
            ag.setOnCheckedChangeListener((c, on) -> ok.setEnabled(on));
        });
        d.show();
    }

    /** A post in a feed: group (on Home), author, time, the start of the text, likes and comments. */
    static void postCard(GroupsScreen s, LinearLayout list, GroupsApi.Post p, boolean showGroup) {
        if (p.isListing()) { GroupsListings.card(s, list, p, showGroup); return; }
        GroupsUi ui = s.ui;
        LinearLayout c = ui.tapCard(list, v -> s.open(new GroupsPost(s.tab, p.id)));
        LinearLayout line = new LinearLayout(s.a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        String who = ui.who(p.author) + " · " + ui.ago(p.createdAt);
        TextView w = ui.text(null, showGroup && p.groupName != null ? p.groupName + " · " + who : who, 12, ui.cMuted);
        w.setSingleLine(true); w.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(w, new LinearLayout.LayoutParams(0, -2, 1));
        if (p.pinned) ui.tag(line, s.a.getString(R.string.gr_pinned), ui.cAccent);
        if (!p.visible()) ui.tag(line, s.a.getString(R.string.gr_removed_tag), ui.cDanger);
        c.addView(line);
        TextView t = ui.text(c, p.body, 15, ui.cText);
        t.setMaxLines(8); t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, ui.dp(4), 0, ui.dp(4));
        if (p.body == null || p.body.isEmpty()) t.setVisibility(View.GONE);
        GroupsMedia.cardPicture(ui, c, p.media);
        ui.muted(c, ui.s(R.string.gr_likes_comments, p.likes, p.comments) + (p.editedAt != null ? " · " + s.a.getString(R.string.gr_edited) : ""));
    }
}
