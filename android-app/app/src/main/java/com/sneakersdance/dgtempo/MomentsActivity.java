package com.sneakersdance.dgtempo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.FrameLayout;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Moments / 动态 as its own screen (opened from the Me tab, a notification or a push): a GroupsTab
 * stack that starts at the feed, so a moment, a profile, the composer and the comments open on top
 * of it like the Groups screens (also who liked a video, from the ♥ count on its rail). Back closes the top screen, then this one.
 */
public final class MomentsActivity extends AppCompatActivity {
    private GroupsTab tab;
    private String openMoment, openProfile, openLikers, likersKind;
    private boolean openComments;
    private String gWhat, gId, gName;

    static void open(Activity a) { a.startActivity(new Intent(a, MomentsActivity.class)); }

    /** A moment (and its comments) on top of the feed. */
    static void openMoment(Activity a, String id, boolean comments) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}")) return;
        a.startActivity(new Intent(a, MomentsActivity.class).putExtra("moment", id).putExtra("comments", comments));
    }

    /** A member's profile (Moments | Videos), e.g. from a video's comments. */
    static void openProfile(Activity a, String handle) {
        if (handle == null || handle.isEmpty()) return;
        a.startActivity(new Intent(a, MomentsActivity.class).putExtra("profile", handle));
    }

    /** Me tab: a screen of its own, without the Moments feed below it (back closes it). */
    static final String FOLLOWING = "following", MY_PROFILE = "me", EDIT_PROFILE = "edit", GROUPS = "groups";

    /**
     * Groups (2026-12-27: moved from the bottom bar to the Me tab, like Moments), optionally with a
     * pushed screen on top: `what` = "post" | "chat" | "conversation" | "notifications", `id` its id.
     */
    static void openGroups(Activity a, String what, String id, String name) {
        a.startActivity(new Intent(a, MomentsActivity.class).putExtra("start", GROUPS)
                .putExtra("gWhat", what).putExtra("gId", id).putExtra("gName", name));
    }

    /** `which`: FOLLOWING, EDIT_PROFILE, or MY_PROFILE with my handle (or user id) in `key`. */
    static void openStart(Activity a, String which, String key) {
        if (MY_PROFILE.equals(which) && (key == null || key.isEmpty())) return;
        a.startActivity(new Intent(a, MomentsActivity.class).putExtra("start", which).putExtra("key", key));
    }

    /** Who liked a video or moment (the ♥ count on a video's rail). `kind`: SocialApi.TEMPO or MOMENTS. */
    static void openLikers(Activity a, String kind, String id) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}")) return;
        a.startActivity(new Intent(a, MomentsActivity.class).putExtra("likersKind", kind).putExtra("likers", id));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout host = new FrameLayout(this);
        host.setBackgroundColor(androidx.core.content.ContextCompat.getColor(this, R.color.bg));
        setContentView(host);
        Ime.fit(getWindow(), host);                   // system bars, and the keyboard below the composer
        String start = getIntent().getStringExtra("start"), key = getIntent().getStringExtra("key");
        if (GROUPS.equals(start)) {
            tab = new GroupsTab(this, host);
            tab.standalone = true;
            tab.setBell(!GroupsTab.messagesOn);      // the bell's home when Messages is off
            gWhat = getIntent().getStringExtra("gWhat"); gId = getIntent().getStringExtra("gId"); gName = getIntent().getStringExtra("gName");
        } else tab = new GroupsTab(this, host, false, true);
        if (FOLLOWING.equals(start)) tab.start = FollowingFeed::new;
        else if (EDIT_PROFILE.equals(start)) tab.start = ProfileEdit::new;
        else if (MY_PROFILE.equals(start) && key != null) tab.start = t -> { GroupsMemberProfile m = new GroupsMemberProfile(t, key); m.own = true; return m; };
        openMoment = getIntent().getStringExtra("moment");
        openProfile = getIntent().getStringExtra("profile");
        openLikers = getIntent().getStringExtra("likers");
        likersKind = SocialApi.MOMENTS.equals(getIntent().getStringExtra("likersKind")) ? SocialApi.MOMENTS : SocialApi.TEMPO;
        openComments = getIntent().getBooleanExtra("comments", false);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { if (!tab.back()) finish(); }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        tab.onShow();
        if (openMoment != null) { tab.openFromPush(new MomentDetail(tab, openMoment, openComments)); openMoment = null; }
        if (openProfile != null) { tab.openFromPush(new GroupsMemberProfile(tab, openProfile)); openProfile = null; }
        if (openLikers != null) { tab.openFromPush(new GroupsLikers(tab, likersKind, openLikers)); openLikers = null; }
        if (gWhat != null) {
            if ("post".equals(gWhat) && gId != null) tab.openFromPush(new GroupsPost(tab, gId));
            else if ("chat".equals(gWhat) && gId != null) tab.openFromPush(new GroupsChat(tab, gId, gName));
            else if ("conversation".equals(gWhat) && gId != null) tab.openFromPush(new MessagesConversation(tab, gId));
            else if ("notifications".equals(gWhat)) tab.openFromPush(new GroupsNotifications(tab));
            gWhat = null;
        }
    }

    @Override protected void onPause() {
        super.onPause();
        tab.onHide();
    }

    @Override protected void onDestroy() {
        if (isFinishing()) tab.onSessionChanged();       // closes every screen (players, uploads not attached)
        super.onDestroy();
    }
}
