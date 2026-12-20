package com.sneakersdance.dgtempo;

import android.widget.EditText;

import java.util.List;

/**
 * New post in a group, or editing one's own post: text up to 10,000 characters, and up to 10
 * pictures or one video for the post as a whole (phase 3, when the site has media on). With media
 * the text may be empty. Editing changes the text and can add pictures or a video while there is
 * room; pictures are removed from the post screen.
 */
final class GroupsCompose extends GroupsScreen {
    private final GroupsApi.Group g;
    private final GroupsApi.Post editing;
    private GroupsMediaPicker media;

    GroupsCompose(GroupsTab t, GroupsApi.Group g, GroupsApi.Post editing) { super(t); this.g = g; this.editing = editing; }

    @Override CharSequence title() { return a.getString(editing == null ? R.string.gr_new_post : R.string.gr_edit_post); }

    @Override void load() {
        if (g != null) ui.muted(body, g.name);
        EditText text = ui.field(body, R.string.gr_post_hint, true, 10000, editing == null ? null : editing.body);
        text.setMinLines(8);
        text.requestFocus();
        if (GroupsTab.mediaOn && g != null && (editing == null || GroupsApi.roomForMedia(editing))) {
            if (media == null) {
                media = new GroupsMediaPicker(this, "post", null, null, g.name);
                if (editing != null) media.alreadyOnPost(editing.media);
            }
            body.addView(media.view());
        }
        ui.wide(body, editing == null ? R.string.gr_publish : R.string.acct_save, true, v -> {
            String t = text.getText().toString().trim();
            // A post with pictures or a video may be edited down to them alone (empty text).
            boolean hasMedia = (media != null && !media.isEmpty()) || (editing != null && editing.media != null && !editing.media.isEmpty());
            if (t.isEmpty() && !hasMedia) { ui.toast(R.string.gr_err_body); return; }
            if (hasMedia && media != null && media.blocker() != 0) { ui.toast(media.blocker()); return; }
            List<String> ids = media == null ? null : media.mediaIds();
            v.setEnabled(false);
            run(GroupsMediaPicker.retrying(() -> {
                if (editing == null) return api.newPost(g.slug, t, ids);
                GroupsApi.Post p = api.editPost(editing.id, t);
                return ids == null || ids.isEmpty() ? p : api.addPostMedia(editing.id, ids);
            }), p -> {
                if (media != null) media.sent();
                tab.markStale();
                if (editing == null && p != null && p.id != null && ids != null && !ids.isEmpty()) tab.replace(new GroupsPost(tab, p.id));
                else tab.pop();
            }, e -> { v.setEnabled(true); ui.toast(ui.error(e)); });
        });
        ui.muted(body, a.getString(R.string.gr_post_note));
    }

    @Override void onClosed() { if (media != null) media.release(); }
}
