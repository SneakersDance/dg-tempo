package com.sneakersdance.dgtempo;

/**
 * What each part of a row in the bell's list opens (website docs/social/api.md, "Notifications: who
 * did it"): the row itself, the avatar(s), and the "and N others" part of a grouped like. Pure Java,
 * no android.*, so it is unit tested (NotifTapsTest).
 */
final class NotifTaps {
    private NotifTaps() {}

    enum Open { CONVERSATION, CHAT, VIDEO, MOMENT, POST, PROFILE, GROUP, LIKERS, NONE }

    static boolean isLike(String kind) { return "video_like".equals(kind) || "moment_like".equals(kind); }

    /** The item a social notification points at: "tempo" or "moments", or null. */
    static String targetKind(GroupsApi.Notification n) {
        if (n.targetId == null) return null;
        if (SocialApi.MOMENTS.equals(n.targetKind) || SocialApi.TEMPO.equals(n.targetKind)) return n.targetKind;
        if (n.targetKind == null && n.kind != null && n.kind.startsWith("moment")) return SocialApi.MOMENTS;
        if (n.targetKind == null && n.kind != null && n.kind.startsWith("video")) return SocialApi.TEMPO;
        return null;
    }

    /** The actor's profile key: their handle, or their user id when they have none (older accounts). */
    static String actorHandle(GroupsApi.Notification n) {
        if (n.actor == null) return null;
        String k = n.actor.key();
        return k == null || k.trim().isEmpty() ? null : k;
    }

    /** The row, outside the avatars and the name. A follow opens the follower, before anything else can catch it. */
    static Open row(GroupsApi.Notification n) {
        if ("followed".equals(n.kind)) return actorHandle(n) != null ? Open.PROFILE : Open.NONE;
        if ("message_request".equals(n.kind) && n.conversationId != null) return Open.CONVERSATION;
        if (PushText.chatFor(n.kind, n.groupSlug) != null) return Open.CHAT;
        if (PushText.isSocial(n.kind)) {
            String tk = targetKind(n);
            if (SocialApi.TEMPO.equals(tk)) return Open.VIDEO;
            if (SocialApi.MOMENTS.equals(tk)) return Open.MOMENT;
        }
        if (n.postId != null) return Open.POST;
        if (n.tempoVideoId != null) return Open.VIDEO;
        if (n.groupSlug != null) return Open.GROUP;
        return Open.NONE;
    }

    /** The avatar(s): the likers list for a like by more than one member, else the actor's profile. */
    static Open avatars(GroupsApi.Notification n) {
        if (isLike(n.kind) && targetKind(n) != null && (n.actorCount > 1 || n.recentActors.size() > 1)) return Open.LIKERS;
        return actorHandle(n) != null ? Open.PROFILE : Open.NONE;
    }

    /** "and N others": the likers list (grouped likes only). */
    static Open others(GroupsApi.Notification n) {
        return isLike(n.kind) && targetKind(n) != null && n.actorCount > 1 ? Open.LIKERS : Open.NONE;
    }

    /** The Follow back button: on a follow from someone with a handle. */
    static boolean followBack(GroupsApi.Notification n) { return "followed".equals(n.kind) && actorHandle(n) != null; }

    /** Up to 3 avatars, newest first: recentActors, else the actor (an older server sends no list). */
    static java.util.List<GroupsApi.Profile> avatarList(GroupsApi.Notification n) {
        java.util.List<GroupsApi.Profile> out = new java.util.ArrayList<>();
        for (GroupsApi.Profile p : n.recentActors) { if (p != null && out.size() < 3) out.add(p); }
        if (out.isEmpty() && n.actor != null) out.add(n.actor);
        return out;
    }

    /** Where `who` sits in the sentence: {start, end}, or null. */
    static int[] whoRange(String text, String who) {
        if (text == null || who == null || who.isEmpty()) return null;
        int i = text.indexOf(who);
        return i < 0 ? null : new int[]{i, i + who.length()};
    }

    /**
     * "and 4 others" in "Ann and 4 others liked your video.", in any language: from the end of `who`
     * to the end of the number of others and the word after it (with a space: "others", "weiteren";
     * without one, as in Chinese or Japanese, the one counter character: 人, 位). Null when the
     * sentence has no such number (a single like).
     */
    static int[] othersRange(String text, String who, int count) {
        if (count <= 1) return null;
        int[] w = whoRange(text, who);
        if (w == null) return null;
        String num = String.valueOf(count - 1);
        int at = text.indexOf(num, w[1]);
        while (at >= 0 && (Character.isDigit(text.charAt(at - 1 < 0 ? 0 : at - 1)) && at > w[1]
                || at + num.length() < text.length() && Character.isDigit(text.charAt(at + num.length())))) at = text.indexOf(num, at + 1);
        if (at < 0) return null;
        int start = w[1];
        while (start < at && Character.isWhitespace(text.charAt(start))) start++;
        int end = at + num.length();
        if (end < text.length() && Character.isWhitespace(text.charAt(end))) {
            int k = end;
            while (k < text.length() && Character.isWhitespace(text.charAt(k))) k++;
            int e2 = k;
            while (e2 < text.length() && Character.isLetter(text.charAt(e2))) e2++;
            if (e2 > k) end = e2;
        } else if (end < text.length() && Character.isLetter(text.charAt(end))) end++;
        return new int[]{start, end};
    }
}
