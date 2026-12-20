package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One private conversation (docs/groups/messages.md): the other member and their trust facts, the
 * listing it is about, the fixed line that messages are not end-to-end encrypted, the messages, and
 * a composer that explains itself when sending isn't possible. Requests get Accept / Delete / Block
 * and report. Long-press one's own message to delete it (within 24 h) or someone else's to report it.
 * New messages are polled (MessagePoll): every 4 s on screen, 15 s in the background, then never.
 * In an accepted conversation (canSendMedia) the "+" adds pictures or a video (phase 3); the
 * statements are ticked once per conversation.
 */
final class MessagesConversation extends GroupsScreen {
    private final String id;
    private GroupsApi.Conversation conv;
    private LinearLayout head, olderBox, list, composer;
    private ScrollView scroll;
    private EditText input;
    private Button send;
    private android.widget.ImageButton attach;
    private LinearLayout mediaBox;
    private GroupsMediaPicker media;
    private TextView note;
    private final Set<String> ids = new HashSet<>();
    private String firstId, lastId;
    /** The last answer's serverTime: polls send it as `since` to get older messages that changed. */
    private String since;

    private final Handler h = new Handler(Looper.getMainLooper());
    private int pollGen = 0, failures = 0;
    private boolean foreground = false, loaded = false;
    private long backgroundSince = SystemClock.elapsedRealtime();

    /** The conversation on screen right now (app in the foreground), or null: PushService skips its pushes. */
    static volatile String openId;

    MessagesConversation(GroupsTab t, String conversationId) { super(t); id = conversationId; }

    @Override CharSequence title() { return conv == null ? a.getString(R.string.msg_conversation) : ui.who(conv.other); }

    @Override View make() {
        LinearLayout root = ui.vertical();
        scroll = (ScrollView) super.make();
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        composer = ui.vertical();
        composer.setBackgroundColor(ContextCompat.getColor(a, R.color.panel));
        composer.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(8));
        note = ui.text(composer, "", 12, ui.cMuted);
        note.setVisibility(View.GONE);
        mediaBox = ui.vertical();
        mediaBox.setVisibility(View.GONE);
        composer.addView(mediaBox);
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        attach = new android.widget.ImageButton(a);
        attach.setImageResource(R.drawable.ic_plus);
        attach.setColorFilter(ui.cText);
        attach.setBackgroundResource(android.R.drawable.list_selector_background);
        attach.setContentDescription(a.getString(R.string.cm_attach));
        attach.setOnClickListener(v -> toggleMedia());
        attach.setVisibility(View.GONE);
        line.addView(attach, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        input = ui.field(null, R.string.msg_hint, true, GroupsApi.MESSAGE_MAX, null);
        input.setMinLines(1); input.setMaxLines(5);
        line.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        send = ui.button(line, R.string.gr_send, true, v -> send());
        ((LinearLayout.LayoutParams) send.getLayoutParams()).setMarginStart(ui.dp(8));
        composer.addView(line);
        composer.setVisibility(View.GONE);
        root.addView(composer);
        return root;
    }

    @Override void load() {
        loaded = false;
        ids.clear(); firstId = null; lastId = null; since = null;
        h.removeCallbacksAndMessages(null);
        View sp = spinner(body);
        run(() -> api.messages(id, null, null), page -> {
            body.removeView(sp);
            conv = page.conversation;
            since = page.serverTime;
            tab.retitle(this);
            head = ui.vertical();
            body.addView(head);
            renderHead();
            olderBox = ui.vertical();
            body.addView(olderBox);
            list = ui.vertical();
            body.addView(list);
            older(page.hasOlder);
            if (page.items.isEmpty()) ui.muted(list, a.getString(R.string.msg_empty)).setTag("empty");
            append(page.items);
            composerState();
            scrollDown(true);
            loaded = true;
            failures = 0;
            tab.refreshMessageBadge();
            schedule();
        }, e -> { composer.setVisibility(View.GONE); failed(body, e); });
    }

    // ---------------------------------------------------------------- polling

    @Override void onForeground() {
        openId = id;
        if (foreground) return;
        foreground = true;
        if (loaded) { pollGen++; h.removeCallbacksAndMessages(null); poll(pollGen); }
    }

