package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.util.function.Consumer;

/**
 * The comments of a shared video or a moment (website docs/social/engagement.md): top-level comments
 * newest first, each with its first replies and "View replies (N)" for the rest, a composer, and
 * long-press for Reply, Report or Delete. "Comments are off" when the author turned them off; the
 * author gets the switch at the top. Used as a bottom sheet over a video (WatchActivity) and inline
 * on a moment's screen (MomentDetail): the caller places `header`, `list` and `composer`.
 */
final class SocialComments {
    final Activity a;
    final GroupsUi ui;
    private final SocialApi api;
    private final String kind, targetId;
    private final boolean authorIsMe;
    /** Header (title and the author's switch), the comments, and the composer pinned below. */
    final LinearLayout header, list, composer;
    private final TextView title;
    private final CheckBox onSwitch;
    private EditText input;
    private TextView replyingTo;
    private String replyParent;
    private int count;
    private boolean enabled = true, alive = true, canModerate;
    private int gen = 0;
    /** The comment count changed (sent +1, deleted -1). */
    Consumer<Integer> onCount;
    /** The author turned comments on or off. */
    Consumer<Boolean> onEnabled;
    /** Tapping an author's name; null: names aren't links. */
    Consumer<GroupsApi.Profile> openProfile;

    SocialComments(Activity a, GroupsUi ui, SocialApi api, String kind, String targetId, boolean authorIsMe, int count, boolean enabled) {
        this.a = a; this.ui = ui; this.api = api; this.kind = kind; this.targetId = targetId; this.authorIsMe = authorIsMe;
        this.count = count; this.enabled = enabled;
        header = ui.vertical();
        title = ui.text(header, "", 15, ui.cText);
        title.setTypeface(null, Typeface.BOLD);
        onSwitch = ui.check(header, a.getString(R.string.so_comments_switch));
        onSwitch.setVisibility(authorIsMe ? View.VISIBLE : View.GONE);
        onSwitch.setChecked(enabled);
        onSwitch.setOnCheckedChangeListener((b, on) -> { if (on != this.enabled) setEnabled(on); });
        list = ui.vertical();
        composer = makeComposer();
        showTitle();
    }

