package com.linkvideo.parser;

import android.content.Context;
import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.Kind;
import com.linkvideo.parser.DownloadQueue.State;
import static com.linkvideo.parser.DownloadProgress.formatBytes;

final class DownloadText {
    static String platform(Context c, String name) {
        if ("哔哩哔哩".equals(name)) return c.getString(R.string.bilibili_name);
        if (!"en".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage())) return name;
        if ("抖音".equals(name)) return "Douyin";
        if ("快手".equals(name)) return "Kuaishou";
        return name;
    }

    static String kind(Context c, Item task) {
        if (task.kind == Kind.IMAGE) return c.getString(R.string.kind_image, task.imageIndex);
        return c.getString(task.kind == Kind.VIDEO ? R.string.kind_video : R.string.kind_cover);
    }

    static String group(Context c, Gallery g) {
        String text = c.getString(R.string.gallery_progress, g.done, g.items.size(), g.running, g.queued, g.pending, g.failed);
        long speed = g.speed();
        return speed > 0 ? text + " · " + c.getString(R.string.queue_rate, formatBytes(speed)) : text;
    }

    static String shortStatus(Context c, Item task) {
        if (task.refreshing) return c.getString(R.string.queue_busy);
        switch (task.state) {
            case WAITING: return c.getString(R.string.queue_waiting);
            case PAUSED: return c.getString(task.inFlight ? R.string.queue_pausing : R.string.queue_paused);
            case NETWORK: return c.getString(R.string.queue_network);
            case VERIFY: return c.getString(R.string.queue_verify);
            case RESTART: return c.getString(R.string.queue_restart);
            case FAILED: return c.getString(R.string.queue_failed);
            case CANCELLED: return c.getString(R.string.queue_canceled);
            case DONE: return c.getString(R.string.queue_done);
            default: return task.progress != null && task.progress.percent() >= 0
                    ? c.getString(R.string.parse_percent_value, task.progress.percent()) : c.getString(R.string.queue_active);
        }
    }

    static String saved(Context c, Item task) {
        if (task.savedBytes <= 0) return "";
        String detail = " · " + c.getString(R.string.queue_saved_bytes, formatBytes(task.savedBytes));
        if (task.expectedBytes > task.savedBytes)
            detail += " · " + c.getString(R.string.queue_remaining, formatBytes(task.expectedBytes - task.savedBytes));
        return detail;
    }

    static String status(Context c, Item task) {
        if (task.refreshing) return shortStatus(c, task);
        if (task.state == State.DONE) return c.getString(R.string.download_saved_path, task.path);
        if (task.state != State.RUNNING) {
            String text = task.state == State.NETWORK ? c.getString(R.string.queue_wait_network) : shortStatus(c, task);
            if (task.needsDecision() || task.state == State.FAILED)
                text += " · " + message(c, task.errorCode, R.string.update_download_failed);
            return text + saved(c, task);
        }
        DownloadProgress p = task.progress;
        if (p == null) return c.getString(R.string.image_download_running);
        switch (p.stage) {
            case REFRESH: return c.getString(R.string.queue_refreshing);
            case RETRY: return c.getString(R.string.queue_retrying);
            case MERGE: return c.getString(R.string.queue_merging);
            case CHECK: return c.getString(R.string.file_check);
            default: break;
        }
        boolean resume = p.stage == DownloadProgress.Stage.RESUME || p.stage == DownloadProgress.Stage.RESUME_AUDIO;
        String text = c.getString(resume ? R.string.resuming : R.string.image_download_running);
        if (p.stage == DownloadProgress.Stage.AUDIO || p.stage == DownloadProgress.Stage.RESUME_AUDIO) text += " · AAC";
        if (p.totalBytes > 0 || p.downloadedBytes > 0) text += " " + p.detail();
        else return c.getString(R.string.queue_connect);
        if (p.totalBytes > p.downloadedBytes)
            text += " · " + c.getString(R.string.queue_remaining, formatBytes(p.totalBytes - p.downloadedBytes));
        if (task.speed > 0) text += " · " + c.getString(R.string.queue_rate, formatBytes(task.speed));
        long seconds = task.secondsLeft();
        if (seconds > 0) text += " · " + c.getString(R.string.queue_eta, seconds / 60, seconds % 60);
        return text;
    }

    static String message(Context c, Exception failure, int fallback) {
        return message(c, MediaError.codeOf(failure), fallback);
    }

    private static String message(Context c, MediaError.Code code, int fallback) {
        switch (code) {
            case RESUME_UNSUPPORTED: return c.getString(R.string.resume_unsupported);
            case RESUME_TRACK: return c.getString(R.string.resume_track);
            case RESUME_VALIDATOR: return c.getString(R.string.resume_validator);
            case RESUME_OVERLAP: return c.getString(R.string.resume_overlap);
            case RESUME_CHANGED: return c.getString(R.string.resume_changed);
            case RESUME_RANGE: return c.getString(R.string.resume_invalid_range);
            case RESUME_METADATA: return c.getString(R.string.resume_no_metadata);
            case VERIFY: return c.getString(R.string.error_verify);
            case CHANGED: return c.getString(R.string.error_changed);
            case NETWORK: return c.getString(R.string.error_network);
            case UNAVAILABLE: return c.getString(R.string.error_private);
            case STORAGE: return c.getString(R.string.error_storage);
            case BAD_LINK: return c.getString(R.string.error_badlink);
            case INCOMPLETE: return c.getString(R.string.error_incomplete);
            case TOO_LARGE: return c.getString(R.string.error_image_size);
            default: return c.getString(fallback);
        }
    }
}
