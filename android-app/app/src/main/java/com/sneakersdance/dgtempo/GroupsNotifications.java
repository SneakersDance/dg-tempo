package com.sneakersdance.dgtempo;

import android.annotation.SuppressLint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The bell's list (groups.md, "Notifications"). Opening it marks everything read; tapping one
 * opens its post, conversation, shared video (WatchActivity), the follower's profile, or its group.
 * The avatar(s) and the name open the member's profile; a grouped like's stacked avatars and its
 * "and N others" open who liked it (GroupsLikers); a follow has Follow back (NotifTaps decides).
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
            if (anyUnread) run(() -> { api.markAllRead(); return Boolean.TRUE; }, x -> { tab.setUnread(0); tab.refreshMessageBadge(); }, e -> {});
            else tab.setUnread(0);
        }, R.string.gr_no_notifications);
    }

    private void row(LinearLayout list, GroupsApi.Notification n) {
        LinearLayout c = ui.tapCard(list, v -> go(NotifTaps.row(n), n));
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        List<GroupsApi.Profile> faces = NotifTaps.avatarList(n);
        if (!faces.isEmpty()) {
            View av = avatars(faces);
            NotifTaps.Open o = NotifTaps.avatars(n);
            if (o != NotifTaps.Open.NONE) {
                av.setOnClickListener(v -> go(o, n));
                av.setBackgroundResource(android.R.drawable.list_selector_background);
                av.setContentDescription(o == NotifTaps.Open.LIKERS ? a.getString(R.string.so_see_likers) : ui.who(n.actor));
                av.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            }
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
            alp.setMarginEnd(ui.dp(10));
            c.addView(av, alp);
        }
        LinearLayout col = ui.vertical();
        c.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        String who = ui.who(n.actor), line = text(n);
        TextView t = ui.text(col, line, 14, ui.cText);
        if (!n.read) t.setTypeface(null, Typeface.BOLD);
        SpannableString sp = new SpannableString(line);
        boolean spans = false;
        int[] w = n.actor != null && NotifTaps.actorHandle(n) != null ? NotifTaps.whoRange(line, who) : null;
        if (w != null) { sp.setSpan(link(() -> go(NotifTaps.Open.PROFILE, n), true), w[0], w[1], 0); spans = true; }
        int[] o = NotifTaps.others(n) == NotifTaps.Open.LIKERS ? NotifTaps.othersRange(line, who, n.actorCount) : null;
        if (o != null) { sp.setSpan(link(() -> go(NotifTaps.Open.LIKERS, n), false), o[0], o[1], 0); spans = true; }
        if (spans) { t.setText(sp); spanTaps(t); }
        if (n.detail != null && "chat_removed".equals(n.kind)) ui.text(col, ui.s(R.string.gr_removed_reason, n.detail), 13, ui.cMuted);
        else if (n.detail != null && !"chat_mention".equals(n.kind)) ui.text(col, n.detail, 13, ui.cMuted);   // a mention's detail is a message id
        ui.muted(col, ui.ago(n.createdAt));
        if (NotifTaps.followBack(n))
            GroupsLikers.followButton(this, c, n.actor, n.followingActor, R.string.fo_follow_back, on -> n.followingActor = on);
    }

    /** Opens what a part of a row points at. */
    private void go(NotifTaps.Open o, GroupsApi.Notification n) {
        switch (o) {
            case CONVERSATION: open(new MessagesConversation(tab, n.conversationId)); return;
            case CHAT: open(new GroupsChat(tab, n.groupSlug, n.groupName)); return;
            case VIDEO: WatchActivity.open(a, SocialApi.TEMPO.equals(NotifTaps.targetKind(n)) ? n.targetId : n.tempoVideoId,
                    PushText.isSocial(n.kind) && PushText.opensComments(n.kind)); return;
            case MOMENT: open(new MomentDetail(tab, n.targetId, PushText.opensComments(n.kind))); return;
            case POST: open(new GroupsPost(tab, n.postId)); return;
            case PROFILE: if (NotifTaps.actorHandle(n) != null) open(new GroupsMemberProfile(tab, NotifTaps.actorHandle(n))); return;
            case GROUP: open(new GroupsGroup(tab, n.groupSlug, n.groupName)); return;
            case LIKERS: open(new GroupsLikers(tab, NotifTaps.targetKind(n), n.targetId)); return;
            default:
        }
    }

    /** Up to 3 avatars, each over the next one, the newest in front. */
    private View avatars(List<GroupsApi.Profile> faces) {
        int size = 40, step = 16;
        FrameLayout f = new FrameLayout(a);
        for (int i = faces.size() - 1; i >= 0; i--) {
            View v = SocialUi.avatar(ui, faces.get(i), faces.size() > 1 ? 32 : size);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(v.getLayoutParams().width, v.getLayoutParams().height);
            lp.setMarginStart(ui.dp(step * i));
            lp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
            v.setLayoutParams(lp);
            f.addView(v);
        }
        int w = faces.size() > 1 ? 32 + step * (faces.size() - 1) : size;
        f.setMinimumWidth(ui.dp(w));
        f.setMinimumHeight(ui.dp(size));
        return f;
    }

    /** A tappable part of the sentence: the name (bold) or "and N others" (the accent colour). */
    private ClickableSpan link(Runnable r, boolean name) {
        return new ClickableSpan() {
            @Override public void onClick(View widget) { r.run(); }
            @Override public void updateDrawState(TextPaint p) {
                p.setUnderlineText(false);
                p.setFakeBoldText(name);
                if (!name) p.setColor(ui.cAccent);
            }
        };
    }

    /** Taps on a span run it; any other tap goes on to the row (a LinkMovementMethod would swallow it). */
    @SuppressLint("ClickableViewAccessibility")
    private static void spanTaps(TextView t) {
        ClickableSpan[] down = new ClickableSpan[1];
        t.setOnTouchListener((v, e) -> {
            ClickableSpan s = at(t, e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: down[0] = s; return s != null;
                case MotionEvent.ACTION_UP:
                    if (down[0] != null && down[0] == s) { s.onClick(t); down[0] = null; return true; }
                    down[0] = null; return false;
                case MotionEvent.ACTION_CANCEL: down[0] = null; return false;
                default: return down[0] != null;
            }
        });
    }

    private static ClickableSpan at(TextView t, MotionEvent e) {
        Layout l = t.getLayout();
        if (l == null || !(t.getText() instanceof Spanned)) return null;
        int x = (int) e.getX() - t.getTotalPaddingLeft() + t.getScrollX(), y = (int) e.getY() - t.getTotalPaddingTop() + t.getScrollY();
        int line = l.getLineForVertical(y);
        if (x < l.getLineLeft(line) || x > l.getLineRight(line)) return null;
        int off = l.getOffsetForHorizontal(line, x);
        ClickableSpan[] s = ((Spanned) t.getText()).getSpans(off, off, ClickableSpan.class);
        return s.length > 0 ? s[0] : null;
    }

    /** The same sentences as a push (PushText). */
    private String text(GroupsApi.Notification n) {
        String grp = n.groupName != null ? n.groupName : a.getString(R.string.gr_a_group);
        return PushText.notificationText(n.kind, ui.who(n.actor), grp, n.actorCount, a::getString);
    }
}
