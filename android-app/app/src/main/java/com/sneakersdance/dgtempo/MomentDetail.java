package com.sneakersdance.dgtempo;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One moment with its comments (from a notification, 💬, or a tap on a card): the card, the comments
 * with replies, and the composer pinned to the bottom. `focusComments`: scroll to the comments.
 */
final class MomentDetail extends GroupsScreen {
    private final String id;
    private final boolean focusComments;
    private final MomentCards cards = new MomentCards(this);
    private LinearLayout root;
    private SocialComments comments;
    private android.widget.ScrollView scroll;

    MomentDetail(GroupsTab t, String id, boolean focusComments) {
        super(t); this.id = id; this.focusComments = focusComments;
        cards.onChanged = tab::pop;
    }

    @Override CharSequence title() { return a.getString(R.string.so_moment); }

    @Override View make() {
        root = ui.vertical();
        scroll = (android.widget.ScrollView) super.make();
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return root;
    }

    @Override void load() {
        cards.clear();
        if (comments != null) { comments.close(); root.removeView(comments.composer); comments = null; }
        View sp = spinner(body);
        SocialApi api = social();
        run(() -> api.moment(id), m -> {
            body.removeView(sp);
            cards.card(body, m, true, this::toComments);
            comments = new SocialComments(a, ui, api, SocialApi.MOMENTS, m.id, m.mine, m.comments, m.commentsEnabled);
            comments.openProfile = p -> open(new GroupsMemberProfile(tab, p.handle));
            comments.onCount = d -> cards.commentsChanged(m, d);
            comments.onEnabled = on -> m.commentsEnabled = on;
            comments.header.setPadding(0, ui.dp(8), 0, ui.dp(4));
            body.addView(comments.header);
            body.addView(comments.list);
            root.addView(comments.composer);
            comments.load();
            if (focusComments) toComments();
        }, e -> {
            body.removeAllViews();
            if ("NOT_FOUND".equals(e.code)) {
                TextView t = ui.text(body, a.getString(R.string.so_moment_gone), 14, ui.cMuted);
                t.setGravity(Gravity.CENTER_HORIZONTAL);
                t.setPadding(0, ui.dp(24), 0, ui.dp(8));
            } else failed(body, e);
        });
    }

    private void toComments() {
        if (comments == null) return;
        scroll.post(() -> scroll.smoothScrollTo(0, comments.header.getTop()));
    }

    @Override void onForeground() { cards.start(); }
    @Override void onBackground() { cards.stop(); }
    @Override void onClosed() { cards.release(); if (comments != null) comments.close(); }
}
