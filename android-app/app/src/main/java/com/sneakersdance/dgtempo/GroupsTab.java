package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The Groups tab (docs/groups/app.md, phase 1): a header (search; the notification bell only while
 * Messages is off, else it lives in the Messages tab), and a stack of
 * screens below it (home, a group, a post, members, settings, notifications). The tab only exists
 * when /api/v1/me says `features.groups` (MainActivity). The bell's count is polled every 30 s while
 * the tab is on screen and the app in the foreground, never in the background; pushes (PushService)
 * cover the rest.
 *
 * The same class is the Messages tab (phase 2, `messages` true): the header has the bell (likes,
 * follows, comments, requests: since 2026-12-27) and the message-settings gear, the stack starts at
 * the conversation lists, and the bottom bar's badge (unread messages + requests + unread
 * notifications) is polled every 30 s while the app is in the foreground.
 */
final class GroupsTab {
    /** Whether the site has messages switched on (MainActivity sets it from /api/v1/me): shows "Message" on listings. */
    static boolean messagesOn = false;
    /** Whether the site has community pictures and video switched on (`features.media`): shows the media pickers. */
    static boolean mediaOn = false;
    /** `momentsEnabled` and `nearbyEnabled` from /api/v1/features: the Moments row on Me, Nearby in Messages. */
    static boolean momentsOn = false, nearbyOn = false;

    final boolean messages;
    /** The Moments stack (MomentsActivity): starts at the feed. */
    final boolean moments;
    final Activity a;
    Account acct;              // renewed when the tab is shown: signing in or out happens elsewhere
    GroupsApi api;
    final GroupsUi ui;
    private final FrameLayout content;
    private final ImageButton back;
    private final TextView title, badge;
    /** The bell (with its badge): in the Messages tab, or here in Groups when Messages is off (MainActivity.applyCommunityTabs). */
    private final View bellView;
    private boolean bellOn;
    private final LinearLayout signedOut;
    private final List<GroupsScreen> stack = new ArrayList<>();
    private boolean shown = false;
    /** The signed-in member's user id, to hide actions on oneself. */
    String myId;
    /** My @handle (without @), for highlighting mentions in group chats; null until known. */
    String myHandle;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final PollBackoff backoff = new PollBackoff();
    private int pollGen = 0;
    /** The screen on show, for its foreground / background hooks. */
    private GroupsScreen showing;

    // The Messages badge on the bottom bar.
    private final Handler bh = new Handler(Looper.getMainLooper());
    private final PollBackoff badgeBackoff = new PollBackoff();
    private int badgeGen = 0;
    private boolean badgeOn = false;
    /** The next badge poll asks the server even if the shared answer is recent (something was just read). */
    private boolean badgeNow = false;
    /** The Discover tab (2026-12-27: where Groups was on the bottom bar): starts at Discover, no header search. */
    final boolean discover;
    /** Its own activity (Groups opened from the Me tab): back on the first screen closes it. */
    boolean standalone;
    /** The first screen instead of the usual one (MomentsActivity: Following, My profile, Edit profile). */
    java.util.function.Function<GroupsTab, GroupsScreen> start;

    /** Gets unread + requests for the bottom bar; null in the Groups tab. */
    java.util.function.IntConsumer onMessageCount;

    GroupsTab(Activity a, FrameLayout host) { this(a, host, false); }

    GroupsTab(Activity a, FrameLayout host, boolean messages) { this(a, host, messages, false); }

    GroupsTab(Activity a, FrameLayout host, boolean messages, boolean moments) { this(a, host, messages, moments, false); }

