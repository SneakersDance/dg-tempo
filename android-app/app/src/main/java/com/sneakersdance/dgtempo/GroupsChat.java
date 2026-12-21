package com.sneakersdance.dgtempo;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A group's chat (docs/groups/chat.md): the newest 50 messages, "Earlier messages" for older pages,
 * and a poll for new and changed ones (MessagePoll: every 4 s on screen, 15 s in the background,
 * then never). Others' messages show their name and picture (tap: their profile); replies quote the
 * message they answer; @mentions are highlighted. Long-press a message to reply, copy, delete one's
 * own, report someone else's, or (moderators) remove or restore it. The composer takes text and
 * pictures or a video (post statements, kept for this screen); when sending isn't possible it says why.
 */
final class GroupsChat extends GroupsScreen {
    private final String slug;
    private String name;
    /** The group, when opened from it; loaded otherwise (to say why one can't send). */
    private GroupsApi.Group g;
    private GroupsApi.ChatState state;
    private final ChatLogic.Timeline tl = new ChatLogic.Timeline();
    private LinearLayout olderBox, list, composer, replyBar, mediaBox;
    private TextView emptyNote, note, replyText;
    private ScrollView scroll;
    private EditText input;
    private Button send;
    private ImageButton attach;
    private GroupsMediaPicker media;
    private GroupsApi.ChatMessage replyTo;
    private String since;

    private final Handler h = new Handler(Looper.getMainLooper());
    private int pollGen = 0, failures = 0;
    private boolean foreground = false, loaded = false;
    private long backgroundSince = SystemClock.elapsedRealtime();

    /** The chat on screen right now (app in the foreground), or null: PushService skips its mention pushes. */
    static volatile String openSlug;

    GroupsChat(GroupsTab t, GroupsApi.Group g) { this(t, g.slug, g.name); this.g = g; }
    GroupsChat(GroupsTab t, String slug, String name) { super(t); this.slug = slug; this.name = name; }

    @Override CharSequence title() { return name == null || name.isEmpty() ? a.getString(R.string.ch_chat) : ui.s(R.string.ch_title, name); }

    @Override View make() {
        LinearLayout root = ui.vertical();
        scroll = (ScrollView) super.make();
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        composer = ui.vertical();
        composer.setBackgroundColor(ContextCompat.getColor(a, R.color.panel));
        composer.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(8));
        note = ui.text(composer, "", 13, ui.cMuted);
        note.setVisibility(View.GONE);

