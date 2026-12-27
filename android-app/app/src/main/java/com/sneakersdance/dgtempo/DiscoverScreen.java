package com.sneakersdance.dgtempo;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Discover (website docs/social/discover.md), the Messages tab's magnifier: one member at a time as
 * a card. Drag right (or ♥) = like: follows them and lets me message them with no request; drag
 * left (or ✕) = not interested, never shown again. ↶ undoes the last swipe only. A tap on the left /
 * right half of the photo steps through their photos; a tap on the name or @handle opens their
 * profile. Filters: age range and distance (distance only while I share my location). The field on
 * top searches members by name or @handle instead of the deck (GET /search?type=members).
 */
final class DiscoverScreen extends GroupsScreen {
    private static final int[] DISTANCES = {0, 5, 10, 25, 50, 100, 300};

    private ProfileApi papi;
    private final List<ProfileApi.Card> deck = new ArrayList<>();
    private final Set<String> seen = new HashSet<>();
    private String seed, cursor;
    private boolean more = true, fetching = false, closed = false;
    /** The last swipe, for ↶ (one undo). */
    private ProfileApi.Card last;

    private FrameLayout stack;
    private LinearLayout message, controls, liked, resultsList;
    private TextView messageText;
    private Button messageFilters, messageEdit, messageClear;
    /** "Set up your profile" (no swipe photos yet), above the deck. */
    private LinearLayout setup;
    private ScrollView results;
    private EditText search;
    private TextView undoBtn, likeBtn, passBtn;
    private final Handler h = new Handler(Looper.getMainLooper());
    private int searchTicket = 0;
    /** A card is flying off: buttons wait for it. */
    private boolean animating = false;

    DiscoverScreen(GroupsTab t) { super(t); }

    @Override CharSequence title() { return a.getString(R.string.dc_title); }

    /** An age range, or a distance while I share my location (the server ignores it otherwise). */
    private boolean filtersSet() {
        SharedPreferences p = prefs();
        return p.getInt("ageMin", 0) > 0 || p.getInt("ageMax", 0) > 0 || (p.getInt("maxKm", 0) > 0 && LocationShare.isOn(a));
    }

    private SharedPreferences prefs() { return a.getSharedPreferences("discover", android.app.Activity.MODE_PRIVATE); }

