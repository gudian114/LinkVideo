package com.linkvideo.parser;

import android.content.ContentResolver;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

public final class VideoDownloader {
    public interface Progress { void update(DownloadProgress progress); }

    public static final class DownloadedFile {
        public final Uri uri;
        public final String displayName;
        public final String displayPath;

        DownloadedFile(Uri uri, String displayName, String folder) {
            this.uri = uri;
            this.displayName = displayName;
            this.displayPath = PublicDownloadStore.displayPath(folder, displayName);
        }
    }

    private VideoDownloader() { }

    static DownloadedFile download(Context context, VideoResult result, Progress progress,
            DownloadQueue.Item item, File directory) throws Exception {
        DownloadPlan plan = DownloadPlan.create(result);
        File video = track(directory, "video", plan.video, DownloadPlan.profile(result, plan.video), progress, false);
        File audio = null;
        if (plan.requiresMux()) {
            audio = track(directory, "audio", plan.audio, DownloadPlan.profile(result, plan.audio), progress, true);
        }
        update(progress, DownloadProgress.Stage.CHECK, 0, 0);
        HttpFetcher.checkInterrupted();
        ContentResolver resolver = context.getContentResolver();
        String folder = PublicDownloadStore.FOLDER_VIDEO;
        if (item.partFolder != null) folder += "/" + item.partFolder;
        PublicDownloadStore.CreatedFile created = PublicDownloadStore.create(context,
                folder, ".mp4", "video/mp4", false, item.partName);
        if (created == null) throw new MediaError(MediaError.Code.STORAGE, "无法在系统下载目录中创建文件");
        Uri output = created.uri;
        try {
            if (plan.requiresMux()) {
                OutputStream discard = new OutputStream() {
                    @Override public void write(int value) { }
                    @Override public void write(byte[] bytes, int off, int size) { }
                };
                checkTrack(video, discard);
                checkTrack(audio, discard);
                update(progress, DownloadProgress.Stage.MERGE, 0, 0);
                muxToMp4(resolver, output, video, audio);
            } else {
                try (OutputStream target = resolver.openOutputStream(output, "w")) {
                    if (target == null) throw new MediaError(MediaError.Code.STORAGE, "无法写入下载文件");
                    checkTrack(video, target);
                }
            }
            HttpFetcher.checkInterrupted();
            verifyVideo(context, output, plan.requiresMux());
            item.beginPublish();
            PublicDownloadStore.finish(resolver, output);
            return new DownloadedFile(output, PublicDownloadStore.queryDisplayName(
                    resolver, output, created.requestedName), created.folder);
        } catch (Exception error) {
            resolver.delete(output, null, null);
            throw error;
        }
    }

    private static void checkTrack(File track, OutputStream target) throws IOException {
        try (InputStream input = new FileInputStream(track)) {
            MediaTransfer.copy(input, target, track.length(), bytes -> { });
        }
    }

    private static File track(File directory, String name, MediaStream stream, String profile,
                              Progress progress, boolean audio) throws Exception {
        ResumeFile part = new ResumeFile(directory, name);
        fetch(part, stream.url, stream.headers, profile, Long.MAX_VALUE, progress, audio);
        return part.file;
    }

