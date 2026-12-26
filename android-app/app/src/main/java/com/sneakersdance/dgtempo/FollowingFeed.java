package com.sneakersdance.dgtempo;

import android.widget.LinearLayout;

/**
 * Following (docs/follows.md): posts, listings and shared videos from the members I follow, newest
 * first. Opened from the Me tab (it is about people, not groups; it used to be the 4th segment of
 * Groups home, website docs/social/discover.md).
 */
final class FollowingFeed extends GroupsScreen {
    FollowingFeed(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.fo_feed); }

    @Override void load() {
        LinearLayout list = ui.vertical();
        list.setPadding(0, ui.dp(8), 0, 0);
        body.addView(list);
        pages(list, api::followingFeed, (l, item) -> {
            if (item.isVideo()) videoRow(this, l, item.video);
            else GroupsGroup.postCard(this, l, item.post, true);
        }, null, R.string.fo_feed_empty);
    }

    /** A shared video as a card in a list of posts; opens WatchActivity. */
    static void videoRow(GroupsScreen s, LinearLayout list, org.json.JSONObject v) {
        VideoCell c = VideoCell.row(s.a);
        c.view.setBackgroundResource(R.drawable.bg_card);           // like ui.tapCard, so it sits among the posts
        c.view.setForeground(androidx.core.content.ContextCompat.getDrawable(s.a, android.R.drawable.list_selector_background));
        c.view.setPadding(s.ui.dp(14), s.ui.dp(12), s.ui.dp(14), s.ui.dp(12));
        c.bind(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = s.ui.dp(10);
        list.addView(c.view, lp);
    }
}
