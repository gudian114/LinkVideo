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
    private static final class HttpFailure extends IOException {
        private static final long serialVersionUID = 1L;
        final int code;

        HttpFailure(int code) {
            super("媒体服务器返回 HTTP " + code + "，请稍后重新解析");
            this.code = code;
        }
    }

    interface Attempt<T> { T save(VideoResult video) throws Exception; }

    static <T> T download(VideoResult video, Attempt<T> attempt, VideoParser parser,
                          Consumer<String> status) throws Exception {
        HttpFetcher.checkInterrupted();
        try {
            return attempt.save(video);
        } catch (HttpFailure error) {
            HttpFetcher.checkInterrupted();
            int code = error.code;
            if (code == 401 || code == 403 || code == 404 || code == 410) {
                status.accept("媒体地址可能已过期，正在重新获取…");
                ParsedResult fresh;
                try {
                    fresh = parser.parse(video.sourceUrl);
                } catch (CancellationException cancelled) {
                    throw cancelled;
                } catch (Exception failed) {
                    throw new IOException("无法刷新媒体地址，请重新解析后下载", failed);
                }
                if (!(fresh instanceof VideoResult) || !video.platform.equals(fresh.platform())
                        || !video.sourceUrl.equals(fresh.sourceUrl())) {
                    throw new IOException("无法确认是同一作品，已停止下载，请重新解析");
                }
                video = (VideoResult) fresh;
            } else if (code != 408 && code != 500 && code != 502 && code != 503 && code != 504) {
                throw error;
            }
        } catch (SocketException | SocketTimeoutException | EOFException transientFailure) {
            // A new attempt writes a new file. Never append to a partial response.
        }
        HttpFetcher.checkInterrupted();
        status.accept("正在重新下载（1/1）…");
        try {
            return attempt.save(video);
        } catch (SocketException | SocketTimeoutException network) {
            throw new IOException("媒体网络连接中断或超时，请稍后再试", network);
        } catch (EOFException truncated) {
            throw new IOException("媒体数据不完整，请重新下载", truncated);
        }
    }

    static long length(int status, long size, String range) throws IOException {
        if (status == 200 && range == null) return size;
        if (status != 200 && status != 206) throw new HttpFailure(status);
        Matcher match = RANGE.matcher(range == null ? "" : range.trim());
        if (!match.matches()) throw new IOException("无法确认媒体响应范围");
        long fullSize = Long.parseLong(match.group(2));
        if (Long.parseLong(match.group(1)) + 1 != fullSize || (size >= 0 && size != fullSize)) {
            throw new IOException("服务器只返回了部分媒体，请重新解析");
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
                if (size < 16) throw new IOException("MP4 扩展长度无效");
            }
            if (downloaded == 0 && !type.equals("ftyp") && !type.equals("styp") && !type.equals("free")) {
                throw new IOException("返回内容不是 MP4 媒体，请重新解析");
            }
            if (size != 0 && size < prefix) throw new IOException("MP4 数据结构异常");
            if (total >= 0 && (prefix > total - downloaded || size > total - downloaded)) {
                throw new IOException("媒体长度与服务器声明不符");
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
                if (total >= 0 && count > total - downloaded) throw new IOException("媒体超出声明长度");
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
        if (!format || !metadata || !media) throw new IOException("媒体文件缺少 MP4 格式、轨道或数据");
        progress.accept(downloaded);
    }
}
