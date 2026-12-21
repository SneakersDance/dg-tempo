package com.sneakersdance.dgtempo;

import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Group settings for the owner (as on the website): name, description, rules, open / invite-only,
 * the cover picture (phase 3, when the site has media on); offer ownership to a member (who must
 * accept); delete.
 */
final class GroupsSettings extends GroupsScreen {
    private final GroupsApi.Group g;
    private GroupsMediaPicker coverPicker;

    GroupsSettings(GroupsTab t, GroupsApi.Group g) { super(t); this.g = g; }

    @Override CharSequence title() { return a.getString(R.string.gr_settings); }

    @Override void load() {
        if (g.me.canEdit) {
            GroupsCreate.Fields f = GroupsCreate.fields(ui, body, g);
            ui.muted(body, a.getString(R.string.gr_type_change_note));
            ui.wide(body, R.string.acct_save, true, v -> {
                String p = f.problem(ui);
                if (p != null) { ui.toast(p); return; }
                v.setEnabled(false);
                run(() -> api.update(g.slug, f.name.getText().toString().trim(), f.description.getText().toString().trim(),
                        f.rules.getText().toString().trim(), f.type()), ng -> {
                    ui.toast(R.string.acct_saved);
                    tab.markStale();
                    tab.pop();
                }, e -> { v.setEnabled(true); ui.toast(ui.error(e)); });
            });
        }
        if (g.me.canEdit && GroupsTab.mediaOn) cover();
        if (g.me.canModerate) chatSwitch();
        if (!g.me.canOwn) return;

        ui.section(body, a.getString(R.string.gr_ownership));
        ui.muted(body, a.getString(R.string.gr_ownership_note));
        ui.wide(body, R.string.gr_offer_ownership, false, v -> pickNewOwner());
        if (g.transferTo != null) {
            ui.muted(body, ui.s(R.string.gr_offer_sent, ui.who(g.transferTo)));
            ui.wide(body, R.string.gr_withdraw_offer, false, v -> act(() -> api.cancelOwnership(g.slug), () -> ui.toast(R.string.gr_offer_withdrawn)));
        }

        ui.section(body, a.getString(R.string.gr_delete_group));
        ui.muted(body, a.getString(R.string.gr_delete_group_note));
        ui.wide(body, R.string.gr_delete_group, false, v -> ui.ask(a.getString(R.string.gr_delete_group), ui.s(R.string.gr_delete_group_q, g.name),
                R.string.gr_name, false, 60, null, R.string.gr_delete, typed -> {
                    boolean ok = typed.equalsIgnoreCase(g.name.trim());
                    if (!ok) ui.toast(R.string.gr_delete_group_mismatch);
                    return ok;
                }, typed -> act(() -> api.delete(g.slug), () -> { ui.toast(R.string.gr_deleted); tab.popToRoot(); })));
    }

    /** The cover: one picture, shown wherever the group is listed. Saved as soon as it has uploaded. */
    private void cover() {
        ui.section(body, a.getString(R.string.cm_cover));
        if (g.coverUrl != null) {
            android.widget.ImageView iv = GroupsMedia.cover(ui, body, g, false);
            if (iv != null) {                        // cover() adds at the top: move it under the section label
                body.removeView(iv);
                body.addView(iv);
            }
        }
        if (coverPicker != null) coverPicker.release();
        coverPicker = new GroupsMediaPicker(this, "cover", null, null, g.name);
        coverPicker.onCoverReady = id -> run(GroupsMediaPicker.retrying(() -> api.setCover(g.slug, id)), ng -> {
            coverPicker.sent();
            if (ng != null) g.coverUrl = ng.coverUrl;
            ui.toast(R.string.acct_saved);
            tab.markStale();
            reload();
        }, e -> ui.toast(ui.error(e)));
        body.addView(coverPicker.view());
        if (g.coverUrl != null) ui.wide(body, R.string.cm_cover_remove, false, v -> ui.confirm(a.getString(R.string.cm_cover_remove_q), R.string.cm_cover_remove,
                () -> run(() -> api.setCover(g.slug, null), ng -> { g.coverUrl = null; tab.markStale(); reload(); })));
    }

    @Override void onClosed() { if (coverPicker != null) coverPicker.release(); }

    /** The owner and moderators switch the group chat on or off (docs/groups/chat.md); messages are kept. */
    private void chatSwitch() {
        ui.section(body, a.getString(R.string.ch_switch));
        androidx.appcompat.widget.SwitchCompat sw = new androidx.appcompat.widget.SwitchCompat(a);
        sw.setText(R.string.ch_switch);
        sw.setTextColor(ui.cText);
        sw.setTextSize(15);
        sw.setChecked(g.chatEnabled);
        sw.setOnCheckedChangeListener((v, on) -> {
            if (on == g.chatEnabled) return;
            submit(sw, () -> api.setChatEnabled(g.slug, on), st -> {
                g.chatEnabled = st == null ? on : st.chatEnabled;
                sw.setChecked(g.chatEnabled);
                ui.toast(R.string.acct_saved);
                tab.markStale();
            }, e -> {
                sw.setChecked(g.chatEnabled);            // back to what the server has
                ui.toast(ui.error(e));
            });
        });
        body.addView(sw);
        ui.muted(body, a.getString(R.string.ch_switch_help));
    }

    private void pickNewOwner() {
        run(() -> api.members(g.slug, "active"), ms -> {
            List<GroupsApi.Member> others = new ArrayList<>();
            for (GroupsApi.Member m : ms) if (!"owner".equals(m.role) && m.user != null) others.add(m);
            if (others.isEmpty()) { ui.toast(R.string.gr_no_one_to_offer); return; }
            String[] names = new String[others.size()];
            for (int i = 0; i < names.length; i++) names[i] = ui.who(others.get(i).user) + " · " + ui.roleLabel(others.get(i).role);
            new androidx.appcompat.app.AlertDialog.Builder(a).setTitle(R.string.gr_offer_ownership)
                    .setItems(names, (d, w) -> {
                        GroupsApi.Member m = others.get(w);
                        ui.confirm(ui.s(R.string.gr_offer_ownership_q, ui.who(m.user), g.name), R.string.gr_offer,
                                () -> act(() -> api.offerOwnership(g.slug, m.user.id), () -> ui.toast(ui.s(R.string.gr_offer_sent, ui.who(m.user)))));
                    })
                    .setNegativeButton(R.string.up_cancel, null).show();
        });
    }

}
