package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The bell's list (groups.md, "Notifications"). Opening it marks everything read; tapping one
 * opens its post or group.
 */
final class GroupsNotifications extends GroupsScreen {
    GroupsNotifications(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.gr_notifications); }

    @Override void load() {
        Push.addSwitch(ui, body);           // push on / off for this phone (a build without Firebase: nothing)
        LinearLayout list = ui.vertical();
        body.addView(list);
        pages(list, api::notifications, this::row, first -> {
            boolean anyUnread = false;
            for (GroupsApi.Notification n : first.items) anyUnread |= !n.read;
            if (anyUnread) run(() -> { api.markAllRead(); return Boolean.TRUE; }, x -> tab.setUnread(0), e -> {});
            else tab.setUnread(0);
        }, R.string.gr_no_notifications);
    }

    private void row(LinearLayout list, GroupsApi.Notification n) {
        LinearLayout c = ui.tapCard(list, v -> {
            if ("message_request".equals(n.kind) && n.conversationId != null) open(new MessagesConversation(tab, n.conversationId));
            else if (n.postId != null) open(new GroupsPost(tab, n.postId));
            else if (n.groupSlug != null) open(new GroupsGroup(tab, n.groupSlug, n.groupName));
        });
        TextView t = ui.text(c, text(n), 14, ui.cText);
        if (!n.read) t.setTypeface(null, Typeface.BOLD);
        if (n.detail != null) ui.text(c, n.detail, 13, ui.cMuted);
        ui.muted(c, ui.ago(n.createdAt));
    }

    private String text(GroupsApi.Notification n) {
        String who = ui.who(n.actor);
        String grp = n.groupName != null ? n.groupName : a.getString(R.string.gr_a_group);
        switch (n.kind) {
            case "join_approved": return ui.s(R.string.gr_n_join_approved, grp);
            case "join_refused": return ui.s(R.string.gr_n_join_refused, grp);
            case "invited": return ui.s(R.string.gr_n_invited, who, grp);
            case "join_requested": return ui.s(R.string.gr_n_join_requested, who, grp);
            case "comment": return ui.s(R.string.gr_n_comment, who, grp);
            case "reply": return ui.s(R.string.gr_n_reply, who, grp);
            case "post_removed": return ui.s(R.string.gr_n_post_removed, grp);
            case "comment_removed": return ui.s(R.string.gr_n_comment_removed, grp);
            case "post_taken_down": return ui.s(R.string.gr_n_post_taken_down, grp);
            case "comment_taken_down": return ui.s(R.string.gr_n_comment_taken_down, grp);
            case "made_moderator": return ui.s(R.string.gr_n_made_moderator, who, grp);
            case "ownership_offered": return ui.s(R.string.gr_n_ownership_offered, who, grp);
            case "ownership_accepted": return ui.s(R.string.gr_n_ownership_accepted, who, grp);
            case "group_hidden": return ui.s(R.string.gr_n_group_hidden, grp);
            case "listing_confirm": return ui.s(R.string.li_n_confirm, who, grp);
            case "listing_confirmed": return ui.s(R.string.li_n_confirmed, who, grp);
            case "listing_declined": return ui.s(R.string.li_n_declined, who, grp);
            case "listing_withdrawn": return ui.s(R.string.li_n_withdrawn, grp);
            case "message_request": return ui.s(R.string.msg_n_request, who);
            default: return ui.s(R.string.gr_n_other, grp);
        }
    }
}
