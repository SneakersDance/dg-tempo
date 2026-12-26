package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;

/**
 * One screen inside the Groups tab (home, a group, a post, …). Screens stack inside the tab, so the
 * armed STOP bar above stays visible on all of them (app-navigation.md). Work runs off the main
 * thread; answers for a screen that was closed are dropped.
 */
abstract class GroupsScreen {
    final GroupsTab tab;
    final GroupsUi ui;
    final Activity a;
    final GroupsApi api;
    boolean alive = true;
    /** Something changed further down the stack: reload when shown again. */
    boolean stale = false;
    private View root;
    LinearLayout body;
    private int generation = 0;

    GroupsScreen(GroupsTab tab) { this.tab = tab; ui = tab.ui; a = tab.a; api = tab.api; }

    abstract CharSequence title();

    /** Likes, comments, Moments and Nearby (docs/social). */
    SocialApi social() { return new SocialApi(tab.acct); }

    /** Fills `body` (empty when called). */
    abstract void load();

    View view() {
        if (root == null) { root = make(); reload(); }
        return root;
    }

    /** Default: a scrolling column. */
    View make() {
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        body = ui.vertical();
        body.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(16));
        sv.addView(body);
        return sv;
    }

    void reload() { generation++; body.removeAllViews(); load(); }

    /** Back on top after the screen above closed. */
    void onReturn() { if (stale) { stale = false; reload(); } }

    /** On screen now (top of a tab that is shown, app in the foreground). May be called twice. */
    void onForeground() {}

    /** Covered by another screen, its tab left, or the app went to the background. May be called twice. */
    void onBackground() {}

    /** Taken off the stack for good. */
    void onClosed() {}

    interface Work<T> { T run() throws Account.ApiError; }

    /** Runs `w` off the main thread, then `ok` on it; errors become a toast in the player's language. */
    <T> void run(Work<T> w, Consumer<T> ok) { run(w, ok, e -> ui.toast(ui.error(e))); }

    <T> void run(Work<T> w, Consumer<T> ok, Consumer<Account.ApiError> fail) {
        final int gen = generation;
        new Thread(() -> {
            try {
                T r = w.run();
                a.runOnUiThread(() -> { if (alive && gen == generation && !a.isDestroyed()) ok.accept(r); });
            } catch (Account.ApiError e) {
                a.runOnUiThread(() -> {
                    if (!alive || a.isDestroyed()) return;
                    if ("UNAUTHORIZED".equals(e.code) || "GROUPS_CLOSED".equals(e.code)) tab.closed(e);
                    if (gen == generation) fail.accept(e);
                });
            } catch (RuntimeException e) {
                android.util.Log.w("Groups", "screen work failed", e);
                a.runOnUiThread(() -> { if (alive) ui.toast(R.string.acct_err_generic); });
            }
        }, "groups").start();
    }

    /**
     * A form's Save / Publish: the button says "Saving…" while the work runs, and the answer is never
     * dropped. If the member went back before it came, the screens below reload and a toast says
     * whether it worked (a reload or a closed screen used to swallow it: no transition, no message).
     */
    <T> void submit(android.widget.Button b, Work<T> w, Consumer<T> ok, Consumer<Account.ApiError> fail) {
        final CharSequence label = b.getText();
        b.setEnabled(false);
        b.setText(R.string.gr_saving);
        new Thread(() -> {
            T r = null; Account.ApiError err = null; boolean broke = false;
            try { r = w.run(); }
            catch (Account.ApiError e) { err = e; }
            catch (Throwable t) { android.util.Log.w("Groups", "submit failed", t); broke = true; }
            final T res = r; final Account.ApiError e = err; final boolean bad = broke;
            a.runOnUiThread(() -> {
                if (a.isDestroyed()) return;
                if (!alive) {                                   // went back meanwhile: still tell them
                    if (e == null && !bad) { tab.markAllStale(); ui.toast(R.string.acct_saved); }
                    else ui.toast(bad ? a.getString(R.string.acct_err_generic) : ui.error(e));
                    return;
                }
                b.setText(label);
                b.setEnabled(true);
                if (bad) { ui.toast(R.string.acct_err_generic); return; }
                if (e != null) {
                    if ("UNAUTHORIZED".equals(e.code) || "GROUPS_CLOSED".equals(e.code)) tab.closed(e);
                    fail.accept(e);
                    return;
                }
                ok.accept(res);
            });
        }, "groups-submit").start();
    }

    /** An action that changes something, then reloads this screen. */
    void act(Runnable0 w, Runnable after) {
        run(() -> { w.run(); return Boolean.TRUE; }, x -> { tab.markStale(); if (after != null) after.run(); else reload(); });
    }

    interface Runnable0 { void run() throws Account.ApiError; }

    /** A spinner in `parent` until the answer comes. */
    View spinner(LinearLayout parent) {
        ProgressBar p = new ProgressBar(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = ui.dp(24);
        parent.addView(p, lp);
        return p;
    }

    /** The error in place of the content, with Try again. */
    void failed(LinearLayout parent, Account.ApiError e) {
        parent.removeAllViews();
        TextView t = ui.text(parent, ui.error(e), 14, ui.cMuted);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, ui.dp(24), 0, ui.dp(8));
        Button b = ui.wide(parent, R.string.gr_retry, false, v -> reload());
        b.setVisibility(View.VISIBLE);
    }

    TextView empty(LinearLayout parent, int res) {
        TextView t = ui.text(parent, a.getString(res), 14, ui.cMuted);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, ui.dp(20), 0, ui.dp(20));
        return t;
    }

    void open(GroupsScreen s) { tab.push(s); }

    interface PageFetch<T> { GroupsApi.Page<T> get(String cursor) throws Account.ApiError; }

    /**
     * A paged list in `list`: the first page, then "Load more" for each next page (`?cursor=`).
     * `first` sees the first page before its items are drawn (e.g. for pinned posts).
     */
    <T> void pages(LinearLayout list, PageFetch<T> f, java.util.function.BiConsumer<LinearLayout, T> render,
                   Consumer<GroupsApi.Page<T>> first, int emptyRes) {
        View sp = spinner(list);
        run(() -> f.get(null), p -> {
            list.removeView(sp);
            if (first != null) first.accept(p);
            if (p.items.isEmpty() && p.pinned.isEmpty() && emptyRes != 0) empty(list, emptyRes);
            more(list, f, render, p);
        }, e -> failed(list, e));
    }

    private <T> void more(LinearLayout list, PageFetch<T> f, java.util.function.BiConsumer<LinearLayout, T> render, GroupsApi.Page<T> p) {
        for (T t : p.items) render.accept(list, t);
        if (p.nextCursor == null) return;
        Button b = ui.wide(list, R.string.gr_load_more, false, null);
        b.setOnClickListener(v -> {
            b.setEnabled(false);
            run(() -> f.get(p.nextCursor), next -> { list.removeView(b); more(list, f, render, next); }, e -> { b.setEnabled(true); ui.toast(ui.error(e)); });
        });
    }
}
