package com.linkvideo.parser;

import java.util.Locale;

final class PreviewTime {
    private PreviewTime() { }

    static int durationMs(double parsedSeconds, int mediaMs) {
        if (mediaMs > 0) return mediaMs;
        if (!Double.isFinite(parsedSeconds) || parsedSeconds <= 0) return 0;
        return (int) Math.min(Integer.MAX_VALUE, Math.round(parsedSeconds * 1000));
    }

    static String format(int positionMs, int durationMs) {
        int durationSeconds = Math.max(0, durationMs / 1000);
        int positionSeconds = Math.max(0, positionMs / 1000);
        positionSeconds = Math.min(positionSeconds, durationSeconds);
        return formatPart(positionSeconds) + " / " + formatPart(durationSeconds);
    }

    static String formatPart(int seconds) {
        int hours = seconds / 3600;
        int minutes = (seconds % 3600) / 60;
        int remainder = seconds % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, remainder);
        }
        return String.format(Locale.ROOT, "%d:%02d", minutes, remainder);
    }
}
