package com.sneakersdance.dgtempo;

import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * A new moment, or editing one's own (website docs/social/moments.md): text up to 2,000 characters;
 * up to 9 pictures or 1 video through the group-post picker (its statements first); Everyone or
 * Followers; 📍 Add location (one fix → the server's area name, which the member can change or
 * remove); and the comments switch. Editing changes the text, audience, place and switch, not the
 * media.
 */
final class MomentCompose extends GroupsScreen {
    private final SocialApi.Moment editing;
    private GroupsMediaPicker media;
    private String audience = SocialApi.EVERYONE;
    /** The tag: a new fix (lat/lng set), the moment's existing one (editing, no position), or none. */
    private double lat = Double.NaN, lng = Double.NaN;
    private boolean hadPlace, placeRemoved;
    private EditText placeName;
    private LinearLayout placeBox;
    private Button addPlace;

    MomentCompose(GroupsTab t, SocialApi.Moment editing) {
        super(t);
        this.editing = editing;
        if (editing != null) { audience = editing.audience; hadPlace = editing.placeName != null; }
    }

    @Override CharSequence title() { return a.getString(editing == null ? R.string.so_new_moment : R.string.so_edit_moment); }

    @Override void load() {
        EditText text = ui.field(body, R.string.so_moment_hint, true, SocialApi.BODY_MAX, editing == null ? null : editing.body);
        text.setMinLines(5);
        text.requestFocus();
        if (editing == null && GroupsTab.mediaOn) {
            if (media == null) {
                media = new GroupsMediaPicker(this, "post", null, null, a.getString(R.string.so_moments));
                media.maxImages = SocialApi.MAX_IMAGES;
            }
            body.addView(media.view());
        }

        ui.section(body, a.getString(R.string.so_audience));
        LinearLayout seg = new LinearLayout(a);
        Button[] b = new Button[2];
        String[] values = {SocialApi.EVERYONE, SocialApi.FOLLOWERS};
        int[] labels = {R.string.so_audience_everyone, R.string.so_audience_followers};
        for (int i = 0; i < 2; i++) {
            final int at = i;
            b[i] = new Button(a, null, 0, R.style.BtnGhost);
            b[i].setAllCaps(false);
            b[i].setText(labels[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(44), 1);
            if (i > 0) lp.setMarginStart(ui.dp(6));
            seg.addView(b[i], lp);
            b[i].setOnClickListener(v -> { audience = values[at]; ui.choose(b, at); });
        }
        ui.choose(b, SocialApi.FOLLOWERS.equals(audience) ? 1 : 0);
        body.addView(seg);

        ui.section(body, a.getString(R.string.so_location_hint));
        placeBox = ui.vertical();
        body.addView(placeBox);
        addPlace = ui.wide(body, R.string.so_add_location, false, v -> findPlace());
        if (hadPlace) showPlace(editing.placeName, false);

        CheckBox comments = ui.check(body, a.getString(R.string.so_comments_switch));
        comments.setChecked(editing == null || editing.commentsEnabled);

        ui.wide(body, editing == null ? R.string.gr_publish : R.string.acct_save, true, v -> publish((Button) v, text, comments.isChecked()));
    }

    // ---------------------------------------------------------------- place

    /** One fix, then the server's name for it; the member may change it. */
    private void findPlace() {
        addPlace.setEnabled(false);
        addPlace.setText(R.string.so_location_finding);
        LocationFix.request(a, perm -> {
            if (!alive) return;
            if (perm == LocationPing.Permission.NONE) { placeFailed(R.string.so_location_denied); return; }
            LocationFix.once(a, loc -> {
                if (!alive) return;
                if (loc == null) { placeFailed(R.string.so_location_failed); return; }
                double la = loc.getLatitude(), ln = loc.getLongitude();
                SocialApi api = social();
                run(() -> { String n = api.placeName(la, ln); return n == null ? "" : n; }, name -> {
                    lat = la; lng = ln;
                    placeRemoved = false;
                    showPlace(name, true);
                    if (name.isEmpty()) ui.toast(R.string.so_location_no_name);
                }, e -> placeFailed(0));
            });
        });
    }

    private void placeFailed(int res) {
        addPlace.setEnabled(true);
        addPlace.setText(R.string.so_add_location);
        if (res != 0) ui.toast(res);
    }

    /** "📍 [name] ✕". A new fix's name can be edited; an existing tag only removed (its position stays on the server). */
    private void showPlace(String name, boolean editable) {
        placeBox.removeAllViews();
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView pin = ui.text(null, "📍", 18, ui.cAccent);
        line.addView(pin, new LinearLayout.LayoutParams(-2, -2));
        if (editable) {
            placeName = ui.field(null, R.string.so_location_hint, false, SocialApi.PLACE_MAX, name);
            line.addView(placeName, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            placeName = null;
            TextView t = ui.text(null, name, 15, ui.cText);
            t.setPaddingRelative(ui.dp(8), 0, 0, 0);
            line.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        ImageButton x = new ImageButton(a);
        x.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        x.setBackgroundResource(android.R.drawable.list_selector_background);
        x.setContentDescription(a.getString(R.string.so_location_remove));
        x.setOnClickListener(v -> {
            placeBox.removeAllViews();
            placeName = null;
            lat = Double.NaN; lng = Double.NaN;
            if (hadPlace) placeRemoved = true;
            addPlace.setVisibility(View.VISIBLE);
            placeFailed(0);
        });
        line.addView(x, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        placeBox.addView(line);
        addPlace.setVisibility(View.GONE);
    }

    private boolean newPlace() { return !Double.isNaN(lat) && placeName != null && !placeName.getText().toString().trim().isEmpty(); }

    // ---------------------------------------------------------------- publish

    private void publish(Button btn, EditText text, boolean commentsOn) {
        String t = text.getText().toString().trim();
        int images = 0, videos = 0;
        if (media != null) for (GroupsMediaPicker.Item it : media.items) { if (it.video) videos++; else images++; }
        if (editing != null) for (GroupsApi.Media m : editing.media) { if (m.video()) videos++; else images++; }
        String problem = SocialApi.momentProblem(t, images, videos);
        if (problem != null) {
            ui.toast("empty".equals(problem) || "body".equals(problem) ? a.getString(R.string.so_err_moment_body) : ui.mediaProblem(problem));
            return;
        }
        if (media != null && !media.isEmpty() && media.blocker() != 0) { ui.toast(media.blocker()); return; }
        SocialApi api = social();
        if (editing == null) {
            SocialApi.MomentInput in = new SocialApi.MomentInput();
            in.body = t; in.audience = audience; in.commentsEnabled = commentsOn;
            List<String> ids = media == null ? null : media.mediaIds();
            in.mediaIds = ids;
            in.consentId = media == null ? null : media.consentId();
            if (newPlace()) { in.placeName = placeName.getText().toString().trim(); in.lat = lat; in.lng = lng; }
            submit(btn, GroupsMediaPicker.retrying(() -> api.newMoment(in)), m -> {
                if (media != null) media.sent();
                tab.markStale();
                tab.pop();
            }, e -> ui.toast(SocialUi.error(ui, e)));
        } else {
            Object place = null;
            try {
                if (newPlace()) place = SocialApi.place(placeName.getText().toString(), lat, lng);
                else if (placeRemoved) place = JSONObject.NULL;
            } catch (JSONException ignored) {}
            final Object pl = place;
            submit(btn, () -> api.editMoment(editing.id, t, audience, commentsOn, pl), m -> { tab.markStale(); tab.pop(); },
                    e -> ui.toast(SocialUi.error(ui, e)));
        }
    }

    @Override void onClosed() { if (media != null) media.release(); }
}