    @Override View make() {
        LinearLayout root = ui.vertical();
        root.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(8));

        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        search = ui.field(null, R.string.dc_search_hint, false, 60, null);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_FILTER);
        top.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        Button filters = ui.button(top, R.string.dc_filters, false, v -> filters());
        ((LinearLayout.LayoutParams) filters.getLayoutParams()).setMarginStart(ui.dp(8));
        ((LinearLayout.LayoutParams) filters.getLayoutParams()).setMarginEnd(0);
        root.addView(top);

        // Guide newcomers to their own profile first (2026-12-27): photos make their card worth a right swipe.
        setup = ui.vertical();
        setup.setBackgroundResource(R.drawable.bg_card);
        setup.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        ui.text(setup, a.getString(R.string.dc_setup_title), 15, ui.cText).setTypeface(null, android.graphics.Typeface.BOLD);
        ui.muted(setup, a.getString(R.string.dc_setup_body));
        ui.wide(setup, R.string.pf_edit, true, v -> editProfile());
        setup.setVisibility(View.GONE);
        LinearLayout.LayoutParams sup = new LinearLayout.LayoutParams(-1, -2);
        sup.topMargin = ui.dp(10);
        root.addView(setup, sup);

        FrameLayout area = new FrameLayout(a);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, 0, 1);
        alp.topMargin = ui.dp(10);
        root.addView(area, alp);
        stack = new FrameLayout(a);
        stack.setClipChildren(false);
        area.addView(stack, new FrameLayout.LayoutParams(-1, -1));

        message = ui.vertical();
        message.setGravity(Gravity.CENTER);
        message.setPadding(ui.dp(24), 0, ui.dp(24), 0);
        messageText = ui.text(message, "", 15, ui.cMuted);
        messageText.setGravity(Gravity.CENTER_HORIZONTAL);
        messageEdit = ui.wide(message, R.string.pf_edit, true, v -> editProfile());
        messageFilters = ui.wide(message, R.string.dc_filters, false, v -> filters());
        messageClear = ui.wide(message, R.string.pf_clear, false, v -> { prefs().edit().clear().apply(); reload(); });
        message.setVisibility(View.GONE);
        area.addView(message, new FrameLayout.LayoutParams(-1, -1));

        results = new ScrollView(a);
        resultsList = ui.vertical();
        results.addView(resultsList);
        results.setVisibility(View.GONE);
        area.addView(results, new FrameLayout.LayoutParams(-1, -1));

        liked = new LinearLayout(a);
        liked.setGravity(Gravity.CENTER_VERTICAL);
        liked.setBackgroundResource(R.drawable.bg_card);
        liked.setPadding(ui.dp(14), ui.dp(6), ui.dp(8), ui.dp(6));
        liked.setVisibility(View.GONE);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
        llp.topMargin = ui.dp(8);
        root.addView(liked, llp);

        controls = new LinearLayout(a);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, ui.dp(10), 0, ui.dp(2));
        passBtn = round(controls, "✕", 60, ui.cDanger, R.string.dc_pass, v -> buttonSwipe(ProfileFacts.PASS));
        undoBtn = round(controls, "↶", 46, ui.cMuted, R.string.dc_undo, v -> undo());
        likeBtn = round(controls, "♥", 60, SocialUi.RED, R.string.dc_like, v -> buttonSwipe(ProfileFacts.LIKE));
        root.addView(controls);

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            public void onTextChanged(CharSequence s, int x, int y, int z) {}
            public void afterTextChanged(Editable s) { h.removeCallbacks(doSearch); h.postDelayed(doSearch, 350); }
        });
        search.setOnEditorActionListener((v, id, ev) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            h.removeCallbacks(doSearch); doSearch.run();
            return true;
        });

        body = ui.vertical();                       // GroupsScreen.reload clears it; this screen draws elsewhere
        body.setVisibility(View.GONE);
        root.addView(body);
        return root;
    }

    private TextView round(LinearLayout row, String s, int sizeDp, int color, int desc, View.OnClickListener l) {
        TextView t = new TextView(a);
        t.setText(s); t.setTextColor(color); t.setTextSize(sizeDp * 0.42f); t.setGravity(Gravity.CENTER);
        t.setTypeface(null, Typeface.BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(androidx.core.content.ContextCompat.getColor(a, R.color.panel));
        bg.setStroke(ui.dp(2), color);
        t.setBackground(bg);
        t.setContentDescription(a.getString(desc));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp));
        lp.setMarginStart(ui.dp(14)); lp.setMarginEnd(ui.dp(14));
        row.addView(t, lp);
        return t;
    }

    /** Back from a profile or a conversation: the deck stays as it was. */

    @Override void onClosed() { h.removeCallbacksAndMessages(null); }

    // ---------------------------------------------------------------- the deck

    @Override void load() {
        papi = new ProfileApi(tab.acct);
        deck.clear(); seen.clear();
        seed = null; cursor = null; more = true; fetching = false; closed = false; last = null;
        animating = false;
        hideLiked();
        showCards();
        fetch();
        checkSetup();
    }

    /** Shows the setup card while I have no swipe photos. */
    private void checkSetup() {
        ProfileApi p = papi;
        run(p::mine, m -> setup.setVisibility(m.photos == null || m.photos.isEmpty() ? View.VISIBLE : View.GONE), e -> {});
    }

    private void editProfile() { tab.push(new ProfileEdit(tab)); }

    /**
     * Back on the tab (or the app back in front): an empty deck asks again (2026-12-27). It used to
     * stay empty until the app restarted, so someone who opened Discover while nobody was eligible
     * kept seeing no one after members joined.
     */
    @Override void onReturn() {
        stale = false;
        if (papi == null) return;
        if (deck.isEmpty() && !fetching && !closed && !animating) load(); else checkSetup();
    }

    @Override void onForeground() { if (papi != null && deck.isEmpty() && !fetching && !closed && !animating) load(); }

    private void fetch() {
        if (fetching || !more || closed) return;
        fetching = true;
        SharedPreferences p = prefs();
        int ageMin = p.getInt("ageMin", 0), ageMax = p.getInt("ageMax", 0), maxKm = p.getInt("maxKm", 0);
        final String sd = seed, cur = cursor;
        updateState();
        run(() -> papi.deck(ageMin, ageMax, maxKm, sd, cur), d -> {
            fetching = false;
            if (d.seed != null) seed = d.seed;
            cursor = d.nextCursor;
            more = cursor != null;
            int before = deck.size();
            deck.addAll(ProfileApi.fresh(seen, d.items));
            if (before < 2 && !animating) showCards(); else updateState();
            if (deck.size() < ProfileFacts.REFILL_AT && more && d.items.size() > 0) fetch();
        }, e -> {
            fetching = false;
            if ("DISCOVER_CLOSED".equals(e.code)) { closed = true; deck.clear(); showCards(); return; }
            if (deck.isEmpty()) { more = false; showMessage(ui.error(e), true); return; }
            ui.toast(ui.error(e));
        });
    }

    /** The top two cards (the next one behind, a little smaller). */
    private void showCards() {
        stack.removeAllViews();
        for (int i = Math.min(1, deck.size() - 1); i >= 0; i--) {
            View v = cardView(deck.get(i), i == 0);
            stack.addView(v, new FrameLayout.LayoutParams(-1, -1));
            if (i == 1) { v.setScaleX(0.95f); v.setScaleY(0.95f); v.setTranslationY(ui.dp(8)); }
        }
        updateState();
        if (deck.size() < ProfileFacts.REFILL_AT) fetch();
    }

    private void updateState() {
        boolean searching = results.getVisibility() == View.VISIBLE;
        boolean has = !deck.isEmpty();
        likeBtn.setEnabled(has); passBtn.setEnabled(has);
        likeBtn.setAlpha(has ? 1 : 0.4f); passBtn.setAlpha(has ? 1 : 0.4f);
        undoBtn.setEnabled(last != null); undoBtn.setAlpha(last != null ? 1 : 0.4f);
        controls.setVisibility(searching || closed ? View.GONE : View.VISIBLE);
        if (searching) { message.setVisibility(View.GONE); return; }
        if (closed) showMessage(a.getString(R.string.dc_closed), false);
        else if (!has && fetching) showMessage("…", false);
        else if (!has && filtersSet()) {                    // the filters emptied it: say so, offer Clear
            showMessage(a.getString(R.string.dc_empty_filtered), false);
            messageFilters.setVisibility(View.VISIBLE);
            messageClear.setVisibility(View.VISIBLE);
        }
        else if (!has) showMessage(a.getString(R.string.dc_empty_grow), true);
        else message.setVisibility(View.GONE);
    }

    private void showMessage(CharSequence s, boolean withFilters) {
        messageText.setText(s);
        messageFilters.setVisibility(withFilters ? View.VISIBLE : View.GONE);
        messageEdit.setVisibility(withFilters ? View.VISIBLE : View.GONE);   // the empty deck: set up your own profile meanwhile
        messageClear.setVisibility(View.GONE);
        message.setVisibility(View.VISIBLE);
    }

    // ---------------------------------------------------------------- one card

    private View cardView(ProfileApi.Card c, boolean top) {
        FrameLayout card = new FrameLayout(a);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(ui.dp(16));
        shape.setColor(0xFF111111);
        card.setBackground(shape);
        card.setClipToOutline(true);
        card.setElevation(ui.dp(top ? 6 : 2));

        ProfileUi.Pager pager = new ProfileUi.Pager(ui);
        pager.setBackground(null);
        pager.set(c.photos);
        card.addView(pager, new FrameLayout.LayoutParams(-1, -1));
        if (c.photos == null || c.photos.isEmpty()) noPhotos(card, c.profile);   // everyone is in the deck, photos or not

        View shade = new View(a);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xE6000000, 0x00000000}));
        card.addView(shade, new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM));
        shade.post(() -> { FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) shade.getLayoutParams(); lp.height = card.getHeight() / 2; shade.setLayoutParams(lp); });

        LinearLayout info = ui.vertical();
        info.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(16));
        GroupsApi.Profile p = c.profile;
        String name = p.name == null || p.name.isEmpty() ? (p.handle == null ? "" : "@" + p.handle) : p.name;
        TextView n = ProfileUi.onPhoto(ui, info, c.details.age == null ? name : name + ", " + c.details.age, 26, true);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        List<String> sub = new ArrayList<>();
        if (p.handle != null && !p.handle.isEmpty()) sub.add("@" + p.handle);
        String km = ProfileFacts.km(c.distanceKm);
        if (km != null) sub.add(Lang.str(a, R.string.dc_km_away, km));
        if (c.followsYou) sub.add(a.getString(R.string.fo_follows_you));
        if (!sub.isEmpty()) ProfileUi.onPhoto(ui, info, TextUtils.join(" · ", sub), 15, false);
        ProfileApi.Details noAge = c.details;
        Integer age = noAge.age;
        noAge.age = null;                                   // already beside the name
        String line = ProfileUi.line(a, noAge, true);
        noAge.age = age;
        if (!line.isEmpty()) ProfileUi.onPhoto(ui, info, line, 14, false).setPadding(0, ui.dp(4), 0, 0);
        List<String> tags = new ArrayList<>(c.details.professions);
        tags.addAll(c.details.interests);
        if (!tags.isEmpty()) ProfileUi.chips(ui, info, tags.subList(0, Math.min(6, tags.size())), Color.WHITE, null);
        if (c.bio != null && !c.bio.trim().isEmpty()) {
            TextView b = ProfileUi.onPhoto(ui, info, c.bio.trim(), 13, false);
            b.setMaxLines(2); b.setEllipsize(TextUtils.TruncateAt.END);
            b.setPadding(0, ui.dp(6), 0, 0);
        }
        card.addView(info, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        TextView like = stamp(card, R.string.dc_stamp_like, 0xFF2ECC71, -14, Gravity.TOP | Gravity.START);
        TextView nope = stamp(card, R.string.dc_stamp_nope, 0xFFFF4D4D, 14, Gravity.TOP | Gravity.END);
        card.setTag(new View[]{like, nope});
        card.setContentDescription(name);
        if (top) drag(card, pager, info, c, like, nope);
        return card;
    }

    /** No pictures yet: an initial and the @handle, big, in the middle; a tap anywhere opens the profile. */
    private void noPhotos(FrameLayout card, GroupsApi.Profile p) {
        LinearLayout mid = ui.vertical();
        mid.setGravity(Gravity.CENTER);
        String handle = p.handle == null ? "" : p.handle;
        String first = p.name != null && !p.name.isEmpty() ? p.name : handle;
        TextView initial = new TextView(a);
        initial.setText(first.isEmpty() ? "?" : first.substring(0, first.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT));
        initial.setTextSize(40); initial.setTypeface(null, Typeface.BOLD); initial.setTextColor(0xFFD4D4D8);
        initial.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL); circle.setColor(0xFF27272A);
        initial.setBackground(circle);
        mid.addView(initial, new LinearLayout.LayoutParams(ui.dp(96), ui.dp(96)));
        if (!handle.isEmpty()) {
            TextView h = new TextView(a);
            h.setText("@" + handle);
            h.setTextSize(22); h.setTypeface(null, Typeface.BOLD); h.setTextColor(Color.WHITE);
            h.setGravity(Gravity.CENTER);
            h.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), 0);
            mid.addView(h);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        lp.bottomMargin = ui.dp(120);                       // clear of the name and details at the bottom
        card.addView(mid, lp);
    }

    private TextView stamp(FrameLayout card, int text, int color, float rot, int gravity) {
        TextView t = new TextView(a);
        t.setText(text); t.setTextColor(color); t.setTextSize(30); t.setTypeface(null, Typeface.BOLD);
        t.setPadding(ui.dp(10), ui.dp(2), ui.dp(10), ui.dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ui.dp(8)); bg.setStroke(ui.dp(4), color);
        t.setBackground(bg);
        t.setRotation(rot);
        t.setAlpha(0);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, gravity);
        lp.setMargins(ui.dp(22), ui.dp(34), ui.dp(22), 0);
        card.addView(t, lp);
        return t;
    }

    private void drag(FrameLayout card, ProfileUi.Pager pager, View info, ProfileApi.Card c, TextView like, TextView nope) {
        int slop = ViewConfiguration.get(a).getScaledTouchSlop();
        float fling = Math.max(ViewConfiguration.get(a).getScaledMinimumFlingVelocity() * 4f, ui.dp(600));
        card.setOnTouchListener(new View.OnTouchListener() {
            float x0, y0;
            boolean dragging;
            VelocityTracker vt;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (animating) return true;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x0 = e.getRawX(); y0 = e.getRawY(); dragging = false;
                        vt = VelocityTracker.obtain(); vt.addMovement(e);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (vt != null) vt.addMovement(e);
                        float dx = e.getRawX() - x0, dy = e.getRawY() - y0;
                        if (!dragging && Math.hypot(dx, dy) > slop) { dragging = true; v.getParent().requestDisallowInterceptTouchEvent(true); }
                        if (dragging) {
                            float w = v.getWidth();
                            v.setTranslationX(dx); v.setTranslationY(dy * 0.35f);
                            v.setRotation(ProfileFacts.tilt(dx, w));
                            float s = ProfileFacts.stamp(dx, w);
                            like.setAlpha(dx > 0 ? s : 0); nope.setAlpha(dx < 0 ? s : 0);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        float dx = e.getRawX() - x0, vx = 0;
                        if (vt != null) { vt.addMovement(e); vt.computeCurrentVelocity(1000); vx = vt.getXVelocity(); vt.recycle(); vt = null; }
                        if (!dragging) {
                            if (e.getY() >= info.getTop() || c.photos == null || c.photos.isEmpty()) profile(c); else pager.tap(e.getX());
                            v.performClick();
                            return true;
                        }
                        int d = ProfileFacts.decide(dx, vx, v.getWidth(), fling);
                        if (d == ProfileFacts.NONE) back(v, like, nope); else flyOut(v, d);
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        if (vt != null) { vt.recycle(); vt = null; }
                        back(v, like, nope);
                        return true;
                    default: return true;
                }
            }
        });
    }

    private void back(View v, View like, View nope) {
        v.animate().translationX(0).translationY(0).rotation(0).setDuration(180).start();
        like.animate().alpha(0).setDuration(180).start();
        nope.animate().alpha(0).setDuration(180).start();
    }

    private void flyOut(View v, int dir) {
        if (deck.isEmpty()) return;
        animating = true;
        ProfileApi.Card flying = deck.get(0);
        float w = Math.max(v.getWidth(), ui.dp(300));
        v.animate().translationX(dir * w * 1.5f).translationY(v.getTranslationY() + ui.dp(40)).rotation(dir * 24f)
                .setDuration(230).withEndAction(() -> {
                    if (deck.isEmpty() || deck.get(0) != flying) return;     // the deck was reloaded meanwhile
                    animating = false;
                    swiped(dir);
                }).start();
    }

    private void buttonSwipe(int dir) {
        if (animating || deck.isEmpty() || stack.getChildCount() == 0) return;
        View top = stack.getChildAt(stack.getChildCount() - 1);
        Object t = top.getTag();
        if (t instanceof View[]) ((View[]) t)[dir == ProfileFacts.LIKE ? 0 : 1].setAlpha(1);
        top.setRotation(dir * 4f);
        flyOut(top, dir);
    }

    private void swiped(int dir) {
        if (!alive || deck.isEmpty()) return;
        ProfileApi.Card c = deck.remove(0);
        last = c;
        hideLiked();
        showCards();
        String direction = dir == ProfileFacts.LIKE ? ProfileApi.LIKE : ProfileApi.PASS;
        run(() -> papi.swipe(c.id(), direction), r -> {
            if (dir == ProfileFacts.LIKE) { showLiked(c); tab.markStale(); }
        }, e -> {
            if (last == c) last = null;
            if ("DISCOVER_CLOSED".equals(e.code)) { closed = true; deck.clear(); showCards(); return; }
            ui.toast(ui.followError(e));
            deck.add(0, c);                                // not recorded: the card comes back
            showCards();
        });
    }

    private void undo() {
        if (last == null || animating) { ui.toast(R.string.dc_nothing_undo); return; }
        ProfileApi.Card c = last;
        undoBtn.setEnabled(false);
        run(papi::undo, id -> {
            last = null;
            hideLiked();
            if (id == null || id.equals(c.id())) deck.add(0, c);
            tab.markStale();
            showCards();
        }, e -> {
            last = null;
            updateState();
            ui.toast("NOT_FOUND".equals(e.code) ? a.getString(R.string.dc_nothing_undo) : ui.error(e));
        });
    }

    /** After ♥: "You followed Ann" with Message, for a few seconds. */
    private void showLiked(ProfileApi.Card c) {
        liked.removeAllViews();
        TextView t = ui.text(null, ui.s(R.string.dc_liked, ui.who(c.profile)), 14, ui.cText);
        t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END);
        liked.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (GroupsTab.messagesOn) {
            Button m = ui.button(liked, R.string.li_message, true, v -> { hideLiked(); MessagesConversation.compose(this, null, c.profile, null, true); });
            ((LinearLayout.LayoutParams) m.getLayoutParams()).setMarginEnd(0);
            ((LinearLayout.LayoutParams) m.getLayoutParams()).setMarginStart(ui.dp(8));
        }
        liked.setVisibility(View.VISIBLE);
        h.removeCallbacks(hideLikedLater);
        h.postDelayed(hideLikedLater, 8000);
    }

    private final Runnable hideLikedLater = this::hideLiked;

    private void hideLiked() { if (liked != null) liked.setVisibility(View.GONE); h.removeCallbacks(hideLikedLater); }

    private void profile(ProfileApi.Card c) {
        if (c.profile != null && c.profile.key() != null) open(new GroupsMemberProfile(tab, c.profile.key()));
    }

    // ---------------------------------------------------------------- filters

    private void filters() {
        SharedPreferences p = prefs();
        ScrollView[] hold = new ScrollView[1];
        LinearLayout box = ui.dialogBody(hold);
        ui.section(box, a.getString(R.string.dc_age_range));
        LinearLayout ages = new LinearLayout(a);
        ages.setGravity(Gravity.CENTER);
        NumberPicker lo = agePicker(ages, p.getInt("ageMin", ProfileFacts.AGE_MIN));
        ui.text(ages, "–", 18, ui.cText).setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        NumberPicker hi = agePicker(ages, p.getInt("ageMax", ProfileFacts.AGE_MAX));
        box.addView(ages);
        ui.section(box, a.getString(R.string.dc_distance));
        String[] values = new String[DISTANCES.length], labels = new String[DISTANCES.length];
        for (int i = 0; i < DISTANCES.length; i++) {
            values[i] = String.valueOf(DISTANCES[i]);
            labels[i] = DISTANCES[i] == 0 ? a.getString(R.string.dc_any) : Lang.str(a, R.string.dc_within_km, DISTANCES[i]);
        }
        int[] km = {p.getInt("maxKm", 0)};
        LinearLayout chipBox = ui.vertical();
        box.addView(chipBox);
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> { chipBox.removeAllViews(); ui.chips(chipBox, values, labels, String.valueOf(km[0]), v -> { km[0] = Integer.parseInt(v); draw[0].run(); }); };
        draw[0].run();
        TextView note = ui.muted(box, a.getString(R.string.dc_distance_note));
        note.setPadding(0, ui.dp(8), 0, 0);
        note.setVisibility(LocationShare.isOn(a) ? View.GONE : View.VISIBLE);
        // "Share my location" lives here (2026-12-27, was in Messages settings): it decides "nearest first".
        if (GroupsTab.nearbyOn) LocationShare.addSwitch(this, box, on -> { note.setVisibility(on ? View.GONE : View.VISIBLE); reload(); });
        new AlertDialog.Builder(a).setTitle(R.string.dc_filters).setView(hold[0])
                .setPositiveButton(R.string.li_filter_apply, (d, w) -> {
                    int min = Math.min(lo.getValue(), hi.getValue()), max = Math.max(lo.getValue(), hi.getValue());
                    p.edit().putInt("ageMin", min == ProfileFacts.AGE_MIN ? 0 : min).putInt("ageMax", max == ProfileFacts.AGE_MAX ? 0 : max)
                            .putInt("maxKm", km[0]).apply();
                    reload();
                })
                .setNeutralButton(R.string.pf_clear, (d, w) -> { p.edit().clear().apply(); reload(); })
                .setNegativeButton(R.string.up_cancel, null).show();
    }

    private NumberPicker agePicker(LinearLayout row, int value) {
        NumberPicker np = new NumberPicker(a);
        np.setMinValue(ProfileFacts.AGE_MIN); np.setMaxValue(ProfileFacts.AGE_MAX);
        np.setValue(value <= 0 ? ProfileFacts.AGE_MIN : Math.max(ProfileFacts.AGE_MIN, Math.min(ProfileFacts.AGE_MAX, value)));
        np.setWrapSelectorWheel(false);
        np.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(ui.dp(12)); lp.setMarginEnd(ui.dp(12));
        row.addView(np, lp);
        return np;
    }

    // ---------------------------------------------------------------- member search

    private final Runnable doSearch = this::search;

    private void search() {
        if (search == null) return;
        String q = search.getText().toString().trim();
        if (q.startsWith("@")) q = q.substring(1).trim();
        int ticket = ++searchTicket;
        resultsList.removeAllViews();
        if (q.isEmpty()) {
            results.setVisibility(View.GONE);
            stack.setVisibility(View.VISIBLE);
            updateState();
            return;
        }
        results.setVisibility(View.VISIBLE);
        stack.setVisibility(View.GONE);
        hideLiked();
        updateState();
        View sp = spinner(resultsList);
        final String query = q;
        run(() -> api.search(query, SearchQuery.MEMBERS, null), r -> {
            if (ticket != searchTicket) return;
            resultsList.removeView(sp);
            if (r.members.isEmpty()) { empty(resultsList, R.string.dc_no_members); return; }
            members(query, r, ticket);
        }, e -> {
            if (ticket != searchTicket) return;
            resultsList.removeView(sp);
            empty(resultsList, R.string.dc_no_members).setText(ui.error(e));
        });
    }

    private void members(String query, GroupsApi.SearchResult r, int ticket) {
        for (GroupsApi.SearchResult.MemberHit m : r.members) member(m);
        if (r.nextCursor == null) return;
        Button b = ui.wide(resultsList, R.string.gr_load_more, false, null);
        b.setOnClickListener(v -> {
            b.setEnabled(false);
            run(() -> api.search(query, SearchQuery.MEMBERS, r.nextCursor), next -> {
                if (ticket != searchTicket) return;
                resultsList.removeView(b);
                members(query, next, ticket);
            }, e -> { b.setEnabled(true); ui.toast(ui.error(e)); });
        });
    }

    private void member(GroupsApi.SearchResult.MemberHit m) {
        GroupsApi.Profile p = m.profile;
        if (p == null || p.key() == null) return;
        LinearLayout c = ui.tapCard(resultsList, v -> open(new GroupsMemberProfile(tab, p.key())));
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        View av = SocialUi.avatar(ui, p, 44);
        c.addView(av);
        LinearLayout text = ui.vertical();
        text.setPaddingRelative(ui.dp(12), 0, 0, 0);
        c.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        TextView n = ui.text(text, p.name, 16, ui.cText);
        n.setTypeface(null, Typeface.BOLD);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        if (p.handle != null && !p.handle.isEmpty()) ui.muted(text, "@" + p.handle);
        if (m.bio != null && !m.bio.trim().isEmpty()) {
            TextView b = ui.text(text, m.bio.trim(), 13, ui.cText);
            b.setMaxLines(1); b.setEllipsize(TextUtils.TruncateAt.END);
        }
    }
}