        replyBar = new LinearLayout(a);
        replyBar.setGravity(Gravity.CENTER_VERTICAL);
        replyBar.setVisibility(View.GONE);
        replyText = ui.text(null, "", 12, ui.cMuted);
        replyText.setMaxLines(2); replyText.setEllipsize(TextUtils.TruncateAt.END);
        replyBar.addView(replyText, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton x = new ImageButton(a);
        x.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        x.setColorFilter(ui.cMuted);
        x.setBackgroundResource(android.R.drawable.list_selector_background);
        x.setContentDescription(a.getString(R.string.ch_reply_cancel));
        x.setOnClickListener(v -> setReply(null));
        replyBar.addView(x, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)));
        composer.addView(replyBar);

        mediaBox = ui.vertical();
        mediaBox.setVisibility(View.GONE);
        composer.addView(mediaBox);
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        attach = new ImageButton(a);
        attach.setImageResource(R.drawable.ic_plus);
        attach.setColorFilter(ui.cText);
        attach.setBackgroundResource(android.R.drawable.list_selector_background);
        attach.setContentDescription(a.getString(R.string.cm_attach));
        attach.setOnClickListener(v -> toggleMedia());
        attach.setVisibility(View.GONE);
        line.addView(attach, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        input = ui.field(null, R.string.ch_hint, true, ChatLogic.BODY_MAX, null);
        input.setMinLines(1); input.setMaxLines(5);
        line.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        send = ui.button(line, R.string.gr_send, true, v -> send());
        ((LinearLayout.LayoutParams) send.getLayoutParams()).setMarginStart(ui.dp(8));
        composer.addView(line);
        composer.setVisibility(View.GONE);
        root.addView(composer);
        return root;
    }

    @Override void load() {
        loaded = false;
        tl.clear(); since = null;
        h.removeCallbacksAndMessages(null);
        View sp = spinner(body);
        final GroupsApi.Group known = g;
        final GroupsApi.Group[] grp = {known};
        run(() -> {
            if (grp[0] == null) {
                try { grp[0] = api.group(slug); } catch (Account.ApiError e) { if (!"NOT_FOUND".equals(e.code)) throw e; }
            }
            return api.chat(slug, null, null, null);
        }, page -> {
            body.removeView(sp);
            if (grp[0] != null) g = grp[0];
            state = page.state;
            if (state.name != null && !state.name.isEmpty()) name = state.name;
            since = page.serverTime;
            tab.retitle(this);
            TextView tip = ui.text(body, a.getString(R.string.ch_tip), 11, ui.cDim);
            tip.setGravity(Gravity.CENTER_HORIZONTAL);
            tip.setPadding(0, ui.dp(4), 0, ui.dp(8));
            olderBox = ui.vertical();
            body.addView(olderBox);
            list = ui.vertical();
            body.addView(list);
            emptyNote = empty(body, R.string.ch_empty);
            older(page.hasOlder);
            add(page.items);
            composerState();
            scrollDown(true);
            loaded = true;
            failures = 0;
            tab.markStale();                // the unread badges below are read now
            schedule();
        }, e -> {
            if (grp[0] != null) g = grp[0];
            composer.setVisibility(View.GONE);
            failed(body, e);
            TextView t = body.getChildCount() > 0 && body.getChildAt(0) instanceof TextView ? (TextView) body.getChildAt(0) : null;
            if (t != null) t.setText(error(e));
        });
    }

    /** A chat error in the player's language (ChatLogic.errorRes), else the usual text. */
    private String error(Account.ApiError e) { return error(ui, e, g == null || g.me == null ? null : g.me.active() || g.me.siteAdmin()); }

    static String error(GroupsUi ui, Account.ApiError e, Boolean member) {
        int r = ChatLogic.errorRes(e.code, e.detail("field"), e.detail("limit"), member);
        return r != 0 ? ui.a.getString(r) : ui.error(e);
    }

    // ---------------------------------------------------------------- polling

    @Override void onForeground() {
        openSlug = slug;
        if (foreground) return;
        foreground = true;
        if (loaded) { pollGen++; h.removeCallbacksAndMessages(null); poll(pollGen); }
    }

    @Override void onBackground() {
        if (slug.equals(openSlug)) openSlug = null;
        if (!foreground) return;
        foreground = false;
        backgroundSince = SystemClock.elapsedRealtime();
        if (loaded) schedule();
    }

    @Override void onClosed() {
        if (slug.equals(openSlug)) openSlug = null;
        pollGen++;
        h.removeCallbacksAndMessages(null);
        if (media != null) media.release();
    }

    private void schedule() {
        h.removeCallbacksAndMessages(null);
        long d = MessagePoll.next(foreground, backgroundSince, SystemClock.elapsedRealtime(), failures);
        if (d == MessagePoll.STOP || !alive) return;
        final int gen = ++pollGen;
        h.postDelayed(() -> poll(gen), d);
    }

    private void poll(int gen) {
        if (gen != pollGen || !alive) return;
        final String after = tl.lastId(), from = since;
        run(() -> api.chat(slug, after, null, from), page -> {
            if (gen != pollGen) return;
            failures = 0;
            if (page.serverTime != null) since = page.serverTime;
            GroupsApi.ChatState ns = page.state;
            boolean changed = ns.canSend != state.canSend || ns.canModerate != state.canModerate || ns.chatEnabled != state.chatEnabled;
            state = ns;
            if (changed) composerState();
            redraw(tl.replace(page.changed));
            boolean atEnd = nearEnd();
            if (add(page.items) > 0) scrollDown(atEnd);
            schedule();
        }, e -> {
            if (gen != pollGen) return;
            failures++;
            if ("FORBIDDEN".equals(e.code) || "NOT_FOUND".equals(e.code)) {     // switched off, or no longer a member
                state.canSend = false;
                composerState();
                note.setText(error(e));
                return;
            }
            if ("UNAUTHORIZED".equals(e.code)) return;
            schedule();
        });
    }

    // ---------------------------------------------------------------- messages

    private void older(boolean hasOlder) {
        olderBox.removeAllViews();
        if (!hasOlder) return;
        Button b = ui.wide(olderBox, R.string.msg_older, false, null);
        b.setOnClickListener(v -> {
            b.setEnabled(false);
            final String before = tl.firstId();
            run(() -> api.chat(slug, null, before, null), page -> {
                int n = tl.prepend(page.items);
                for (int i = n - 1; i >= 0; i--) list.addView(bubble(tl.items.get(i)), 0);
                older(page.hasOlder && n > 0);
                emptyState();
            }, e -> { b.setEnabled(true); ui.toast(error(e)); });
        });
    }

    /** New messages in their place; returns how many were new. */
    private int add(List<GroupsApi.ChatMessage> items) {
        List<Integer> at = tl.append(items);
        // positions are final after all inserts; add the views in ascending order
        List<Integer> sorted = new ArrayList<>(at);
        java.util.Collections.sort(sorted);
        for (int i : sorted) list.addView(bubble(tl.items.get(i)), i);
        emptyState();
        return at.size();
    }

    private void redraw(List<Integer> at) {
        for (int i : at) if (i < list.getChildCount()) fill((LinearLayout) list.getChildAt(i), tl.items.get(i));
    }

    private void redraw(GroupsApi.ChatMessage m) {
        List<GroupsApi.ChatMessage> one = new ArrayList<>();
        one.add(m);
        redraw(tl.replace(one));
    }

    private void emptyState() { if (emptyNote != null) emptyNote.setVisibility(tl.isEmpty() ? View.VISIBLE : View.GONE); }

    private LinearLayout bubble(GroupsApi.ChatMessage m) {
        LinearLayout row = new LinearLayout(a);
        fill(row, m);
        return row;
    }

    private void fill(LinearLayout row, GroupsApi.ChatMessage m) {
        row.removeAllViews();
        row.setTag(m.id);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(m.mine ? Gravity.END : Gravity.START);
        row.setPadding(m.mine ? ui.dp(48) : 0, ui.dp(3), m.mine ? 0 : ui.dp(32), ui.dp(3));
        if (!m.mine) row.addView(avatar(m.sender), avatarParams());

        LinearLayout col = ui.vertical();
        col.setGravity(m.mine ? Gravity.END : Gravity.START);
        if (!m.mine) {
            TextView who = ui.text(col, ui.who(m.sender), 12, ui.cMuted);
            who.setTypeface(null, Typeface.BOLD);
            who.setSingleLine(true); who.setEllipsize(TextUtils.TruncateAt.END);
            GroupsMemberProfile.link(this, who, m.sender);
        }
        LinearLayout b = ui.vertical();
        b.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ui.dp(12));
        bg.setColor(ContextCompat.getColor(a, R.color.panel));
        boolean me = !m.gone() && ChatLogic.mentionsMe(m.body, tab.myHandle);
        if (m.mine || me) bg.setStroke(ui.dp(me ? 2 : 1), ui.cAccent);
        b.setBackground(bg);

        if (m.isReply()) quote(b, m);
        if (m.gone()) {
            TextView t = ui.text(b, a.getString(m.deleted() ? R.string.msg_deleted
                    : "taken_down".equals(m.status) ? R.string.ch_taken_down : R.string.ch_removed), 14, ui.cMuted);
            t.setTypeface(null, Typeface.ITALIC);
        } else {
            boolean hidden = m.removed();            // a moderator sees removed text, dimmed
            if (hidden) {
                TextView l = ui.text(b, a.getString("taken_down".equals(m.status) ? R.string.ch_taken_down : R.string.ch_removed)
                        + " · " + a.getString(R.string.ch_mod_only), 12, ui.cDanger);
                l.setTypeface(null, Typeface.ITALIC);
            }
            LinearLayout content = ui.vertical();
            if (!m.body.isEmpty()) text(content, m.body);
            GroupsMedia.grid(ui, content, m.media, a.getResources().getDisplayMetrics().widthPixels * 3 / 5, null);
            if (hidden) content.setAlpha(0.5f);
            b.addView(content);
            if (m.canRestore) {
                LinearLayout bs = ui.buttons(b);
                Button r = ui.button(bs, R.string.gr_restore, false, null);
                r.setOnClickListener(v -> submit(r, () -> api.moderateChat(m.id, false, null), this::redraw, e -> ui.toast(error(e))));
            }
        }
        TextView when = ui.text(b, ui.ago(m.createdAt), 11, ui.cDim);
        when.setGravity(m.mine ? Gravity.END : Gravity.START);
        col.addView(b, new LinearLayout.LayoutParams(-2, -2));
        row.addView(col, m.mine ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(0, -2, 1));

        View.OnLongClickListener lc = v -> { longPress(m); return true; };
        b.setOnLongClickListener(lc);
        for (int i = 0; i < b.getChildCount(); i++) b.getChildAt(i).setOnLongClickListener(lc);
    }

    /** The message's text, links clickable, @handles in bold accent. */
    private void text(LinearLayout parent, String body) {
        TextView t = ui.userText(parent, body, 15);
        List<int[]> spans = ChatLogic.mentionSpans(body);
        if (spans.isEmpty()) return;
        SpannableString s = new SpannableString(body);
        for (int[] sp : spans) {
            s.setSpan(new ForegroundColorSpan(ui.cAccent), sp[0], sp[1], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new StyleSpan(Typeface.BOLD), sp[0], sp[1], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        t.setText(s);
        Linkify.addLinks(t, Linkify.WEB_URLS);
    }

    /** The quoted message this one answers; a tap scrolls to it when it is loaded. */
    private void quote(LinearLayout b, GroupsApi.ChatMessage m) {
        LinearLayout q = ui.vertical();
        q.setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4));
        GradientDrawable qb = new GradientDrawable();
        qb.setCornerRadius(ui.dp(6));
        qb.setStroke(ui.dp(1), ui.cDim);
        q.setBackground(qb);
        TextView n = ui.text(q, m.replyName == null ? a.getString(R.string.gr_someone) : m.replyName, 12, ui.cAccent);
        n.setTypeface(null, Typeface.BOLD);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        TextView ex = ui.text(q, m.replyExcerpt == null ? a.getString(R.string.msg_deleted) : m.replyExcerpt, 12, ui.cMuted);
        ex.setMaxLines(2); ex.setEllipsize(TextUtils.TruncateAt.END);
        if (m.replyExcerpt == null) ex.setTypeface(null, Typeface.ITALIC);
        q.setOnClickListener(v -> {
            int i = tl.indexOf(m.replyToId);
            if (i >= 0 && i < list.getChildCount()) scroll.post(() -> scroll.smoothScrollTo(0, list.getTop() + list.getChildAt(i).getTop()));
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = ui.dp(4);
        b.addView(q, lp);
    }

    private LinearLayout.LayoutParams avatarParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(32), ui.dp(32));
        lp.setMarginEnd(ui.dp(6));
        lp.topMargin = ui.dp(2);
        return lp;
    }

    /** The sender's picture in a circle, or their initial; a tap opens their profile. */
    private View avatar(GroupsApi.Profile p) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(ContextCompat.getColor(a, R.color.panel));
        circle.setStroke(ui.dp(1), ui.cDim);
        View v;
        if (p != null && p.avatarUrl != null) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(circle);
            iv.setClipToOutline(true);
            Thumbs.load(iv, "avatar:" + p.id + ":" + p.avatarUrl.hashCode(), p.avatarUrl);
            v = iv;
        } else {
            TextView t = new TextView(a);
            String n = p == null || p.name == null || p.name.trim().isEmpty() ? "?" : p.name.trim().substring(0, p.name.trim().offsetByCodePoints(0, 1));
            t.setText(n.toUpperCase(java.util.Locale.getDefault()));
            t.setTextColor(ui.cText); t.setTextSize(14); t.setTypeface(null, Typeface.BOLD);
            t.setGravity(Gravity.CENTER);
            t.setBackground(circle);
            v = t;
        }
        if (p != null && p.handle != null && !p.handle.isEmpty()) v.setOnClickListener(x -> open(new GroupsMemberProfile(tab, p.handle)));
        return v;
    }

    // ---------------------------------------------------------------- long-press

    private void longPress(GroupsApi.ChatMessage m) {
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        boolean live = m.visible() && !m.gone();
        if (live && state != null && state.canSend) { labels.add(a.getString(R.string.ch_reply)); acts.add(() -> setReply(m)); }
        if (!m.gone() && !m.body.isEmpty()) { labels.add(a.getString(R.string.ch_copy)); acts.add(() -> copy(m.body)); }
        if (m.canDelete) { labels.add(a.getString(R.string.gr_delete)); acts.add(() -> ui.confirm(a.getString(R.string.ch_delete_q), R.string.gr_delete,
                () -> run(() -> { api.deleteChat(m.id); return Boolean.TRUE; }, x -> {
                    m.body = null; m.status = "deleted"; m.canDelete = false; m.media = new ArrayList<>();
                    redraw(m);
                    if (replyTo != null && m.id.equals(replyTo.id)) setReply(null);
                }, e -> ui.toast(error(e))))); }
        if (!m.mine && live) { labels.add(a.getString(R.string.gr_report)); acts.add(() -> GroupsReport.show(this, "chat", m.id)); }
        if (m.canRemove) { labels.add(a.getString(R.string.gr_remove)); acts.add(() -> askRemove(ui, reason ->
                run(() -> api.moderateChat(m.id, true, reason), this::redraw, e -> ui.toast(error(e))))); }
        if (m.canRestore) { labels.add(a.getString(R.string.gr_restore)); acts.add(() ->
                run(() -> api.moderateChat(m.id, false, null), this::redraw, e -> ui.toast(error(e)))); }
        if (labels.isEmpty()) return;
        new AlertDialog.Builder(a).setItems(labels.toArray(new String[0]), (d, w) -> acts.get(w).run())
                .setNegativeButton(R.string.up_cancel, null).show();
    }

    /** A moderator's optional reason for removing a chat message (the sender is told): `go(null)` without one. */
    static void askRemove(GroupsUi ui, Consumer<String> go) {
        ui.ask(ui.a.getString(R.string.ch_remove_title), ui.a.getString(R.string.ch_remove_hint), R.string.ch_remove_reason, true, 500, null,
                R.string.gr_remove, null, t -> go.accept(t.isEmpty() ? null : t));
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("chat", text));
        ui.toast(R.string.ch_copied);
    }

    private void setReply(GroupsApi.ChatMessage m) {
        replyTo = m;
        if (m == null) { replyBar.setVisibility(View.GONE); return; }
        String ex = ChatLogic.excerpt(m.body, 80);
        String head = ui.s(R.string.ch_replying, ui.who(m.sender));
        replyText.setText(ex == null || ex.isEmpty() ? head : head + "\n" + ex);
        replyBar.setVisibility(View.VISIBLE);
        input.requestFocus();
    }

    // ---------------------------------------------------------------- the composer

    /** The composer, or why one can't send (read-only, chat off, archived). */
    private void composerState() {
        if (state == null) { composer.setVisibility(View.GONE); return; }
        composer.setVisibility(View.VISIBLE);
        boolean can = state.canSend;
        View line = (View) input.getParent();
        line.setVisibility(can ? View.VISIBLE : View.GONE);
        if (!can) {
            setReply(null);
            mediaBox.setVisibility(View.GONE);
            boolean archived = g != null && g.archived(), readOnly = g != null && g.me != null && g.me.readOnly;
            note.setText(ChatLogic.whyNoSend(state.chatEnabled, archived, readOnly));
            note.setVisibility(View.VISIBLE);
        } else note.setVisibility(View.GONE);
        boolean mediaOk = GroupsTab.mediaOn && can;
        attach.setVisibility(mediaOk ? View.VISIBLE : View.GONE);
        if (!mediaOk) mediaBox.setVisibility(View.GONE);
    }

    private void toggleMedia() {
        if (media == null) {
            media = new GroupsMediaPicker(this, "post", null, null, name == null ? slug : name);
            media.keepConsent = true;
            mediaBox.addView(media.view());
        }
        mediaBox.setVisibility(mediaBox.getVisibility() == View.VISIBLE && media.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void send() {
        String t = input.getText().toString().trim();
        boolean hasMedia = media != null && !media.isEmpty();
        if (t.isEmpty() && !hasMedia) return;
        if (t.length() > ChatLogic.BODY_MAX) { ui.toast(R.string.ch_err_body); return; }
        if (hasMedia && media.blocker() != 0) { ui.toast(media.blocker()); return; }
        final List<String> ids = hasMedia ? media.mediaIds() : null;
        final String reply = replyTo == null ? null : replyTo.id;
        submit(send, GroupsMediaPicker.retrying(() -> api.sendChat(slug, t, reply, ids)), sent -> {
            input.setText("");
            setReply(null);
            if (hasMedia) { media.sent(); mediaBox.setVisibility(View.GONE); }
            List<GroupsApi.ChatMessage> one = new ArrayList<>();
            one.add(sent);
            add(one);
            scrollDown(true);
        }, e -> ui.toast(error(e)));
    }

    private boolean nearEnd() {
        View c = scroll.getChildAt(0);
        return c == null || scroll.getScrollY() + scroll.getHeight() >= c.getHeight() - ui.dp(80);
    }

    private void scrollDown(boolean really) { if (really) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }
}
