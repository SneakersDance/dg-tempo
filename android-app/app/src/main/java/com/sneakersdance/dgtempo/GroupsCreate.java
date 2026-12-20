package com.sneakersdance.dgtempo;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;

/** New group: name (3–60), description (up to 2,000), rules (optional, up to 4,000), open or invite-only. */
final class GroupsCreate extends GroupsScreen {
    GroupsCreate(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.gr_new_group); }

    /** The fields shared with Group settings. */
    static final class Fields {
        EditText name, description, rules;
        RadioButton open, invite;
        String type() { return invite.isChecked() ? "invite" : "open"; }

        /** A translated problem with what was typed, or null. */
        String problem(GroupsUi ui) {
            int n = name.getText().toString().trim().length();
            if (n < 3 || n > 60) return ui.a.getString(R.string.gr_err_name);
            return null;
        }
    }

    static Fields fields(GroupsUi ui, LinearLayout body, GroupsApi.Group g) {
        Fields f = new Fields();
        ui.section(body, ui.a.getString(R.string.gr_name));
        f.name = ui.field(body, R.string.gr_name_hint, false, 60, g == null ? null : g.name);
        ui.section(body, ui.a.getString(R.string.gr_description));
        f.description = ui.field(body, R.string.gr_description_hint, true, 2000, g == null ? null : g.description);
        ui.section(body, ui.a.getString(R.string.gr_rules));
        ui.muted(body, ui.a.getString(R.string.gr_rules_hint));
        f.rules = ui.field(body, R.string.gr_rules_field, true, 4000, g == null ? null : g.rules);
        ui.section(body, ui.a.getString(R.string.gr_type));
        RadioGroup rg = new RadioGroup(ui.a);
        f.open = new RadioButton(ui.a); f.open.setText(R.string.gr_type_open_long); f.open.setTextColor(ui.cText);
        f.invite = new RadioButton(ui.a); f.invite.setText(R.string.gr_type_invite_long); f.invite.setTextColor(ui.cText);
        f.open.setId(android.view.View.generateViewId()); f.invite.setId(android.view.View.generateViewId());
        rg.addView(f.open); rg.addView(f.invite);
        rg.check(g != null && !g.open() ? f.invite.getId() : f.open.getId());
        body.addView(rg);
        return f;
    }

    @Override void load() {
        Fields f = fields(ui, body, null);
        ui.wide(body, R.string.gr_create, true, v -> {
            String p = f.problem(ui);
            if (p != null) { ui.toast(p); return; }
            v.setEnabled(false);
            String rules = f.rules.getText().toString().trim();
            run(() -> api.create(f.name.getText().toString().trim(), f.description.getText().toString().trim(),
                    rules.isEmpty() ? null : rules, f.type()), g -> {
                tab.markStale();
                tab.replace(new GroupsGroup(tab, g.slug, g.name));
            }, e -> { v.setEnabled(true); ui.toast(ui.error(e)); });
        });
        ui.muted(body, a.getString(R.string.gr_create_note));
    }
}