    private LinearLayout makeComposer() {
        LinearLayout c = ui.vertical();
        c.setBackgroundColor(ContextCompat.getColor(a, R.color.panel));
        c.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(8));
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
        c.addView(rl);
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        input = ui.field(null, R.string.gr_comment_hint, true, SocialApi.COMMENT_MAX, null);
        input.setMinLines(1); input.setMaxLines(4);
        line.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        Button send = ui.button(line, R.string.gr_send, true, v -> send((Button) v));
        ((LinearLayout.LayoutParams) send.getLayoutParams()).setMarginStart(ui.dp(8));
        c.addView(line);
        replyTo(null, null);
        return c;
    }

    private void showTitle() { title.setText(ui.s(R.string.gr_comments_n, count)); }

    /** The caller's view is gone: answers that come later are dropped. */
    void close() { alive = false; }

    // ---------------------------------------------------------------- work

    private <T> void bg(GroupsScreen.Work<T> w, Consumer<T> ok, Consumer<Account.ApiError> fail) {
        final int g = gen;
        new Thread(() -> {
            try {
                T r = w.run();
                a.runOnUiThread(() -> { if (alive && g == gen && !a.isDestroyed()) ok.accept(r); });
            } catch (Account.ApiError e) {
                a.runOnUiThread(() -> { if (alive && !a.isDestroyed()) fail.accept(e); });
            } catch (RuntimeException e) {
                android.util.Log.w("Social", "comments failed", e);
                a.runOnUiThread(() -> { if (alive && !a.isDestroyed()) ui.toast(R.string.acct_err_generic); });
            }
        }, "comments").start();
    }

    private void toast(Account.ApiError e) { ui.toast(SocialUi.error(ui, e)); }

    /** The first page again. */
    void load() {
        gen++;
        list.removeAllViews();
        ProgressBar p = new ProgressBar(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL; lp.topMargin = ui.dp(16);
        list.addView(p, lp);
        bg(() -> api.comments(kind, targetId, null), page -> {
            list.removeAllViews();
            canModerate = page.canModerate;
            applyEnabled(page.commentsEnabled);
            if (!enabled) return;
            if (page.items.isEmpty()) emptyNote();
            more(page);
        }, e -> {
            list.removeAllViews();
            if ("COMMENTS_OFF".equals(e.code)) { applyEnabled(false); return; }
            TextView t = ui.text(list, SocialUi.error(ui, e), 14, ui.cMuted);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(0, ui.dp(16), 0, ui.dp(8));
            ui.wide(list, R.string.gr_retry, false, v -> load());
        });
    }

    private TextView emptyNote;

    private void emptyNote() {
        emptyNote = ui.text(list, a.getString(R.string.gr_no_comments), 14, ui.cMuted);
        emptyNote.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyNote.setPadding(0, ui.dp(16), 0, ui.dp(16));
    }

    private void more(SocialApi.CommentPage page) {
        for (SocialApi.Comment c : page.items) list.addView(thread(c));
        if (page.nextCursor == null) return;
        Button b = ui.wide(list, R.string.gr_load_more, false, null);
        b.setOnClickListener(v -> {
            b.setEnabled(false);
            bg(() -> api.comments(kind, targetId, page.nextCursor), next -> { list.removeView(b); more(next); },
                    e -> { b.setEnabled(true); toast(e); });
        });
    }

    /** Off: no list, no composer, "Comments are off" (the author keeps the switch). */
    private void applyEnabled(boolean on) {
        enabled = on;
        onSwitch.setChecked(on);
        composer.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) {
            list.removeAllViews();
            TextView t = ui.text(list, a.getString(R.string.so_comments_off), 14, ui.cMuted);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(0, ui.dp(20), 0, ui.dp(20));
        }
    }

    private void setEnabled(boolean on) {
        onSwitch.setEnabled(false);
        bg(() -> {
            if (SocialApi.MOMENTS.equals(kind)) api.editMoment(targetId, null, null, on, null);
            else api.setVideoComments(targetId, on);
            return Boolean.TRUE;
        }, x -> {
            onSwitch.setEnabled(true);
            if (onEnabled != null) onEnabled.accept(on);
            if (on) { enabled = true; composer.setVisibility(View.VISIBLE); load(); }
            else applyEnabled(false);
        }, e -> { onSwitch.setEnabled(true); onSwitch.setChecked(enabled); toast(e); });
    }

    // ---------------------------------------------------------------- one comment

    /** A top-level comment, its replies, and "View replies (N)". */
    private LinearLayout thread(SocialApi.Comment c) {
        LinearLayout box = ui.vertical();
        box.addView(row(c, false, box));
        LinearLayout replies = ui.vertical();
        replies.setPaddingRelative(ui.dp(36), 0, 0, 0);
        box.addView(replies);
        for (SocialApi.Comment r : c.replies) replies.addView(row(r, true, replies));
        moreReplies(replies, c, c.replyCursor, c.moreReplies());
        return box;
    }

    private void moreReplies(LinearLayout replies, SocialApi.Comment parent, String cursor, int left) {
        if (left <= 0) return;
        TextView more = ui.text(replies, ui.s(R.string.so_view_replies, left), 13, ui.cAccent);
        more.setPadding(0, ui.dp(4), 0, ui.dp(8));
        more.setBackgroundResource(android.R.drawable.list_selector_background);
        more.setOnClickListener(v -> {
            more.setEnabled(false);
            bg(() -> api.replies(parent.id, cursor), p -> {
                replies.removeView(more);
                int shown = 0;
                for (SocialApi.Comment r : p.items) {
                    boolean have = false;
                    for (SocialApi.Comment x : parent.replies) if (x.id != null && x.id.equals(r.id)) have = true;
                    if (have) continue;
                    parent.replies.add(r);
                    replies.addView(row(r, true, replies));
                    shown++;
                }
                if (p.nextCursor != null) moreReplies(replies, parent, p.nextCursor, Math.max(1, parent.replyCount - parent.replies.size()));
            }, e -> { more.setEnabled(true); toast(e); });
        });
    }

    private View row(SocialApi.Comment c, boolean reply, LinearLayout parent) {
        LinearLayout r = new LinearLayout(a);
        r.setPadding(0, ui.dp(6), 0, ui.dp(6));
        View av = SocialUi.avatar(ui, c.gone() ? null : c.author, reply ? 26 : 32);
        LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) av.getLayoutParams();
        alp.setMarginEnd(ui.dp(10));
        r.addView(av, alp);
        LinearLayout text = ui.vertical();
        r.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        if (c.gone()) {
            ui.text(text, a.getString(R.string.gr_comment_deleted), 13, ui.cMuted).setTypeface(null, Typeface.ITALIC);
            return r;
        }
        TextView who = ui.text(text, ui.who(c.author) + " · " + ui.ago(c.createdAt), 12, ui.cMuted);
        if (openProfile != null && c.author != null && c.author.handle != null) who.setOnClickListener(v -> openProfile.accept(c.author));
        ui.userText(text, c.body, 14).setPadding(0, ui.dp(2), 0, ui.dp(2));
        if (c.hidden()) ui.text(text, a.getString(R.string.so_comment_hidden), 12, ui.cDanger);
        if (enabled && c.visible()) {
            TextView rep = ui.text(text, a.getString(R.string.gr_reply), 12, ui.cMuted);
            rep.setTypeface(null, Typeface.BOLD);
            rep.setPadding(0, ui.dp(2), ui.dp(12), ui.dp(2));
            rep.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            rep.setOnClickListener(v -> replyTo(reply && c.parentId != null ? c.parentId : c.id, ui.who(c.author)));
        }
        r.setLongClickable(true);
        r.setOnLongClickListener(v -> { options(c, reply, parent, r); return true; });
        r.setBackgroundResource(android.R.drawable.list_selector_background);
        return r;
    }

    /** Long-press: Reply, Report (someone else's), Delete (mine, on my item, or as admin). */
    private void options(SocialApi.Comment c, boolean reply, LinearLayout parent, View row) {
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> acts = new java.util.ArrayList<>();
        if (enabled && c.visible()) { labels.add(a.getString(R.string.gr_reply)); acts.add(() -> replyTo(reply && c.parentId != null ? c.parentId : c.id, ui.who(c.author))); }
        if (!c.mine) {
            labels.add(a.getString(R.string.gr_report));
            acts.add(() -> GroupsReport.showSimple(ui, (reason, note, ok, fail) -> bg(() -> { api.reportComment(c.id, reason, note); return Boolean.TRUE; }, x -> ok.run(), fail)));
        }
        if (c.canDelete || c.mine || canModerate) {
            labels.add(a.getString(R.string.gr_delete));
            acts.add(() -> ui.confirm(a.getString(R.string.gr_delete_comment_q), R.string.gr_delete, () ->
                    bg(() -> { api.deleteComment(c.id); return Boolean.TRUE; }, x -> {
                        if (onCount != null) onCount.accept(-1);
                        count = Math.max(0, count - 1);
                        showTitle();
                        load();
                    }, this::toast)));
        }
        if (labels.isEmpty()) return;
        new AlertDialog.Builder(a).setItems(labels.toArray(new String[0]), (d, w) -> acts.get(w).run()).show();
    }

    private void replyTo(String parentId, String who) {
        replyParent = parentId;
        replyingTo.setText(who == null ? "" : ui.s(R.string.gr_replying_to, who));
        ((View) replyingTo.getParent()).setVisibility(who == null ? View.GONE : View.VISIBLE);
        if (who != null) {
            input.requestFocus();
            android.view.inputmethod.InputMethodManager imm = a.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (imm != null) imm.showSoftInput(input, 0);
        }
    }

    private void send(Button b) {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        String parent = replyParent;
        b.setEnabled(false);
        bg(() -> api.comment(kind, targetId, t, parent), c -> {
            b.setEnabled(true);
            input.setText("");
            replyTo(null, null);
            count++;
            showTitle();
            if (onCount != null) onCount.accept(1);
            if (emptyNote != null) { list.removeView(emptyNote); emptyNote = null; }
            if (parent == null) list.addView(thread(c), 0);
            else load();                                  // the reply goes under its comment, in order
        }, e -> {
            b.setEnabled(true);
            if ("COMMENTS_OFF".equals(e.code)) applyEnabled(false);
            toast(e);
        });
    }

    // ---------------------------------------------------------------- as a bottom sheet

    /** Over a video: the bottom 70 % of the screen, the composer pinned to its bottom. */
    static Dialog sheet(SocialComments sc, Runnable onDismiss) {
        Activity a = sc.a;
        GroupsUi ui = sc.ui;
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = ui.vertical();
        root.setBackgroundResource(R.drawable.bg_card);
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(ui.dp(14), ui.dp(8), ui.dp(4), 0);
        top.addView(sc.header, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton x = new ImageButton(a);
        x.setImageResource(R.drawable.ic_close);
        x.setColorFilter(ui.cText);
        x.setBackgroundResource(android.R.drawable.list_selector_background);
        x.setContentDescription(a.getString(R.string.cm_close));
        x.setOnClickListener(v -> d.dismiss());
        top.addView(x, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        root.addView(top);
        ScrollView sv = new ScrollView(a);
        sc.list.setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(8));
        sv.addView(sc.list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(sc.composer);
        root.setClickable(true);
        // A full-screen window with the sheet at the bottom: 70 % of the screen, or all the room
        // above the keyboard when that is less, so the composer always sits just above it.
        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        FrameLayout outer = new FrameLayout(a) {
            @Override protected void onMeasure(int ws, int hs) {
                int full = MeasureSpec.getSize(hs);
                sheetLp.height = Math.max(0, Math.min(Math.round(full * 0.7f), full - getPaddingTop() - getPaddingBottom()));
                super.onMeasure(ws, hs);
            }
        };
        outer.setOnClickListener(v -> d.dismiss());
        outer.addView(root, sheetLp);
        d.setContentView(outer);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.getAttributes().windowAnimations = android.R.style.Animation_InputMethod;
            Ime.fit(w, outer);
        }
        d.setOnDismissListener(v -> { sc.close(); if (onDismiss != null) onDismiss.run(); });
        d.show();
        sc.load();
        return d;
    }
}
