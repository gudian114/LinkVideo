package com.linkvideo.parser;

import java.util.Locale;

public final class DownloadPlan {
    public final MediaStream video;
    public final MediaStream audio;

    private DownloadPlan(MediaStream video, MediaStream audio) {
        this.video = video;
        this.audio = audio;
    }

    public static DownloadPlan create(VideoResult result) throws Exception {
        for (MediaStream stream : result.streams) {
            if ("combined".equals(stream.kind) && isMp4(stream)) {
                return new DownloadPlan(stream, null);
            }
        }

        MediaStream video = null;
        MediaStream audio = null;
        for (MediaStream stream : result.streams) {
            if (video == null && "video".equals(stream.kind) && isAvc(stream)) video = stream;
            if (audio == null && "audio".equals(stream.kind) && isAac(stream)) audio = stream;
        }
        if (video == null) throw new MediaError(MediaError.Code.INCOMPLETE, "没有找到可封装为 MP4 的 H.264 画面轨");
        if (audio == null) throw new MediaError(MediaError.Code.INCOMPLETE, "没有找到可封装为 MP4 的 AAC 音频轨");
        return new DownloadPlan(video, audio);
    }

    static String profile(VideoResult result, MediaStream stream) {
        // Older combined-stream checkpoints never included the codec.
        String codec = "combined".equals(stream.kind) ? "" : stream.codecs;
        return WorkIdentity.key(result) + "|" + stream.kind + "|" + codec + "|"
                + stream.mimeType + "|" + stream.label;
    }

    // Prefer a matching track if a refreshed response lists the same streams in a different order.
    static VideoResult refresh(VideoResult old, VideoResult fresh) throws Exception {
        DownloadPlan previous = create(old);
        java.util.List<MediaStream> streams = new java.util.ArrayList<>(fresh.streams);
        streams.sort(java.util.Comparator.comparingInt(s -> {
            MediaStream prior = "audio".equals(s.kind) ? previous.audio : previous.video;
            return prior != null && profile(old, prior).equals(profile(fresh, s)) ? 0 : 1;
        }));
        return new VideoResult(fresh.platform, fresh.title, fresh.author, fresh.coverUrls, fresh.sourceUrl,
                fresh.note, fresh.durationSeconds, streams, fresh.workId);
    }

    public boolean requiresMux() { return audio != null; }

    private static boolean isMp4(MediaStream stream) {
        return "video/mp4".equalsIgnoreCase(stream.mimeType);
    }

    private static boolean isAvc(MediaStream stream) {
        String codec = stream.codecs.toLowerCase(Locale.ROOT);
        return isMp4(stream) && (codec.isEmpty() || codec.startsWith("avc1") || codec.startsWith("avc3"));
    }

    private static boolean isAac(MediaStream stream) {
        String codec = stream.codecs.toLowerCase(Locale.ROOT);
        return "audio/mp4".equalsIgnoreCase(stream.mimeType)
                && (codec.isEmpty() || codec.startsWith("mp4a"));
    }
}
