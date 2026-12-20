package com.sneakersdance.dgtempo;

import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.function.Consumer;

/**
 * New listing in a group, or editing one's own (docs/groups/listings.md, "Fields"): type, category,
 * title, size, condition, country and city, handover, what they look for (trade and swap), and the
 * description. No price: selling for money isn't allowed. A new listing takes up to 10 pictures or
 * one video (phase 3); the people statement defaults to "There are no people in it" (item photos).
 */
final class GroupsListingForm extends GroupsScreen {
    private final GroupsApi.Group g;
    private final GroupsApi.Post editing;
    private final GroupsApi.ListingInput in = new GroupsApi.ListingInput();
    private LinearLayout lookingRow;
    private GroupsMediaPicker media;

    GroupsListingForm(GroupsTab t, GroupsApi.Group g, GroupsApi.Post editing) {
        super(t);
        this.g = g; this.editing = editing;
        if (editing != null && editing.listing != null) {
            GroupsApi.Listing l = editing.listing;
            in.type = l.type; in.category = l.category; in.title = l.title; in.size = l.size; in.condition = l.condition;
            in.country = l.country; in.city = l.city; in.handover = l.handover; in.lookingFor = l.lookingFor; in.body = editing.body;
        } else {
            in.type = "giveaway"; in.category = "sneakers"; in.handover = "either";
        }
    }

    @Override CharSequence title() { return a.getString(editing == null ? R.string.li_new : R.string.li_edit); }

