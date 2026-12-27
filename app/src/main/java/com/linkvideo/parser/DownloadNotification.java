package com.linkvideo.parser;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;

import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.State;
import java.util.Collections;

public final class DownloadNotification extends BroadcastReceiver {
    static final int ID = 3101;
    private static final String CHANNEL = "downloads";

    static Notification create(Context context) {
        context = LocalizedActivity.localized(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, context.getString(R.string.channel_download),
                    NotificationManager.IMPORTANCE_LOW));
        }
        Item first = null;
        int count = 0;
        for (Item task : Downloads.get(context).items()) {
            if (!task.active()) continue;
            count++;
            if (first == null || first.state != State.RUNNING) first = task;
        }
        PendingIntent open = PendingIntent.getActivity(context, 0,
                MainActivity.downloadsIntent(context), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_download_queue).setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(open).setShowWhen(false).setCategory(Notification.CATEGORY_PROGRESS);
        if (first == null) return builder.setContentTitle(context.getString(R.string.finishing)).build();
        int percent = first.progress == null ? -1 : first.progress.percent();
        String detail = DownloadText.status(context, first);
        String kind = DownloadText.kind(context, first);
        if (first.albumKey != null) {
            Gallery group = new Gallery(Downloads.get(context).album(first.albumKey));
            if (group.items.size() > 1) {
                percent = group.percent();
                detail = DownloadText.group(context, group);
                kind = context.getString(R.string.gallery_label, group.items.size());
            }
        }
        return builder.setContentTitle(context.getString(R.string.notification_title, count, kind, first.title))
                .setContentText(detail).setStyle(new Notification.BigTextStyle().bigText(detail))
                .setProgress(100, Math.max(0, percent), percent < 0)
                .addAction(action(context, first, context.getString(R.string.pause), "pause"))
                .addAction(action(context, first, context.getString(android.R.string.cancel), "cancel"))
                .addAction(new Notification.Action.Builder((Icon) null, context.getString(R.string.downloads_title), open).build())
                .build();
    }

    private static Notification.Action action(Context context, Item item, String label, String action) {
        Intent intent = new Intent(context, DownloadNotification.class).setAction(action)
                .setData(Uri.parse("linkvideo://download/" + item.id));
        PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder((Icon) null, label, pending).build();
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (intent.getData() == null) return;
        Downloads downloads = Downloads.get(context);
        Item item = downloads.find(intent.getData().getLastPathSegment());
        if (item == null || !item.active()) return;
        if ("pause".equals(intent.getAction()) || "cancel".equals(intent.getAction())) {
            java.util.List<Item> tasks = item.albumKey == null ? Collections.singletonList(item)
                    : downloads.album(item.albumKey);
            if (item.albumKey != null) tasks.removeIf(child -> !child.active());
            downloads.apply(tasks, "pause".equals(intent.getAction())
                    ? Downloads.Action.PAUSE : Downloads.Action.CANCEL);
        }
    }
}
