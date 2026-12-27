package com.linkvideo.parser;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

public final class DownloadService extends Service implements Downloads.Host {
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Downloads.get(this).start(this);
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void refresh() {
        startForeground(DownloadNotification.ID, DownloadNotification.create(this));
    }

    @Override public void drained() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        Downloads.get(this).stopped(this);
        super.onDestroy();
    }
}
