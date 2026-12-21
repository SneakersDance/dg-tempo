package com.sneakersdance.dgtempo;

/**
 * Following members (website docs/follows.md): the pure rules the screens share, unit-tested on the
 * JVM (FollowsTest). No android.* here.
 */
final class Follows {
    private Follows() {}

    /** Which list a follow list screen shows. */
    static final int FOLLOWERS = 0, FOLLOWING = 1;

    /**
     * The message for an error from a follow call, or 0 for the usual mapping (GroupsUi.error).
     * BLOCKED here means I blocked them (unblock first), not the messages meaning.
     */
    static int errorRes(String code, String limit) {
        if ("BLOCKED".equals(code)) return R.string.fo_err_blocked;
        if ("LIMIT".equals(code)) {
            if ("following".equals(limit)) return R.string.fo_err_limit;
            if ("rate".equals(limit)) return R.string.fo_err_rate;
        }
        return 0;
    }

    /** Whether the follow controls show on a profile: not on mine, not while I block them. */
    static boolean canFollow(String profileId, String myId, boolean blocked) {
        return !blocked && profileId != null && !profileId.equals(myId);
    }

    /** "Remove" on a row: only in my own followers list, never on myself. */
    static boolean canRemove(int which, boolean ownList, String rowId, String myId) {
        return which == FOLLOWERS && ownList && rowId != null && !rowId.equals(myId);
    }
}
