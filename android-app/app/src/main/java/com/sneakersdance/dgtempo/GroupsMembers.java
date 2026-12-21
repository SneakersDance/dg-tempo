package com.sneakersdance.dgtempo;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/**
 * Members, and for moderators the moderation tools (safety.md, "Moderator tools"): requests with
 * their notes (approve / refuse), invites by @handle, bans (unban), open reports grouped per item,
 * removed posts, and the moderator log. Remove / ban / promote / demote follow canActOn.
 */
final class GroupsMembers extends GroupsScreen {
    private static final int MEMBERS = 0, REQUESTS = 1, INVITES = 2, BANNED = 3, REPORTS = 4, REMOVED = 5, LOG = 6;
    private final GroupsApi.Group g;
    private int part = MEMBERS;

    GroupsMembers(GroupsTab t, GroupsApi.Group g) { super(t); this.g = g; }

    @Override CharSequence title() { return a.getString(g.me.canModerate ? R.string.gr_members_mod : R.string.gr_members); }

    @Override void load() {
        if (g.me.canModerate) {
            LinearLayout seg = ui.buttons(body);
            int[] names = {R.string.gr_members, R.string.gr_requests, R.string.gr_invites, R.string.gr_banned,
                    R.string.gr_reports, R.string.gr_removed, R.string.gr_log};
            Button[] bs = new Button[names.length];
            for (int i = 0; i < names.length; i++) { final int p = i; bs[i] = ui.button(seg, names[i], false, v -> { part = p; reload(); }); }
            ui.choose(bs, part);
        }
        LinearLayout list = ui.vertical();
        list.setPadding(0, ui.dp(8), 0, 0);
        body.addView(list);
        switch (part) {
            case MEMBERS: people(list, "active"); break;
            case REQUESTS: people(list, "requested"); break;
            case INVITES: invites(list); break;
            case BANNED: people(list, "banned"); break;
            default: moderation(list); break;
        }
    }

    private void people(LinearLayout list, String status) {
        View sp = spinner(list);
        run(() -> api.members(g.slug, status), ms -> {
            list.removeView(sp);
            if (ms.isEmpty()) empty(list, "requested".equals(status) ? R.string.gr_no_requests : "banned".equals(status) ? R.string.gr_no_banned
                    : "invited".equals(status) ? R.string.gr_no_invites : R.string.gr_no_members);
            for (GroupsApi.Member m : ms) person(list, m);
        }, e -> failed(list, e));
    }

    private void person(LinearLayout list, GroupsApi.Member m) {
        LinearLayout c = ui.card(list);
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = ui.text(null, ui.who(m.user), 15, ui.cText);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        GroupsMemberProfile.link(this, n, m.user);
        if (!"member".equals(m.role) && "active".equals(m.status)) ui.tag(line, ui.roleLabel(m.role), ui.cAccent);
        c.addView(line);
        String when = "active".equals(m.status) && m.joinedAt != null ? ui.s(R.string.gr_joined_on, ui.date(m.joinedAt)) : ui.ago(m.createdAt).toString();
        ui.muted(c, when);
        if (m.requestNote != null && "requested".equals(m.status)) ui.userText(c, m.requestNote, 14);

        boolean self = m.user != null && m.user.id != null && m.user.id.equals(tab.myId);
        if (self || m.user == null || !g.me.canModerate) return;
        String uid = m.user.id, who = ui.who(m.user);
        LinearLayout b = ui.buttons(c);
        switch (m.status) {
            case "requested":
                ui.button(b, R.string.gr_approve, true, v -> act(() -> api.memberAction(g.slug, uid, "approve"), null));
                ui.button(b, R.string.gr_refuse, false, v -> act(() -> api.memberAction(g.slug, uid, "refuse"), null));
                break;
            case "invited":
                ui.button(b, R.string.gr_cancel_invite, false, v -> ui.confirm(a.getString(R.string.gr_cancel_invite_q), R.string.gr_cancel_invite,
                        () -> act(() -> api.memberAction(g.slug, uid, "cancel_invite"), null)));
                break;
            case "banned":
                ui.button(b, R.string.gr_unban, false, v -> act(() -> api.memberAction(g.slug, uid, "unban"), null));
                break;
            case "active":
                if (g.me.canEdit && "member".equals(m.role))
                    ui.button(b, R.string.gr_promote, false, v -> ui.confirm(ui.s(R.string.gr_promote_q, who), R.string.gr_promote,
                            () -> act(() -> api.memberAction(g.slug, uid, "promote"), null)));
                if (g.me.canEdit && "moderator".equals(m.role))
                    ui.button(b, R.string.gr_demote, false, v -> act(() -> api.memberAction(g.slug, uid, "demote"), null));
                if (g.me.canActOn(m.role)) {
                    ui.button(b, R.string.gr_remove_member, false, v -> ui.confirm(ui.s(R.string.gr_remove_member_q, who), R.string.gr_remove_member,
                            () -> act(() -> api.memberAction(g.slug, uid, "remove"), null)));
                    ui.button(b, R.string.gr_ban, false, v -> ui.confirm(ui.s(R.string.gr_ban_q, who), R.string.gr_ban,
                            () -> act(() -> api.memberAction(g.slug, uid, "ban"), null)));
                }
                break;
            default: break;
        }
        if (b.getChildCount() == 0) ((View) b.getParent()).setVisibility(View.GONE);
    }