    @Override void load() {
        if (g != null) ui.muted(body, g.name);

        ui.section(body, a.getString(R.string.li_f_type));
        String[] typeNames = new String[GroupsApi.LISTING_TYPES.length];
        for (int i = 0; i < typeNames.length; i++) typeNames[i] = ui.listingType(GroupsApi.LISTING_TYPES[i]);
        choice(body, GroupsApi.LISTING_TYPES, typeNames, in.type, v -> {
            in.type = v;
            lookingRow.setVisibility(GroupsApi.ListingInput.tradeLike(v) ? View.VISIBLE : View.GONE);
        });
        ui.muted(body, a.getString(R.string.li_type_help));

        ui.section(body, a.getString(R.string.li_f_category));
        String[] catNames = new String[GroupsApi.LISTING_CATEGORIES.length];
        for (int i = 0; i < catNames.length; i++) catNames[i] = ui.category(GroupsApi.LISTING_CATEGORIES[i]);
        choice(body, GroupsApi.LISTING_CATEGORIES, catNames, in.category, v -> in.category = v);

        ui.section(body, a.getString(R.string.li_f_title));
        EditText title = ui.field(body, R.string.li_f_title_hint, false, GroupsApi.TITLE_MAX, in.title);

        ui.section(body, a.getString(R.string.li_f_size));
        EditText size = ui.field(body, R.string.li_f_size_hint, false, GroupsApi.SIZE_MAX, in.size);

        ui.section(body, a.getString(R.string.li_f_condition));
        String[] conds = new String[GroupsApi.LISTING_CONDITIONS.length + 1];
        String[] condNames = new String[conds.length];
        condNames[0] = a.getString(R.string.li_not_said);
        for (int i = 0; i < GroupsApi.LISTING_CONDITIONS.length; i++) {
            conds[i + 1] = GroupsApi.LISTING_CONDITIONS[i];
            condNames[i + 1] = ui.condition(GroupsApi.LISTING_CONDITIONS[i]);
        }
        choice(body, conds, condNames, in.condition, v -> in.condition = v);

        ui.section(body, a.getString(R.string.li_f_location));
        LinearLayout crow = ui.buttons(body);
        Button country = ui.button(crow, countryLabel(), false, null);
        country.setOnClickListener(v -> {
            String[][] c = ui.countries();
            String[] names = new String[c[1].length + 1];
            names[0] = a.getString(R.string.li_not_said);
            System.arraycopy(c[1], 0, names, 1, c[1].length);
            ui.pick(a.getString(R.string.li_country), names, w -> { in.country = w == 0 ? null : c[0][w - 1]; country.setText(countryLabel()); });
        });
        EditText city = ui.field(body, R.string.li_f_city_hint, false, GroupsApi.CITY_MAX, in.city);

        ui.section(body, a.getString(R.string.li_f_handover));
        String[] handNames = new String[GroupsApi.LISTING_HANDOVERS.length];
        for (int i = 0; i < handNames.length; i++) handNames[i] = ui.handover(GroupsApi.LISTING_HANDOVERS[i]);
        choice(body, GroupsApi.LISTING_HANDOVERS, handNames, in.handover, v -> in.handover = v);

        lookingRow = ui.vertical();
        ui.section(lookingRow, a.getString(R.string.li_f_looking_for));
        EditText looking = ui.field(lookingRow, R.string.li_f_looking_for_hint, true, GroupsApi.LOOKING_FOR_MAX, in.lookingFor);
        lookingRow.setVisibility(GroupsApi.ListingInput.tradeLike(in.type) ? View.VISIBLE : View.GONE);
        body.addView(lookingRow);

        ui.section(body, a.getString(R.string.li_f_description));
        EditText desc = ui.field(body, R.string.li_f_description_hint, true, GroupsApi.LISTING_BODY_MAX, in.body);
        desc.setMinLines(5);

        // Editing: pictures can be added while the listing has room (up to 10 pictures or one video in all).
        if (GroupsTab.mediaOn && g != null && (editing == null || GroupsApi.roomForMedia(editing))) {
            ui.section(body, a.getString(R.string.cm_pictures));
            if (media == null) {
                media = new GroupsMediaPicker(this, "post", "none", null, g.name);
                if (editing != null) media.alreadyOnPost(editing.media);
            }
            body.addView(media.view());
        }

        ui.section(body, a.getString(R.string.li_rules_title));
        ui.text(body, a.getString(R.string.li_rules_allowed), 13, ui.cText);
        ui.text(body, a.getString(R.string.li_rules_not_allowed), 13, ui.cText);
        ui.scamWarning(body);

        ui.wide(body, editing == null ? R.string.gr_publish : R.string.acct_save, true, v -> {
            in.title = title.getText().toString().trim();
            in.size = size.getText().toString().trim();
            in.city = city.getText().toString().trim();
            in.lookingFor = looking.getText().toString().trim();
            in.body = desc.getText().toString().trim();
            String bad = in.problem();
            if (bad != null) { ui.toast(problemText(bad)); return; }
            if (media != null && !media.isEmpty() && media.blocker() != 0) { ui.toast(media.blocker()); return; }
            java.util.List<String> ids = media == null ? null : media.mediaIds();
            v.setEnabled(false);
            run(GroupsMediaPicker.retrying(() -> {
                if (editing == null) return api.newListing(g.slug, in, ids);
                GroupsApi.Post p = api.editListing(editing.id, in);
                return ids == null || ids.isEmpty() ? p : api.addPostMedia(editing.id, ids);
            }), p -> {
                if (media != null) media.sent();
                tab.markStale();
                if (editing == null && p != null && p.id != null) tab.replace(new GroupsPost(tab, p.id));
                else tab.pop();
            }, e -> { v.setEnabled(true); ui.toast(ui.error(e)); });
        });
    }

    @Override void onClosed() { if (media != null) media.release(); }

    private String countryLabel() { return in.country == null ? a.getString(R.string.li_country_pick) : ui.country(in.country); }

    private String problemText(String field) {
        switch (field) {
            case "title": return a.getString(R.string.li_err_title);
            case "size": return a.getString(R.string.li_err_size);
            case "country": return a.getString(R.string.li_err_country);
            case "city": return a.getString(R.string.li_err_city);
            case "lookingFor": return a.getString(R.string.li_err_looking_for);
            case "body": return a.getString(R.string.gr_err_body);
            default: return a.getString(R.string.li_err_choice);
        }
    }

    /** One choice out of a few, as a row of buttons; the chosen one filled. */
    private void choice(LinearLayout parent, String[] values, String[] labels, String chosen, Consumer<String> go) {
        LinearLayout row = ui.buttons(parent);
        Button[] seg = new Button[values.length];
        int on = 0;
        for (int i = 0; i < values.length; i++) {
            final int at = i;
            seg[i] = ui.button(row, labels[i], false, null);
            seg[i].setOnClickListener(v -> { ui.choose(seg, at); go.accept(values[at]); });
            if (android.text.TextUtils.equals(values[i], chosen)) on = i;
        }
        ui.choose(seg, on);
    }
}
