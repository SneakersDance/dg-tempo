package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The Messages tab's first screen (docs/groups/messages.md, "Pages"): Conversations and Requests,
 * with unread counts, and New message by @handle. Message settings sit behind the header's gear.
 */
final class MessagesHome extends GroupsScreen {
    private boolean requests = false;
    private int requestCount = 0;

    MessagesHome(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.tab_messages); }

    @Override void load() {
        LinearLayout top = new LinearLayout(a);
        top.setPadding(0, ui.dp(4), 0, ui.dp(6));
        Button[] seg = new Button[2];
        for (int i = 0; i < 2; i++) {
            Button b = new Button(a, null, 0, R.style.BtnGhost);
            b.setAllCaps(false);
            final boolean r = i == 1;
            b.setOnClickListener(v -> { if (requests != r) { requests = r; reload(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(44), 1);
            if (i > 0) lp.setMarginStart(ui.dp(6));
            top.addView(b, lp);
            seg[i] = b;
        }
        seg[0].setText(R.string.msg_conversations);
        seg[1].setText(requestCount > 0 ? ui.s(R.string.msg_requests_n, requestCount) : a.getString(R.string.msg_requests));
        ui.choose(seg, requests ? 1 : 0);
        body.addView(top);

        // The count on "Requests", and the bottom bar's badge with it.
        run(api::messageCounts, c -> {
            requestCount = c.requests;
            seg[1].setText(c.requests > 0 ? ui.s(R.string.msg_requests_n, c.requests) : a.getString(R.string.msg_requests));
            if (tab.onMessageCount != null) tab.onMessageCount.accept(c.total());
        }, e -> {});

        if (!requests) ui.wide(body, R.string.msg_new, true, v -> MessagesConversation.compose(this, null, null, null));
        if (!requests && GroupsTab.nearbyOn) ui.wide(body, R.string.so_nearby, false, v -> open(new NearbyScreen(tab)));
        else ui.muted(body, a.getString(R.string.msg_requests_help));
        LinearLayout list = ui.vertical();
        list.setPadding(0, ui.dp(8), 0, 0);
        body.addView(list);
        pages(list, c -> api.conversations(requests ? "requests" : "inbox", c), this::row, null,
                requests ? R.string.msg_no_requests : R.string.msg_no_conversations);
    }

    /** One conversation: who, what it's about, the last message, when, unread. */
    private void row(LinearLayout list, GroupsApi.Conversation c) {
        LinearLayout card = ui.tapCard(list, v -> open(new MessagesConversation(tab, c.id)));
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = ui.text(null, ui.who(c.other), 16, ui.cText);
        name.setTypeface(null, Typeface.BOLD);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        if (c.unread > 0) ui.tag(line, ui.s(R.string.gr_unread_n, c.unread), ui.cAccent);
        if (c.otherTrust != null && c.otherTrust.warning) ui.tag(line, a.getString(R.string.li_warning_tag), ui.cDanger);
        else if (c.otherTrust != null && c.otherTrust.newAccount) ui.tag(line, a.getString(R.string.li_new_account), ui.cAccent);
        card.addView(line);
        if (c.listing != null) {
            TextView ab = ui.text(card, ui.s(R.string.msg_about, c.listing.title), 12, ui.cAccent);
            ab.setSingleLine(true); ab.setEllipsize(TextUtils.TruncateAt.END);
        }
        if (c.hasLast) {
            String body = c.lastBody == null ? a.getString("removed".equals(c.lastStatus) ? R.string.msg_removed : R.string.msg_deleted) : c.lastBody;
            TextView last = ui.text(card, c.lastMine ? ui.s(R.string.msg_you, body) : body, 14, c.unread > 0 ? ui.cText : ui.cMuted);
            last.setMaxLines(2); last.setEllipsize(TextUtils.TruncateAt.END);
            if (c.unread > 0) last.setTypeface(null, Typeface.BOLD);
        }
        ui.muted(card, ui.ago(c.lastMessageAt));
    }
}
