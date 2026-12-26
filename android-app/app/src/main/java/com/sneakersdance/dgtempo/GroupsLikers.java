package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Who liked a video or moment (website docs/social/api.md, "Notifications: who did it"), newest
 * first, 30 a page: avatar, name, @handle and when, with Follow / Following (not on me). A row opens
 * the profile. Opened from a like notification and from the ♥ count of a video or moment.
 */
final class GroupsLikers extends GroupsScreen {
    private final String kind, id;

    /** `kind`: SocialApi.TEMPO or SocialApi.MOMENTS. */
    GroupsLikers(GroupsTab t, String kind, String id) { super(t); this.kind = kind; this.id = id; }

    @Override CharSequence title() { return a.getString(R.string.so_likers); }

    @Override void load() {
        LinearLayout list = ui.vertical();
        body.addView(list);
        SocialApi s = social();
        pages(list, c -> s.likers(kind, id, c), this::row, null, R.string.so_likers_empty);
    }

    private void row(LinearLayout list, SocialApi.Liker l) {
        GroupsApi.Profile p = l.profile;
        if (p == null) return;
        boolean hasHandle = p.handle != null && !p.handle.isEmpty();
        LinearLayout card = p.key() != null ? ui.tapCard(list, v -> open(new GroupsMemberProfile(tab, p.key()))) : ui.card(list);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        View av = SocialUi.avatar(ui, p, 40);
        LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) av.getLayoutParams();
        alp.setMarginEnd(ui.dp(10));
        card.addView(av, alp);
        LinearLayout text = ui.vertical();
        card.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        TextView n = ui.text(text, p.name, 16, ui.cText);
        n.setTypeface(null, Typeface.BOLD);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        CharSequence ago = ui.ago(l.likedAt);
        String meta = (hasHandle ? "@" + p.handle : "") + (ago.length() > 0 ? (hasHandle ? " · " : "") + "♥ " + ago : "");
        if (!meta.isEmpty()) {
            TextView m = ui.muted(text, meta);
            m.setSingleLine(true); m.setEllipsize(TextUtils.TruncateAt.END);
        }
        if (!l.isMe && p.key() != null) followButton(this, card, p, l.isFollowing, on -> l.isFollowing = on);
    }

    /**
     * Follow / Following for `p` in `parent`, as on the follow lists: Following asks before
     * unfollowing, and the button changes in place. `changed` hears the new state.
     */
    static Button followButton(GroupsScreen s, LinearLayout parent, GroupsApi.Profile p, boolean following, java.util.function.Consumer<Boolean> changed) {
        return followButton(s, parent, p, following, R.string.fo_follow, changed);
    }

    static Button followButton(GroupsScreen s, LinearLayout parent, GroupsApi.Profile p, boolean following, int followRes,
                               java.util.function.Consumer<Boolean> changed) {
        GroupsUi ui = s.ui;
        boolean[] on = {following};
        Button fb = ui.button(parent, following ? R.string.fo_is_following : followRes, !following, null);
        ((LinearLayout.LayoutParams) fb.getLayoutParams()).setMarginStart(ui.dp(8));
        java.util.function.Consumer<GroupsApi.FollowState> set = st -> {
            on[0] = st != null ? st.isFollowing : !on[0];
            fb.setText(on[0] ? R.string.fo_is_following : followRes);
            fb.setBackgroundResource(on[0] ? R.drawable.bg_btn_ghost : R.drawable.bg_btn_accent);
            fb.setTextColor(on[0] ? ui.cText : ui.cBg);
            fb.setTypeface(null, on[0] ? Typeface.NORMAL : Typeface.BOLD);
            if (changed != null) changed.accept(on[0]);
            s.tab.markStale();
        };
        fb.setOnClickListener(v -> {
            if (!on[0]) s.submit(fb, () -> s.api.follow(p.key()), set, e -> ui.toast(ui.followError(e)));
            else ui.confirm(ui.s(R.string.fo_unfollow_q, ui.who(p)), R.string.fo_unfollow,
                    () -> s.submit(fb, () -> s.api.unfollow(p.key()), set, e -> ui.toast(ui.followError(e))));
        });
        return fb;
    }
}
