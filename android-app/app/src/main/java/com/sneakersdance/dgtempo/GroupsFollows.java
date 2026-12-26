package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A member's followers and the members they follow (docs/follows.md), as two tabs, 50 a page.
 * Each row opens the profile and has Follow / Following (not on me); my own followers list also has
 * Remove (they aren't told).
 */
final class GroupsFollows extends GroupsScreen {
    private final String handle, name;
    private final boolean own;
    private int which;

    /** `own`: the list of my own profile (Remove on followers). */
    GroupsFollows(GroupsTab t, String handle, String name, int which, boolean own) {
        super(t);
        this.handle = handle; this.name = name; this.which = which; this.own = own;
    }

    @Override CharSequence title() { return name != null && !name.isEmpty() ? name : "@" + handle; }

    @Override void load() {
        LinearLayout top = new LinearLayout(a);
        top.setPadding(0, ui.dp(4), 0, ui.dp(6));
        int[] names = {R.string.fo_followers, R.string.fo_following};
        Button[] seg = new Button[2];
        for (int i = 0; i < 2; i++) {
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setText(names[i]); b.setAllCaps(false);
            final int w = i;
            b.setOnClickListener(v -> { if (which != w) { which = w; reload(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(44), 1);
            if (i > 0) lp.setMarginStart(ui.dp(6));
            top.addView(b, lp);
            seg[i] = b;
        }
        ui.choose(seg, which);
        body.addView(top);
        LinearLayout list = ui.vertical();
        body.addView(list);
        final int w = which;
        pages(list, c -> w == Follows.FOLLOWERS ? api.followers(handle, c) : api.following(handle, c), (l, m) -> row(l, m, w), null,
                w == Follows.FOLLOWERS ? R.string.fo_followers_empty : R.string.fo_following_empty);
    }

    private void row(LinearLayout list, GroupsApi.FollowMember m, int w) {
        GroupsApi.Profile p = m.profile;
        if (p == null) return;
        boolean hasHandle = p.handle != null && !p.handle.isEmpty();
        LinearLayout card = p.key() != null ? ui.tapCard(list, v -> open(new GroupsMemberProfile(tab, p.key()))) : ui.card(list);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout text = ui.vertical();
        card.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        TextView n = ui.text(text, p.name, 16, ui.cText);
        n.setTypeface(null, Typeface.BOLD);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        if (hasHandle) ui.muted(text, "@" + p.handle);
        if (m.bio != null && !m.bio.trim().isEmpty()) {
            TextView b = ui.text(text, m.bio.trim(), 13, ui.cText);
            b.setMaxLines(1); b.setEllipsize(TextUtils.TruncateAt.END);
        }

        boolean me = p.id != null && p.id.equals(tab.myId);
        LinearLayout buttons = ui.vertical();
        buttons.setGravity(Gravity.END);
        card.addView(buttons, new LinearLayout.LayoutParams(-2, -2));
        if (!me && p.key() != null) {
            Button fb = ui.button(buttons, m.isFollowing ? R.string.fo_is_following : R.string.fo_follow, !m.isFollowing, null);
            fb.setOnClickListener(v -> {
                if (!m.isFollowing) submit(fb, () -> api.follow(p.key()), st -> set(fb, m, st), e -> ui.toast(ui.followError(e)));
                else ui.confirm(ui.s(R.string.fo_unfollow_q, ui.who(p)), R.string.fo_unfollow,
                        () -> submit(fb, () -> api.unfollow(p.key()), st -> set(fb, m, st), e -> ui.toast(ui.followError(e))));
            });
        }
        if (Follows.canRemove(w, own, p.id, tab.myId)) {
            Button rb = ui.button(buttons, R.string.fo_remove, false, null);
            ((LinearLayout.LayoutParams) rb.getLayoutParams()).topMargin = ui.dp(6);
            rb.setOnClickListener(v -> ui.confirm(ui.s(R.string.fo_remove_q, ui.who(p)), R.string.fo_remove,
                    () -> submit(rb, () -> api.removeFollower(p.id), st -> { list.removeView(card); tab.markStale(); },
                            e -> ui.toast(ui.followError(e)))));
        }
    }

    /** The row's button after a follow or unfollow. */
    private void set(Button fb, GroupsApi.FollowMember m, GroupsApi.FollowState st) {
        m.isFollowing = st != null ? st.isFollowing : !m.isFollowing;
        fb.setText(m.isFollowing ? R.string.fo_is_following : R.string.fo_follow);
        fb.setBackgroundResource(m.isFollowing ? R.drawable.bg_btn_ghost : R.drawable.bg_btn_accent);
        fb.setTextColor(m.isFollowing ? ui.cText : ui.cBg);
        fb.setTypeface(null, m.isFollowing ? Typeface.NORMAL : Typeface.BOLD);
        tab.markStale();
    }
}
