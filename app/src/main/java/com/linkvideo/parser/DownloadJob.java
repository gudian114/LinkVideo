package com.linkvideo.parser;

import android.os.Build;
import android.app.job.JobParameters;
import android.app.job.JobService;

public final class DownloadJob extends JobService implements Downloads.Host {
    private JobParameters current;

    @Override public boolean onStartJob(JobParameters params) {
        if (Build.VERSION.SDK_INT < 34) return false;
        current = params;
        Downloads.get(this).start(this);
        return current != null;
    }

    @Override public boolean onStopJob(JobParameters params) {
        current = null;
        boolean disconnected = Build.VERSION.SDK_INT >= 31
                && params.getStopReason() == JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY;
        Downloads downloads = Downloads.get(this);
        downloads.stopped(this, disconnected);
        return disconnected && downloads.retryWhenOnline();
    }

    @Override public void refresh() {
        if (Build.VERSION.SDK_INT >= 34) {
            setNotification(current, DownloadNotification.ID, DownloadNotification.create(this),
                    JOB_END_NOTIFICATION_POLICY_REMOVE);
        }
    }

    @Override public void drained() {
        jobFinished(current, false);
        current = null;
    }
}
