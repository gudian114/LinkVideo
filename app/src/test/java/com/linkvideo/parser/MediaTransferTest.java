package com.linkvideo.parser;

import java.io.*;
import java.net.SocketTimeoutException;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaTransferTest {
    private static byte[] movie() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(16);
        out.writeBytes("ftypisom0000");
        out.writeInt(12);
        out.writeBytes("moovdata");
        out.writeInt(12);
        out.writeBytes("mdatdata");
        return bytes.toByteArray();
    }

    private byte[] transfer(byte[] bytes, long size) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MediaTransfer.copy(new ByteArrayInputStream(bytes), out, size, n -> {});
        return out.toByteArray();
    }

    @Test public void writesCompleteBoxesEvenWithoutContentLength() throws Exception {
        assertArrayEquals(movie(), transfer(movie(), -1));
        assertArrayEquals(movie(), transfer(movie(), 40));
    }

    @Test public void rejectsEmptyAndErrorDocumentsEvenWithSuccessfulStatus() {
        assertThrows(IOException.class, () -> transfer(new byte[0], -1));
        assertThrows(IOException.class, () -> transfer("<html>error</html>".getBytes("UTF-8"), -1));
    }

    @Test public void rejectsMissingOrTruncatedMediaBoxWithoutLengthHeader() {
        assertThrows(IOException.class, () -> transfer(Arrays.copyOf(movie(), 28), -1));
        assertThrows(IOException.class, () -> transfer(Arrays.copyOf(movie(), 39), -1));
    }

    @Test public void rejectsShortAndOverlongResponses() {
        assertThrows(IOException.class, () -> transfer(movie(), 41));
        assertThrows(IOException.class, () -> transfer(movie(), 39));
    }

    @Test public void partialResponseMustCoverWholeResource() throws Exception {
        assertEquals(40, MediaTransfer.length(206, -1, "bytes 0-39/40"));
        assertEquals(40, MediaTransfer.length(200, 40, "bytes 0-39/40"));
        assertThrows(IOException.class, () -> MediaTransfer.length(200, 40, "bytes 0-39/80"));
        assertThrows(IOException.class, () -> MediaTransfer.length(206, 40, "bytes 0-39/80"));
        assertThrows(IOException.class, () -> MediaTransfer.length(206, 40, "bytes 40-79/80"));
        assertThrows(IOException.class, () -> MediaTransfer.length(206, 39, "bytes 0-39/40"));
        assertThrows(IOException.class, () -> MediaTransfer.length(206, 40, null));
    }

    @Test public void supportsExtendedAndOpenEndedMediaBoxes() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.write(movie(), 0, 28);
        out.writeInt(1);
        out.writeBytes("mdat");
        out.writeLong(20);
        out.writeBytes("data");
        assertArrayEquals(bytes.toByteArray(), transfer(bytes.toByteArray(), 48));
        byte[] openEnded = movie();
        openEnded[31] = 0;
        assertArrayEquals(openEnded, transfer(openEnded, -1));
    }

    @Test public void interruptedCopyNeverReportsSuccess() throws Exception {
        try {
            Thread.currentThread().interrupt();
            assertThrows(CancellationException.class, () -> transfer(movie(), 40));
        } finally {
            Thread.interrupted();
        }
    }

    @Test public void retriesServiceUnavailableButDoesNotHammerRateLimit() throws Exception {
        int[] calls = {0};
        String saved = MediaTransfer.download(DownloadQueue.Item.video(video, false), item -> {
            if (++calls[0] == 1) MediaTransfer.length(503, 0, null);
            return "saved";
        }, null, message -> {});
        assertEquals("saved", saved);
        assertEquals(2, calls[0]);
        assertThrows(IOException.class, () -> MediaTransfer.download(DownloadQueue.Item.video(video, false), item -> {
            calls[0]++;
            return MediaTransfer.length(429, 0, null);
        }, null, message -> {}));
        assertEquals(3, calls[0]);
    }

    private static final String PAGE = "https://www.kuaishou.com/short-video/abc";
    private final VideoResult video = new VideoResult("快手", "", "", "", PAGE, "", 1,
            Collections.singletonList(new MediaStream("https://video.example/old.mp4", "H.264 视频",
                    "combined", "video/mp4", Collections.emptyMap())));

    @Test public void transientFailureRetriesOnlyOnce() {
        int[] calls = {0};
        assertThrows(IOException.class, () -> MediaTransfer.download(DownloadQueue.Item.video(video, false), item -> {
            calls[0]++;
            throw new SocketTimeoutException();
        }, null, message -> {}));
        assertEquals(2, calls[0]);
    }

    @Test public void noRetryForStorageErrorsOrCancellation() {
        int[] calls = {0};
        assertThrows(IOException.class, () -> MediaTransfer.download(DownloadQueue.Item.video(video, false), item -> {
            calls[0]++;
            throw new IOException("disk full");
        }, null, message -> {}));
        assertThrows(CancellationException.class, () -> MediaTransfer.download(DownloadQueue.Item.video(video, false), item -> {
            calls[0]++;
            throw new CancellationException();
        }, null, message -> {}));
        assertEquals(2, calls[0]);
    }

    @Test public void repeatedExpirationRefreshesAtMostTwiceAndRetainsNewAddress() {
        int[] requests = {0};
        VideoParser parser = new VideoParser((url, headers) -> {
            requests[0]++;
            return new HttpFetcher.Response(PAGE, "window.__APOLLO_STATE__={\"VisionVideoDetailPhoto:abc\":{\"photoUrl\":\"https://video.example/new.mp4\"}}");
        });
        DownloadQueue.Item task = DownloadQueue.Item.video(video, false);
        assertThrows(IOException.class, () -> MediaTransfer.download(task, source -> {
            throw new MediaTransfer.HttpFailure(403);
        }, parser, message -> {}));
        assertEquals(2, requests[0]);
        assertEquals("https://video.example/new.mp4", ((VideoResult) task.source).streams.get(0).url);
    }

    @Test public void disablingRefreshPreservesExpiredTask() {
        DownloadQueue.Item task = DownloadQueue.Item.video(video, false);
        assertThrows(MediaTransfer.HttpFailure.class, () -> MediaTransfer.download(task, source -> {
            throw new MediaTransfer.HttpFailure(401);
        }, null, message -> {}));
        assertSame(video, task.source);
    }

    @Test public void verificationDoesNotDiscardTheWorkOrRetryInBackground() {
        VideoResult original = new VideoResult("抖音", "视频", "", "", "https://v.douyin.com/abc/",
                "", 1, Collections.emptyList());
        DownloadQueue.Item task = DownloadQueue.Item.video(original, false);
        int[] calls = {0};
        VideoParser parser = new VideoParser((url, headers) -> {
            calls[0]++;
            return new HttpFetcher.Response("https://www.douyin.com/", "");
        });
        assertThrows(MediaTransfer.Verification.class, () -> MediaTransfer.download(task, source -> {
            throw new MediaTransfer.HttpFailure(403);
        }, parser, message -> {}));
        assertEquals(1, calls[0]);
        assertSame(original, task.source);
    }

    private String refresh(String id) throws Exception {
        VideoParser parser = new VideoParser((url, headers) -> new HttpFetcher.Response(
                "https://www.kuaishou.com/short-video/" + id,
                "window.__APOLLO_STATE__={\"VisionVideoDetailPhoto:" + id
                        + "\":{\"photoUrl\":\"https://video.example/new.mp4\"}}"));
        return MediaTransfer.download(DownloadQueue.Item.video(video, false), item -> {
            if (item == video) MediaTransfer.length(403, 0, null);
            return ((VideoResult) item).streams.get(0).url;
        }, parser, message -> {});
    }

    @Test public void expiredMediaUsesNewUrlOnlyForSameWork() throws Exception {
        assertEquals("https://video.example/new.mp4", refresh("abc"));
        assertThrows(IOException.class, () -> refresh("other"));
    }

    @Test public void refreshDoesNotTreatTimeoutTextAsAVerificationRequest() {
        VideoResult original = new VideoResult("抖音", "video", "", "", "https://v.douyin.com/abc/",
                "", 1, Collections.emptyList());
        VideoParser offline = new VideoParser((url, headers) -> {
            throw new SocketTimeoutException("等待验证页面时连接超时");
        });
        IOException failure = assertThrows(IOException.class, () ->
                MediaTransfer.refresh(DownloadQueue.Item.video(original, false), offline));
        assertFalse(failure instanceof MediaTransfer.Verification);
        assertEquals(MediaError.Code.NETWORK, MediaError.codeOf(failure));
        assertTrue(failure.getCause() != null);
    }

    @Test public void errorCodesFollowTypesAndHttpStatusThroughWrappers() {
        assertEquals(MediaError.Code.UNAVAILABLE, MediaError.codeOf(
                new ParseFailure(new HttpFetcher.Failure(410), "details")));
        assertEquals(MediaError.Code.UNKNOWN, MediaError.codeOf(new IOException("网络 验证")));
        assertEquals(MediaError.Code.INCOMPLETE, MediaError.codeOf(new EOFException()));
        assertEquals(MediaError.Code.VERIFY, MediaError.codeOf(new MediaTransfer.Verification()));
        assertEquals(MediaError.Code.STORAGE, MediaError.codeOf(new SecurityException()));
        assertEquals(MediaError.Code.CHANGED, MediaError.codeOf(
                new MediaError(MediaError.Code.CHANGED, "network")));
    }
}
