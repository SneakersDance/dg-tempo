package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The bell's list (groups.md, "Notifications"). Opening it marks everything read; tapping one
 * opens its post, conversation, shared video (WatchActivity), the follower's profile, or its group.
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
            else if (PushText.chatFor(n.kind, n.groupSlug) != null) open(new GroupsChat(tab, n.groupSlug, n.groupName));
            else if (PushText.isSocial(n.kind) && "tempo".equals(n.targetKind) && n.targetId != null) WatchActivity.open(a, n.targetId, PushText.opensComments(n.kind));
            else if (PushText.isSocial(n.kind) && "moments".equals(n.targetKind) && n.targetId != null) open(new MomentDetail(tab, n.targetId, PushText.opensComments(n.kind)));
            else if (n.postId != null) open(new GroupsPost(tab, n.postId));
            else if (n.tempoVideoId != null) WatchActivity.open(a, n.tempoVideoId);
            else if (PushText.profileFor(n.kind, n.actor == null ? null : n.actor.handle) != null) open(new GroupsMemberProfile(tab, n.actor.handle));
            else if (n.groupSlug != null) open(new GroupsGroup(tab, n.groupSlug, n.groupName));
        });
        TextView t = ui.text(c, text(n), 14, ui.cText);
        if (!n.read) t.setTypeface(null, Typeface.BOLD);
        if (n.detail != null && "chat_removed".equals(n.kind)) ui.text(c, ui.s(R.string.gr_removed_reason, n.detail), 13, ui.cMuted);
        else if (n.detail != null && !"chat_mention".equals(n.kind)) ui.text(c, n.detail, 13, ui.cMuted);   // a mention's detail is a message id
        ui.muted(c, ui.ago(n.createdAt));
    }

    /** The same sentences as a push (PushText). */
    private String text(GroupsApi.Notification n) {
        String grp = n.groupName != null ? n.groupName : a.getString(R.string.gr_a_group);
        return PushText.notificationText(n.kind, ui.who(n.actor), grp, n.actorCount, a::getString);
    }
}
