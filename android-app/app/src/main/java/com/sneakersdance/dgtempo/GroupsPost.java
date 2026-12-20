package com.sneakersdance.dgtempo;

import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashSet;
import java.util.Set;

/**
 * One post with its comments (one level of replies): like, reply, edit or delete one's own, report.
 * Moderators remove with a reason, restore, pin and unpin. The author of something removed sees the
 * reason and can appeal once (groups.md, safety.md).
 */
final class GroupsPost extends GroupsScreen {
    private final String postId;
    private GroupsApi.PostThread thread;
    private GroupsApi.Group group;            // for "may I comment" (the post DTO does not say)
    private LinearLayout composer;
    private EditText input;
    private TextView replyingTo;
    private String replyParent;
    /** Appealed during this visit (the API doesn't say whether an appeal was used). */
    private static final Set<String> appealed = new HashSet<>();

    GroupsPost(GroupsTab t, String postId) { super(t); this.postId = postId; }

    @Override CharSequence title() { return thread == null || thread.post.groupName == null ? a.getString(R.string.gr_post) : thread.post.groupName; }

    @Override View make() {
        LinearLayout root = ui.vertical();
        View scroll = super.make();
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        composer = new LinearLayout(a);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setBackgroundColor(androidx.core.content.ContextCompat.getColor(a, R.color.panel));
        composer.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(8));
        LinearLayout rl = new LinearLayout(a);
        rl.setGravity(Gravity.CENTER_VERTICAL);
        replyingTo = ui.text(null, "", 12, ui.cAccent);
        rl.addView(replyingTo, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton x = new ImageButton(a);
        x.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        x.setBackgroundResource(android.R.drawable.list_selector_background);
        x.setContentDescription(a.getString(R.string.gr_reply_cancel));
        x.setOnClickListener(v -> replyTo(null, null));
        rl.addView(x, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)));
        composer.addView(rl);
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        input = ui.field(null, R.string.gr_comment_hint, true, 2000, null);
        input.setMinLines(1); input.setMaxLines(5);
        line.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        Button send = ui.button(line, R.string.gr_send, true, v -> send());
        ((LinearLayout.LayoutParams) send.getLayoutParams()).setMarginStart(ui.dp(8));
        composer.addView(line);
        composer.setVisibility(View.GONE);
        root.addView(composer);
        replyTo(null, null);
        return root;
    }

    @Override void load() {
        View sp = spinner(body);
        run(() -> {
            GroupsApi.PostThread t = api.post(postId);
            GroupsApi.Group g = null;
            try { if (t.post.groupSlug != null) g = api.group(t.post.groupSlug); } catch (Account.ApiError ignored) {}
            return new Object[]{t, g};
        }, r -> {
            body.removeView(sp);
            thread = (GroupsApi.PostThread) r[0];
            group = (GroupsApi.Group) r[1];
            tab.retitle(this);
            render();
        }, e -> { composer.setVisibility(View.GONE); failed(body, e); });
    }

    /** Done and withdrawn listings stay readable but take no comments (listings.md). */
    private boolean canPost() {
        GroupsApi.Post p = thread.post;
        return group != null && group.me.canPost && p.visible() && !(p.isListing() && p.listing.closed());
    }
    private boolean siteAdmin() { return group != null && group.me.siteAdmin(); }

    private void render() {
        GroupsApi.Post p = thread.post;
        LinearLayout c = ui.card(body);
        if (p.groupName != null) {
            TextView gn = ui.text(c, p.groupName, 13, ui.cAccent);
            gn.setOnClickListener(v -> open(new GroupsGroup(tab, p.groupSlug, p.groupName)));
        }
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView who = ui.text(null, ui.who(p.author) + " · " + ui.ago(p.createdAt) + (p.editedAt != null ? " · " + a.getString(R.string.gr_edited) : ""), 12, ui.cMuted);
        line.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        GroupsMemberProfile.link(this, who, p.author);
        if (p.pinned) ui.tag(line, a.getString(R.string.gr_pinned), ui.cAccent);
        c.addView(line);
        if (p.isListing()) {
            ui.trust(c, p.authorTrust);
            GroupsListings.detail(this, c, p, this::reload);
        }
        TextView t = ui.userText(c, p.body, 16);
        t.setPadding(0, ui.dp(6), 0, ui.dp(6));
        if (p.body == null || p.body.isEmpty()) t.setVisibility(View.GONE);
        GroupsMedia.grid(ui, c, p.media, 0, p.mine && p.visible() ? this::removeMedia : null);
        if (!p.visible()) removedNote(c, "post", p.id, p.status, p.removedReason, p.mine);

        LinearLayout b = ui.buttons(c);
        Button like = ui.button(b, likeLabel(p.liked, p.likes), p.liked, null);
        like.setEnabled(canPost() || p.liked);
        like.setOnClickListener(v -> {
            v.setEnabled(false);
            boolean on = !p.liked;
            run(() -> api.react("post", p.id, on), l -> {
                p.liked = l.liked; p.likes = l.likes;
                like.setText(likeLabel(l.liked, l.likes));
                like.setBackgroundResource(l.liked ? R.drawable.bg_btn_accent : R.drawable.bg_btn_ghost);
                like.setTextColor(l.liked ? ui.cBg : ui.cText);
                like.setEnabled(true);
            }, e -> { like.setEnabled(true); ui.toast(ui.error(e)); });
        });
        if (p.isListing()) GroupsListings.authorControls(this, b, p, this::reload);
        if (p.canEdit && !(p.isListing() && p.listing.done()))
            ui.button(b, R.string.gr_edit, false, v -> open(p.isListing() ? new GroupsListingForm(tab, group, p) : new GroupsCompose(tab, group, p)));
        if (p.mine) ui.button(b, R.string.gr_delete, false, v -> ui.confirm(a.getString(R.string.gr_delete_post_q), R.string.gr_delete,
                () -> act(() -> api.deletePost(p.id), tab::pop)));
        if (!p.mine && p.visible()) ui.button(b, R.string.gr_report, false, v -> GroupsReport.show(this, "post", p.id));
        if (p.canModerate) {
            if (p.visible()) {
                ui.button(b, p.pinned ? R.string.gr_unpin : R.string.gr_pin, false, v -> act(() -> api.pin(p.id, !p.pinned), null));
                ui.button(b, R.string.gr_remove, false, v -> ui.askReason(r -> act(() -> api.removePost(p.id, r), null)));
            } else if ("removed".equals(p.status) || siteAdmin()) {
                ui.button(b, R.string.gr_restore, false, v -> act(() -> api.restorePost(p.id), null));
            }
        }

        if (p.isListing()) GroupsListings.messageButton(this, c, p);

        int n = 0;
        for (GroupsApi.Comment cm : thread.comments) n += cm.size();
        ui.section(body, ui.s(R.string.gr_comments_n, n));
        if (thread.comments.isEmpty()) empty(body, R.string.gr_no_comments);
        for (GroupsApi.Comment cm : thread.comments) {
            comment(body, cm, false);
            for (GroupsApi.Comment r : cm.replies) comment(body, r, true);
        }

        composer.setVisibility(canPost() ? View.VISIBLE : View.GONE);
        if (!canPost() && group != null && group.me.active() && group.me.readOnly) ui.muted(body, a.getString(R.string.gr_read_only));
    }

    /** The server keeps the last picture or video of a post without text (INVALID, field "body"). */
    private void removeMedia(GroupsApi.Media m) {
        String pid = thread.post.id;
        run(() -> { api.removePostMedia(pid, m.id); return Boolean.TRUE; }, x -> { tab.markStale(); reload(); },
                e -> ui.toast(lastMediaRefused(e) ? a.getString(R.string.gr_err_last_media) : ui.error(e)));
    }

    static boolean lastMediaRefused(Account.ApiError e) { return "INVALID".equals(e.code) && "body".equals(e.detail("field")); }

    private String likeLabel(boolean liked, int n) { return ui.s(liked ? R.string.gr_liked_n : R.string.gr_like_n, n); }

    /** "Removed by a moderator" / "Taken down after reports", the reason, and Appeal for the author. */
    private void removedNote(LinearLayout parent, String kind, String id, String status, String reason, boolean mine) {
        boolean takenDown = "taken_down".equals(status);
        TextView t = ui.text(parent, a.getString(takenDown ? R.string.gr_taken_down : R.string.gr_removed_by_mod), 13, ui.cDanger);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        if (reason != null) ui.text(parent, ui.s(R.string.gr_removed_reason, reason), 13, ui.cText);
        if (!mine) return;
        LinearLayout b = ui.buttons(parent);
        Button ap = ui.button(b, R.string.gr_appeal, false, null);
        boolean used = appealed.contains(id) || ("post".equals(kind) && thread != null && thread.post.id.equals(id) && thread.post.appealed);
        if (used) { ap.setEnabled(false); ap.setText(R.string.gr_appeal_sent); }
        ap.setOnClickListener(v -> ui.ask(a.getString(R.string.gr_appeal), a.getString(R.string.gr_appeal_hint), R.string.gr_appeal_note, true, 1000, null,
                R.string.gr_appeal_send, null, note -> run(() -> {
                    if ("post".equals(kind)) api.appealPost(id, note.isEmpty() ? null : note); else api.appealComment(id, note.isEmpty() ? null : note);
                    return Boolean.TRUE;
                }, x -> { appealed.add(id); ap.setEnabled(false); ap.setText(R.string.gr_appeal_sent); ui.toast(R.string.gr_appeal_done); },
                e -> { if ("APPEAL_USED".equals(e.code)) { appealed.add(id); ap.setEnabled(false); ap.setText(R.string.gr_appeal_sent); } ui.toast(ui.error(e)); })));
    }

    private void comment(LinearLayout parent, GroupsApi.Comment cm, boolean reply) {
        LinearLayout c = ui.card(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = ui.dp(8);
        if (reply) lp.setMarginStart(ui.dp(24));
        parent.addView(c, lp);
        if (cm.gone()) {
            ui.muted(c, a.getString(R.string.gr_comment_deleted));
            return;
        }
        GroupsMemberProfile.link(this, ui.muted(c, ui.who(cm.author) + " · " + ui.ago(cm.createdAt) + (cm.editedAt != null ? " · " + a.getString(R.string.gr_edited) : "")), cm.author);
        ui.userText(c, cm.body, 15).setPadding(0, ui.dp(4), 0, ui.dp(2));
        if (cm.removed()) removedNote(c, "comment", cm.id, cm.status, cm.removedReason, cm.mine);

        LinearLayout b = ui.buttons(c);
        if (cm.visible()) {
            Button like = ui.button(b, likeLabel(cm.liked, cm.likes), cm.liked, null);
            like.setEnabled(canPost() || cm.liked);
            like.setOnClickListener(v -> {
                v.setEnabled(false);
                boolean on = !cm.liked;
                run(() -> api.react("comment", cm.id, on), l -> {
                    cm.liked = l.liked; cm.likes = l.likes;
                    like.setText(likeLabel(l.liked, l.likes));
                    like.setBackgroundResource(l.liked ? R.drawable.bg_btn_accent : R.drawable.bg_btn_ghost);
                    like.setTextColor(l.liked ? ui.cBg : ui.cText);
                    like.setEnabled(true);
                }, e -> { like.setEnabled(true); ui.toast(ui.error(e)); });
            });
            // A reply to a reply joins the same thread: the server attaches it to the top comment.
            if (canPost()) ui.button(b, R.string.gr_reply, false, v -> replyTo(cm.id, ui.who(cm.author)));
            if (cm.mine && canPost()) ui.button(b, R.string.gr_edit, false, v -> ui.ask(a.getString(R.string.gr_edit_comment), null, R.string.gr_comment_hint, true, 2000, cm.body,
                    R.string.acct_save, s -> { if (s.isEmpty()) ui.toast(R.string.gr_err_body); return !s.isEmpty(); },
                    s -> act(() -> api.editComment(cm.id, s), null)));
            if (!cm.mine) ui.button(b, R.string.gr_report, false, v -> GroupsReport.show(this, "comment", cm.id));
        }
        if (cm.mine) ui.button(b, R.string.gr_delete, false, v -> ui.confirm(a.getString(R.string.gr_delete_comment_q), R.string.gr_delete,
                () -> act(() -> api.deleteComment(cm.id), null)));
        if (cm.canModerate) {
            if (cm.visible()) ui.button(b, R.string.gr_remove, false, v -> ui.askReason(r -> act(() -> api.removeComment(cm.id, r), null)));
            else if ("removed".equals(cm.status) || siteAdmin()) ui.button(b, R.string.gr_restore, false, v -> act(() -> api.restoreComment(cm.id), null));
        }
        if (b.getChildCount() == 0) ((View) b.getParent()).setVisibility(View.GONE);
    }

    private void replyTo(String parentId, String who) {
        replyParent = parentId;
        replyingTo.setText(who == null ? "" : ui.s(R.string.gr_replying_to, who));
        ((View) replyingTo.getParent()).setVisibility(who == null ? View.GONE : View.VISIBLE);
        if (who != null) input.requestFocus();
    }

    private void send() {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        String parent = replyParent;
        run(() -> api.comment(postId, t, parent), c -> {
            input.setText("");
            replyTo(null, null);
            tab.markStale();
            reload();
        });
    }
}
