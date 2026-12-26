package com.sneakersdance.dgtempo;

import android.widget.LinearLayout;

/**
 * Moments / 动态 (website docs/social/moments.md): moments from members I follow and my own, newest
 * first, 20 a page, with New moment at the top. The first screen of MomentsActivity, opened from the
 * Me tab.
 */
final class MomentsScreen extends GroupsScreen {
    private final MomentCards cards = new MomentCards(this);

    MomentsScreen(GroupsTab t) { super(t); cards.onChanged = this::reload; }

    @Override CharSequence title() { return a.getString(R.string.so_moments); }

    @Override void load() {
        cards.clear();
        ui.wide(body, R.string.so_new_moment, true, v -> open(new MomentCompose(tab, null)));
        LinearLayout list = ui.vertical();
        list.setPadding(0, ui.dp(10), 0, 0);
        body.addView(list);
        SocialApi api = social();
        pages(list, api::feed, (l, m) -> cards.card(l, m, false, null), null, R.string.so_moments_empty);
    }

    @Override void onForeground() { cards.start(); }
    @Override void onBackground() { cards.stop(); }
    @Override void onClosed() { cards.release(); }
}
