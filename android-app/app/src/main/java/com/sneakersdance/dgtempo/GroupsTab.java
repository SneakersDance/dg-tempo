package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Intent;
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
 * The Groups tab (docs/groups/app.md, phase 1): a header with the notification bell, and a stack of
 * screens below it (home, a group, a post, members, settings, notifications). The tab only exists
 * when /api/v1/me says `features.groups` (MainActivity). The bell's count is polled every 30 s while
 * the tab is on screen and the app in the foreground; never in the background, no push.
 */
final class GroupsTab {
    final Activity a;
    Account acct;              // renewed when the tab is shown: signing in or out happens elsewhere
    GroupsApi api;
    final GroupsUi ui;
    private final FrameLayout content;
    private final ImageButton back;
    private final TextView title, badge;
    private final LinearLayout signedOut;
    private final List<GroupsScreen> stack = new ArrayList<>();
    private boolean shown = false;
    /** The signed-in member's user id, to hide actions on oneself. */
    String myId;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final PollBackoff backoff = new PollBackoff();
    private int pollGen = 0;

    GroupsTab(Activity a, FrameLayout host) {
        this.a = a;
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
        back.setOnClickListener(v -> back());
        head.addView(back, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        title = new TextView(a);
        title.setTextSize(19); title.setTypeface(null, Typeface.BOLD); title.setTextColor(ui.cText);
        title.setSingleLine(true); title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(ui.dp(8), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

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
        root.addView(head);

        content = new FrameLayout(a);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        signedOut = ui.vertical();
        signedOut.setPadding(ui.dp(12), ui.dp(16), ui.dp(12), 0);
        ui.text(signedOut, a.getString(R.string.gr_signed_out), 14, ui.cText);
        ui.wide(signedOut, R.string.me_login, true, v -> a.startActivity(new Intent(a, AccountActivity.class)));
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
        if (stack.isEmpty()) push(new GroupsHome(this));
        else { showTop(); top().onReturn(); }
        if (myId == null) new Thread(() -> {
            try {
                org.json.JSONObject p = acct.me().optJSONObject("profile");
                String id = GroupsApi.str(p, "id");
                a.runOnUiThread(() -> myId = id);
            } catch (Account.ApiError ignored) {}
        }, "groups-me").start();
        backoff.reset();
        startPolling(0);
    }

    /** The tab left the screen, or the app went to the background: stop polling. */
    void onHide() {
        shown = false;
        pollGen++;
        h.removeCallbacksAndMessages(null);
    }

    /** Signed out, or groups were switched off: back to the start. */
    void closed(Account.ApiError e) {
        if ("UNAUTHORIZED".equals(e.code)) { clear(); signedOut.setVisibility(View.VISIBLE); showTop(); onHide(); }
    }

    private void clear() {
        for (GroupsScreen s : stack) s.alive = false;
        stack.clear();
        myId = null;
    }

    // ---------------------------------------------------------------- the stack

    private GroupsScreen top() { return stack.get(stack.size() - 1); }

    void push(GroupsScreen s) {
        stack.add(s);
        showTop();
    }

    /** Replaces the top screen (e.g. Create group → the new group). */
    void replace(GroupsScreen s) {
        if (!stack.isEmpty()) stack.remove(stack.size() - 1).alive = false;
        push(s);
    }

    void pop() {
        if (stack.size() <= 1) return;
        stack.remove(stack.size() - 1).alive = false;
        showTop();
        top().onReturn();
    }

    /** Back to the Groups home, reloaded (after leaving or deleting a group). */
    void popToRoot() {
        while (stack.size() > 1) stack.remove(stack.size() - 1).alive = false;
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
    void markStale() { for (GroupsScreen s : stack) s.stale = true; if (!stack.isEmpty()) top().stale = false; }

    private void showTop() {
        content.removeAllViews();
        if (stack.isEmpty()) {
            content.addView(signedOut, new FrameLayout.LayoutParams(-1, -1));
            title.setText(R.string.tab_groups);
            back.setVisibility(View.GONE);
            return;
        }
        GroupsScreen s = top();
        View v = s.view();
        if (v.getParent() != null) ((android.view.ViewGroup) v.getParent()).removeView(v);
        content.addView(v, new FrameLayout.LayoutParams(-1, -1));
        title.setText(s.title());
        back.setVisibility(stack.size() > 1 ? View.VISIBLE : View.GONE);
    }

    /** The screen's title changed (e.g. the group loaded). */
    void retitle(GroupsScreen s) { if (!stack.isEmpty() && top() == s) title.setText(s.title()); }

    private void openNotifications() {
        if (!acct.signedIn()) return;
        if (!stack.isEmpty() && top() instanceof GroupsNotifications) { top().reload(); return; }
        push(new GroupsNotifications(this));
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
            try { n = api.unreadCount(); next = backoff.success(); }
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