    GroupsTab(Activity a, FrameLayout host, boolean messages, boolean moments, boolean discover) {
        this.a = a;
        this.messages = messages;
        this.moments = moments && !messages;
        this.discover = discover && !messages && !moments;
        if (messages) messagesTab = new java.lang.ref.WeakReference<>(this);
        acct = new Account(a);
        api = new GroupsApi(acct);
        ui = new GroupsUi(a);

        LinearLayout root = ui.vertical();
        host.addView(root, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(ui.dp(4), ui.dp(6), ui.dp(8), ui.dp(4));
        back = new ImageButton(a);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(ui.cText);
        back.setBackgroundResource(android.R.drawable.list_selector_background);
        back.setContentDescription(a.getString(R.string.vid_back));
        back.setOnClickListener(v -> { if (!back() && (this.moments || standalone)) a.finish(); });
        head.addView(back, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        title = new TextView(a);
        title.setTextSize(19); title.setTypeface(null, Typeface.BOLD); title.setTextColor(ui.cText);
        title.setSingleLine(true); title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(ui.dp(8), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        ImageButton searchBtn = new ImageButton(a);
        searchBtn.setImageResource(R.drawable.ic_search);
        searchBtn.setColorFilter(ui.cText);
        searchBtn.setBackgroundResource(R.drawable.bg_btn_ghost);
        searchBtn.setContentDescription(a.getString(R.string.gr_search));
        searchBtn.setOnClickListener(v -> openSearch());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44));
        slp.setMarginEnd(ui.dp(4));
        head.addView(searchBtn, slp);
        if (this.discover) searchBtn.setVisibility(View.GONE);     // Discover has its own member search

        FrameLayout bell = new FrameLayout(a);
        ImageButton bellBtn = new ImageButton(a);
        bellBtn.setImageResource(R.drawable.ic_bell);
        bellBtn.setColorFilter(ui.cText);
        bellBtn.setBackgroundResource(R.drawable.bg_btn_ghost);
        bellBtn.setOnClickListener(v -> openNotifications());
        bell.addView(bellBtn, new FrameLayout.LayoutParams(ui.dp(44), ui.dp(44), Gravity.CENTER));
        badge = new TextView(a);
        badge.setTextSize(10); badge.setTypeface(null, Typeface.BOLD); badge.setTextColor(ui.cBg);
        badge.setGravity(Gravity.CENTER);
        badge.setMinWidth(ui.dp(18));
        badge.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ui.cDanger); bg.setCornerRadius(ui.dp(9));
        badge.setBackground(bg);
        badge.setVisibility(View.GONE);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bell.addView(badge, new FrameLayout.LayoutParams(-2, ui.dp(18), Gravity.TOP | Gravity.END));
        head.addView(bell, new LinearLayout.LayoutParams(ui.dp(52), ui.dp(48)));
        bellBtn.setContentDescription(a.getString(R.string.gr_notifications));
        bellView = bell;
        bellOn = messages;                 // MainActivity moves it to Groups when Messages is off
        bell.setVisibility(bellOn ? View.VISIBLE : View.GONE);
        if (messages) {                    // message settings: the gear beside the bell
            ImageButton gear = new ImageButton(a);
            gear.setImageResource(R.drawable.ic_gear);
            gear.setColorFilter(ui.cText);
            gear.setBackgroundResource(R.drawable.bg_btn_ghost);
            gear.setContentDescription(a.getString(R.string.msg_settings));
            gear.setOnClickListener(v -> openMessageSettings());
            head.addView(gear, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        }
        root.addView(head);

        content = new FrameLayout(a);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        signedOut = ui.vertical();
        signedOut.setPadding(ui.dp(12), ui.dp(16), ui.dp(12), 0);
        ui.text(signedOut, a.getString(messages ? R.string.msg_signed_out : this.discover ? R.string.dc_signed_out : R.string.gr_signed_out), 14, ui.cText);
        ui.wide(signedOut, R.string.me_login, true, v -> MainActivity.openAccount(a));
        content.addView(signedOut, new FrameLayout.LayoutParams(-1, -1));
    }

    // ---------------------------------------------------------------- shown / hidden

    /** The tab came on screen (or the app came back with it shown). */
    void onShow() {
        if (shown) return;
        shown = true;
        Account fresh = new Account(a);
        if (fresh.signedIn() != acct.signedIn() || !fresh.signedIn()) clear();
        if (stack.isEmpty()) { acct = fresh; api = new GroupsApi(acct); }
        boolean in = acct.signedIn();
        signedOut.setVisibility(in ? View.GONE : View.VISIBLE);
        if (!in) { clear(); showTop(); return; }
        if (stack.isEmpty()) push(start != null ? start.apply(this) : messages ? new MessagesHome(this) : moments ? new MomentsScreen(this) : discover ? new DiscoverScreen(this) : new GroupsHome(this));
        else { showTop(); top().onReturn(); }
        if (myId == null) new Thread(() -> {
            try {
                org.json.JSONObject p = acct.me().optJSONObject("profile");
                String id = GroupsApi.str(p, "id"), handle = GroupsApi.str(p, "handle");
                a.runOnUiThread(() -> { myId = id; myHandle = handle; });
            } catch (Account.ApiError ignored) {}
        }, "groups-me").start();
        if (showing != null) showing.onForeground();
        if (!bellOn) return;               // the Messages badge is polled on its own (startBadge)
        backoff.reset();
        startPolling(0);
    }

    /** Shows or hides the bell here (it lives in Messages; in Groups only when Messages is off). */
    void setBell(boolean on) {
        if (on == bellOn) return;
        bellOn = on;
        bellView.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on && shown) { backoff.reset(); startPolling(0); }
        else if (!on) { pollGen++; h.removeCallbacksAndMessages(null); }
    }

