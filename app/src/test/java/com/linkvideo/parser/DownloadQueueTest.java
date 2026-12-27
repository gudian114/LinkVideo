package com.linkvideo.parser;

import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.State;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.CancellationException;
import org.junit.Test;
import static org.junit.Assert.*;

public class DownloadQueueTest {
    private final DownloadQueue queue = new DownloadQueue();

    private Item add(String name) {
        VideoResult video = new VideoResult("快手", name, "", "", "https://kuaishou.com/" + name, "", 1,
                Collections.singletonList(new MediaStream("https://video.example/a", "", "combined", "video/mp4",
                        Collections.singletonMap("Cookie", "SECRET_COOKIES"))));
        Item item = Item.video(video, false);
        queue.items.add(item);
        return item;
    }

    @Test public void resumeManyIgnoresDuplicatesAndDetachedTasksAndKeepsOrder() {
        Item a = add("a"), b = add("b"), c = add("c"), gone = add("gone");
        for (Item item : queue.items) item.pause();
        queue.items.remove(gone);
        b.state = State.RESTART;
        java.util.List<Item> requested = new java.util.ArrayList<>();
        for (int i = 0; i < 100; i++) Collections.addAll(requested, c, b, gone, a);
        assertEquals(java.util.Arrays.asList(c, a), queue.resumeTasks(requested));
        assertEquals(State.PAUSED, gone.state);
        assertEquals(State.RESTART, b.state);
        assertSame(a, queue.take(1));
        assertNull(queue.take(1));
    }

    @Test public void manualPauseWinsOverRestoredNetworkAndLateWorkerProgress() {
        Item a = add("a");
        for (int round = 0; round < 100; round++) {
            assertSame(a, queue.take(1));
            assertTrue(a.waitForNetwork());
            assertFalse(a.networkReady(true, false, false));
            assertTrue(a.pause());
            a.update(new DownloadProgress(DownloadProgress.Stage.TRANSFER, 12, 24), 1000);
            a.finish("", "", new java.io.IOException("late"));
            assertEquals(State.PAUSED, a.state);
            assertNull(a.progress);
            assertFalse(a.networkReady(true, false, false));
            assertTrue(a.resume());
        }
    }

    @Test public void albumGroupingKeepsCrossTabTotalsAndOmitsCancelledItems() {
        Item a = add("a"), b = add("b"), c = add("c"), d = add("d"), e = add("e");
        a.albumKey = c.albumKey = d.albumKey = "gallery";
        b.albumKey = "other";
        a.state = State.FAILED;
        c.state = State.DONE;
        d.cancel();
        java.util.Map<String, java.util.List<Item>> albums = Gallery.byAlbum(queue.items);
        assertEquals(2, albums.size());
        assertEquals(java.util.Arrays.asList(a, c), albums.get("gallery"));
        assertEquals(Collections.singletonList(b), albums.get("other"));
        Gallery gallery = new Gallery(albums.get("gallery"));
        assertEquals(50, gallery.percent());
        assertEquals(Collections.singletonList(a), gallery.failures());
        assertEquals(java.util.Arrays.asList(a, b, c, d, e), queue.items);
    }

    @Test public void albumSpeedFollowsProgressWithoutRebuildingTheGroup() {
        Item a = add("a"), b = add("b"), c = add("c");
        assertSame(a, queue.take(2));
        assertSame(b, queue.take(2));
        assertTrue(c.pause());
        a.speed = 150;
        b.speed = 250;
        c.speed = 900;
        Gallery gallery = new Gallery(queue.items);
        assertEquals(400, gallery.speed());
        b.speed = 125;
        assertEquals(275, gallery.speed());
    }

    @Test public void fillsTwoSlotsThenAdvancesInOrder() {
        Item a = add("A"), b = add("B"), c = add("C");
        assertSame(a, queue.take(2));
        assertSame(b, queue.take(2));
        assertNull(queue.take(2));
        a.finish("content://media/1", "a.mp4", null);
        assertSame(c, queue.take(2));
        assertEquals(State.DONE, a.state);
        assertFalse(a.pause());
        assertFalse(a.resume());
    }

    @Test public void pauseDoesNotReuseSlotBeforeWorkerExits() {
        Item a = add("A"), b = add("B");
        queue.take(1);
        assertTrue(a.pause());
        assertNull(queue.take(1));
        assertFalse(a.resume());
        assertThrows(CancellationException.class, a::beginPublish);
        a.finish("", "", new java.io.IOException("中断"));
        assertEquals(State.PAUSED, a.state);
        assertSame(b, queue.take(1));
        assertTrue(a.resume());
        assertSame(a, queue.take(2));
        assertNull(a.progress);
    }

