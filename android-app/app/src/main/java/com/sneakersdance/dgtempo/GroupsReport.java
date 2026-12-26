package com.sneakersdance.dgtempo;

import android.text.InputType;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;

import androidx.appcompat.app.AlertDialog;

/**
 * Report a group, post, comment or member (docs/groups/safety.md, "Reports"). "Other" needs a note;
 * copyright needs the rights holder's name and email, the work, and the good-faith statement.
 */
final class GroupsReport {
    private GroupsReport() {}

    static void show(GroupsScreen s, String kind, String targetId) {
        GroupsUi ui = s.ui;
        ScrollView[] h = new ScrollView[1];
        LinearLayout box = ui.dialogBody(h);
        ui.muted(box, s.a.getString(R.string.gr_report_intro));
        RadioGroup rg = new RadioGroup(s.a);
        RadioButton[] rb = new RadioButton[GroupsApi.REPORT_REASONS.length];
        for (int i = 0; i < rb.length; i++) {
            rb[i] = new RadioButton(s.a);
            rb[i].setId(View.generateViewId());
            rb[i].setText(ui.reasonLabel(GroupsApi.REPORT_REASONS[i]));
            rb[i].setTextColor(ui.cText);
            rg.addView(rb[i]);
        }
        box.addView(rg);
        EditText note = ui.field(box, R.string.gr_report_note, true, 1000, null);

        LinearLayout copy = ui.vertical();
        ui.section(copy, s.a.getString(R.string.gr_reason_copyright));
        EditText holder = ui.field(copy, R.string.gr_report_holder, false, 200, null);
        EditText email = ui.field(copy, R.string.gr_report_email, false, 200, null);
        email.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText work = ui.field(copy, R.string.gr_report_work, true, 1000, null);
        CheckBox faith = ui.check(copy, s.a.getString(R.string.gr_report_good_faith));
        copy.setVisibility(View.GONE);
        box.addView(copy);
        rg.setOnCheckedChangeListener((g, id) -> copy.setVisibility(id == rb[0].getId() ? View.VISIBLE : View.GONE));

        AlertDialog d = new AlertDialog.Builder(s.a).setTitle(R.string.gr_report).setView(h[0])
                .setPositiveButton(R.string.gr_report_send, null).setNegativeButton(R.string.up_cancel, null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int at = -1;
            for (int i = 0; i < rb.length; i++) if (rb[i].isChecked()) at = i;
            if (at < 0) { ui.toast(R.string.gr_report_pick); return; }
            GroupsApi.Report r = new GroupsApi.Report();
            r.targetKind = kind; r.targetId = targetId; r.reason = GroupsApi.REPORT_REASONS[at];
            String n = note.getText().toString().trim();
            r.note = n.isEmpty() ? null : n;
            r.claimantName = holder.getText().toString().trim();
            r.claimantEmail = email.getText().toString().trim();
            r.claimedWork = work.getText().toString().trim();
            r.goodFaith = faith.isChecked();
            int problem = problem(r);
            if (problem != 0) { ui.toast(problem); return; }
            v.setEnabled(false);
            s.run(() -> s.api.report(r), down -> {
                d.dismiss();
                ui.toast(down ? R.string.gr_report_taken_down : R.string.gr_report_thanks);
                if (down) s.tab.markStale();
            }, e -> { v.setEnabled(true); ui.toast(ui.error(e)); });
        }));
        d.show();
    }

    /** The reasons for reporting a private message: as for posts, but copyright has no place in a text message. */
    static final String[] MESSAGE_REASONS = {"harassment", "scam", "selling", "nudity", "underage", "not_consented", "spam", "other"};

    /**
     * Report a private message (POST /messages/{id}/report): the site admins see it with the messages
     * before it (safety.md). `after` runs once the report was sent (e.g. to block the sender too).
     */
    static void showMessage(GroupsScreen s, String messageId, Runnable after) {
        GroupsUi ui = s.ui;
        ScrollView[] h = new ScrollView[1];
        LinearLayout box = ui.dialogBody(h);
        ui.muted(box, s.a.getString(R.string.msg_report_intro));
        RadioGroup rg = new RadioGroup(s.a);
        RadioButton[] rb = new RadioButton[MESSAGE_REASONS.length];
        for (int i = 0; i < rb.length; i++) {
            rb[i] = new RadioButton(s.a);
            rb[i].setId(View.generateViewId());
            rb[i].setText(ui.reasonLabel(MESSAGE_REASONS[i]));
            rb[i].setTextColor(ui.cText);
            rg.addView(rb[i]);
        }
        box.addView(rg);
        EditText note = ui.field(box, R.string.gr_report_note, true, 1000, null);
        AlertDialog d = new AlertDialog.Builder(s.a).setTitle(R.string.msg_report).setView(h[0])
                .setPositiveButton(R.string.gr_report_send, null).setNegativeButton(R.string.up_cancel, null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int at = -1;
            for (int i = 0; i < rb.length; i++) if (rb[i].isChecked()) at = i;
            if (at < 0) { ui.toast(R.string.gr_report_pick); return; }
            GroupsApi.Report r = new GroupsApi.Report();
            r.reason = MESSAGE_REASONS[at];
            String n = note.getText().toString().trim();
            r.note = n.isEmpty() ? null : n;
            int problem = problem(r);
            if (problem != 0) { ui.toast(problem); return; }
            v.setEnabled(false);
            s.run(() -> { s.api.reportMessage(messageId, r.reason, r.note); return Boolean.TRUE; }, ok -> {
                d.dismiss();
                ui.toast(R.string.gr_report_thanks);
                if (after != null) after.run();
            }, e -> {
                v.setEnabled(true);
                ui.toast(ui.error(e));
                if ("ALREADY_REPORTED".equals(e.code)) { d.dismiss(); if (after != null) after.run(); }
            });
        }));
        d.show();
    }

    /** Sends a report somewhere other than POST /reports; calls `ok` or `fail` on the main thread. */
    interface Sender { void send(String reason, String note, Runnable ok, java.util.function.Consumer<Account.ApiError> fail); }

    /**
     * Report a comment on a shared video or moment, or a moment (website docs/social/api.md: reason
     * and an optional note). The reasons are the message ones: copyright claims go through the website.
     */
    static void showSimple(GroupsUi ui, Sender sender) {
        android.app.Activity a = ui.a;
        ScrollView[] h = new ScrollView[1];
        LinearLayout box = ui.dialogBody(h);
        ui.muted(box, a.getString(R.string.gr_report_intro));
        RadioGroup rg = new RadioGroup(a);
        RadioButton[] rb = new RadioButton[MESSAGE_REASONS.length];
        for (int i = 0; i < rb.length; i++) {
            rb[i] = new RadioButton(a);
            rb[i].setId(View.generateViewId());
            rb[i].setText(ui.reasonLabel(MESSAGE_REASONS[i]));
            rb[i].setTextColor(ui.cText);
            rg.addView(rb[i]);
        }
        box.addView(rg);
        EditText note = ui.field(box, R.string.gr_report_note, true, 1000, null);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(R.string.gr_report).setView(h[0])
                .setPositiveButton(R.string.gr_report_send, null).setNegativeButton(R.string.up_cancel, null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int at = -1;
            for (int i = 0; i < rb.length; i++) if (rb[i].isChecked()) at = i;
            if (at < 0) { ui.toast(R.string.gr_report_pick); return; }
            GroupsApi.Report r = new GroupsApi.Report();
            r.reason = MESSAGE_REASONS[at];
            String n = note.getText().toString().trim();
            r.note = n.isEmpty() ? null : n;
            int problem = problem(r);
            if (problem != 0) { ui.toast(problem); return; }
            v.setEnabled(false);
            sender.send(r.reason, r.note, () -> { d.dismiss(); ui.toast(R.string.gr_report_thanks); }, e -> {
                v.setEnabled(true);
                ui.toast(SocialUi.error(ui, e));
                if ("ALREADY_REPORTED".equals(e.code)) d.dismiss();
            });
        }));
        d.show();
    }

    /** What's missing before a report can be sent, as a string resource, or 0. */
    static int problem(GroupsApi.Report r) {
        if ("other".equals(r.reason) && (r.note == null || r.note.isEmpty())) return R.string.gr_report_note_needed;
        if ("copyright".equals(r.reason)) {
            boolean emailOk = r.claimantEmail != null && r.claimantEmail.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
            if (empty(r.claimantName) || empty(r.claimedWork) || !emailOk || !r.goodFaith) return R.string.gr_report_copyright_needed;
        }
        return 0;
    }

    private static boolean empty(String s) { return s == null || s.trim().isEmpty(); }
}