    private void invites(LinearLayout list) {
        LinearLayout c = ui.card(list);
        ui.text(c, a.getString(R.string.gr_invite_title), 14, ui.cText);
        EditText handle = ui.field(c, R.string.gr_invite_hint, false, 40, null);
        ui.wide(c, R.string.gr_invite_send, true, v -> {
            String hnd = handle.getText().toString().trim();
            if (hnd.startsWith("@")) hnd = hnd.substring(1);
            if (hnd.isEmpty()) return;
            final String h = hnd;
            v.setEnabled(false);
            run(() -> { api.invite(g.slug, h); return Boolean.TRUE; },
                    x -> { ui.toast(ui.s(R.string.gr_invite_sent, "@" + h)); reload(); },
                    e -> { v.setEnabled(true); ui.toast(ui.error(e)); });
        });
        ui.section(list, a.getString(R.string.gr_invites_pending));
        people(list, "invited");
    }

    // ---------------------------------------------------------------- reports, removed posts, log

    private void moderation(LinearLayout list) {
        View sp = spinner(list);
        run(() -> api.moderation(g.slug), m -> {
            list.removeView(sp);
            if (part == REPORTS) reports(list, m.reports);
            else if (part == REMOVED) removed(list, m.removed);
            else log(list, m.log);
        }, e -> failed(list, e));
    }

    private void reports(LinearLayout list, List<GroupsApi.ModReport> rs) {
        ui.muted(list, a.getString(R.string.gr_reports_note));
        if (rs.isEmpty()) empty(list, R.string.gr_no_reports);
        for (GroupsApi.ModReport r : rs) {
            LinearLayout c = ui.card(list);
            boolean post = "post".equals(r.targetKind), chat = "chat".equals(r.targetKind);
            ui.text(c, ui.s(chat ? R.string.ch_report_on : post ? R.string.gr_report_on_post : R.string.gr_report_on_comment, r.count), 14, ui.cText)
                    .setTypeface(null, android.graphics.Typeface.BOLD);
            StringBuilder why = new StringBuilder();
            for (Map.Entry<String, Integer> e : r.reasons.entrySet()) {
                if (why.length() > 0) why.append(" · ");
                why.append(ui.reasonLabel(e.getKey())).append(" ×").append(e.getValue());
            }
            ui.muted(c, why + " · " + ui.ago(r.lastAt));
            if (!"visible".equals(r.status)) ui.text(c, a.getString("taken_down".equals(r.status) ? R.string.gr_taken_down : "deleted".equals(r.status)
                    ? R.string.gr_deleted_by_author : R.string.gr_removed_by_mod), 13, ui.cDanger);
            TextView ex = ui.text(c, r.excerpt, 14, ui.cText);
            ex.setMaxLines(4); ex.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout b = ui.buttons(c);
            if (chat) ui.button(b, R.string.ch_open, false, v -> open(new GroupsChat(tab, g)));
            else if (r.postId != null && !r.postId.isEmpty()) ui.button(b, R.string.gr_open, false, v -> open(new GroupsPost(tab, r.postId)));
            if (chat && "visible".equals(r.status)) ui.button(b, R.string.gr_remove, true, v -> GroupsChat.askRemove(ui, reason -> act(() -> {
                api.moderateChat(r.targetId, true, reason);
                api.closeReports(g.slug, r.targetKind, r.targetId, true);
            }, null)));
            else if ("visible".equals(r.status)) ui.button(b, R.string.gr_remove, true, v -> ui.askReason(reason -> act(() -> {
                if (post) api.removePost(r.targetId, reason); else api.removeComment(r.targetId, reason);
                api.closeReports(g.slug, r.targetKind, r.targetId, true);
            }, null)));
            ui.button(b, R.string.gr_reports_dismiss, false, v -> act(() -> api.closeReports(g.slug, r.targetKind, r.targetId, false), null));
            if (!"visible".equals(r.status)) ui.button(b, R.string.gr_reports_close, false, v -> act(() -> api.closeReports(g.slug, r.targetKind, r.targetId, true), null));
        }
    }