    @Test public void cancelBeforeStartPreventsWorkerAndKeepsOtherTasks() {
        Item a = add("A"), b = add("B");
        queue.take(1);
        assertTrue(a.cancel());
        assertFalse(a.attach());
        a.finish("", "", new java.io.IOException("取消"));
        assertFalse(a.resume());
        assertSame(b, queue.take(1));
    }

    @Test public void cancellationCannotRemovePublishedFiles() {
        Item a = add("A");
        queue.take(1);
        a.beginPublish();
        assertFalse(a.cancel());
        assertFalse(a.pause());
        a.finish("content://media/55", "saved", null);
        assertFalse(a.cancel());
        assertEquals("saved", a.path);
        assertNull(a.source);
    }

    @Test public void failureRetryAndRestartKeepOnlyNecessaryData() throws Exception {
        Item a = add("A");
        queue.take(1);
        assertFalse(new String(a.encode(), StandardCharsets.ISO_8859_1).contains("SECRET_COOKIES"));
        Item restored = Item.restore(a.encode());
        assertEquals(State.PAUSED, restored.state);
        assertEquals(a.id, restored.id);
        assertTrue(restored.resume());
        a.finish("", "", new java.io.IOException("下载失败"));
        assertEquals(State.FAILED, a.state);
        assertTrue(a.resume());
        assertSame(a, queue.take(1));
        a.finish("content://media/17", "a.mp4", null);
        Item completed = Item.restore(a.encode());
        assertEquals(State.DONE, completed.state);
        assertNull(completed.source);
        assertEquals("content://media/17", completed.uri);
    }

    @Test public void imageTaskSnapshotsOnlyChosenImage() throws Exception {
        ImageResource one = new ImageResource(Collections.singletonList("https://img.example/one"),
                Collections.emptyMap(), 20, 20);
        ImageResource two = new ImageResource(Collections.singletonList("https://img.example/two"),
                Collections.emptyMap(), 20, 20);
        ImagePostResult post = new ImagePostResult("抖音", "图集", "", "", "", java.util.Arrays.asList(one, two));
        Item saved = Item.restore(Item.image(post, 2).encode());
        ImagePostResult copy = (ImagePostResult) saved.source;
        assertEquals(1, copy.images.size());
        assertEquals("https://img.example/two", copy.images.get(0).primaryUrl());
        assertEquals(2, saved.imageIndex);
    }

    @Test public void droppingConcurrencyDoesNotInterruptRunningItems() {
        Item a = add("A"), b = add("B"), c = add("C");
        queue.take(2);
        queue.take(2);
        assertNull(queue.take(1));
        a.finish("", "", new java.io.IOException("网络异常"));
        assertNull(queue.take(1));
        b.finish("content://media/1", "b.mp4", null);
        assertSame(c, queue.take(1));
    }

    @Test public void speedAndTimeRestartForNextTrack() {
        Item a = add("A");
        queue.take(1);
        a.update(new DownloadProgress(DownloadProgress.Stage.TRANSFER, 0, 4000), 100);
        a.update(new DownloadProgress(DownloadProgress.Stage.TRANSFER, 1000, 4000), 1100);
        assertEquals(1000L, a.speed);
        assertEquals(3L, a.secondsLeft());
        a.update(new DownloadProgress(DownloadProgress.Stage.AUDIO, 0, 0), 1200);
        assertEquals(0L, a.speed);
        assertEquals(-1L, a.secondsLeft());
    }

