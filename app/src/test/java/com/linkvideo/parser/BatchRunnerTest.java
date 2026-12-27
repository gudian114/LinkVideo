package com.linkvideo.parser;

import org.junit.After;
import org.junit.Test;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class BatchRunnerTest implements BatchRunner.Events {
    private static final String D = "https://www.douyin.com/video/123";
    private static final String B = "https://b23.tv/b";
    private static final String K = "https://www.kuaishou.com/photo/abc";
    private final BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final BatchRunner runner = new BatchRunner(pool, ui::add);
    private final List<Integer> visited = new ArrayList<>();
    private final List<Integer> failures = new ArrayList<>();
    private final List<Integer> started = new ArrayList<>();
    private int completed;

    @Override public void progress(int index, int percent) {
        if (percent == 0) started.add(index);
    }

    @Override public void finished(int index, ParsedResult result, Exception error) {
        visited.add(index);
        if (error != null) failures.add(index);
    }

    @Override public void complete() { completed++; }

    @After public void stop() { runner.cancel(); pool.shutdownNow(); }

    private void drain() throws Exception {
        while (completed == 0) {
            Runnable callback = ui.poll(3, TimeUnit.SECONDS);
            assertNotNull("batch stalled", callback);
            callback.run();
        }
        assertEquals(1, completed);
    }

    private void start(BatchRunner.Task task, String... inputs) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < inputs.length; i++) indices.add(i);
        runner.start(indices, Arrays.asList(inputs), true, task, this);
    }

    @Test public void failureInOneItemDoesNotPreventLaterItemsFromRunning() throws Exception {
        start((i, progress) -> {
            if (i == 1) throw new IOException("offline");
            return null;
        }, D, D+"4", D+"5");
        drain();
        assertEquals(Arrays.asList(0, 1, 2), visited);
        assertEquals(Arrays.asList(1), failures);
    }

    @Test public void cancellationBeforeStartDoesNotRunQueuedWork() throws Exception {
        CountDownLatch hold = new CountDownLatch(1);
        for (int i = 0; i < 4; i++) pool.execute(() -> {
            try { hold.await(); } catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
        });
        AtomicInteger calls = new AtomicInteger();
        start((i,p) -> { calls.incrementAndGet(); return null; }, D, B, K);
        runner.cancel();
        hold.countDown();
        start((i,p) -> null, D);
        drain();
        assertEquals(0, calls.get());
        assertEquals(Arrays.asList(0), visited);
    }

    @Test public void cancellationInterruptsActiveAndDiscardsLateProgressAndResults() throws Exception {
        CountDownLatch working = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        start((i,p) -> {
            working.countDown();
            try { Thread.sleep(5000); } catch (InterruptedException stop) { interrupted.countDown(); }
            p.onProgress(0);
            return null;
        }, D, D+"4");
        assertTrue(working.await(2, TimeUnit.SECONDS));
        runner.cancel();
        assertTrue(interrupted.await(2, TimeUnit.SECONDS));
        start((i,p) -> null, D);
        drain();
        assertEquals(Arrays.asList(0,0), started);
        assertEquals(Arrays.asList(0), visited);
    }

    @Test public void cancelledVerificationOnlyEndsItsOwnItem() throws Exception {
        start((i,p) -> { if (i == 0) throw new CancellationException(); return null; }, D, D+"4");
        drain();
        assertEquals(Arrays.asList(0,1), visited);
        assertEquals(Arrays.asList(0), failures);
    }

    @Test public void waitingForFirstDoesNotBlockOtherPlatforms() throws Exception {
        CountDownLatch other = new CountDownLatch(2);
        start((i,p) -> {
            if (i == 0 && !other.await(2,TimeUnit.SECONDS)) throw new IOException("blocked");
            if (i >= 2) other.countDown();
            return null;
        }, D, D+"4", B, K);
        assertEquals(Arrays.asList(0,2,3), started);
        drain();
        assertTrue(failures.isEmpty());
        assertEquals(4, visited.size());
    }

    @Test public void duplicateKeepsBothRowsButUsesOneRequest() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        start((i,p) -> { calls.incrementAndGet(); return null; }, D, D+"?utm_source=1");
        drain();
        assertEquals(1, calls.get());
        assertEquals(Arrays.asList(0,1), visited);
    }

    @Test public void platformLimitsAndGlobalLimitHoldWithSmartLinksOff() throws Exception {
        for (String link : Arrays.asList(D, K, B)) {
            completed = 0;
            started.clear();
            runner.start(Arrays.asList(0,1,2,3), Arrays.asList(link,link,link,link), false, (i,p) -> null, this);
            assertEquals(link.equals(D) ? 1 : 2, started.size());
            drain();
            assertEquals(4, started.size());
        }
        completed = 0;
        started.clear();
        start((i,p) -> null, K, K+"1", B, B+"1", D);
        assertEquals(Arrays.asList(0,1,2), started);
        drain();
        assertEquals(5, started.size());
    }

    @Test public void cancelAfterWorkerExitDropsAlreadyQueuedCallbacks() throws Exception {
        start((i,p) -> { p.onProgress(80); return null; }, K);
        Runnable progress = ui.poll(2, TimeUnit.SECONDS);
        Runnable finish = ui.poll(2, TimeUnit.SECONDS);
        assertNotNull(progress);
        assertNotNull(finish);
        runner.cancel();
        start((i,p) -> null, B);
        progress.run();
        finish.run();
        assertTrue(visited.isEmpty());
        assertEquals(0, completed);
        drain();
        assertEquals(Arrays.asList(0), visited);
    }

    @Test public void reverseCompletionPreservesOriginalIndicesAndSkipsEmptyRows() throws Exception {
        CountDownLatch first = new CountDownLatch(1);
        runner.start(Arrays.asList(0,2), Arrays.asList(K, "", B), true, (i,p) -> {
            if (i == 0 && !first.await(2,TimeUnit.SECONDS)) throw new IOException();
            return null;
        }, this);
        Runnable second = ui.poll(2, TimeUnit.SECONDS);
        assertNotNull(second);
        second.run();
        first.countDown();
        drain();
        assertTrue(failures.isEmpty());
        assertEquals(Arrays.asList(2,0), visited);
    }
}
