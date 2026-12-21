package com.sneakersdance.dgtempo;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/**
 * Receives sneakersdance.com's pushes (data-only, see PushText) and shows them as notifications in
 * the member's language. A newer push for the same conversation or post replaces the older one
 * (same tag). A message push for the conversation open on screen is not shown.
 */
public final class PushService extends FirebaseMessagingService {

    /** Firebase made a new token (first start, reinstall, rotation): the site needs it. Already off the main thread. */
    @Override public void onNewToken(String token) {
        Push.send(this, token);
    }

    @Override public void onMessageReceived(RemoteMessage msg) {
        if (!Push.enabled(this) || !new Account(this).signedIn()) return;
        Context l = Lang.localized(this);
        Map<String, String> data = msg.getData();
        PushText p = PushText.from(data, l::getString);
        if (p == null) return;
        if (p.conversationId != null && p.conversationId.equals(MessagesConversation.openId)) return;   // reading it right now
        if ("chat_mention".equals(p.kind) && p.chatSlug != null && p.chatSlug.equals(GroupsChat.openSlug)) return;   // in that chat right now
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        Push.channels(this);

        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        for (Map.Entry<String, String> e : p.extras().entrySet()) open.putExtra(e.getKey(), e.getValue());
        PendingIntent tap = PendingIntent.getActivity(this, p.requestCode(), open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, p.channel)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(p.title)
                .setContentText(p.text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(p.text))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .setCategory(PushText.CH_MESSAGES.equals(p.channel) ? NotificationCompat.CATEGORY_MESSAGE : NotificationCompat.CATEGORY_SOCIAL)
                .setPriority(PushText.CH_MESSAGES.equals(p.channel) ? NotificationCompat.PRIORITY_HIGH : NotificationCompat.PRIORITY_DEFAULT);
        try { NotificationManagerCompat.from(this).notify(p.tag, 0, b.build()); }
        catch (SecurityException ignored) {}          // permission taken away between the check and here
    }
}