    @Override void onBackground() {
        if (id.equals(openId)) openId = null;
        if (!foreground) return;
        foreground = false;
        backgroundSince = SystemClock.elapsedRealtime();
        if (loaded) schedule();
    }

    @Override void onClosed() { if (id.equals(openId)) openId = null; pollGen++; h.removeCallbacksAndMessages(null); if (media != null) media.release(); }

    private void schedule() {
        h.removeCallbacksAndMessages(null);
        long d = MessagePoll.next(foreground, backgroundSince, SystemClock.elapsedRealtime(), failures);
        if (d == MessagePoll.STOP || !alive) return;
        final int gen = ++pollGen;
        h.postDelayed(() -> poll(gen), d);
    }

    private void poll(int gen) {
        if (gen != pollGen || !alive) return;
        final String after = lastId, from = since;
        run(() -> api.messages(id, after, null, from), page -> {
            if (gen != pollGen) return;
            failures = 0;
            if (page.serverTime != null) since = page.serverTime;
            replace(page.changed);
            GroupsApi.Conversation nc = page.conversation;
            boolean changed = nc != null && (!conv.sendState.equals(nc.sendState) || !conv.myStatus.equals(nc.myStatus) || conv.canSend != nc.canSend
                    || conv.canSendMedia != nc.canSendMedia);
            if (nc != null) conv = nc;
            if (changed) { renderHead(); composerState(); }
            boolean atEnd = nearEnd();
            if (append(page.items) > 0) {
                scrollDown(atEnd);
                if (foreground) tab.refreshMessageBadge();
            }
            schedule();
        }, e -> {
            if (gen != pollGen) return;
            failures++;
            if ("UNAUTHORIZED".equals(e.code) || "NOT_FOUND".equals(e.code) || "MESSAGES_CLOSED".equals(e.code)) return;
            schedule();
        });
    }

    // ---------------------------------------------------------------- the top