    @Test public void cancellingAnAttachedWorkerInterruptsItBeforePublication() throws Exception {
        Item a = add("A");
        queue.take(1);
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.FutureTask<Boolean> task = new java.util.concurrent.FutureTask<>(() -> {
            if (!a.attach()) return false;
            ready.countDown();
            try {
                Thread.sleep(5000);
                return false;
            } catch (InterruptedException expected) {
                assertThrows(CancellationException.class, a::beginPublish);
                return true;
            } finally {
                a.detach();
            }
        });
        new Thread(task).start();
        assertTrue(ready.await(2, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(a.cancel());
        assertTrue(task.get(2, java.util.concurrent.TimeUnit.SECONDS));
        a.finish("", "", new java.io.IOException("中止"));
        assertEquals(State.CANCELLED, a.state);
    }

    @Test public void waitingAndFailedTasksDoNotSilentlyStartOnRestore() throws Exception {
        Item a = add("A"), b = add("B");
        queue.take(1);
        a.finish("", "", new java.io.IOException("网络异常"));
        Item failed = Item.restore(a.encode());
        Item waiting = Item.restore(b.encode());
        assertEquals(State.FAILED, failed.state);
        assertEquals("网络异常", failed.error);
        assertEquals(State.PAUSED, waiting.state);
        assertTrue(failed.resume());
        assertTrue(waiting.resume());
    }

    @Test public void replacingBatchResultDetachesPreviousTasks() {
        BatchState.Entry row = new BatchState.Entry();
        row.input = "新链接";
        row.videoTaskId = "old-video";
        row.coverTaskId = "old-cover";
        row.acceptVideo((VideoResult) add("A").source);
        assertNull(row.videoTaskId);
        assertNull(row.coverTaskId);
    }

    @Test public void unexpectedExitRestoresDiskProgressAndKeepsIntentionalPauses() throws Exception {
        Item a = add("A");
        queue.take(1);
        a.savedBytes = 320;
        a.expectedBytes = 500;
        Item restored = Item.restore(a.encode());
        assertEquals(320, restored.savedBytes);
        assertEquals("320 B", DownloadProgress.formatBytes(restored.savedBytes));
        assertTrue(restored.resume());
        assertTrue(restored.pause());
        assertFalse(restored.networkReady(true, true, false));
        assertEquals(320, restored.savedBytes);
    }

    @Test public void networkRecoveryRespectsMobilePreferenceAndWorkerExit() {
        Item a = add("A");
        queue.take(1);
        assertTrue(a.waitForNetwork());
        assertFalse(a.networkReady(true, true, true));
        a.finish("", "", new java.io.IOException("offline"));
        assertFalse(a.networkReady(false, false, false));
        assertFalse(a.networkReady(true, true, false));
        assertTrue(a.networkReady(true, false, false));
        assertTrue(a.resume());
        assertEquals(State.WAITING, a.state);
    }

    @Test public void neverStartBeforeDatabaseCommitOrAutoRestartIncompatibleFiles() {
        Item a = add("A");
        a.saving = true;
        assertNull(queue.take(2));
        a.saving = false;
        a.state = State.RESTART;
        assertFalse(a.resume());
        assertFalse(a.networkReady(true,false,true));
        a.state = State.VERIFY;
        assertFalse(a.resume());
        assertTrue(a.cancel());
    }

    @Test public void failureCodeSurvivesProcessDeathAndResetsOnRetry() throws Exception {
        Item item = add("old");
        queue.take(1);
        item.finish("", "", new java.net.SocketTimeoutException("not a localized message"));
        Item restored = Item.restore(item.encode());
        assertEquals(MediaError.Code.NETWORK, restored.errorCode);
        assertTrue(restored.resume());
        assertEquals(MediaError.Code.UNKNOWN, restored.errorCode);
    }

    @Test public void missingCodeInLegacyRestartRecordRestoresSafely() throws Exception {
        Item item = add("legacy");
        item.state = State.RESTART;
        item.errorCode = null;
        assertEquals(MediaError.Code.INCOMPLETE, Item.restore(item.encode()).errorCode);
    }

    @Test public void resumeAllSubmitsEachEligibleItemOnceAndNeverResetsBlockedOnes() {
        Item a = add("A"), b = add("B"), c = add("C"), d = add("D"), e = add("E");
        a.state = State.PAUSED;
        b.state = State.NETWORK;
        c.state = State.VERIFY;
        d.state = State.RESTART;
        d.savedBytes = 12345;
        e.state = State.PAUSED;
        e.inFlight = true;
        assertEquals(java.util.Arrays.asList(a, b), queue.resumeTasks(queue.items));
        assertEquals(State.WAITING, a.state);
        assertEquals(State.WAITING, b.state);
        assertEquals(State.VERIFY, c.state);
        assertEquals(State.RESTART, d.state);
        assertEquals(12345, d.savedBytes);
        assertTrue(queue.resumeTasks(queue.items).isEmpty());
        e.inFlight = false;
        assertEquals(Collections.singletonList(e), queue.resumeTasks(Collections.singletonList(e)));
    }
}
