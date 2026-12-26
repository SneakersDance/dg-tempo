package com.sneakersdance.dgtempo;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;

/**
 * Message settings (the website's /account/privacy): who can send me message requests, the notice
 * when the site switched my own requests off, and blocked members with Unblock.
 */
final class MessagesSettings extends GroupsScreen {
    MessagesSettings(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.msg_settings); }

    @Override void load() {
        Push.addSwitch(ui, body);
        if (GroupsTab.nearbyOn) location();
        LinearLayout prefs = ui.vertical();
        body.addView(prefs);
        View sp = spinner(prefs);
        run(api::messagePrefs, p -> { prefs.removeView(sp); prefs(prefs, p); }, e -> failed(prefs, e));

        ui.section(body, a.getString(R.string.msg_blocked));
        LinearLayout blocked = ui.vertical();
        body.addView(blocked);
        View sp2 = spinner(blocked);
        run(api::blocks, items -> {
            blocked.removeView(sp2);
            if (items.isEmpty()) empty(blocked, R.string.msg_blocked_none);
            for (GroupsApi.Block b : items) {
                LinearLayout c = ui.card(blocked);
                ui.text(c, ui.who(b.profile), 15, ui.cText);
                if (b.blockedAt != null) ui.muted(c, ui.s(R.string.msg_blocked_on, ui.date(b.blockedAt)));
                LinearLayout row = ui.buttons(c);
                if (b.profile != null && b.profile.id != null)
                    ui.button(row, R.string.msg_unblock, false, v -> ui.confirm(ui.s(R.string.msg_unblock_q, ui.who(b.profile)), R.string.msg_unblock,
                            () -> act(() -> api.unblock(b.profile.id), null)));
            }
        }, e -> failed(blocked, e));
    }

    /** "Share my location" (Nearby): the explainer and the permission before it turns on. */
    private void location() {
        ui.section(body, a.getString(R.string.so_nearby));
        android.widget.CheckBox box = ui.check(body, a.getString(R.string.so_share_location));
        box.setChecked(LocationShare.isOn(a));
        ui.muted(body, a.getString(R.string.so_share_location_help));
        boolean[] quiet = {false};
        java.util.function.Consumer<Boolean> show = on -> { quiet[0] = true; box.setChecked(on); quiet[0] = false; box.setEnabled(true); };
        box.setOnCheckedChangeListener((v, on) -> {
            if (quiet[0]) return;
            box.setEnabled(false);
            if (on) LocationShare.turnOn(this, show); else LocationShare.turnOff(this, show);
        });
        SocialApi api = social();
        run(api::sharing, st -> { LocationShare.setOn(a, st.on); show.accept(st.on); }, e -> {});
    }

    private void prefs(LinearLayout box, GroupsApi.MessagePrefs p) {
        if (p.requestsOff) {
            LinearLayout c = ui.card(box);
            ui.text(c, a.getString(R.string.msg_requests_off), 14, ui.cDanger);
        }
        ui.section(box, a.getString(R.string.msg_who_can));
        RadioGroup rg = new RadioGroup(a);
        RadioButton anyone = new RadioButton(a), groups = new RadioButton(a);
        anyone.setId(View.generateViewId()); groups.setId(View.generateViewId());
        anyone.setText(R.string.msg_from_anyone); groups.setText(R.string.msg_from_groups);
        anyone.setTextColor(ui.cText); groups.setTextColor(ui.cText);
        rg.addView(anyone); rg.addView(groups);
        (("groups".equals(p.requestsFrom)) ? groups : anyone).setChecked(true);
        box.addView(rg);
        ui.muted(box, a.getString(R.string.msg_who_can_help));
        rg.setOnCheckedChangeListener((g, checked) -> {
            String v = checked == groups.getId() ? "groups" : "anyone";
            rg.setEnabled(false);
            run(() -> api.setMessagePrefs(v), np -> { rg.setEnabled(true); ui.toast(R.string.msg_saved); },
                    e -> { rg.setEnabled(true); ui.toast(ui.error(e)); });
        });
    }
}
