package com.linkvideo.parser;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MediaTransfer {
    private static final Pattern RANGE = Pattern.compile("bytes 0-(\\d{1,18})/(\\d{1,18})", Pattern.CASE_INSENSITIVE);
    static final class HttpFailure extends IOException {
        private static final long serialVersionUID = 1L;
        final int code;

        HttpFailure(int code) {
            super("媒体服务器返回 HTTP " + code + "，请稍后重新解析");
            this.code = code;
        }
    }

    static final class Verification extends IOException {
        private static final long serialVersionUID = 1L;
        Verification() { super("请打开原作品完成验证"); }
    }

    interface Attempt<T> { T save(ParsedResult result) throws Exception; }

    static ParsedResult refresh(DownloadQueue.Item task, VideoParser parser) throws Exception {
        ParsedResult fresh = task.albumRefresh == null || task.state == DownloadQueue.State.VERIFY
                ? parseOriginal(task, parser)
                : task.albumRefresh.get(task, () -> (ImagePostResult) parseOriginal(task, parser));
        if (task.kind == DownloadQueue.Kind.VIDEO) {
            VideoResult original = (VideoResult) task.source;
            if (!original.streams.isEmpty()) return DownloadPlan.refresh(original, (VideoResult) fresh);
            DownloadPlan.create((VideoResult) fresh);
            return fresh;
        }
        if (fresh instanceof ImagePostResult) {
            ImagePostResult post = (ImagePostResult) fresh;
            if (task.imageIndex < 1 || task.imageIndex > post.images.size()
                    || (task.albumKey != null && !task.albumKey.equals(Gallery.key(post)))) {
                throw new MediaError(MediaError.Code.CHANGED, "原图集已发生变化");
            }
            return DownloadQueue.Item.image(post, task.imageIndex).source;
        }
        return fresh;
    }

    private static ParsedResult parseOriginal(DownloadQueue.Item task, VideoParser parser) throws Exception {
        ParsedResult old = task.source;
        ParsedResult fresh;
        try {
            VideoResult video = task.kind == DownloadQueue.Kind.VIDEO ? (VideoResult) old : null;
            if (video != null && "哔哩哔哩".equals(video.platform) && video.workId != null && video.workId.contains(":")) {
                fresh = parser.refreshBilibili(video, task.partKey != null || video.streams.isEmpty());
            } else fresh = parser.parse(old.sourceUrl());
        } catch (CancellationException canceled) {
            throw canceled;
        } catch (Exception error) {
            HttpFetcher.checkInterrupted();
            MediaError.Code code = MediaError.codeOf(error);
            if (code == MediaError.Code.UNAVAILABLE) {
                throw new MediaError(code, "原作品已不可用，无法刷新下载地址", error);
            }
            if ("抖音".equals(old.platform()) && code == MediaError.Code.VERIFY) throw new Verification();
            throw new MediaError(code, "刷新失败，请检查网络或重新解析原链接", error);
        }
        HttpFetcher.checkInterrupted();
        if (!WorkIdentity.same(old, fresh)) throw new MediaError(MediaError.Code.CHANGED, "作品或分 P 已变化，已停止下载");
        return fresh;
    }

    static <T> T download(DownloadQueue.Item task, Attempt<T> attempt, VideoParser parser,
                          Consumer<DownloadProgress.Stage> status) throws Exception {
        if (task.kind == DownloadQueue.Kind.VIDEO && "哔哩哔哩".equals(task.platform)
                && ((VideoResult) task.source).streams.isEmpty()) {
            HttpFetcher.checkInterrupted();
            status.accept(DownloadProgress.Stage.REFRESH);
            task.source = refresh(task, parser == null ? new VideoParser() : parser);
        }
        int refreshes = 0;
        boolean retried = false;
        while (true) {
            HttpFetcher.checkInterrupted();
            try {
                return attempt.save(task.source);
            } catch (HttpFailure error) {
                HttpFetcher.checkInterrupted();
                int code = error.code;
                if (code == 401 || code == 403 || code == 404 || code == 410) {
                    if (parser == null || refreshes == 2) throw error;
                    refreshes++;
                    status.accept(DownloadProgress.Stage.REFRESH);
                    task.source = refresh(task, parser);
                    continue;
                }
                if (retried || code != 408 && code != 500 && code != 502 && code != 503 && code != 504) throw error;
            } catch (SocketException | SocketTimeoutException | EOFException transientFailure) {
                if (retried) throw new MediaError(MediaError.codeOf(transientFailure), transientFailure instanceof EOFException
                        ? "媒体数据不完整，请重试" : "媒体网络连接中断或超时，请稍后再试", transientFailure);
            }
            HttpFetcher.checkInterrupted();
            retried = true;
            status.accept(DownloadProgress.Stage.RETRY);
            Thread.sleep(800);
        }
    }

    static long length(int status, long size, String range) throws IOException {
        if (status == 200 && range == null) return size;
        if (status != 200 && status != 206) throw new HttpFailure(status);
        Matcher match = RANGE.matcher(range == null ? "" : range.trim());
        if (!match.matches()) throw new MediaError(MediaError.Code.INCOMPLETE, "无法确认媒体响应范围");
        long fullSize = Long.parseLong(match.group(2));
        if (Long.parseLong(match.group(1)) + 1 != fullSize || (size >= 0 && size != fullSize)) {
            throw new MediaError(MediaError.Code.INCOMPLETE, "服务器只返回了部分媒体，请重新解析");
        }
        return fullSize;
    }

    static void copy(InputStream input, OutputStream output, long total, LongConsumer progress) throws IOException {
        long downloaded = 0;
        long lastUpdateTime = 0;
        byte[] buffer = new byte[64 * 1024];
        DataInputStream source = new DataInputStream(input);
        ByteBuffer header = ByteBuffer.allocate(16);
        boolean format = false, metadata = false, media = false;
        // Walk top-level ISO BMFF boxes without loading the video into memory.
        while (true) {
            HttpFetcher.checkInterrupted();
            int first = source.read();
            if (first < 0) break;
            header.array()[0] = (byte) first;
            source.readFully(header.array(), 1, 7);
            long size = Integer.toUnsignedLong(header.getInt(0));
            String type = new String(header.array(), 4, 4, StandardCharsets.US_ASCII);
            int prefix = size == 1 ? 16 : 8;
            if (prefix == 16) {
                source.readFully(header.array(), 8, 8);
                size = header.getLong(8);
                if (size < 16) throw new MediaError(MediaError.Code.INCOMPLETE, "MP4 扩展长度无效");
            }
            if (downloaded == 0 && !type.equals("ftyp") && !type.equals("styp") && !type.equals("free")) {
                throw new MediaError(MediaError.Code.INCOMPLETE, "返回内容不是 MP4 媒体，请重新解析");
            }
            if (size != 0 && size < prefix) throw new MediaError(MediaError.Code.INCOMPLETE, "MP4 数据结构异常");
            if (total >= 0 && (prefix > total - downloaded || size > total - downloaded)) {
                throw new MediaError(MediaError.Code.INCOMPLETE, "媒体长度与服务器声明不符");
            }
            output.write(header.array(), 0, prefix);
            downloaded += prefix;
            long before = downloaded;
            // A box of size zero extends to EOF.
            long left = size == 0 ? Long.MAX_VALUE : size - prefix;
            while (left > 0) {
                HttpFetcher.checkInterrupted();
                int count = source.read(buffer, 0, (int) Math.min(left, buffer.length));
                if (count < 0) {
                    if (size != 0) throw new EOFException("媒体数据被截断");
                    break;
                }
                if (total >= 0 && count > total - downloaded) throw new MediaError(MediaError.Code.INCOMPLETE, "媒体超出声明长度");
                output.write(buffer, 0, count);
                downloaded += count;
                left -= count;
                long now = System.currentTimeMillis();
                if (now - lastUpdateTime >= 200 && downloaded != total) {
                    progress.accept(downloaded);
                    lastUpdateTime = now;
                }
            }
            if (downloaded > before) {
                if (type.equals("ftyp") || type.equals("styp")) format = true;
                if (type.equals("moov")) metadata = true;
                if (type.equals("mdat")) media = true;
            }
            if (size == 0) break;
        }
        HttpFetcher.checkInterrupted();
        if (total >= 0 && downloaded != total) throw new EOFException("媒体长度不完整");
        if (!format || !metadata || !media) throw new MediaError(MediaError.Code.INCOMPLETE, "媒体文件缺少 MP4 格式、轨道或数据");
        progress.accept(downloaded);
    }
}