    private void renderHead() {
        head.removeAllViews();
        LinearLayout c = ui.card(head);
        TextView who = ui.text(c, ui.who(conv.other), 16, ui.cText);
        who.setTypeface(null, Typeface.BOLD);
        GroupsMemberProfile.link(this, who, conv.other);
        ui.trust(c, conv.otherTrust);

        if (conv.request()) {
            ui.text(c, ui.s(R.string.msg_request_from, ui.who(conv.other)), 14, ui.cAccent).setPadding(0, ui.dp(6), 0, 0);
            LinearLayout b = ui.buttons(c);
            ui.button(b, R.string.gr_accept, true, v -> run(() -> api.acceptConversation(id), cv -> {
                if (cv != null) conv = cv;
                tab.markStale();
                tab.refreshMessageBadge();
                renderHead(); composerState();
            }));
            ui.button(b, R.string.gr_delete, false, v -> ui.confirm(a.getString(R.string.msg_delete_request_q), R.string.gr_delete,
                    () -> act(() -> api.declineConversation(id), this::closeAndRefresh)));
            if (conv.other != null) ui.button(b, R.string.msg_block_report, false, v -> blockAndReport());
        } else {
            LinearLayout b = ui.buttons(c);
            if (conv.other != null && !"blocked".equals(conv.sendState))
                ui.button(b, R.string.msg_block, false, v -> ui.confirm(ui.s(R.string.msg_block_q, ui.who(conv.other)), R.string.msg_block,
                        () -> act(() -> api.block(conv.other.id, null), null)));
            ui.button(b, R.string.msg_leave, false, v -> ui.confirm(a.getString(R.string.msg_leave_q), R.string.msg_leave,
                    () -> act(() -> api.leaveConversation(id), this::closeAndRefresh)));
        }

        if (conv.listing != null) {
            GroupsApi.ListingRef l = conv.listing;
            LinearLayout lc = ui.tapCard(head, v -> open(new GroupsPost(tab, l.postId)));
            ui.text(lc, ui.s(R.string.msg_about, l.title), 14, ui.cText).setTypeface(null, Typeface.BOLD);
            ui.muted(lc, ui.listingType(l.type) + " · " + ui.listingStatus(l.status) + (l.groupName != null ? " · " + l.groupName : ""));
            ui.scamWarning(head);
        }

        TextView e2e = ui.text(head, a.getString(R.string.msg_not_encrypted), 12, ui.cMuted);
        e2e.setGravity(Gravity.CENTER_HORIZONTAL);
        e2e.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(2));
        TextView tip = ui.text(head, a.getString(R.string.msg_long_press), 11, ui.cDim);
        tip.setGravity(Gravity.CENTER_HORIZONTAL);
        tip.setPadding(0, 0, 0, ui.dp(8));
    }

    private void closeAndRefresh() {
        tab.markStale();
        tab.refreshMessageBadge();
        tab.pop();
    }

    /** Report the request's message, then block the sender. */
    private void blockAndReport() {
        GroupsApi.Message theirs = null;
        for (int i = list.getChildCount() - 1; i >= 0 && theirs == null; i--) {
            Object t = list.getChildAt(i).getTag();
            if (t instanceof GroupsApi.Message && !((GroupsApi.Message) t).mine && !((GroupsApi.Message) t).gone()) theirs = (GroupsApi.Message) t;
        }
        Runnable block = () -> act(() -> { api.block(conv.other.id, null); api.declineConversation(id); }, this::closeAndRefresh);
        if (theirs == null) ui.confirm(ui.s(R.string.msg_block_q, ui.who(conv.other)), R.string.msg_block, block);
        else GroupsReport.showMessage(this, theirs.id, block);
    }

    // ---------------------------------------------------------------- messages

    private void older(boolean hasOlder) {
        olderBox.removeAllViews();
        if (!hasOlder) return;
        Button b = ui.wide(olderBox, R.string.msg_older, false, null);
        b.setOnClickListener(v -> {
            b.setEnabled(false);
            final String before = firstId;
            run(() -> api.messages(id, null, before), page -> {
                int at = 0;
                for (GroupsApi.Message m : page.items) {
                    if (!ids.add(m.id)) continue;
                    list.addView(bubble(m), at++);
                }
                if (!page.items.isEmpty()) firstId = page.items.get(0).id;
                older(page.hasOlder);
            }, e -> { b.setEnabled(true); ui.toast(ui.error(e)); });
        });
    }

    /** Adds the new ones at the end; returns how many were new. */
    private int append(List<GroupsApi.Message> items) {
        int n = 0;
        for (GroupsApi.Message m : items) {
            if (m == null || m.id == null || !ids.add(m.id)) continue;
            if (firstId == null) firstId = m.id;
            lastId = m.id;
            if (n == 0) for (int i = list.getChildCount() - 1; i >= 0; i--) if ("empty".equals(list.getChildAt(i).getTag())) list.removeViewAt(i);
            list.addView(bubble(m));
            n++;
        }
        return n;
    }

    /** Older messages that changed (deleted, removed, video ready): redrawn in place, by id. */
    private void replace(List<GroupsApi.Message> changed) {
        if (changed == null || changed.isEmpty()) return;
        for (GroupsApi.Message m : changed) {
            if (m == null || m.id == null) continue;
            for (int i = 0; i < list.getChildCount(); i++) {
                View v = list.getChildAt(i);
                if (v.getTag() instanceof GroupsApi.Message && m.id.equals(((GroupsApi.Message) v.getTag()).id)) {
                    v.setTag(m);
                    fill((LinearLayout) v, m);
                    break;
                }
            }
        }
    }

    private View bubble(GroupsApi.Message m) {
        LinearLayout row = ui.vertical();
        row.setTag(m);
        row.setGravity(m.mine ? Gravity.END : Gravity.START);
        row.setPadding(m.mine ? ui.dp(48) : 0, ui.dp(3), m.mine ? 0 : ui.dp(48), ui.dp(3));
        fill(row, m);
        return row;
    }

    private void fill(LinearLayout row, GroupsApi.Message m) {
        row.removeAllViews();
        LinearLayout b = ui.vertical();
        b.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ui.dp(12));
        if (m.mine) { bg.setColor(ContextCompat.getColor(a, R.color.panel)); bg.setStroke(ui.dp(1), ui.cAccent); }
        else bg.setColor(ContextCompat.getColor(a, R.color.panel));
        b.setBackground(bg);
        if (m.listing != null) {
            TextView ab = ui.text(b, ui.s(R.string.msg_about, m.listing.title), 12, ui.cAccent);
            ab.setOnClickListener(v -> open(new GroupsPost(tab, m.listing.postId)));
        }
        if (m.gone()) {
            TextView t = ui.text(b, a.getString(m.removed() ? R.string.msg_removed : R.string.msg_deleted), 14, ui.cMuted);
            t.setTypeface(null, Typeface.ITALIC);
        } else {
            if (!m.body.isEmpty()) ui.userText(b, m.body, 15);
            GroupsMedia.grid(ui, b, m.media, a.getResources().getDisplayMetrics().widthPixels * 3 / 5, null);
        }
        TextView when = ui.text(b, ui.ago(m.createdAt), 11, ui.cDim);
        when.setGravity(m.mine ? Gravity.END : Gravity.START);
        row.addView(b, new LinearLayout.LayoutParams(-2, -2));
        View.OnLongClickListener lc = v -> { longPress(row, m); return true; };
        b.setOnLongClickListener(lc);
        for (int i = 0; i < b.getChildCount(); i++) b.getChildAt(i).setOnLongClickListener(lc);
    }

    private void longPress(LinearLayout row, GroupsApi.Message m) {
        if (m.gone()) return;
        if (m.mine) {
            if (!m.canDelete) { ui.toast(R.string.msg_cant_delete); return; }
            ui.confirm(a.getString(R.string.msg_delete_q), R.string.gr_delete, () -> run(() -> { api.deleteMessage(m.id); return Boolean.TRUE; }, x -> {
                m.body = null; m.status = "deleted"; m.canDelete = false;
                fill(row, m);
            }));
        } else {
            new AlertDialog.Builder(a).setItems(new String[]{a.getString(R.string.msg_report)}, (d, w) -> GroupsReport.showMessage(this, m.id, null))
                    .setNegativeButton(R.string.up_cancel, null).show();
        }
    }

    // ---------------------------------------------------------------- the composer

    /** The composer, or why one can't send (messages.md, "Message requests"). */
    private void composerState() {
        if (conv == null) { composer.setVisibility(View.GONE); return; }
        composer.setVisibility(View.VISIBLE);
        int why;
        switch (conv.sendState) {
            case "accept_and_send": why = R.string.msg_state_accept; break;
            case "first_message": why = R.string.msg_state_first; break;
            case "wait": why = R.string.msg_state_wait; break;
            case "declined": why = R.string.msg_state_declined; break;
            case "blocked": why = R.string.msg_state_blocked; break;
            default: why = 0;
        }
        note.setVisibility(why == 0 ? View.GONE : View.VISIBLE);
        if (why != 0) note.setText(why == R.string.msg_state_wait ? ui.s(why, ui.who(conv.other)) : a.getString(why));
        input.setEnabled(conv.canSend);
        send.setEnabled(conv.canSend);
        input.setHint(conv.canSend ? R.string.msg_hint : R.string.msg_hint_off);
        boolean mediaOk = GroupsTab.mediaOn && conv.canSend && conv.canSendMedia;
        attach.setVisibility(mediaOk ? View.VISIBLE : View.GONE);
        if (media != null) {
            media.conversationConsented = conv.mediaConsent || media.conversationConsented;
            if (conv.mediaConsentId != null) media.conversationConsentId = conv.mediaConsentId;
        }
        if (!mediaOk) mediaBox.setVisibility(View.GONE);
    }

    /** Shows or hides the pictures and video strip above the text field. */
    private void toggleMedia() {
        if (media == null) {
            media = new GroupsMediaPicker(this, "message", null, id, ui.who(conv.other));
            media.conversationConsented = conv.mediaConsent;
            media.conversationConsentId = conv.mediaConsentId;
            mediaBox.addView(media.view());
        }
        mediaBox.setVisibility(mediaBox.getVisibility() == View.VISIBLE && media.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void send() {
        String t = input.getText().toString().trim();
        boolean hasMedia = media != null && !media.isEmpty();
        if (t.isEmpty() && !hasMedia) return;
        if (t.length() > GroupsApi.MESSAGE_MAX) { ui.toast(R.string.msg_err_body); return; }
        if (hasMedia && media.blocker() != 0) { ui.toast(media.blocker()); return; }
        java.util.List<String> ids = hasMedia ? media.mediaIds() : null;
        send.setEnabled(false);
        run(GroupsMediaPicker.retrying(() -> api.sendMessage(id, t, null, ids)), sent -> {
            input.setText("");
            if (hasMedia) { media.sent(); mediaBox.setVisibility(View.GONE); }
            String before = conv.sendState + conv.myStatus;
            if (sent.conversation != null) conv = sent.conversation;
            if (!before.equals(conv.sendState + conv.myStatus)) renderHead();
            if (sent.message != null) { java.util.List<GroupsApi.Message> one = new java.util.ArrayList<>(); one.add(sent.message); append(one); }
            composerState();
            scrollDown(true);
            tab.markStale();
        }, e -> { send.setEnabled(conv.canSend); ui.toast(ui.error(e)); });
    }

    private boolean nearEnd() {
        View c = scroll.getChildAt(0);
        return c == null || scroll.getScrollY() + scroll.getHeight() >= c.getHeight() - ui.dp(80);
    }

    private void scrollDown(boolean really) { if (really) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }

    // ---------------------------------------------------------------- starting one

    /**
     * New message: to a member (`to`), or by @handle when `to` is null; with a listing attached when
     * `listing` is given (the scam warning shows then). Opens the conversation once sent: there is
     * one per pair, so this may continue an earlier one.
     */
    static void compose(GroupsScreen s, String handle, GroupsApi.Profile to, GroupsApi.Post listing) {
        GroupsUi ui = s.ui;
        ScrollView[] hold = new ScrollView[1];
        LinearLayout box = ui.dialogBody(hold);
        EditText who = null;
        if (to == null) {
            who = ui.field(box, R.string.msg_to_hint, false, 40, handle);
            who.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_FILTER);
        } else {
            ui.text(box, ui.s(R.string.msg_to, ui.who(to)), 14, ui.cText);
        }
        if (listing != null && listing.listing != null) {
            ui.text(box, ui.s(R.string.msg_about, listing.listing.title), 13, ui.cAccent).setPadding(0, ui.dp(6), 0, 0);
            ui.scamWarning(box);
        }
        EditText text = ui.field(box, R.string.msg_hint, true, GroupsApi.MESSAGE_MAX, null);
        ui.muted(box, s.a.getString(R.string.msg_request_note));
        TextView e2e = ui.text(box, s.a.getString(R.string.msg_not_encrypted), 12, ui.cMuted);
        e2e.setPadding(0, ui.dp(6), 0, 0);
        final EditText whoF = who;
        AlertDialog d = new AlertDialog.Builder(s.a).setTitle(R.string.msg_new).setView(hold[0])
                .setPositiveButton(R.string.gr_send, null).setNegativeButton(R.string.up_cancel, null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String h = whoF == null ? null : whoF.getText().toString().trim();
            if (h != null && h.startsWith("@")) h = h.substring(1).trim();
            String body = text.getText().toString().trim();
            if (whoF != null && (h == null || h.isEmpty())) { ui.toast(R.string.msg_err_handle); return; }
            if (body.isEmpty()) { ui.toast(R.string.msg_err_body); return; }
            v.setEnabled(false);
            final String hh = h;
            s.run(() -> s.api.startConversation(hh, to == null ? null : to.id, listing == null ? null : listing.id, body), sent -> {
                d.dismiss();
                s.tab.markStale();
                if (sent.conversation != null && sent.conversation.id != null) s.open(new MessagesConversation(s.tab, sent.conversation.id));
            }, e -> {
                v.setEnabled(true);
                if ("FORBIDDEN".equals(e.code)) ui.toast(R.string.msg_err_groups_only);
                else if ("NOT_FOUND".equals(e.code)) ui.toast(R.string.msg_err_no_member);
                else ui.toast(ui.error(e));
            });
        }));
        d.show();
    }
}
