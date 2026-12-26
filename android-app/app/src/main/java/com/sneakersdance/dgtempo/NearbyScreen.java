package com.sneakersdance.dgtempo;

import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Nearby (website docs/social/location.md) in the Messages tab: members who also share their
 * location, nearest first, at any distance, 50 a page. Each card shows the rounded distance (never a
 * position), when they were last seen and the bio's first line; a tap opens the profile (Moments |
 * Videos, Follow, Message). Opening it sends a fresh position first. Without sharing: the explainer
 * and the switch.
 */
final class NearbyScreen extends GroupsScreen {
    NearbyScreen(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.so_nearby); }

    @Override void load() {
        View sp = spinner(body);
        SocialApi api = social();
        LocationShare.ping(a, LocationPing.Reason.NEARBY, () -> {
            if (!alive) return;
            run(() -> api.nearby(null), p -> {
                body.removeView(sp);
                LocationShare.setOn(a, true);
                if (p.items.isEmpty()) empty(body, R.string.so_nearby_empty);
                more(body, api, p);
            }, e -> {
                body.removeAllViews();
                if ("SHARING_OFF".equals(e.code)) { LocationShare.setOn(a, false); off(); }
                else if ("HANDLE_REQUIRED".equals(e.code)) { ui.muted(body, a.getString(R.string.so_handle_needed)); ui.wide(body, R.string.so_pick_handle, true, v -> MainActivity.openAccount(a)); }
                else failed(body, e);
            });
        });
    }

    /** Not sharing: what Nearby is, and the switch. */
    private void off() {
        LinearLayout c = ui.card(body);
        ui.text(c, a.getString(R.string.so_nearby_off), 15, ui.cText);
        ui.muted(c, a.getString(R.string.so_explainer_2)).setPadding(0, ui.dp(8), 0, 0);
        Button b = ui.wide(c, R.string.so_share_location, true, null);
        b.setOnClickListener(v -> { b.setEnabled(false); LocationShare.turnOn(this, on -> { b.setEnabled(true); if (on) reload(); }); });
    }

    private void more(LinearLayout list, SocialApi api, GroupsApi.Page<SocialApi.Nearby> p) {
        for (SocialApi.Nearby n : p.items) row(list, n);
        if (p.nextCursor == null) return;
        Button b = ui.wide(list, R.string.gr_load_more, false, null);
        b.setOnClickListener(v -> {
            b.setEnabled(false);
            run(() -> api.nearby(p.nextCursor), next -> { list.removeView(b); more(list, api, next); }, e -> { b.setEnabled(true); ui.toast(SocialUi.error(ui, e)); });
        });
    }

    private void row(LinearLayout list, SocialApi.Nearby n) {
        GroupsApi.Profile p = n.profile;
        LinearLayout c = ui.tapCard(list, v -> { if (p != null && p.handle != null) open(new GroupsMemberProfile(tab, p.handle)); });
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        View av = SocialUi.avatar(ui, p, 48);
        LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) av.getLayoutParams();
        alp.setMarginEnd(ui.dp(12));
        line.addView(av, alp);
        LinearLayout text = ui.vertical();
        TextView name = ui.text(text, p == null ? a.getString(R.string.gr_someone) : p.name, 16, ui.cText);
        name.setTypeface(null, Typeface.BOLD);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
        if (p != null && p.handle != null) ui.muted(text, "@" + p.handle).setSingleLine(true);
        String seen = seen(n.lastSeenAt);
        ui.text(text, n.distance + (seen.isEmpty() ? "" : " · " + seen), 13, ui.cAccent);
        String bio = n.bioLine();
        if (bio != null) {
            TextView b = ui.text(text, bio, 13, ui.cMuted);
            b.setSingleLine(true); b.setEllipsize(TextUtils.TruncateAt.END);
        }
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(line);
        c.setContentDescription(name.getText() + ", " + n.distance);
    }

    /** "seen today", "seen 3 days ago". */
    private String seen(String iso) {
        long at = WatchActivity.parseTime(iso);
        if (at <= 0) return "";
        CharSequence when = android.text.format.DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), android.text.format.DateUtils.DAY_IN_MILLIS);
        return ui.s(R.string.so_seen, when.toString().toLowerCase(java.util.Locale.getDefault()));
    }
}
