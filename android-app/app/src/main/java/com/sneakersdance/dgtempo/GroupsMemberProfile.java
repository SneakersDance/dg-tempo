package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

/**
 * A member's profile from Groups and Messages (GET /api/v1/users/{handle}): name and @handle, the
 * bio, the trust facts (no ratings), and Message / Block / Unblock. Reached by tapping an author's
 * name. NOT_FOUND also means the member blocked me: "This profile isn't available".
 */
final class GroupsMemberProfile extends GroupsScreen {
    private final String handle;
    private GroupsApi.MemberProfile member;

    GroupsMemberProfile(GroupsTab t, String handle) { super(t); this.handle = handle; }

    /** Makes `t` open the profile of `p` when tapped (members without a handle have none). */
    static void link(GroupsScreen s, TextView t, GroupsApi.Profile p) {
        if (t == null || p == null || p.handle == null || p.handle.isEmpty()) return;
        t.setClickable(true);
        t.setOnClickListener(v -> s.open(new GroupsMemberProfile(s.tab, p.handle)));
    }

    @Override CharSequence title() { return member == null || member.profile == null ? "@" + handle : member.profile.name; }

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
        android.widget.LinearLayout c = ui.card(body);
        TextView n = ui.text(c, p.name, 18, ui.cText);
        n.setTypeface(null, Typeface.BOLD);
        if (p.handle != null) ui.muted(c, "@" + p.handle);
        if (member.bio != null && !member.bio.trim().isEmpty()) ui.userText(c, member.bio, 14).setPadding(0, ui.dp(6), 0, ui.dp(2));
        ui.trust(c, member.trust);

        boolean self = p.id != null && p.id.equals(tab.myId);
        if (self) return;
        android.widget.LinearLayout b = ui.buttons(c);
        if (GroupsTab.messagesOn && !member.blocked) ui.button(b, R.string.li_message, true, v -> MessagesConversation.compose(this, null, p, null));
        if (member.blocked) {
            ui.muted(c, a.getString(R.string.pr_blocked_note));
            ui.button(b, R.string.pr_unblock, false, v -> act(() -> api.unblock(p.id), null));
        } else {
            ui.button(b, R.string.msg_block, false, v -> ui.confirm(ui.s(R.string.msg_block_q, ui.who(p)), R.string.msg_block,
                    () -> act(() -> api.block(p.id, null), null)));
        }
    }
}