    static DownloadedFile downloadCover(Context context, VideoResult result, Progress progress,
            DownloadQueue.Item item, File directory) throws Exception {
        if (result.coverUrls.isEmpty()) throw new MediaError(MediaError.Code.INCOMPLETE, "该视频没有可下载的封面");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Android) LinkVideo/1.0");
        if (result.sourceUrl != null && !result.sourceUrl.isEmpty()) headers.put("Referer", result.sourceUrl);
        return ImageDownloader.download(context, result.coverUrls, headers, progress, item, directory,
                PublicDownloadStore.FOLDER_COVER);
    }

    static void fetch(ResumeFile part, String address, Map<String, String> headers, String profile,
                      long limit, Progress progress, boolean audio) throws Exception {
        HttpFetcher.checkInterrupted();
        if (part.complete(profile)) return;
        boolean resume = part.file.length() > 0;
        DownloadProgress.Stage stage = audio
                ? (resume ? DownloadProgress.Stage.RESUME_AUDIO : DownloadProgress.Stage.AUDIO)
                : (resume ? DownloadProgress.Stage.RESUME : DownloadProgress.Stage.TRANSFER);
        URL current = checkedUrl(address);
        int redirects = 0;
        while (true) {
            HttpFetcher.checkInterrupted();
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(30_000);
            try {
                for (Map.Entry<String, String> header : DouyinRuntimeHeaders.forRequest(
                        current.toString(), headers).entrySet()) {
                    connection.setRequestProperty(header.getKey(), header.getValue());
                }
                connection.setRequestProperty("Accept-Encoding", "identity");
                part.prepare(connection, profile);
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || ++redirects > 5) throw new MediaError(MediaError.Code.NETWORK, "媒体地址跳转失败");
                    current = checkedUrl(new URL(current, location).toString());
                    continue;
                }
                if (part.retryByBytes(connection, status)) continue;
                part.read(connection, profile, limit, (bytes, total) -> update(progress, stage, bytes, total));
                return;
            } finally {
                connection.disconnect();
            }
        }
    }

    private static void update(Progress progress, DownloadProgress.Stage stage, long downloaded, long total) {
        if (progress != null) progress.update(new DownloadProgress(stage, downloaded, total));
    }

    private static URL checkedUrl(String value) throws Exception {
        URI uri = new URI(value);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new MediaError(MediaError.Code.BAD_LINK, "媒体地址不是安全的 HTTPS 地址");
        }
        return uri.toURL();
    }

    private static void verifyVideo(Context context, Uri output, boolean expectAudio) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(context, output, null);
            int video = findTrack(extractor, "video/");
            if (video < 0) throw new MediaError(MediaError.Code.INCOMPLETE, "下载文件缺少视频轨道");
            extractor.selectTrack(video);
            if (extractor.getSampleTime() < 0) throw new MediaError(MediaError.Code.INCOMPLETE, "下载文件没有视频帧");
            if (expectAudio && findTrack(extractor, "audio/") < 0) throw new MediaError(MediaError.Code.INCOMPLETE, "封装结果缺少音频");
        } finally {
            extractor.release();
        }
    }

    private static void muxToMp4(ContentResolver resolver, Uri output, File video, File audio) throws Exception {
        MediaExtractor videoExtractor = new MediaExtractor();
        MediaExtractor audioExtractor = new MediaExtractor();
        ParcelFileDescriptor descriptor = null;
        MediaMuxer muxer = null;
        boolean started = false;
        try {
            videoExtractor.setDataSource(video.getAbsolutePath());
            audioExtractor.setDataSource(audio.getAbsolutePath());
            int videoInput = findTrack(videoExtractor, "video/");
            int audioInput = findTrack(audioExtractor, "audio/");
            if (videoInput < 0 || audioInput < 0) throw new MediaError(MediaError.Code.INCOMPLETE, "下载的 B站轨道不是可识别的 MP4 媒体");
            descriptor = resolver.openFileDescriptor(output, "rw");
            if (descriptor == null) throw new MediaError(MediaError.Code.STORAGE, "无法创建 MP4 文件");
            muxer = new MediaMuxer(descriptor.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int videoOutput = muxer.addTrack(videoExtractor.getTrackFormat(videoInput));
            int audioOutput = muxer.addTrack(audioExtractor.getTrackFormat(audioInput));
            muxer.start();
            started = true;
            copyTrack(videoExtractor, videoInput, muxer, videoOutput);
            copyTrack(audioExtractor, audioInput, muxer, audioOutput);
        } finally {
            if (muxer != null) {
                if (started) muxer.stop();
                muxer.release();
            }
            if (descriptor != null) descriptor.close();
            videoExtractor.release();
            audioExtractor.release();
        }
    }

    private static int findTrack(MediaExtractor extractor, String prefix) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        return -1;
    }

    private static void copyTrack(MediaExtractor extractor, int inputTrack, MediaMuxer muxer,
                                  int outputTrack) throws Exception {
        extractor.selectTrack(inputTrack);
        MediaFormat format = extractor.getTrackFormat(inputTrack);
        int size = format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)
                ? format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) : 1024 * 1024;
        size = Math.max(1024 * 1024, Math.min(size, 16 * 1024 * 1024));
        ByteBuffer buffer = ByteBuffer.allocateDirect(size);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            if (Thread.currentThread().isInterrupted()) throw new Exception("MP4 封装已取消");
            info.offset = 0;
            info.size = extractor.readSampleData(buffer, 0);
            if (info.size < 0) break;
            info.presentationTimeUs = extractor.getSampleTime();
            int sampleFlags = extractor.getSampleFlags();
            info.flags = 0;
            if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                info.flags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
            }
            if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                info.flags |= MediaCodec.BUFFER_FLAG_PARTIAL_FRAME;
            }
            muxer.writeSampleData(outputTrack, buffer, info);
            extractor.advance();
        }
        extractor.unselectTrack(inputTrack);
    }

}