    boolean hasBell() { return bellOn; }

    /**
     * Signed in, out or as someone else (Session, via MainActivity): every screen is stale, so the
     * stack starts again for the new account; shown now, it reloads at once.
     */
    void onSessionChanged() {
        boolean was = shown;
        onHide();
        clear();
        acct = new Account(a);
        api = new GroupsApi(acct);
        signedOut.setVisibility(acct.signedIn() ? View.GONE : View.VISIBLE);
        showTop();
        if (was) onShow();
    }

    /** The tab left the screen, or the app went to the background: stop polling. */
    void onHide() {
        boolean was = shown;
        shown = false;
        pollGen++;
        h.removeCallbacksAndMessages(null);
        if (was && showing != null) showing.onBackground();
    }

    boolean shown() { return shown; }

    /** Signed out, or groups were switched off: back to the start. */
    void closed(Account.ApiError e) {
        if ("UNAUTHORIZED".equals(e.code)) { clear(); signedOut.setVisibility(View.VISIBLE); showTop(); onHide(); }
    }

    private void clear() {
        for (GroupsScreen s : stack) { s.alive = false; s.onClosed(); }
        showing = null;
        stack.clear();
        myId = null; myHandle = null;
    }

    // ---------------------------------------------------------------- the stack

    private GroupsScreen top() { return stack.get(stack.size() - 1); }

    private void close(GroupsScreen s) {
        s.alive = false;
        if (s == showing) showing = null;
        s.onClosed();
    }

    /** Back to the first screen (the tab's own button tapped again, or a notification opened). */
    void popAll() {
        while (stack.size() > 1) close(stack.remove(stack.size() - 1));
        showTop();
        if (!stack.isEmpty()) top().onReturn();
    }

    void push(GroupsScreen s) {
        stack.add(s);
        showTop();
    }

    /** Replaces the top screen (e.g. Create group → the new group). */
    void replace(GroupsScreen s) {
        if (!stack.isEmpty()) close(stack.remove(stack.size() - 1));
        push(s);
    }

    void pop() {
        if (stack.size() <= 1) return;
        close(stack.remove(stack.size() - 1));
        showTop();
        top().onReturn();
    }

    /** Back to the Groups home, reloaded (after leaving or deleting a group). */
    void popToRoot() {
        while (stack.size() > 1) close(stack.remove(stack.size() - 1));
        markStale();
        showTop();
        if (!stack.isEmpty()) top().onReturn();
    }

    /** System back or the header arrow: true when it closed a Groups screen. */
    boolean back() {
        if (stack.size() <= 1) return false;
        pop();
        return true;
    }

    /** Everything below the top reloads when shown again. */
    /** Every screen reloads when shown again (an answer that came after its screen closed). */
    void markAllStale() { for (GroupsScreen s : stack) s.stale = true; if (!stack.isEmpty() && shown) top().onReturn(); }

    void markStale() { for (GroupsScreen s : stack) s.stale = true; if (!stack.isEmpty()) top().stale = false; }

    private void showTop() {
        content.removeAllViews();
        GroupsScreen next = stack.isEmpty() ? null : top();
        if (next != showing) {
            if (showing != null && shown) showing.onBackground();
            showing = next;
            if (next != null && shown) next.onForeground();
        }
        if (stack.isEmpty()) {
            content.addView(signedOut, new FrameLayout.LayoutParams(-1, -1));
            title.setText(messages ? R.string.tab_messages : moments ? R.string.so_moments : discover ? R.string.dc_title : R.string.tab_groups);
            back.setVisibility(View.GONE);
            return;
        }
        GroupsScreen s = top();
        View v = s.view();
        if (v.getParent() != null) ((android.view.ViewGroup) v.getParent()).removeView(v);
        content.addView(v, new FrameLayout.LayoutParams(-1, -1));
        title.setText(s.title());
        back.setVisibility(stack.size() > 1 || moments || standalone ? View.VISIBLE : View.GONE);   // Moments is its own screen: back leaves it
    }

    /** The screen's title changed (e.g. the group loaded). */
    void retitle(GroupsScreen s) { if (!stack.isEmpty() && top() == s) title.setText(s.title()); }

    /** A tapped push: this screen on top of the tab's first one (MainActivity has shown the tab). */
    void openFromPush(GroupsScreen s) {
        if (!acct.signedIn() || stack.isEmpty()) return;
        popAll();
        push(s);
    }

    void openNotifications() {
        if (!acct.signedIn()) return;
        if (!stack.isEmpty() && top() instanceof GroupsNotifications) { top().reload(); return; }
        push(new GroupsNotifications(this));
    }

