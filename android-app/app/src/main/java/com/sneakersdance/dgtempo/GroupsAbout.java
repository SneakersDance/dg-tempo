package com.sneakersdance.dgtempo;

import android.widget.LinearLayout;

/** About a group: description, rules (with when they were last changed), owner and moderators. */
final class GroupsAbout extends GroupsScreen {
    private final GroupsApi.Group g;

    GroupsAbout(GroupsTab t, GroupsApi.Group g) { super(t); this.g = g; }

    @Override CharSequence title() { return a.getString(R.string.gr_about); }

    @Override void load() {
        LinearLayout c = ui.card(body);
        ui.heading(c, g.name);
        ui.muted(c, ui.meta(g) + (g.createdAt != null ? " · " + ui.s(R.string.gr_created_on, ui.date(g.createdAt)) : ""));
        if (!g.description.isEmpty()) {
            ui.section(c, a.getString(R.string.gr_description));
            ui.userText(c, g.description, 14);
        }
        ui.section(c, a.getString(R.string.gr_rules));
        if (g.hasRules()) {
            ui.userText(c, g.rules, 14);
            if (g.rulesUpdatedAt != null) ui.muted(c, ui.s(R.string.gr_rules_updated, ui.date(g.rulesUpdatedAt)));
        } else if (!g.open() && !g.me.canRead) ui.muted(c, a.getString(R.string.gr_rules_members));
        else ui.muted(c, a.getString(R.string.gr_no_rules));

        ui.section(c, a.getString(R.string.gr_moderators));
        LinearLayout mods = ui.vertical();
        c.addView(mods);
        if (g.moderators != null) {                 // the server lists them (anyone who can read the group)
            ui.text(mods, ui.who(g.owner) + " · " + ui.roleLabel("owner"), 14, ui.cText);
            for (GroupsApi.Profile p : g.moderators) ui.text(mods, ui.who(p) + " · " + ui.roleLabel("moderator"), 14, ui.cText);
            return;
        }
        if (!(g.me.active() || g.me.siteAdmin())) {
            // The member list is for members; others see the owner only.
            ui.text(mods, ui.who(g.owner) + " · " + ui.roleLabel("owner"), 14, ui.cText);
            return;
        }
        android.view.View sp = spinner(mods);
        run(() -> api.members(g.slug, "active"), list -> {
            mods.removeView(sp);
            for (GroupsApi.Member m : list)
                if (!"member".equals(m.role)) ui.text(mods, ui.who(m.user) + " · " + ui.roleLabel(m.role), 14, ui.cText);
        }, e -> { mods.removeView(sp); ui.text(mods, ui.who(g.owner) + " · " + ui.roleLabel("owner"), 14, ui.cText); });
    }
}
