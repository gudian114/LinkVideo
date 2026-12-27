package com.linkvideo.parser;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ResumeFileTest {
    @Rule public TemporaryFolder dir = new TemporaryFolder();
    static final String URL = "https://cdn.example/track.mp4";
    private ResumeFile track() { return new ResumeFile(dir.getRoot(), "video"); }

    static class Reply extends HttpURLConnection {
        final int code;
        final String range, tag;
        final byte[] data;
        long length;
        Reply(int code, String range, String tag, String body) throws Exception {
            super(new URL(URL));
            this.code = code;
            this.range = range;
            this.tag = tag;
            data = body.getBytes("UTF-8");
            length = data.length;
        }
        @Override public int getResponseCode() { return code; }
        @Override public String getHeaderField(String key) {
            if ("ETag".equalsIgnoreCase(key)) return tag;
            if ("Content-Range".equalsIgnoreCase(key)) return range;
            return null;
        }
        @Override public long getContentLengthLong() { return length; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(data); }
        @Override public void connect() {}
        @Override public void disconnect() {}
        @Override public boolean usingProxy() { return false; }
    }
    private void partial(String tag) throws Exception {
        Reply first = new Reply(200, null, tag, "abc");
        first.length = 6;
        assertThrows(EOFException.class, () -> track().read(first, "hd", 100, (n, total) -> {}));
        assertEquals(3, track().file.length());
    }
    @Test public void newInstanceResumesAtActualDiskLength() throws Exception {
        partial("\"v1\"");
        Reply reply = new Reply(206, "bytes 3-5/6", "\"v1\"", "def");
        ResumeFile next = track();
        next.prepare(reply, "hd");
        assertEquals("bytes=3-", reply.getRequestProperty("Range"));
        assertEquals("\"v1\"", reply.getRequestProperty("If-Range"));
        next.read(reply, "hd", 100, (n,total) -> assertEquals(6,total));
        assertArrayEquals("abcdef".getBytes("UTF-8"), java.nio.file.Files.readAllBytes(next.file.toPath()));
        assertTrue(track().complete("hd"));
    }
    @Test public void rejectsIgnoredRangeWrongStartTotalChangedAndWeakTags() throws Exception {
        partial("\"v1\"");
        for (Reply reply : Arrays.asList(new Reply(200, null, "\"v1\"", "abcdef"),
                new Reply(206,"bytes 2-5/6","\"v1\"","cdef"),
                new Reply(206,"bytes 3-5/7","\"v1\"","def"),
                new Reply(206,"bytes 3-5/6","\"v2\"","def"),
                new Reply(206,"bytes 3-5/6",null,"def"),
                new Reply(416,"bytes */6","\"v1\"",""))) {
            assertThrows(ResumeFile.Restart.class, () -> track().read(reply, "hd", 100, (n,t) -> {}));
            assertEquals(3, track().file.length());
        }
    }
    @Test public void untaggedAndWeakResponsesRequireMatchingBytesBeforeAppend() throws Exception {
        for (String tag : new String[]{null, "W/\"v1\""}) {
            partial(tag);
            Reply reply = new Reply(206, "bytes 0-5/6", tag, "abcdef");
            ResumeFile next = track();
            next.prepare(reply, "hd");
            assertEquals("bytes=0-", reply.getRequestProperty("Range"));
            assertNull(reply.getRequestProperty("If-Range"));
            next.read(reply, "hd", 100, (n, total) -> assertTrue(n >= 3 && total == 6));
            assertArrayEquals("abcdef".getBytes("UTF-8"), java.nio.file.Files.readAllBytes(next.file.toPath()));
            assertTrue(track().complete("hd"));
            track().clear();
        }
    }

    @Test public void untaggedLargeVideoRechecksOnlyLast64KiB() throws Exception {
        char[] data = new char[192 * 1024];
        Arrays.fill(data, 'A');
        String saved = new String(data);
        Reply first = new Reply(200, null, null, saved);
        first.length += 3;
        assertThrows(EOFException.class, () -> track().read(first, "hd", 500000, (n, total) -> {}));
        Reply reply = new Reply(206, "bytes 131072-196610/196611", null, saved.substring(131072) + "xyz");
        ResumeFile next = track();
        next.prepare(reply, "hd");
        assertEquals("bytes=131072-", reply.getRequestProperty("Range"));
        next.read(reply, "hd", 500000, (n, total) -> assertTrue(n >= 196608));
        assertArrayEquals((saved + "xyz").getBytes("UTF-8"), java.nio.file.Files.readAllBytes(next.file.toPath()));
    }

    @Test public void rejectedOverlapNeverModifiesPartial() throws Exception {
        partial(null);
        for (Reply reply : Arrays.asList(new Reply(206, "bytes 0-5/6", null, "abXdef"),
                new Reply(206, "bytes 0-6/7", null, "abcdefg"),
                new Reply(206, "bytes 3-5/6", null, "def"),
                new Reply(200, null, null, "abcdef"), new Reply(416, "bytes */3", null, ""))) {
            ResumeFile next = track();
            next.prepare(reply, "hd");
            assertThrows(ResumeFile.Restart.class, () -> next.read(reply, "hd", 100, (n, total) -> {}));
            assertArrayEquals("abc".getBytes("UTF-8"), java.nio.file.Files.readAllBytes(next.file.toPath()));
            assertFalse(track().complete("hd"));
        }
    }

    @Test public void interruptedOverlapCanBeRetriedWithoutTruncation() throws Exception {
        partial(null);
        Reply reply = new Reply(206, "bytes 0-5/6", null, "ab");
        reply.length = 6;
        ResumeFile next = track();
        next.prepare(reply, "hd");
        assertThrows(EOFException.class, () -> next.read(reply, "hd", 100, (n, total) -> {}));
        assertEquals(3, track().file.length());
        assertFalse(track().complete("hd"));
    }

    @Test public void completedVideoTrackSurvivesAudioInterruption() throws Exception {
        track().read(new Reply(200,null,"\"v1\"","full"),"hd",100,(n,t)->{});
        ResumeFile audio = new ResumeFile(dir.getRoot(), "audio");
        Reply r = new Reply(200,null,"\"a\"","abc");
        r.length = 6;
        assertThrows(EOFException.class, () -> audio.read(r, "aac", 100, (n,t)->{}));
        assertTrue(track().complete("hd"));
        assertFalse(audio.complete("aac"));
        assertThrows(ResumeFile.Restart.class, () -> track().complete("sd"));
        assertEquals(7,ResumeFile.saved(dir.getRoot())[0]);
        ResumeFile.clearAll(dir.getRoot());
        assertEquals(0,ResumeFile.saved(dir.getRoot())[0]);
    }
    @Test public void expiredAddressCanRefreshWithoutLosingThePrefix() throws Exception {
        partial("\"v1\"");
        assertThrows(MediaTransfer.HttpFailure.class, () -> track().read(
                new Reply(403, null, null, ""), "hd", 100, (n,t)->{}));
        assertEquals(3,track().file.length());
    }

    @Test public void completeLocalFileWithMatching416IsVerifiedBeforeReuse() throws Exception {
        partial("\"v1\"");
        try (FileOutputStream out = new FileOutputStream(track().file, true)) {
            out.write("def".getBytes("UTF-8"));
        }
        track().read(new Reply(416,"bytes */6","\"v1\"",""),"hd",100,(n,t)->{});
        assertTrue(track().complete("hd"));
    }

    @Test public void missingValidatorAtEndRequiresOneVerifiedTailRead() throws Exception {
        partial("\"v1\"");
        Files.write(track().file.toPath(), new byte[]{'d', 'e', 'f'}, java.nio.file.StandardOpenOption.APPEND);
        ResumeFile next = track();
        Reply end = new Reply(416, "bytes */6", null, "");
        next.prepare(end, "hd");
        assertEquals("bytes=6-", end.getRequestProperty("Range"));
        assertTrue(next.retryByBytes(end, 416));
        assertFalse(next.complete("hd"));
        assertFalse(next.retryByBytes(end, 416));
        Reply tail = new Reply(206, "bytes 0-5/6", null, "abcdef");
        next.prepare(tail, "hd");
        assertEquals("bytes=0-", tail.getRequestProperty("Range"));
        next.read(tail, "hd", 100, (n,t) -> {});
        assertTrue(track().complete("hd"));
        assertEquals("abcdef", new String(Files.readAllBytes(next.file.toPath()), "UTF-8"));
    }

    @Test public void conflictingOrShortEndResponseDoesNotAuthorizeCompletion() throws Exception {
        partial("\"v1\"");
        assertFalse(track().retryByBytes(new Reply(416, "bytes */3", null, ""), 416));
        Files.write(track().file.toPath(), new byte[]{'d', 'e', 'f'}, java.nio.file.StandardOpenOption.APPEND);
        assertFalse(track().retryByBytes(new Reply(416, "bytes */7", null, ""), 416));
        assertFalse(track().retryByBytes(new Reply(416, "bytes */6", "\"v2\"", ""), 416));
        assertFalse(track().retryByBytes(new Reply(416, "bytes */6", "\"v1\"", ""), 416));
        ResumeFile next = track();
        assertTrue(next.retryByBytes(new Reply(416, "bytes */6", null, ""), 416));
        Reply changed = new Reply(206, "bytes 0-5/6", null, "abcXYZ");
        next.prepare(changed, "hd");
        ResumeFile.Restart mismatch = assertThrows(ResumeFile.Restart.class,
                () -> next.read(changed, "hd", 100, (n,t) -> {}));
        assertEquals(MediaError.Code.RESUME_OVERLAP, mismatch.code);
        assertFalse(track().complete("hd"));
        assertEquals("abcdef", new String(Files.readAllBytes(next.file.toPath()), "UTF-8"));
    }

    @Test public void truncatedRangeCanContinueButNeverPublishesEarly() throws Exception {
        partial("\"v1\"");
        Reply shortRead = new Reply(206, "bytes 3-5/6", "\"v1\"", "d");
        shortRead.length = 3;
        assertThrows(EOFException.class, () -> track().read(shortRead, "hd",100,(n,t)->{}));
        assertFalse(track().complete("hd"));
        Reply finalRead = new Reply(206, "bytes 4-5/6", "\"v1\"", "ef");
        track().prepare(finalRead, "hd");
        assertEquals("bytes=4-", finalRead.getRequestProperty("Range"));
        track().read(finalRead, "hd",100,(n,t)->{});
        assertTrue(track().complete("hd"));
    }

    @Test public void lostMetadataAndOversizeResponseNeverOverwritePartial() throws Exception {
        partial("\"v1\"");
        Reply large = new Reply(206,"bytes 3-5/6","\"v1\"","abcd");
        assertThrows(ResumeFile.Restart.class, () -> track().read(large,"hd",100,(n,t)->{}));
        java.nio.file.Files.delete(dir.getRoot().toPath().resolve("video.meta"));
        assertThrows(ResumeFile.Restart.class, () -> track().prepare(large,"hd"));
        assertEquals(3,track().file.length());
    }

    @Test public void differentPathWithCoincidentTagIsRejected() throws Exception {
        partial("\"v1\"");
        Reply changed = new Reply(206, "bytes 3-5/6", "\"v1\"", "def") {
            @Override public URL getURL() {
                try { return new URL("https://cdn.example/other.mp4"); }
                catch (MalformedURLException e) { throw new AssertionError(e); }
            }
        };
        assertThrows(ResumeFile.Restart.class, () -> track().read(changed, "hd", 100, (n,t)->{}));
        assertEquals(3,track().file.length());
    }

    @Test public void shortLivedModifiedTimeIsNotStrongEnoughForResume() throws Exception {
        Reply first = new Reply(200, null, null, "abc") {
            @Override public long getLastModified() { return 100000; }
            @Override public long getDate() { return 110000; }
            @Override public String getHeaderField(String key) {
                return "Last-Modified".equals(key) ? "Wed, 21 Oct 2015 07:28:00 GMT" : null;
            }
        };
        first.length = 6;
        assertThrows(EOFException.class, () -> track().read(first, "hd", 100, (n,t) -> {}));
        Reply request = new Reply(206, null, null, "");
        track().prepare(request, "hd");
        assertNull(request.getRequestProperty("If-Range"));
        assertEquals("bytes=0-", request.getRequestProperty("Range"));
    }

    @Test public void changingWeakTagOrMissingTotalNeverPermitsAppend() throws Exception {
        partial("W/\"old\"");
        Reply changed = new Reply(206, "bytes 0-5/6", "W/\"other\"", "abcdef");
        ResumeFile next = track();
        next.prepare(changed, "hd");
        assertThrows(ResumeFile.Restart.class, () -> next.read(changed, "hd", 100, (n, t) -> {}));
        assertEquals(3, next.file.length());
        Properties meta = new Properties();
        File path = new File(dir.getRoot(), "video.meta");
        try (InputStream in = new FileInputStream(path)) { meta.load(in); }
        meta.setProperty("size", "-1");
        try (OutputStream out = new FileOutputStream(path)) { meta.store(out, null); }
        assertThrows(ResumeFile.Restart.class, () -> track().prepare(changed, "hd"));
    }

    @Test public void oldBlockedTaskReopensOnlyWhenItCanBeChecked() throws Exception {
        partial(null);
        DownloadQueue.Item item = DownloadQueue.Item.video(new VideoResult("抖音", "example", "", "",
                URL, "", 1, Collections.emptyList()), false);
        item.state = DownloadQueue.State.RESTART;
        item.errorCode = MediaError.Code.INCOMPLETE;
        item.error = "arbitrary old wording";
        item = DownloadQueue.Item.restore(item.encode());
        ResumeFile.restoreCheckpoint(item, dir.getRoot());
        assertEquals(3, item.savedBytes);
        assertEquals(6, item.expectedBytes);
        assertEquals(DownloadQueue.State.PAUSED, item.state);
        assertTrue(item.resume());
        item.state = DownloadQueue.State.RESTART;
        item.errorCode = MediaError.Code.RESUME_CHANGED;
        ResumeFile.restoreCheckpoint(item, dir.getRoot());
        assertFalse(item.resume());
        item.errorCode = MediaError.Code.INCOMPLETE;
        track().clear();
        ResumeFile.restoreCheckpoint(item, dir.getRoot());
        assertFalse(item.resume());
    }

    private Reply otherNode(String data, String tag) throws Exception {
        return new Reply(206, "bytes 0-5/6", tag, data) {
            @Override public URL getURL() {
                try { return new URL("https://next.example/track.mp4?renewed"); }
                catch (MalformedURLException e) { throw new AssertionError(e); }
            }
        };
    }

    @Test public void renewedNodeRechecksBytesEvenWhenOriginalHadStrongTag() throws Exception {
        partial("\"v1\"");
        Reply reply = otherNode("abcdef", null);
        ResumeFile next = track();
        next.prepare(reply, "hd");
        assertEquals("bytes=0-", reply.getRequestProperty("Range"));
        assertNull(reply.getRequestProperty("If-Range"));
        next.read(reply, "hd", 100, (n, total) -> {});
        assertArrayEquals("abcdef".getBytes("UTF-8"), Files.readAllBytes(next.file.toPath()));
    }

    @Test public void changedNodeAndMatchingTagCannotHideDifferentBytes() throws Exception {
        partial("\"v1\"");
        Reply reply = otherNode("abXdef", "\"v1\"");
        ResumeFile next = track();
        next.prepare(reply, "hd");
        assertThrows(ResumeFile.Restart.class, () -> next.read(reply, "hd", 100, (n, total) -> {}));
        assertArrayEquals("abc".getBytes("UTF-8"), Files.readAllBytes(next.file.toPath()));
    }

    @Test public void oldSplitCheckpointChecksEachTrackIndependently() throws Exception {
        String video = "site:work:1|video|avc1|video/mp4|1920x1080";
        String audio = "|audio|mp4a|audio/mp4|128 kbps";
        track().read(new Reply(200, null, null, "video"), video + audio, 100, (n, t) -> {});
        ResumeFile sound = new ResumeFile(dir.getRoot(), "audio");
        sound.read(new Reply(200, null, null, "sound"), video + audio, 100, (n, t) -> {});
        assertTrue(track().complete(video));
        assertTrue(new ResumeFile(dir.getRoot(), "audio").complete("site:work:1" + audio));
        assertThrows(ResumeFile.Restart.class, () -> track().complete(video.replace(":1|", ":2|")));
        assertThrows(ResumeFile.Restart.class, () -> track().complete(video.replace("1080", "720")));
    }

    @Test public void previouslyBlockedVideoWithCheckpointCanBeRetriedManually() throws Exception {
        String profile = "site:work|video|avc1|video/mp4|720";
        Reply start = new Reply(200, null, "\"v1\"", "abc");
        start.length = 6;
        assertThrows(EOFException.class, () -> track().read(start, profile, 100, (n,t) -> {}));
        DownloadQueue.Item item = DownloadQueue.Item.video(new VideoResult("site", "", "", "",
                URL, "", 1, Collections.emptyList()), false);
        item.state = DownloadQueue.State.RESTART;
        item.errorCode = MediaError.Code.RESUME_CHANGED;
        ResumeFile.restoreCheckpoint(item, dir.getRoot());
        assertEquals(DownloadQueue.State.PAUSED, item.state);
        assertEquals(3, item.savedBytes);
        assertTrue(item.resume());
    }

    @Test public void missingTagOnPlainResumeRequiresOneVerifiedOverlapRequest() throws Exception {
        partial("\"v1\"");
        ResumeFile next = track();
        Reply missing = new Reply(206, "bytes 3-5/6", null, "def");
        next.prepare(missing, "hd");
        assertTrue(next.retryByBytes(missing, 206));
        assertEquals(3, next.file.length());
        Reply proof = new Reply(206, "bytes 0-5/6", null, "abcdef");
        next.prepare(proof, "hd");
        assertNull(proof.getRequestProperty("If-Range"));
        assertEquals("bytes=0-", proof.getRequestProperty("Range"));
        assertFalse(next.retryByBytes(proof, 206));
        next.read(proof, "hd", 100, (n, total) -> {});
        assertArrayEquals("abcdef".getBytes("UTF-8"), Files.readAllBytes(next.file.toPath()));
    }

    @Test public void unsupportedRangeCannotLoopOrClearBytes() throws Exception {
        partial("\"v1\"");
        ResumeFile next = track();
        Reply ignored = new Reply(200, null, null, "abcdef");
        next.prepare(ignored, "hd");
        assertTrue(next.retryByBytes(ignored, 200));
        Reply second = new Reply(200, null, null, "abcdef");
        next.prepare(second, "hd");
        assertFalse(next.retryByBytes(second, 200));
        assertThrows(ResumeFile.Restart.class, () -> next.read(second, "hd", 100, (n,t) -> {}));
        assertArrayEquals("abc".getBytes("UTF-8"), Files.readAllBytes(next.file.toPath()));
    }

    @Test public void explicitConflictAndOverlapMismatchHaveDifferentErrors() throws Exception {
        partial("\"v1\"");
        ResumeFile next = track();
        Reply conflict = new Reply(206, "bytes 3-5/6", "\"v2\"", "def");
        next.prepare(conflict, "hd");
        assertFalse(next.retryByBytes(conflict, 206));
        assertEquals(MediaError.Code.RESUME_VALIDATOR, assertThrows(ResumeFile.Restart.class,
                () -> next.read(conflict, "hd", 100, (n,t) -> {})).code);
        Reply bad = otherNode("Xbcdef", null);
        next.prepare(bad, "hd");
        assertEquals(MediaError.Code.RESUME_OVERLAP, assertThrows(ResumeFile.Restart.class,
                () -> next.read(bad, "hd", 100, (n,t) -> {})).code);
        assertEquals(MediaError.Code.RESUME_TRACK, assertThrows(ResumeFile.Restart.class,
                () -> next.complete("sd")).code);
        assertArrayEquals("abc".getBytes("UTF-8"), Files.readAllBytes(next.file.toPath()));
    }

    @Test public void legacyCombinedCodecWasNotPartOfCheckpointKey() throws Exception {
        MediaStream stream = new MediaStream(URL, "video", "combined", "video/mp4", "avc1", Collections.emptyMap());
        VideoResult result = new VideoResult("site", "", "", "", URL, "", 1, Collections.singletonList(stream));
        assertEquals(WorkIdentity.key(result) + "|combined||video/mp4|video", DownloadPlan.profile(result, stream));
    }

    @Test public void audioRateLabelAloneRequiresByteCheckInsteadOfDiscardingTrack() throws Exception {
        String saved = "site:id|audio|mp4a|audio/mp4|128 kbps";
        String fresh = saved.replace("128", "127");
        ResumeFile audio = new ResumeFile(dir.getRoot(), "audio");
        Reply start = new Reply(200, null, "\"a\"", "abc");
        start.length = 6;
        assertThrows(EOFException.class, () -> audio.read(start, saved, 100, (n,t) -> {}));
        Reply end = new Reply(206, "bytes 0-5/6", "\"a\"", "abcdef");
        audio.prepare(end, fresh);
        assertEquals("bytes=0-", end.getRequestProperty("Range"));
        audio.read(end, fresh, 100, (n,t) -> {});
        assertArrayEquals("abcdef".getBytes("UTF-8"), Files.readAllBytes(audio.file.toPath()));
        assertThrows(ResumeFile.Restart.class, () -> audio.complete(fresh.replace("mp4a","opus")));
    }

    @Test public void missingOriginalEtagCanFallBackEvenIfServerIncludesADate() throws Exception {
        partial("\"v1\"");
        Reply dated = new Reply(206, "bytes 3-5/6", null, "def") {
            @Override public long getLastModified() { return 100000; }
            @Override public long getDate() { return 300000; }
            @Override public String getHeaderField(String key) {
                return "Last-Modified".equals(key) ? "Wed, 21 Oct 2015 07:28:00 GMT" : super.getHeaderField(key);
            }
        };
        ResumeFile next = track();
        next.prepare(dated, "hd");
        assertTrue(next.retryByBytes(dated, 206));
    }
}