    /** The header's magnifying glass: Search on top (once); in Messages, Discover (docs/social/discover.md). */
    void openSearch() {
        if (!acct.signedIn() || stack.isEmpty()) return;
        if (messages) { if (!(top() instanceof DiscoverScreen)) push(new DiscoverScreen(this)); return; }
        if (top() instanceof GroupsSearch) return;
        push(new GroupsSearch(this));
    }

    private void openMessageSettings() {
        if (!acct.signedIn()) return;
        if (!stack.isEmpty() && top() instanceof MessagesSettings) return;
        push(new MessagesSettings(this));
    }

    // ---------------------------------------------------------------- the Messages badge

    /** The app came to the foreground with Messages switched on: poll the badge every 30 s. */
    void startBadge() {
        if (!messages || badgeOn) return;
        badgeOn = true;
        badgeBackoff.reset();
        final int gen = ++badgeGen;
        bh.removeCallbacksAndMessages(null);
        bh.post(() -> pollBadge(gen));
    }

    void stopBadge() {
        badgeOn = false;
        badgeGen++;
        bh.removeCallbacksAndMessages(null);
    }

    /** The Messages tab, for screens in either tab that change its badge. */
    private static java.lang.ref.WeakReference<GroupsTab> messagesTab = new java.lang.ref.WeakReference<>(null);

    /** A conversation was read or a request answered, in this tab or the other: ask for the badge now. */
    void refreshMessageBadge() {
        GroupsTab m = messages ? this : messagesTab.get();
        if (m != null) m.refreshBadge();
    }

    /** Ask now (after reading a conversation or answering a request). */
    void refreshBadge() {
        Badges.invalidate();
        if (!messages || !badgeOn) return;
        badgeNow = true;
        final int gen = ++badgeGen;
        bh.removeCallbacksAndMessages(null);
        bh.post(() -> pollBadge(gen));
    }

    private void pollBadge(int gen) {
        if (gen != badgeGen || !badgeOn) return;
        Account now = new Account(a);
        if (!now.signedIn()) { if (onMessageCount != null) onMessageCount.accept(0); badgeOn = false; return; }
        GroupsApi api = new GroupsApi(now);
        final long maxAge = badgeNow ? 0 : Badges.SHARE_MS;
        badgeNow = false;
        new Thread(() -> {
            long next;
            int n = -1;
            boolean stop = false;
            try {
                long at = System.currentTimeMillis();
                n = Badges.messages(api.badges(), maxAge, at).total();
                // The bell is in this tab: its unread count joins the tab's badge (same shared answer, no extra request).
                try { n += Math.max(0, Badges.notifications(api.badges(), Badges.SHARE_MS, at)); } catch (Account.ApiError ignored) {}
                next = badgeBackoff.success();
            }
            catch (Account.ApiError e) {
                next = badgeBackoff.failure();
                stop = "UNAUTHORIZED".equals(e.code) || "MESSAGES_CLOSED".equals(e.code);
            }
            final long wait = next; final int count = n; final boolean end = stop;
            a.runOnUiThread(() -> {
                if (gen != badgeGen || !badgeOn) return;
                if (count >= 0 && onMessageCount != null) onMessageCount.accept(count);
                if (end) { badgeOn = false; if (onMessageCount != null) onMessageCount.accept(0); return; }
                bh.postDelayed(() -> pollBadge(gen), wait);
            });
        }, "messages-badge").start();
    }

    // ---------------------------------------------------------------- the bell

    void setUnread(int n) {
        badge.setText(n > 99 ? "99+" : String.valueOf(n));
        badge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        ((View) badge.getParent()).setContentDescription(n > 0 ? Lang.str(a, R.string.gr_notifications_n, n) : a.getString(R.string.gr_notifications));
    }

    private void startPolling(long delay) {
        final int gen = ++pollGen;
        h.removeCallbacksAndMessages(null);
        h.postDelayed(() -> poll(gen), delay);
    }

    private void poll(int gen) {
        if (gen != pollGen || !shown) return;
        new Thread(() -> {
            long next;
            int n = -1;
            boolean stop = false;
            try { n = Badges.notifications(api.badges(), Badges.SHARE_MS, System.currentTimeMillis()); next = backoff.success(); }
            catch (Account.ApiError e) {
                next = backoff.failure();
                stop = "UNAUTHORIZED".equals(e.code) || "GROUPS_CLOSED".equals(e.code);
            }
            final long wait = next; final int count = n; final boolean end = stop;
            a.runOnUiThread(() -> {
                if (gen != pollGen || !shown) return;
                if (count >= 0) setUnread(count);
                if (!end) h.postDelayed(() -> poll(gen), wait);
            });
        }, "groups-poll").start();
    }
}
