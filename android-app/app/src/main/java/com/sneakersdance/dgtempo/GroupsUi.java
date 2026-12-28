package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.util.function.Consumer;

/**
 * Small building blocks for the Groups screens, in the app's existing look (cards, ghost and accent
 * buttons, dark fields). Member-written text is shown as written; links in it are clickable, with no
 * previews (docs/groups/groups.md, "Posts").
 */
final class GroupsUi {
    final Activity a;
    final int cText, cMuted, cDim, cAccent, cBg, cDanger;

    GroupsUi(Activity a) {
        this.a = a;
        cText = col(R.color.text); cMuted = col(R.color.muted); cDim = col(R.color.dim);
        cAccent = col(R.color.accent); cBg = col(R.color.bg); cDanger = col(R.color.danger);
    }

    private int col(int res) { return ContextCompat.getColor(a, res); }
    int dp(int v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }
    String s(int res, Object... args) { return Lang.str(a, res, args); }

    // ---------------------------------------------------------------- views

    LinearLayout vertical() { LinearLayout l = new LinearLayout(a); l.setOrientation(LinearLayout.VERTICAL); return l; }

    TextView text(ViewGroup parent, CharSequence s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setLineSpacing(dp(2), 1f);
        if (parent != null) parent.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    TextView heading(ViewGroup parent, CharSequence s) {
        TextView t = text(parent, s, 18, cText);
        t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    TextView muted(ViewGroup parent, CharSequence s) { return text(parent, s, 13, cMuted); }

    /** Section label in the app's style (small, accent, capitals). */
    TextView section(ViewGroup parent, CharSequence s) {
        TextView t = text(parent, s, 12, cAccent);
        t.setTypeface(null, Typeface.BOLD);
        t.setAllCaps(true);
        t.setPadding(0, dp(14), 0, dp(6));
        return t;
    }

    /** A member's text as written: links clickable, nothing fetched. */
    TextView userText(ViewGroup parent, String s, int sp) {
        TextView t = text(parent, s == null ? "" : s, sp, cText);
        t.setAutoLinkMask(0);
        Linkify.addLinks(t, Linkify.WEB_URLS);
        t.setLinksClickable(true);
        t.setMovementMethod(LinkMovementMethod.getInstance());
        return t;
    }

    LinearLayout card(ViewGroup parent) {
        LinearLayout c = vertical();
        c.setBackgroundResource(R.drawable.bg_card);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        if (parent != null) parent.addView(c, lp);
        return c;
    }

    /** A card that opens something. */
    LinearLayout tapCard(ViewGroup parent, View.OnClickListener l) {
        LinearLayout c = card(parent);
        c.setClickable(true); c.setFocusable(true);
        c.setForeground(ContextCompat.getDrawable(a, android.R.drawable.list_selector_background));
        c.setOnClickListener(l);
        return c;
    }

    /** A line of buttons that scrolls sideways when it doesn't fit. */
    LinearLayout buttons(ViewGroup parent) {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        hs.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        parent.addView(hs, lp);
        return row;
    }

    Button button(ViewGroup parent, CharSequence label, boolean accent, View.OnClickListener l) {
        Button b = new Button(a, null, 0, accent ? R.style.BtnAccent : R.style.BtnGhost);
        b.setText(label); b.setAllCaps(false);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setMinWidth(dp(64));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(40));
        lp.setMarginEnd(dp(8));
        parent.addView(b, lp);
        return b;
    }

    Button button(ViewGroup parent, int label, boolean accent, View.OnClickListener l) { return button(parent, a.getString(label), accent, l); }

    /** A full-width button. */
    Button wide(ViewGroup parent, int label, boolean accent, View.OnClickListener l) {
        Button b = new Button(a, null, 0, accent ? R.style.BtnAccent : R.style.BtnGhost);
        b.setText(label); b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(46));
        lp.topMargin = dp(8);
        parent.addView(b, lp);
        return b;
    }

    /** Segmented choice (My groups · Browse · Home, …): the chosen one is filled. */
    void choose(Button[] seg, int on) {
        for (int i = 0; i < seg.length; i++) {
            seg[i].setBackgroundResource(i == on ? R.drawable.bg_btn_accent : R.drawable.bg_btn_ghost);
            seg[i].setTextColor(i == on ? cBg : cText);
            seg[i].setSelected(i == on);
        }
    }

