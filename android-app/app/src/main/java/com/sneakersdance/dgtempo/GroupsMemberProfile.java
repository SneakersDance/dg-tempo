package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A member's profile from Groups and Messages (GET /api/v1/users/{handle}): name and @handle, the
 * swipe photos (a 9:16 pager) and details (age · 星座 · height · …, interests, professions, last active,
 * docs/social/discover.md), the bio, follower / following counts (each opens its list), Follow / Following with the bell, "Follows you",
 * the trust facts (no ratings), and Message / Block / Unblock. Reached by tapping an author's name. No
 * follow controls on my own profile or while I block them (the counts stay). NOT_FOUND also means the member blocked me: "This profile isn't available".
 */
final class GroupsMemberProfile extends GroupsScreen {
    private final String handle;
    private GroupsApi.MemberProfile member;
    private final MomentCards cards = new MomentCards(this);
    /** Which tab shows under the profile: their moments, or their shared videos. */
    private boolean showMoments = true;
    private LinearLayout tabBody;

    /** Opened as My profile (Me tab): mine even before tab.myId is known. */
    boolean own;

    GroupsMemberProfile(GroupsTab t, String handle) { super(t); this.handle = handle; cards.onChanged = this::reload; }

    /** Makes `t` open the profile of `p` when tapped (members without a handle have none). */
    static void link(GroupsScreen s, TextView t, GroupsApi.Profile p) {
        if (t == null || p == null || p.key() == null) return;
        t.setClickable(true);
        t.setOnClickListener(v -> s.open(new GroupsMemberProfile(s.tab, p.key())));
    }

    @Override CharSequence title() { return member == null || member.profile == null ? (handle.length() <= 20 ? "@" + handle : "") : member.profile.name; }

    @Override void load() {
        View sp = spinner(body);
        run(() -> api.member(handle), m -> {
            body.removeView(sp);
            member = m;
            tab.retitle(this);
            render();
        }, e -> {
            if ("NOT_FOUND".equals(e.code)) {
                body.removeAllViews();
                TextView t = ui.text(body, a.getString(R.string.pr_unavailable), 14, ui.cMuted);
                t.setGravity(Gravity.CENTER_HORIZONTAL);
                t.setPadding(0, ui.dp(24), 0, ui.dp(8));
            } else failed(body, e);
        });
    }

    private void render() {
        GroupsApi.Profile p = member.profile;
        if (p == null) { empty(body, R.string.pr_unavailable); return; }
        if (!member.photos.isEmpty()) ProfileUi.profilePager(ui, body, member.photos);     // swipe photos, 9:16
        android.widget.LinearLayout c = ui.card(body);
        android.widget.LinearLayout nameLine = new android.widget.LinearLayout(a);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = ui.text(null, p.name, 18, ui.cText);
        n.setTypeface(null, Typeface.BOLD);
        nameLine.addView(n, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        GroupsApi.FollowState f = member.follow;
        boolean self = own || (p.id != null && p.id.equals(tab.myId));
        if (f != null && f.followsYou && !self) ui.tag(nameLine, a.getString(R.string.fo_follows_you), ui.cMuted);
        c.addView(nameLine);
        if (p.handle != null) ui.muted(c, "@" + p.handle);
        if (f != null) counts(c, f, self);
        if (member.bio != null && !member.bio.trim().isEmpty()) ui.userText(c, member.bio, 14).setPadding(0, ui.dp(6), 0, ui.dp(2));
        ProfileUi.details(ui, c, member.details);
        ui.trust(c, member.trust);

        if (!self) actions(c, p, f);
        else ui.button(ui.buttons(c), R.string.pf_edit, false, v -> open(new ProfileEdit(tab)));
        posts(p);
    }

    private void actions(android.widget.LinearLayout c, GroupsApi.Profile p, GroupsApi.FollowState f) {
        android.widget.LinearLayout b = ui.buttons(c);
        if (f != null && Follows.canFollow(p.id, tab.myId, member.blocked)) followButton(b, c, f);
        if (GroupsTab.messagesOn && !member.blocked) ui.button(b, R.string.li_message, f == null, v -> MessagesConversation.compose(this, null, p, null));
        if (member.blocked) {
            ui.muted(c, a.getString(R.string.pr_blocked_note));
            ui.button(b, R.string.pr_unblock, false, v -> act(() -> api.unblock(p.id), null));
        } else {
            ui.button(b, R.string.msg_block, false, v -> ui.confirm(ui.s(R.string.msg_block_q, ui.who(p)), R.string.msg_block,
                    () -> act(() -> api.block(p.id, null), null)));
        }
        if (f != null && f.isFollowing && !member.blocked) bell(c, f);
    }

    /** Moments | Videos (website docs/social/moments.md): what this member posted that I may see. */
    private void posts(GroupsApi.Profile p) {
        if (p.key() == null) return;
        boolean moments = GroupsTab.momentsOn;
        if (!moments) showMoments = false;
        if (moments) {
            LinearLayout seg = new LinearLayout(a);
            seg.setPadding(0, ui.dp(4), 0, ui.dp(6));
            android.widget.Button[] b = new android.widget.Button[2];
            int[] labels = {R.string.so_moments, R.string.tab_videos};
            for (int i = 0; i < 2; i++) {
                final boolean m = i == 0;
                b[i] = new android.widget.Button(a, null, 0, R.style.BtnGhost);
                b[i].setAllCaps(false);
                b[i].setText(labels[i]);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(44), 1);
                if (i > 0) lp.setMarginStart(ui.dp(6));
                seg.addView(b[i], lp);
                b[i].setOnClickListener(v -> { if (showMoments != m) { showMoments = m; ui.choose(b, m ? 0 : 1); showTab(p.key()); } });
            }
            ui.choose(b, showMoments ? 0 : 1);
            body.addView(seg);
        } else ui.section(body, a.getString(R.string.tab_videos));
        showTab(p.key());
    }

