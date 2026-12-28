package com.sneakersdance.dgtempo;

import android.app.DatePickerDialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Me → Edit (website docs/social/discover.md, "My profile"): up to 6 swipe photos (pick → 9:16 crop →
 * the statements → upload; long-press removes one, the arrows reorder), name and bio, birthday (18+;
 * only age and 星座 are shown), height and weight (cm / kg, or ft-in / lb), MBTI, interests (≤ 10) and
 * professions (≤ 3) as tags with suggestions from what others use, home city, and the "Hide last
 * active" and "Hide me from Discover" switches. GET / PATCH /api/v1/me/profile; the handle, email
 * and password stay on the Account screen.
 */
final class ProfileEdit extends GroupsScreen {
    private ProfileApi.Mine mine;
    private ProfileApi papi;
    private final List<String> interests = new ArrayList<>(), professions = new ArrayList<>();
    private String birthday, mbti;
    private Integer heightCm, weightKg;
    private boolean imperial;
    private LinearLayout grid, units;
    private EditText cm, ft, in, kg, lb;
    private GroupsMediaPicker statements;
    /** Pictures cut and on their way up, shown in the next slots. */
    private final List<Bitmap> sending = new ArrayList<>();
    private final Handler h = new Handler(Looper.getMainLooper());

    ProfileEdit(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.pf_edit); }

    @Override void load() {
        papi = new ProfileApi(tab.acct);
        imperial = ProfileUi.imperial(a);
        View sp = spinner(body);
        run(papi::mine, m -> {
            body.removeView(sp);
            mine = m;
            interests.clear(); interests.addAll(m.details.interests);
            professions.clear(); professions.addAll(m.details.professions);
            birthday = m.birthday; mbti = m.details.mbti;
            heightCm = m.details.heightCm; weightKg = m.details.weightKg;
            render();
        }, e -> failed(body, e));
    }

    // ---------------------------------------------------------------- the form

    private void render() {
        ui.section(body, a.getString(R.string.pf_photos));
        ui.muted(body, a.getString(R.string.pf_photos_hint));
        grid = ui.vertical();
        body.addView(grid);
        drawGrid();

        LinearLayout c = ui.card(body);
        ui.muted(c, a.getString(R.string.acct_name));
        EditText name = ui.field(c, R.string.acct_name, false, 50, mine.profile == null ? "" : mine.profile.name);
        ui.muted(c, a.getString(R.string.acct_bio)).setPadding(0, ui.dp(8), 0, 0);
        EditText bio = ui.field(c, R.string.acct_bio, true, 0, mine.bio);
        bio.setFilters(new InputFilter[]{GroupsUi.charLimit(GroupsUi.BIO_MAX)});

        LinearLayout d = ui.card(body);
        ui.muted(d, a.getString(R.string.pf_birthday));
        LinearLayout brow = ui.buttons(d);
        Button bday = ui.button(brow, birthdayLabel(), false, null);
        Button clear = ui.button(brow, R.string.pf_clear, false, null);
        clear.setVisibility(birthday == null ? View.GONE : View.VISIBLE);
        bday.setOnClickListener(v -> pickBirthday(bday, clear));
        clear.setOnClickListener(v -> { birthday = null; bday.setText(birthdayLabel()); clear.setVisibility(View.GONE); });
        TextView note = ui.muted(d, a.getString(R.string.pf_birthday_note));
        note.setTextSize(12);

        units = ui.vertical();
        d.addView(units);
        drawUnits();

        ui.muted(d, a.getString(R.string.pf_mbti)).setPadding(0, ui.dp(10), 0, 0);
        LinearLayout mrow = ui.buttons(d);
        Button mb = ui.button(mrow, mbti == null ? a.getString(R.string.pf_not_set) : mbti, false, null);
        mb.setOnClickListener(v -> {
            String[] labels = new String[ProfileFacts.MBTI.length + 1];
            labels[0] = a.getString(R.string.pf_not_set);
            System.arraycopy(ProfileFacts.MBTI, 0, labels, 1, ProfileFacts.MBTI.length);
            ui.pick(a.getString(R.string.pf_mbti), labels, w -> { mbti = w == 0 ? null : ProfileFacts.MBTI[w - 1]; mb.setText(labels[w]); });
        });

        ui.muted(d, a.getString(R.string.pf_home_city)).setPadding(0, ui.dp(10), 0, 0);
        EditText city = ui.field(d, R.string.pf_home_city, false, ProfileFacts.CITY_MAX, mine.details.homeCity);

        EditText interestField = tags(R.string.pf_interests, R.string.pf_interests_hint, interests, ProfileFacts.MAX_INTERESTS,
                ProfileFacts.INTEREST_LEN, ProfileApi.INTEREST);
        EditText professionField = tags(R.string.pf_professions, R.string.pf_professions_hint, professions, ProfileFacts.MAX_PROFESSIONS,
                ProfileFacts.PROFESSION_LEN, ProfileApi.PROFESSION);

        LinearLayout sw = ui.card(body);
        CheckBox hideActive = ui.check(sw, a.getString(R.string.pf_hide_last_active));
        hideActive.setChecked(mine.hideLastActive);
        CheckBox hideDiscover = ui.check(sw, a.getString(R.string.pf_hide_discover));
        hideDiscover.setChecked(mine.discoverHidden);

        ui.wide(body, R.string.acct_save, true, v -> save((Button) v, name, bio, city, hideActive, hideDiscover, interestField, professionField));
        ui.wide(body, R.string.pf_account, false, v -> MainActivity.openAccount(a));
    }

    private String birthdayLabel() {
        int[] b = ProfileFacts.parseDate(birthday);
        if (b == null) return a.getString(R.string.pf_not_set);
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(b[0], b[1] - 1, b[2]);
        String date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, a.getResources().getConfiguration().getLocales().get(0)).format(c.getTime());
        Calendar now = Calendar.getInstance();
        int age = ProfileFacts.age(b[0], b[1], b[2], now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH));
        String z = ProfileFacts.zodiacOf(b[1], b[2]);
        return date + " · " + Lang.str(a, R.string.pf_age_n, age) + " · " + ProfileFacts.zodiacSymbol(z) + " " + a.getString(ProfileFacts.zodiacRes(z));
    }

    private void pickBirthday(Button label, Button clear) {
        Calendar now = Calendar.getInstance();
        int[] b = ProfileFacts.parseDate(birthday);
        int y = b != null ? b[0] : now.get(Calendar.YEAR) - 25, m = b != null ? b[1] - 1 : 0, dd = b != null ? b[2] : 1;
        DatePickerDialog dlg = new DatePickerDialog(a, (picker, yy, mm, day) -> {
            String iso = ProfileFacts.isoDate(yy, mm + 1, day);
            String problem = ProfileFacts.birthdayProblem(iso, now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH));
            if (problem != null) { ui.toast("under_18".equals(problem) ? R.string.pf_err_under_18 : R.string.pf_err_birthday); return; }
            birthday = iso;
            label.setText(birthdayLabel());
            clear.setVisibility(View.VISIBLE);
        }, y, m, dd);
        Calendar max = Calendar.getInstance(); max.add(Calendar.YEAR, -ProfileFacts.AGE_MIN);
        Calendar min = Calendar.getInstance(); min.add(Calendar.YEAR, -ProfileFacts.AGE_MAX);
        dlg.getDatePicker().setMaxDate(max.getTimeInMillis());
        dlg.getDatePicker().setMinDate(min.getTimeInMillis());
        dlg.show();
    }

    // ---------------------------------------------------------------- height and weight

    private EditText number(LinearLayout row, int hint, Integer value) {
        EditText e = ui.field(null, hint, false, 3, value == null ? null : String.valueOf(value));
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMarginEnd(ui.dp(8));
        row.addView(e, lp);
        TextView u = ui.text(null, a.getString(hint), 14, ui.cMuted);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-2, -2);
        ulp.setMarginEnd(ui.dp(12));
        row.addView(u, ulp);
        return e;
    }

    /** Height and weight in the chosen units, and the button that switches them (what was typed carries over). */
    private void drawUnits() {
        units.removeAllViews();
        cm = ft = in = kg = lb = null;
        ui.muted(units, a.getString(R.string.pf_height)).setPadding(0, ui.dp(10), 0, 0);
        LinearLayout hr = new LinearLayout(a);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        units.addView(hr);
        if (imperial) {
            int[] fi = heightCm == null ? null : ProfileFacts.cmToFtIn(heightCm);
            ft = number(hr, R.string.pf_ft, fi == null ? null : fi[0]);
            in = number(hr, R.string.pf_in, fi == null ? null : fi[1]);
        } else cm = number(hr, R.string.pf_cm, heightCm);
        ui.muted(units, a.getString(R.string.pf_weight)).setPadding(0, ui.dp(10), 0, 0);
        LinearLayout wr = new LinearLayout(a);
        wr.setGravity(Gravity.CENTER_VERTICAL);
        units.addView(wr);
        if (imperial) lb = number(wr, R.string.pf_lb, weightKg == null ? null : ProfileFacts.kgToLb(weightKg));
        else kg = number(wr, R.string.pf_kg, weightKg);
        ui.button(ui.buttons(units), imperial ? R.string.pf_use_metric : R.string.pf_use_imperial, false, v -> {
            if (!readUnits(false)) return;
            imperial = !imperial;
            drawUnits();
        });
    }

    /** Reads the fields into heightCm / weightKg; false (with a toast when `strict`) when out of range. */
    private boolean readUnits(boolean strict) {
        Integer hgt, wgt;
        if (imperial) {
            int f = ProfileFacts.number(ft.getText().toString()), i = ProfileFacts.number(in.getText().toString());
            hgt = f < 0 && i < 0 ? null : Integer.valueOf(ProfileFacts.ftInToCm(Math.max(0, f), Math.max(0, i)));
            int l = ProfileFacts.number(lb.getText().toString());
            wgt = l < 0 ? null : Integer.valueOf(ProfileFacts.lbToKg(l));
        } else {
            int c = ProfileFacts.number(cm.getText().toString()), k = ProfileFacts.number(kg.getText().toString());
            hgt = c < 0 ? null : Integer.valueOf(c);
            wgt = k < 0 ? null : Integer.valueOf(k);
        }
        if (hgt != null && !ProfileFacts.heightOk(hgt)) { if (strict) { ui.toast(R.string.pf_err_height); return false; } hgt = null; }
        if (wgt != null && !ProfileFacts.weightOk(wgt)) { if (strict) { ui.toast(R.string.pf_err_weight); return false; } wgt = null; }
        heightCm = hgt; weightKg = wgt;
        return true;
    }

    // ---------------------------------------------------------------- tags

    /** A tag list: the chosen ones (tap to remove), a field to add one, and suggestions as you type. */
    private EditText tags(int title, int hint, List<String> list, int max, int maxLen, String kind) {
        LinearLayout c = ui.card(body);
        ui.muted(c, a.getString(title));
        LinearLayout chosen = ui.vertical();
        c.addView(chosen);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        EditText e = ui.field(null, hint, false, maxLen, null);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        row.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(row);
        LinearLayout sugg = ui.vertical();
        c.addView(sugg);
        Runnable[] draw = new Runnable[1];
        java.util.function.Consumer<String> add = t -> {
            String r = ProfileFacts.addTag(list, t, max, maxLen);
            if ("full".equals(r)) ui.toast(Lang.str(a, R.string.pf_err_tags_full, max));
            else if ("long".equals(r) && t != null && !t.trim().isEmpty()) ui.toast(R.string.pf_err_tag_long);
            else e.setText("");
            draw[0].run();
        };
        Button plus = ui.button(row, "+", true, v -> add.accept(e.getText().toString()));
        ((LinearLayout.LayoutParams) plus.getLayoutParams()).setMarginStart(ui.dp(8));
        e.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_DONE) { add.accept(e.getText().toString()); return true; }
            return false;
        });
        List<String> lastSugg = new ArrayList<>();
        Runnable drawSugg = () -> {
            sugg.removeAllViews();
            List<String> fresh = ProfileFacts.freshSuggestions(lastSugg, list);
            if (fresh.isEmpty() || list.size() >= max) return;
            ProfileUi.Flow f = new ProfileUi.Flow(a, ui.dp(6));
            for (String s : fresh) f.addView(ProfileUi.chip(ui, "+ " + s, ui.cMuted, v -> add.accept(s)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = ui.dp(8);
            sugg.addView(f, lp);
        };
        draw[0] = () -> {
            chosen.removeAllViews();
            if (!list.isEmpty()) ProfileUi.chips(ui, chosen, list, ui.cAccent, t -> { list.remove(t); draw[0].run(); });
            row.setVisibility(list.size() >= max ? View.GONE : View.VISIBLE);
            drawSugg.run();
        };
        draw[0].run();
        int[] gen = {0};
        Runnable fetch = () -> {
            int g = ++gen[0];
            String q = e.getText().toString().trim();
            run(() -> papi.tags(kind, q), items -> {
                if (g != gen[0]) return;
                lastSugg.clear(); lastSugg.addAll(items);
                drawSugg.run();
            }, err -> {});                                      // no suggestions: typing still works
        };
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a1, int b, int c1) {}
            public void onTextChanged(CharSequence s, int a1, int b, int c1) {}
            public void afterTextChanged(Editable s) { h.removeCallbacks(fetch); h.postDelayed(fetch, 300); }
        });
        fetch.run();
        return e;
    }

    // ---------------------------------------------------------------- save

    private void save(Button b, EditText name, EditText bio, EditText city, CheckBox hideActive, CheckBox hideDiscover,
                      EditText interestField, EditText professionField) {
        if (!readUnits(true)) return;
        String typedI = interestField.getText().toString(), typedP = professionField.getText().toString();   // typed but not added yet
        if (!typedI.trim().isEmpty()) ProfileFacts.addTag(interests, typedI, ProfileFacts.MAX_INTERESTS, ProfileFacts.INTEREST_LEN);
        if (!typedP.trim().isEmpty()) ProfileFacts.addTag(professions, typedP, ProfileFacts.MAX_PROFESSIONS, ProfileFacts.PROFESSION_LEN);
        ProfileApi.Patch p = new ProfileApi.Patch();
        String n = name.getText().toString().trim();
        if (!n.isEmpty()) p.put("name", n);
        p.put("bio", bio.getText().toString().trim());
        p.put("birthday", birthday).put("heightCm", heightCm).put("weightKg", weightKg).put("mbti", mbti)
                .list("interests", interests).list("professions", professions).text("homeCity", city.getText().toString())
                .put("hideLastActive", hideActive.isChecked()).put("discoverHidden", hideDiscover.isChecked());
        submit(b, () -> papi.save(p), m -> {
            mine.profile = m.profile; mine.bio = m.bio;
            interestField.setText(""); professionField.setText("");
            tab.markStale();
            ui.toast(R.string.acct_saved);
        }, e -> ui.toast(error(ui, e)));
    }

    /** VALIDATION (or INVALID) with detail.field, then the usual mapping. */
    static String error(GroupsUi ui, Account.ApiError e) {
        if ("VALIDATION".equals(e.code) || "INVALID".equals(e.code)) {
            String f = e.detail("field");
            if ("bio".equals(f)) return ui.a.getString(R.string.pf_err_bio, GroupsUi.BIO_MAX);
            if ("birthday".equals(f)) return ui.a.getString("under_18".equals(e.detail("reason")) ? R.string.pf_err_under_18 : R.string.pf_err_birthday);
            if ("heightCm".equals(f)) return ui.a.getString(R.string.pf_err_height);
            if ("weightKg".equals(f)) return ui.a.getString(R.string.pf_err_weight);
            if ("interests".equals(f) || "professions".equals(f)) return ui.a.getString(R.string.pf_err_tag_long);
            if ("VALIDATION".equals(e.code)) return ui.a.getString(R.string.acct_err_invalid);
        }
        if ("LIMIT".equals(e.code) && "photos".equals(e.detail("limit"))) return ui.a.getString(R.string.pf_err_photos_full);
        return SocialUi.error(ui, e);
    }

    // ---------------------------------------------------------------- swipe photos

    private int tileW() {
        int w = a.getResources().getDisplayMetrics().widthPixels - ui.dp(24) - ui.dp(16);
        return w / 3;
    }

    private void drawGrid() {
        if (grid == null || mine == null) return;
        grid.removeAllViews();
        int w = tileW(), hh = Math.round(w * 16f / 9f);
        LinearLayout row = null;
        int filled = mine.photos.size(), busy = sending.size();
        for (int i = 0; i < ProfileFacts.MAX_PHOTOS; i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(a);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = ui.dp(8);
                grid.addView(row, lp);
            }
            FrameLayout tile = new FrameLayout(a);
            tile.setBackground(GroupsMedia.outline(ui, ui.cDim));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, hh);
            if (i % 3 > 0) lp.setMarginStart(ui.dp(8));
            row.addView(tile, lp);
            if (i < filled) photoTile(tile, i);
            else if (i < filled + busy) sendingTile(tile, sending.get(i - filled));
            else if (i == filled + busy) {
                TextView plus = ui.text(null, "+", 34, ui.cAccent);
                plus.setGravity(Gravity.CENTER);
                tile.addView(plus, new FrameLayout.LayoutParams(-1, -1));
                tile.setContentDescription(a.getString(R.string.pf_photo_add));
                tile.setForeground(androidx.core.content.ContextCompat.getDrawable(a, android.R.drawable.list_selector_background));
                tile.setOnClickListener(v -> pick());
            }
        }
    }

    private void photoTile(FrameLayout tile, int i) {
        ProfileApi.Photo p = mine.photos.get(i);
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        Thumbs.loadBig(iv, p.key(), p.url, 960);
        tile.setContentDescription(Lang.str(a, R.string.pf_photo_n, i + 1, mine.photos.size()));
        tile.setOnLongClickListener(v -> {
            ui.confirm(a.getString(R.string.pf_photo_delete_q), R.string.cm_remove,
                    () -> run(() -> papi.deletePhoto(p.id), this::photosChanged, e -> ui.toast(error(ui, e))));
            return true;
        });
        LinearLayout arrows = new LinearLayout(a);
        arrows.setGravity(Gravity.CENTER_VERTICAL);
        if (i > 0) arrow(arrows, "‹", R.string.pf_photo_earlier, i, -1);
        View gap = new View(a);
        arrows.addView(gap, new LinearLayout.LayoutParams(0, 1, 1));
        if (i < mine.photos.size() - 1) arrow(arrows, "›", R.string.pf_photo_later, i, 1);
        tile.addView(arrows, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        if (i == 0) {
            TextView first = ProfileUi.onPhoto(ui, null, "1", 12, true);
            first.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
            tile.addView(first, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
        }
    }

    private void arrow(LinearLayout row, String s, int desc, int at, int by) {
        TextView t = new TextView(a);
        t.setText(s); t.setTextSize(22); t.setTextColor(Color.WHITE); t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(0x88000000);
        t.setContentDescription(a.getString(desc));
        t.setOnClickListener(v -> {
            List<String> ids = new ArrayList<>();
            for (ProfileApi.Photo p : mine.photos) ids.add(p.id);
            List<String> next = ProfileFacts.moved(ids, at, by);
            run(() -> papi.orderPhotos(next), this::photosChanged, e -> ui.toast(error(ui, e)));
        });
        row.addView(t, new LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)));
    }

    private void sendingTile(FrameLayout tile, Bitmap b) {
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImageBitmap(b);
        iv.setAlpha(0.5f);
        tile.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        TextView t = ProfileUi.onPhoto(ui, null, a.getString(R.string.pf_uploading), 12, false);
        t.setGravity(Gravity.CENTER);
        tile.addView(t, new FrameLayout.LayoutParams(-1, -1));
    }

    private void photosChanged(List<ProfileApi.Photo> photos) {
        mine.photos = photos;
        tab.markStale();
        drawGrid();
    }

    /**
     * The Photo Picker (pictures only), up to all the free slots at once (2026-12-27: picking one by
     * one was tedious). One picture: the drag-to-position crop. Several: each is cut to 9:16 around
     * its centre. Then the statements once and the uploads.
     */
    private void pick() {
        int room = ProfileFacts.MAX_PHOTOS - mine.photos.size() - sending.size();
        if (room <= 0) { ui.toast(R.string.pf_err_photos_full); return; }
        if (!(a instanceof ComponentActivity)) return;
        PickVisualMediaRequest req = new PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build();
        String key = "profile_photo_" + System.nanoTime();
        if (room == 1) {        // the multi-picker needs at least 2
            @SuppressWarnings("unchecked") ActivityResultLauncher<PickVisualMediaRequest>[] l = new ActivityResultLauncher[1];
            l[0] = ((ComponentActivity) a).getActivityResultRegistry().register(key,
                    new ActivityResultContracts.PickVisualMedia(), uri -> { l[0].unregister(); if (uri != null && alive) picked(java.util.Collections.singletonList(uri)); });
            try { l[0].launch(req); } catch (android.content.ActivityNotFoundException e) { l[0].unregister(); ui.toast(R.string.cm_err_file); }
            return;
        }
        @SuppressWarnings("unchecked") ActivityResultLauncher<PickVisualMediaRequest>[] l = new ActivityResultLauncher[1];
        l[0] = ((ComponentActivity) a).getActivityResultRegistry().register(key,
                new ActivityResultContracts.PickMultipleVisualMedia(room), uris -> { l[0].unregister(); if (uris != null && !uris.isEmpty() && alive) picked(uris); });
        try { l[0].launch(req); } catch (android.content.ActivityNotFoundException e) { l[0].unregister(); ui.toast(R.string.cm_err_file); }
    }

    private void picked(List<Uri> uris) {
        android.content.ContentResolver cr = a.getContentResolver();
        int room = ProfileFacts.MAX_PHOTOS - mine.photos.size() - sending.size();
        List<Uri> take = uris.subList(0, Math.min(uris.size(), Math.max(0, room)));
        if (take.isEmpty()) { ui.toast(R.string.pf_err_photos_full); return; }
        new Thread(() -> {
            List<Bitmap> got = new ArrayList<>();
            Bitmap single = null;
            boolean failed = false;
            for (Uri uri : take) {
                try {
                    Bitmap b = GroupsMediaPicker.decode(cr, uri, 2048);
                    if (b == null) { failed = true; continue; }
                    if (take.size() == 1) { single = b; continue; }
                    Bitmap cut = PhotoCrop.cut(b, 0.5f, 0.5f);
                    if (cut != b) b.recycle();
                    got.add(cut);
                } catch (Exception | OutOfMemoryError e) { failed = true; }
            }
            final Bitmap one = single; final boolean bad = failed;
            a.runOnUiThread(() -> {
                if (!alive || a.isDestroyed()) return;
                if (bad) ui.toast(R.string.cm_err_file);
                if (one != null) { PhotoCrop.show(ui, one, cut -> withStatements(java.util.Collections.singletonList(cut))); return; }
                if (!got.isEmpty()) withStatements(got);
            });
        }, "profile-photo-decode").start();
    }

    private void withStatements(List<Bitmap> cuts) {
        if (statements == null) statements = new GroupsMediaPicker(this, "post", null, null, a.getString(R.string.pf_photos));
        statements.withConsent(() -> uploadAll(new ArrayList<>(cuts), statements.consentId()));
    }

    /** One after another, so the photos keep the order they were picked in. */
    private void uploadAll(List<Bitmap> cuts, String consentId) {
        if (consentId == null || cuts.isEmpty()) return;
        sending.addAll(cuts);
        drawGrid();
        uploadNext(cuts, consentId);
    }

    private void uploadNext(List<Bitmap> cuts, String consentId) {
        if (cuts.isEmpty() || !alive) return;
        upload(cuts.remove(0), consentId, () -> uploadNext(cuts, consentId));
    }

    private void upload(Bitmap cut, String consentId, Runnable then) {
        if (consentId == null) return;
        GroupsApi gapi = api;
        ProfileApi p = papi;
        new Thread(() -> {
            List<ProfileApi.Photo> photos = null;
            Account.ApiError err = null;
            boolean broke = false;
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                cut.compress(Bitmap.CompressFormat.JPEG, 88, out);
                GroupsApi.Upload u = gapi.imageUpload(consentId);
                if (u.mediaId == null || u.uploadUrl == null) throw new Account.ApiError(0, "UPSTREAM", "");
                GroupsApi.postImage(u.uploadUrl, out.toByteArray(), (s, t) -> {});
                photos = GroupsMediaPicker.retrying(() -> p.addPhoto(u.mediaId)).run();
            } catch (Account.ApiError e) { err = e; }
            catch (RuntimeException | OutOfMemoryError e) { broke = true; }
            final List<ProfileApi.Photo> ps = photos; final Account.ApiError e = err; final boolean bad = broke;
            a.runOnUiThread(() -> {
                if (!alive || a.isDestroyed()) return;
                sending.remove(cut);
                if (e != null && "CONSENT_REQUIRED".equals(e.code) && statements != null) statements.forgetConsent();
                if (ps != null) { photosChanged(ps); then.run(); }
                else {     // stop here: the rest would most likely fail the same way
                    sending.clear();
                    drawGrid(); ui.toast(bad ? a.getString(R.string.cm_err_file) : error(ui, e));
                }
            });
        }, "profile-photo-upload").start();
    }

    @Override void onClosed() { h.removeCallbacksAndMessages(null); if (statements != null) statements.release(); }
}