    EditText field(ViewGroup parent, int hint, boolean multiLine, int max, String value) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setTextColor(cText); e.setHintTextColor(cDim); e.setTextSize(15);
        e.setBackgroundResource(R.drawable.bg_field);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | (multiLine ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        if (multiLine) { e.setMinLines(3); e.setGravity(Gravity.TOP | Gravity.START); } else e.setSingleLine(true);
        if (max > 0) e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        if (value != null) e.setText(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        if (parent != null) parent.addView(e, lp);
        return e;
    }

    /** The website's bio limit (BIO_MAX), counted like the server: an emoji is one character. */
    static final int BIO_MAX = 300;

    /** Caps a field at {@code max} characters as people count them (code points: an emoji is one). */
    static InputFilter charLimit(int max) {
        return (src, start, end, dest, dStart, dEnd) -> {
            int keep = max - (Character.codePointCount(dest, 0, dest.length()) - Character.codePointCount(dest, dStart, dEnd));
            int adding = Character.codePointCount(src, start, end);
            if (adding <= keep) return null;
            if (keep <= 0) return "";
            return src.subSequence(start, Character.offsetByCodePoints(src, start, keep));
        };
    }

    CheckBox check(ViewGroup parent, CharSequence label) {
        CheckBox c = new CheckBox(a);
        c.setText(label); c.setTextColor(cText);
        if (parent != null) parent.addView(c);
        return c;
    }

    /** A small coloured tag such as "3 new", "Pinned", "Moderator". */
    TextView tag(ViewGroup parent, CharSequence s, int color) {
        TextView t = new TextView(a);
        t.setText(s); t.setTextSize(11); t.setTextColor(color); t.setTypeface(null, Typeface.BOLD);
        t.setPadding(dp(6), dp(1), dp(6), dp(1));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(8)); bg.setStroke(dp(1), color);
        t.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(6));
        lp.gravity = Gravity.CENTER_VERTICAL;
        if (parent != null) parent.addView(t, lp);
        return t;
    }

    /** A dialog body with padding, scrolling when long. */
    LinearLayout dialogBody(ScrollView[] holder) {
        ScrollView sv = new ScrollView(a);
        LinearLayout l = vertical();
        l.setPadding(dp(20), dp(8), dp(20), 0);
        sv.addView(l);
        holder[0] = sv;
        return l;
    }

    // ---------------------------------------------------------------- dialogs and text

    void toast(CharSequence s) { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); }
    void toast(int res) { Toast.makeText(a, res, Toast.LENGTH_LONG).show(); }

    void confirm(CharSequence msg, int yes, Runnable go) {
        new AlertDialog.Builder(a).setMessage(msg)
                .setPositiveButton(yes, (d, w) -> go.run())
                .setNegativeButton(R.string.up_cancel, null).show();
    }

    /** One line of text, then `go` with it (null-safe trimmed). Keeps the dialog open while `ok` says no. */
    void ask(CharSequence title, CharSequence message, int hint, boolean multiLine, int max, String value, int yes,
             java.util.function.Predicate<String> ok, Consumer<String> go) {
        ScrollView[] h = new ScrollView[1];
        LinearLayout body = dialogBody(h);
        if (message != null) muted(body, message);
        EditText e = field(body, hint, multiLine, max, value);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(h[0])
                .setPositiveButton(yes, null).setNegativeButton(R.string.up_cancel, null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String t = e.getText().toString().trim();
            if (ok != null && !ok.test(t)) return;
            d.dismiss();
            go.accept(t);
        }));
        d.show();
    }

    /** A moderator's reason for removing something (3–500 characters), which the author sees. */
    void askReason(Consumer<String> go) {
        ask(a.getString(R.string.gr_remove), a.getString(R.string.gr_remove_hint), R.string.gr_remove_reason, true, 500, null, R.string.gr_remove,
                t -> { boolean ok = t.length() >= 3; if (!ok) toast(R.string.gr_err_reason); return ok; }, go);
    }

    /**
     * The group's rules with an "I agree" box whenever it has rules (groups.md, "Group rules"), then
     * `go(acceptRules)`. Without rules, straight to `go(false)`.
     */
    void withRules(GroupsApi.Group g, int yes, Consumer<Boolean> go) {
        if (!g.hasRules()) { go.accept(false); return; }
        ScrollView[] h = new ScrollView[1];
        LinearLayout body = dialogBody(h);
        userText(body, g.rules, 14);
        CheckBox agree = check(body, a.getString(R.string.gr_rules_agree));
        AlertDialog d = new AlertDialog.Builder(a).setTitle(s(R.string.gr_rules_of, g.name)).setView(h[0])
                .setPositiveButton(yes, (x, w) -> go.accept(true)).setNegativeButton(R.string.up_cancel, null).create();
        d.setOnShowListener(x -> {
            Button b = d.getButton(AlertDialog.BUTTON_POSITIVE);
            b.setEnabled(false);
            agree.setOnCheckedChangeListener((c, on) -> b.setEnabled(on));
        });
        d.show();
    }

    /** "5 minutes ago". */
    CharSequence ago(String iso) {
        long at = WatchActivity.parseTime(iso);
        if (at <= 0) return "";
        return android.text.format.DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS);
    }

    String date(String iso) {
        long at = WatchActivity.parseTime(iso);
        return at <= 0 ? "" : android.text.format.DateUtils.formatDateTime(a, at, android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_SHOW_YEAR);
    }

    String who(GroupsApi.Profile p) { return p == null ? a.getString(R.string.gr_someone) : p.label(); }

    String typeLabel(GroupsApi.Group g) { return a.getString(g.open() ? R.string.gr_type_open : R.string.gr_type_invite); }

    String meta(GroupsApi.Group g) { return typeLabel(g) + " · " + s(R.string.gr_members_n, g.members); }

    String roleLabel(String role) {
        return a.getString("owner".equals(role) ? R.string.gr_role_owner : "moderator".equals(role) ? R.string.gr_role_moderator : R.string.gr_role_member);
    }

    String reasonLabel(String reason) {
        switch (reason) {
            case "copyright": return a.getString(R.string.gr_reason_copyright);
            case "not_consented": return a.getString(R.string.gr_reason_not_consented);
            case "underage": return a.getString(R.string.gr_reason_underage);
            case "nudity": return a.getString(R.string.gr_reason_nudity);
            case "harassment": return a.getString(R.string.gr_reason_harassment);
            case "scam": return a.getString(R.string.gr_reason_scam);
            case "selling": return a.getString(R.string.gr_reason_selling);
            case "spam": return a.getString(R.string.gr_reason_spam);
            default: return a.getString(R.string.gr_reason_other);
        }
    }

    // ---------------------------------------------------------------- listings and trust

    String listingType(String t) {
        switch (t == null ? "" : t) {
            case "giveaway": return a.getString(R.string.li_type_giveaway);
            case "trade": return a.getString(R.string.li_type_trade);
            case "swap": return a.getString(R.string.li_type_swap);
            default: return a.getString(R.string.li_type_wanted);
        }
    }

    String category(String c) {
        switch (c == null ? "" : c) {
            case "sneakers": return a.getString(R.string.li_cat_sneakers);
            case "clothing": return a.getString(R.string.li_cat_clothing);
            case "toys": return a.getString(R.string.li_cat_toys);
            default: return a.getString(R.string.li_cat_other);
        }
    }

    String condition(String c) {
        switch (c == null ? "" : c) {
            case "new": return a.getString(R.string.li_cond_new);
            case "like_new": return a.getString(R.string.li_cond_like_new);
            case "worn": return a.getString(R.string.li_cond_worn);
            default: return a.getString(R.string.li_cond_well_worn);
        }
    }

    String handover(String h) {
        switch (h == null ? "" : h) {
            case "shipping": return a.getString(R.string.li_hand_shipping);
            case "meetup": return a.getString(R.string.li_hand_meetup);
            default: return a.getString(R.string.li_hand_either);
        }
    }

    String listingStatus(String st) {
        switch (st == null ? "" : st) {
            case "reserved": return a.getString(R.string.li_status_reserved);
            case "done": return a.getString(R.string.li_status_done);
            case "withdrawn": return a.getString(R.string.li_status_withdrawn);
            case "any": return a.getString(R.string.li_status_any);
            default: return a.getString(R.string.li_status_open);
        }
    }

    int statusColor(String st) { return "open".equals(st) ? cAccent : "reserved".equals(st) ? cText : cMuted; }

    /** A country's name in the player's language, from its ISO code. */
    String country(String code) {
        if (code == null || code.isEmpty()) return "";
        String n = new java.util.Locale("", code).getDisplayCountry(a.getResources().getConfiguration().getLocales().get(0));
        return n == null || n.isEmpty() ? code : n;
    }

    /** All ISO countries, sorted by their name in the player's language: {codes, names}. */
    String[][] countries() {
        String[] codes = java.util.Locale.getISOCountries();
        java.util.List<String[]> l = new java.util.ArrayList<>();
        for (String c : codes) l.add(new String[]{c, country(c)});
        java.text.Collator col = java.text.Collator.getInstance(a.getResources().getConfiguration().getLocales().get(0));
        l.sort((x, y) -> col.compare(x[1], y[1]));
        String[][] out = new String[2][l.size()];
        for (int i = 0; i < l.size(); i++) { out[0][i] = l.get(i)[0]; out[1][i] = l.get(i)[1]; }
        return out;
    }

    String location(GroupsApi.Listing l) {
        String c = country(l.country), city = l.city == null ? "" : l.city;
        if (city.isEmpty()) return c;
        return c.isEmpty() ? city : city + ", " + c;
    }

    /** "Member since March 2026 · Handovers: 2 · Groups: 3" (no ratings). */
    String trustLine(GroupsApi.Trust t) {
        if (t == null) return "";
        long at = WatchActivity.parseTime(t.memberSince);
        String since = at <= 0 ? "" : android.text.format.DateUtils.formatDateTime(a, at,
                android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_NO_MONTH_DAY | android.text.format.DateUtils.FORMAT_SHOW_YEAR);
        return s(R.string.li_trust, since, t.handovers, t.groups);
    }

    /** The trust facts and, when they apply, the warning and new-account badges. */
    void trust(ViewGroup parent, GroupsApi.Trust t) {
        if (t == null) return;
        TextView line = muted(parent, trustLine(t));
        line.setTextSize(12);
        if (t.newAccount || t.warning) {
            LinearLayout tags = new LinearLayout(a);
            tags.setGravity(Gravity.CENTER_VERTICAL);
            tags.setPadding(0, dp(3), 0, dp(2));
            if (t.newAccount) ((LinearLayout.LayoutParams) tag(tags, a.getString(R.string.li_new_account), cAccent).getLayoutParams()).setMarginStart(0);
            if (t.warning) {
                TextView w = tag(tags, a.getString(R.string.li_warning_tag), cDanger);
                if (!t.newAccount) ((LinearLayout.LayoutParams) w.getLayoutParams()).setMarginStart(0);
            }
            parent.addView(tags);
            if (t.warning) text(parent, a.getString(R.string.li_warning), 12, cDanger);
        }
    }

    /** "Never send money or ID documents…", shown above every "Message" button. */
    TextView scamWarning(ViewGroup parent) {
        TextView t = text(parent, a.getString(R.string.li_scam_warning), 13, cText);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(8)); bg.setStroke(dp(1), cDanger);
        t.setBackground(bg);
        ((LinearLayout.LayoutParams) t.getLayoutParams()).topMargin = dp(8);
        return t;
    }

    /**
     * A row of choices that scrolls sideways, the chosen one filled; `go` gets the value. values[i]
     * null means "any".
     */
    void chips(ViewGroup parent, String[] values, String[] labels, String chosen, Consumer<String> go) {
        LinearLayout row = buttons(parent);
        Button[] seg = new Button[values.length];
        int on = 0;
        for (int i = 0; i < values.length; i++) {
            final String v = values[i];
            seg[i] = button(row, labels[i], false, x -> go.accept(v));
            if (android.text.TextUtils.equals(v, chosen)) on = i;
        }
        choose(seg, on);
    }

    /** "Name · @handle" pickers for the Mark done dialog and the like. */
    void pick(CharSequence title, String[] labels, java.util.function.IntConsumer go) {
        new AlertDialog.Builder(a).setTitle(title).setItems(labels, (d, w) -> go.accept(w))
                .setNegativeButton(R.string.up_cancel, null).show();
    }

    // ---------------------------------------------------------------- errors

    /** The server's error code in the player's language (src/lib/tempo/errors.ts). */
    String error(Account.ApiError e) {
        String field = e.detail("field");
        switch (e.code) {
            case "READ_ONLY": return a.getString(R.string.gr_err_read_only);
            case "RULES_REQUIRED": return a.getString(R.string.gr_err_rules);
            case "GROUPS_CLOSED": return a.getString(R.string.gr_err_closed);
            case "NOT_FOUND": return a.getString("handle".equals(field) ? R.string.gr_err_no_handle : R.string.gr_err_not_found);
            case "FORBIDDEN": return a.getString("owner".equals(e.detail("reason")) ? R.string.gr_err_owner_leave : R.string.gr_err_forbidden);
            case "ALREADY_REPORTED": return a.getString(R.string.gr_err_already_reported);
            case "OWN_VIDEO": return a.getString(R.string.gr_err_own);
            case "APPEAL_USED": return a.getString(R.string.gr_err_appeal_used);
            case "CONFLICT": return a.getString(R.string.gr_err_conflict);
            case "LIMIT": return limit(e.detail("limit"));
            case "MESSAGES_CLOSED": return a.getString(R.string.msg_err_closed);
            case "BLOCKED": return a.getString(R.string.msg_err_blocked);
            case "REQUEST_PENDING": return a.getString(R.string.msg_err_pending);
            case "REQUEST_DECLINED": return a.getString(R.string.msg_err_declined);
            case "REQUESTS_OFF": return a.getString(R.string.msg_err_requests_off);
            case "CONSENT_REQUIRED": return a.getString(R.string.cm_err_consent);
            case "MEDIA_NOT_READY": return a.getString(R.string.cm_err_not_ready);
            case "MEDIA_CLOSED": return a.getString(R.string.cm_err_closed);
            case "UPLOADS_BLOCKED": return a.getString(R.string.cm_err_blocked);
            case "COMMENTS_OFF": return a.getString(R.string.so_comments_off);
            case "RESTRICTED": return a.getString(R.string.gr_err_read_only);
            case "MOMENTS_CLOSED": return a.getString(R.string.so_err_moments_closed);
            case "NEARBY_CLOSED": return a.getString(R.string.so_err_nearby_closed);
            case "SHARING_OFF": return a.getString(R.string.so_err_sharing_off);
            case "HANDLE_REQUIRED": return a.getString(R.string.so_handle_needed);
            case "INVALID":
                if (e.detail("problem") != null) return mediaProblem(e.detail("problem"));
                if (field == null) return a.getString(R.string.acct_err_invalid);
                switch (field) {
                    case "name": return a.getString(R.string.gr_err_name);
                    case "description": return a.getString(R.string.gr_err_description);
                    case "rules": return a.getString(R.string.gr_err_rules_long);
                    case "body": return a.getString(R.string.gr_err_body);
                    case "reason": return a.getString(R.string.gr_err_reason);
                    case "note": return a.getString(R.string.gr_report_note_needed);
                    case "goodFaith": return a.getString(R.string.gr_report_copyright_needed);
                    case "type": case "category": case "condition": case "handover": case "status": return a.getString(R.string.li_err_choice);
                    case "title": return a.getString(R.string.li_err_title);
                    case "size": return a.getString(R.string.li_err_size);
                    case "country": return a.getString(R.string.li_err_country);
                    case "city": return a.getString(R.string.li_err_city);
                    case "lookingFor": return a.getString(R.string.li_err_looking_for);
                    case "otherUserId": return a.getString(R.string.li_err_other);
                    case "listingPostId": return a.getString(R.string.gr_err_not_found);
                    case "mediaIds": return a.getString(R.string.cm_err_failed);
                    default: return a.getString(R.string.acct_err_invalid);
                }
            default: return AccountActivity.errorText(a, e);
        }
    }

    /** An error from a follow call (docs/follows.md): BLOCKED means "unblock first" here; LIMIT following / rate. */
    String followError(Account.ApiError e) {
        int r = Follows.errorRes(e.code, e.detail("limit"));
        return r != 0 ? a.getString(r) : error(e);
    }

    /** The server's attach problems (src/lib/groups/media-rules.ts, AttachProblem). */
    String mediaProblem(String problem) {
        switch (problem) {
            case "too_many_images": case "too_many_videos": case "mixed": case "cover_image_only": return a.getString(R.string.cm_err_count);
            case "already_used": return a.getString(R.string.cm_err_used);
            case "wrong_consent": return a.getString(R.string.cm_err_consent);
            default: return a.getString(R.string.cm_err_failed);
        }
    }

    private String limit(String which) {
        if (which == null) return a.getString(R.string.gr_err_limit);
        switch (which) {
            case "images_per_day": case "videos_per_day": return a.getString(R.string.cm_err_limit);
            case "size": case "duration": return a.getString(R.string.cm_err_big);
            case "groups_owned": return a.getString(R.string.gr_err_limit_groups);
            case "posts_per_day": return a.getString(R.string.gr_err_limit_posts);
            case "comments_per_day": return a.getString(R.string.gr_err_limit_comments);
            case "requests_per_day": return a.getString(R.string.gr_err_limit_requests);
            case "invites_per_day": return a.getString(R.string.gr_err_limit_invites);
            case "ask_again": return a.getString(R.string.gr_err_limit_ask_again);
            case "pinned": return a.getString(R.string.gr_err_limit_pinned);
            case "messages_per_day": return a.getString(R.string.msg_err_limit_messages);
            case "conversations_per_day": return a.getString(R.string.msg_err_limit_conversations);
            case "following": return a.getString(R.string.fo_err_limit);
            default: return a.getString(R.string.gr_err_limit);
        }
    }
}
