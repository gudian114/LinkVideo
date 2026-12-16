package com.linkvideo.parser;

import android.os.SystemClock;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Main-thread display shared by the home page and the active batch row. */
final class ParseProgressView implements Runnable {
    private final ProgressBar bar;
    private final TextView value;
    private final TextView status;
    private long started;

    ParseProgressView(ProgressBar bar, TextView value, TextView status) {
        this.bar = bar;
        this.value = value;
        this.status = status;
    }

    void show(int percent) {
        if (percent == VideoParser.WAITING_FOR_WEB) {
            bar.setIndeterminate(true);
            status.setText(R.string.parse_waiting_web);
            started = SystemClock.elapsedRealtime();
            run();
            return;
        }
        stop();
        bar.setProgress(percent);
        value.setText(value.getContext().getString(R.string.parse_percent_value, percent));
        status.setText(percent < 10 ? R.string.parse_identifying
                : percent < 30 ? R.string.parse_fetching
                : percent < 90 ? R.string.loading : R.string.parse_media);
    }

    @Override public void run() {
        long seconds = (SystemClock.elapsedRealtime() - started) / 1000;
        value.setText(value.getContext().getString(R.string.parse_elapsed, seconds));
        value.postDelayed(this, 1000);
    }

    void stop() {
        value.removeCallbacks(this);
        bar.setIndeterminate(false);
    }
}