    /** A fresh list each time, so a page that comes late lands in the list that was left. */
    private void showTab(String handle) {
        if (tabBody != null) body.removeView(tabBody);
        cards.clear();
        tabBody = ui.vertical();
        body.addView(tabBody);
        SocialApi api = social();
        if (showMoments) pages(tabBody, c -> api.userMoments(handle, c), (l, m) -> cards.card(l, m, false, null), null, R.string.so_moments_none);
        else pages(tabBody, c -> api.userVideos(handle, c), (l, v) -> {
            VideoCell cell = VideoCell.row(a);
            cell.bind(v);
            l.addView(cell.view, new LinearLayout.LayoutParams(-1, -2));
        }, null, R.string.so_no_videos);
    }

    @Override void onForeground() { cards.start(); }
    @Override void onBackground() { cards.stop(); }
    @Override void onClosed() { cards.release(); }

    /** "12 Followers   3 Following": each opens its list. */
    private void counts(android.widget.LinearLayout c, GroupsApi.FollowState f, boolean self) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(a);
        row.setPadding(0, ui.dp(6), 0, ui.dp(2));
        count(row, f.followerCount, R.string.fo_followers, Follows.FOLLOWERS, self);
        count(row, f.followingCount, R.string.fo_following, Follows.FOLLOWING, self);
        c.addView(row);
    }

    private void count(android.widget.LinearLayout row, int n, int label, int which, boolean self) {
        android.text.SpannableStringBuilder t = new android.text.SpannableStringBuilder();
        t.append(java.text.NumberFormat.getIntegerInstance().format(n), new android.text.style.StyleSpan(Typeface.BOLD), 0);
        t.append(' ').append(a.getString(label));
        TextView v = ui.text(null, t, 14, ui.cText);
        v.setPadding(0, ui.dp(6), ui.dp(18), ui.dp(6));
        v.setBackgroundResource(android.R.drawable.list_selector_background);
        String h = member.profile.key();
        if (h != null && !h.isEmpty()) {
            v.setClickable(true);
            v.setOnClickListener(x -> open(new GroupsFollows(tab, h, member.profile.name, which, self)));
        }
        row.addView(v);
    }

    /** Follow, or Following (tap to unfollow, after asking). */
    private void followButton(android.widget.LinearLayout b, android.widget.LinearLayout card, GroupsApi.FollowState f) {
        String h = member.profile.key();
        if (h == null || h.isEmpty()) return;
        android.widget.Button fb = ui.button(b, f.isFollowing ? R.string.fo_is_following : R.string.fo_follow, !f.isFollowing, null);
        fb.setOnClickListener(v -> {
            if (!f.isFollowing) submit(fb, () -> api.follow(h), this::followed, e -> ui.toast(ui.followError(e)));
            else ui.confirm(ui.s(R.string.fo_unfollow_q, ui.who(member.profile)), R.string.fo_unfollow,
                    () -> submit(fb, () -> api.unfollow(h), this::followed, e -> ui.toast(ui.followError(e))));
        });
    }

    /** The bell: notify me when they post (on by default when following). */
    private void bell(android.widget.LinearLayout c, GroupsApi.FollowState f) {
        String h = member.profile.key();
        if (h == null || h.isEmpty()) return;
        android.widget.CheckBox box = ui.check(c, a.getString(R.string.fo_notify));
        box.setChecked(f.notify);
        android.graphics.drawable.Drawable bell = androidx.core.content.ContextCompat.getDrawable(a, R.drawable.ic_bell);
        if (bell != null) {
            bell = bell.mutate(); bell.setTint(ui.cMuted); bell.setBounds(0, 0, ui.dp(18), ui.dp(18));
            box.setCompoundDrawablesRelative(null, null, bell, null);
            box.setCompoundDrawablePadding(ui.dp(6));
        }
        box.setOnCheckedChangeListener((v, on) -> {
            if (on == f.notify) return;
            submit(box, () -> api.setFollowNotify(h, on), this::followed, e -> {
                box.setChecked(f.notify);            // back to what the server has
                ui.toast(ui.followError(e));
            });
        });
    }

    /** A follow call answered: the new state, drawn again; lists and feeds below reload. */
    private void followed(GroupsApi.FollowState st) {
        if (st == null) { reload(); return; }
        member.follow = st;
        tab.markStale();
        body.removeAllViews();
        render();
    }
}
