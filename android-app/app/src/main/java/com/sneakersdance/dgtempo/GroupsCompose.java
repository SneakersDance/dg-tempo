package com.sneakersdance.dgtempo;

import android.widget.EditText;

/** New post in a group, or editing one's own post: text up to 10,000 characters (phase 1: no media). */
final class GroupsCompose extends GroupsScreen {
    private final GroupsApi.Group g;
    private final GroupsApi.Post editing;

    GroupsCompose(GroupsTab t, GroupsApi.Group g, GroupsApi.Post editing) { super(t); this.g = g; this.editing = editing; }

    @Override CharSequence title() { return a.getString(editing == null ? R.string.gr_new_post : R.string.gr_edit_post); }

    @Override void load() {
        if (g != null) ui.muted(body, g.name);
        EditText text = ui.field(body, R.string.gr_post_hint, true, 10000, editing == null ? null : editing.body);
        text.setMinLines(8);
        text.requestFocus();
        ui.wide(body, editing == null ? R.string.gr_publish : R.string.acct_save, true, v -> {
            String t = text.getText().toString().trim();
            if (t.isEmpty()) { ui.toast(R.string.gr_err_body); return; }
            v.setEnabled(false);
            run(() -> editing == null ? api.newPost(g.slug, t) : api.editPost(editing.id, t), p -> {
                tab.markStale();
                tab.pop();
            }, e -> { v.setEnabled(true); ui.toast(ui.error(e)); });
        });
        ui.muted(body, a.getString(R.string.gr_post_note));
    }
}