    private void removed(LinearLayout list, List<GroupsApi.Post> ps) {
        if (ps.isEmpty()) empty(list, R.string.gr_no_removed);
        for (GroupsApi.Post p : ps) {
            GroupsGroup.postCard(this, list, p, false);
            LinearLayout c = (LinearLayout) list.getChildAt(list.getChildCount() - 1);
            if (p.removedReason != null) ui.text(c, ui.s(R.string.gr_removed_reason, p.removedReason), 13, ui.cText);
            if ("removed".equals(p.status) || g.me.siteAdmin()) {
                LinearLayout b = ui.buttons(c);
                ui.button(b, R.string.gr_restore, false, v -> act(() -> api.restorePost(p.id), null));
            } else ui.muted(c, a.getString(R.string.gr_admins_decide));
        }
    }

    private void log(LinearLayout list, List<GroupsApi.LogEntry> es) {
        if (es.isEmpty()) empty(list, R.string.gr_no_log);
        for (GroupsApi.LogEntry e : es) {
            LinearLayout c = ui.card(list);
            String actor = e.actor == null ? a.getString(R.string.gr_someone) : e.actor;
            String line = actor + " · " + logAction(e.action) + (e.target != null ? " · " + e.target : "");
            ui.text(c, line, 14, ui.cText);
            if (e.reason != null) ui.text(c, e.reason, 13, ui.cMuted);
            ui.muted(c, ui.ago(e.createdAt));
            if (e.postId != null) c.setOnClickListener(v -> open(new GroupsPost(tab, e.postId)));
            else if (e.action.endsWith("_chat") || e.action.startsWith("chat_")) c.setOnClickListener(v -> open(new GroupsChat(tab, g)));
        }
    }

    private String logAction(String action) {
        switch (action) {
            case "approve": return a.getString(R.string.gr_log_approve);
            case "refuse": return a.getString(R.string.gr_log_refuse);
            case "invite": return a.getString(R.string.gr_log_invite);
            case "cancel_invite": return a.getString(R.string.gr_log_cancel_invite);
            case "remove_member": return a.getString(R.string.gr_log_remove_member);
            case "ban": return a.getString(R.string.gr_log_ban);
            case "unban": return a.getString(R.string.gr_log_unban);
            case "promote": return a.getString(R.string.gr_log_promote);
            case "demote": return a.getString(R.string.gr_log_demote);
            case "remove_post": return a.getString(R.string.gr_log_remove_post);
            case "restore_post": return a.getString(R.string.gr_log_restore_post);
            case "remove_comment": return a.getString(R.string.gr_log_remove_comment);
            case "restore_comment": return a.getString(R.string.gr_log_restore_comment);
            case "pin": return a.getString(R.string.gr_log_pin);
            case "unpin": return a.getString(R.string.gr_log_unpin);
            case "edit_group": return a.getString(R.string.gr_log_edit_group);
            case "change_type": return a.getString(R.string.gr_log_change_type);
            case "offer_ownership": return a.getString(R.string.gr_log_offer_ownership);
            case "ownership_accepted": return a.getString(R.string.gr_log_ownership_accepted);
            case "delete_group": return a.getString(R.string.gr_log_delete_group);
            case "remove_chat": return a.getString(R.string.ch_log_remove);
            case "restore_chat": return a.getString(R.string.ch_log_restore);
            case "chat_on": return a.getString(R.string.ch_log_on);
            case "chat_off": return a.getString(R.string.ch_log_off);
            default: return action;
        }
    }
}
