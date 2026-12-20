package com.sneakersdance.dgtempo;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Listings (docs/groups/listings.md): "All listings" across every group the member can read, and the
 * pieces a group's Listings tab and a listing post share: the filter chips, the listing card, the
 * listing's details with trust facts, and the author's status controls.
 */
final class GroupsListings extends GroupsScreen {
    private final GroupsApi.ListingFilter filter = new GroupsApi.ListingFilter();

    GroupsListings(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.li_all); }

    @Override void load() {
        LinearLayout list = ui.vertical();
        filters(this, body, filter, this::reload);
        body.addView(list);
        list(this, list, null, filter);
    }

    // ---------------------------------------------------------------- lists

    /** The listings of a group (slug) or of all groups (null), with paging. */
    static void list(GroupsScreen s, LinearLayout into, String slug, GroupsApi.ListingFilter f) {
        s.pages(into, c -> s.api.listings(slug, f, c), (l, p) -> card(s, l, p, slug == null), null, R.string.li_none);
    }

    /** Type, category, status, handover as rows of chips; country, city and size as buttons; `changed` reloads. */
    static void filters(GroupsScreen s, LinearLayout parent, GroupsApi.ListingFilter f, Runnable changed) {
        GroupsUi ui = s.ui;
        String all = s.a.getString(R.string.gr_filter_all);

        String[] types = with(null, GroupsApi.LISTING_TYPES);
        String[] typeNames = new String[types.length];
        typeNames[0] = all;
        for (int i = 1; i < types.length; i++) typeNames[i] = ui.listingType(types[i]);
        ui.chips(parent, types, typeNames, f.type, v -> { f.type = v; changed.run(); });

        String[] cats = with(null, GroupsApi.LISTING_CATEGORIES);
        String[] catNames = new String[cats.length];
        catNames[0] = all;
        for (int i = 1; i < cats.length; i++) catNames[i] = ui.category(cats[i]);
        ui.chips(parent, cats, catNames, f.category, v -> { f.category = v; changed.run(); });

        // Status: open by default (the server's), or any.
        String[] sts = {null, "reserved", "done", "withdrawn", "any"};
        String[] stNames = {ui.listingStatus("open"), ui.listingStatus("reserved"), ui.listingStatus("done"), ui.listingStatus("withdrawn"), ui.listingStatus("any")};
        ui.chips(parent, sts, stNames, f.status, v -> { f.status = v; changed.run(); });

        LinearLayout row = ui.buttons(parent);
        String label = f.country == null ? s.a.getString(R.string.li_country_any) : ui.s(R.string.li_country_is, ui.country(f.country));
        Button country = ui.button(row, label, f.country != null, v -> {
            String[][] c = ui.countries();
            String[] names = with(s.a.getString(R.string.li_country_anywhere), c[1]);
            ui.pick(s.a.getString(R.string.li_country), names, w -> { f.country = w == 0 ? null : c[0][w - 1]; changed.run(); });
        });
        if (f.country != null) country.setTextColor(ui.cBg);
        textFilter(s, row, R.string.li_filter_city, R.string.li_city_any, R.string.li_city_is, GroupsApi.CITY_MAX, f.city, v -> { f.city = v; changed.run(); });
        textFilter(s, row, R.string.li_f_size, R.string.li_size_any, R.string.li_size_is, GroupsApi.SIZE_MAX, f.size, v -> { f.size = v; changed.run(); });

        String[] hands = with(null, GroupsApi.LISTING_HANDOVERS);
        String[] handNames = new String[hands.length];
        handNames[0] = s.a.getString(R.string.li_hand_any);
        for (int i = 1; i < hands.length; i++) handNames[i] = ui.handover(hands[i]);
        ui.chips(parent, hands, handNames, f.handover, v -> { f.handover = v; changed.run(); });
    }

    /** A free-text filter (city, size) as a button: "City: any" or "City: Berlin"; empty clears it. */
    private static void textFilter(GroupsScreen s, LinearLayout row, int title, int any, int is, int max, String value,
                                   java.util.function.Consumer<String> go) {
        GroupsUi ui = s.ui;
        boolean on = value != null && !value.isEmpty();
        Button b = ui.button(row, on ? ui.s(is, value) : s.a.getString(any), on, v -> ui.ask(s.a.getString(title), s.a.getString(R.string.li_filter_clear_hint),
                title, false, max, value, R.string.li_filter_apply, null, t -> go.accept(t.isEmpty() ? null : t)));
        if (on) b.setTextColor(ui.cBg);
    }

    private static String[] with(String first, String[] rest) {
        String[] out = new String[rest.length + 1];
        out[0] = first;
        System.arraycopy(rest, 0, out, 1, rest.length);
        return out;
    }

    // ---------------------------------------------------------------- the card

    /** A listing in a list: type / category / status, title, the facts, the author and their trust facts. */
    static void card(GroupsScreen s, LinearLayout list, GroupsApi.Post p, boolean showGroup) {
        if (!p.isListing()) { GroupsGroup.postCard(s, list, p, showGroup); return; }
        GroupsUi ui = s.ui;
        GroupsApi.Listing l = p.listing;
        LinearLayout c = ui.tapCard(list, v -> s.open(new GroupsPost(s.tab, p.id)));
        badges(ui, c, l, p);
        GroupsMedia.cardPicture(ui, c, p.media);
        TextView t = ui.text(c, l.title, 16, ui.cText);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, ui.dp(4), 0, ui.dp(2));
        String facts = facts(ui, l);
        if (!facts.isEmpty()) ui.text(c, facts, 13, ui.cText);
        String who = ui.who(p.author) + " · " + ui.ago(p.createdAt);
        TextView w = ui.muted(c, showGroup && p.groupName != null ? p.groupName + " · " + who : who);
        w.setSingleLine(true); w.setEllipsize(TextUtils.TruncateAt.END);
        ui.trust(c, p.authorTrust);
        if (l.awaitingMyConfirmation) ui.text(c, s.a.getString(R.string.li_confirm_tag), 13, ui.cAccent);
        if (l.closed()) c.setAlpha(0.55f);
    }

    /** Type, category and status tags in one line. */
    static void badges(GroupsUi ui, LinearLayout parent, GroupsApi.Listing l, GroupsApi.Post p) {
        LinearLayout line = new LinearLayout(ui.a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView first = ui.tag(line, ui.listingType(l.type), ui.cAccent);
        ((LinearLayout.LayoutParams) first.getLayoutParams()).setMarginStart(0);
        ui.tag(line, ui.category(l.category), ui.cMuted);
        if (!l.open()) ui.tag(line, ui.listingStatus(l.status), ui.statusColor(l.status));
        if (p != null && p.pinned) ui.tag(line, ui.a.getString(R.string.gr_pinned), ui.cAccent);
        if (p != null && !p.visible()) ui.tag(line, ui.a.getString(R.string.gr_removed_tag), ui.cDanger);
        parent.addView(line);
    }

    /** "EU 43 · Like new · Berlin, Germany · Shipping or meet-up". */
    static String facts(GroupsUi ui, GroupsApi.Listing l) {
        List<String> f = new ArrayList<>();
        if (l.size != null && !l.size.isEmpty()) f.add(ui.s(R.string.li_size_is, l.size));
        if (l.condition != null) f.add(ui.condition(l.condition));
        String loc = ui.location(l);
        if (!loc.isEmpty()) f.add(loc);
        f.add(ui.handover(l.handover));
        return TextUtils.join(" · ", f);
    }

    // ---------------------------------------------------------------- on the post screen

    /**
     * The listing part of a post: badges, title, facts, looking for, who it went to, the confirm
     * banner for the other member, and the trust facts of the author.
     */
    static void detail(GroupsScreen s, LinearLayout c, GroupsApi.Post p, Runnable changed) {
        GroupsUi ui = s.ui;
        GroupsApi.Listing l = p.listing;
        badges(ui, c, l, p);
        TextView t = ui.heading(c, l.title);
        t.setPadding(0, ui.dp(6), 0, ui.dp(2));
        String facts = facts(ui, l);
        if (!facts.isEmpty()) ui.text(c, facts, 14, ui.cText);
        if (l.lookingFor != null && !l.lookingFor.isEmpty()) ui.userText(c, ui.s(R.string.li_looking_for_is, l.lookingFor), 14);
        if (l.other != null) {
            int res = l.done() ? (l.otherConfirmed ? R.string.li_done_with_confirmed : l.otherDeclined ? R.string.li_done_with_declined : R.string.li_done_with)
                    : R.string.li_reserved_for;
            ui.text(c, ui.s(res, ui.who(l.other)), 13, ui.cMuted);
        }
        if (l.closed()) ui.muted(c, s.a.getString(l.done() ? R.string.li_closed_done : R.string.li_closed_withdrawn));

        if (l.awaitingMyConfirmation) {
            LinearLayout b = ui.card(c);
            ((LinearLayout.LayoutParams) b.getLayoutParams()).topMargin = ui.dp(8);
            ui.text(b, ui.s(R.string.li_confirm_q, ui.who(p.author)), 14, ui.cText);
            LinearLayout row = ui.buttons(b);
            ui.button(row, R.string.li_confirm_yes, true, v -> s.act(() -> s.api.confirmHandover(p.id, true), changed));
            ui.button(row, R.string.li_confirm_no, false, v -> s.act(() -> s.api.confirmHandover(p.id, false), changed));
        }
    }

    /** The author's status buttons: Reserve, Reopen, Mark done (with the contacts picker), Withdraw. */
    static void authorControls(GroupsScreen s, LinearLayout row, GroupsApi.Post p, Runnable changed) {
        GroupsUi ui = s.ui;
        GroupsApi.Listing l = p.listing;
        if (!p.mine || !p.visible() || l.done()) return;
        if (l.canReserve()) ui.button(row, R.string.li_reserve, false, v -> withContacts(s, p, true, other ->
                s.act(() -> s.api.setListingStatus(p.id, "reserved", other == null ? null : other.id), changed)));
        if (l.canReopen()) ui.button(row, R.string.li_reopen, false, v -> s.act(() -> s.api.setListingStatus(p.id, "open", null), changed));
        if (l.canMarkDone()) ui.button(row, R.string.li_mark_done, true, v -> withContacts(s, p, false, other ->
                ui.confirm(ui.s(R.string.li_mark_done_q, ui.who(other)), R.string.li_mark_done,
                        () -> s.act(() -> s.api.setListingStatus(p.id, "done", other.id), changed))));
        if (l.canWithdraw()) ui.button(row, R.string.li_withdraw, false, v -> ui.confirm(s.a.getString(R.string.li_withdraw_q), R.string.li_withdraw,
                () -> s.act(() -> s.api.setListingStatus(p.id, "withdrawn", null), changed)));
    }

    /**
     * Picks one of the people the author messaged about the listing. Reserving may name nobody
     * (`optional`: a first "Don't name anyone" row gives null); marking done must name someone.
     */
    private static void withContacts(GroupsScreen s, GroupsApi.Post p, boolean optional, java.util.function.Consumer<GroupsApi.Profile> go) {
        s.run(() -> s.api.listingContacts(p.id), people -> {
            if (people.isEmpty()) {
                if (optional) go.accept(null);
                else s.ui.toast(R.string.li_done_nobody);
                return;
            }
            List<String> names = new ArrayList<>();
            if (optional) names.add(s.a.getString(R.string.li_reserve_nobody));
            for (GroupsApi.Profile pr : people) names.add(s.ui.who(pr));
            s.ui.pick(s.a.getString(optional ? R.string.li_reserve_for : R.string.li_done_who), names.toArray(new String[0]), w -> {
                if (optional && w == 0) go.accept(null);
                else go.accept(people.get(optional ? w - 1 : w));
            });
        });
    }

    /** The scam warning and "Message" (starts or continues a conversation with the listing attached). */
    static void messageButton(GroupsScreen s, LinearLayout parent, GroupsApi.Post p) {
        if (p.mine || p.author == null || !p.visible() || p.listing.closed()) return;
        s.ui.scamWarning(parent);
        if (!GroupsTab.messagesOn) return;
        Button b = s.ui.wide(parent, R.string.li_message, true, v -> MessagesConversation.compose(s, null, p.author, p));
        b.setVisibility(View.VISIBLE);
    }
}
