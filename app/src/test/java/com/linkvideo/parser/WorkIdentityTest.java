package com.linkvideo.parser;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class WorkIdentityTest {
    @Test public void directLinksUseStableWorkIdAndKeepParts() throws Exception {
        assertEquals(WorkIdentity.link("https://www.douyin.com/video/1234567890123456?utm_source=1"),
                WorkIdentity.link("分享 https://www.douyin.com/?modal_id=1234567890123456"));
        assertEquals(WorkIdentity.link("https://www.kuaishou.com/short-video/A01?shareToken=x"),
                WorkIdentity.link("https://www.kuaishou.com/photo/A01"));
        assertEquals(WorkIdentity.link("https://v.douyin.com/ABC/?utm_medium=copy"),
                WorkIdentity.link("https://v.douyin.com/ABC/"));
        assertNotEquals(WorkIdentity.link("https://v.douyin.com/ABC/?id=A"),
                WorkIdentity.link("https://v.douyin.com/ABC/?id=B"));
        assertNotEquals(WorkIdentity.link("https://www.bilibili.com/video/BV1xx411c7mD?p=1"),
                WorkIdentity.link("https://www.bilibili.com/video/BV1xx411c7mD?p=2"));
    }

    private VideoResult result(String url, String id) {
        return new VideoResult("哔哩哔哩", "同一标题", "", Collections.emptyList(), url, "",
                30, Collections.emptyList(), id);
    }

    @Test public void parsedAliasesMatchByCidNotTitleOrUrl() {
        VideoResult a = result("https://www.bilibili.com/video/av12", "12:111");
        VideoResult b = result("https://www.bilibili.com/video/BV1xx411c7mD", "12:111");
        assertTrue(WorkIdentity.same(a, b));
        assertFalse(WorkIdentity.same(a, result(a.sourceUrl, "12:222")));
        BatchState batch = new BatchState();
        batch.entry(0).input = "https://b23.tv/short1";
        batch.entry(0).acceptVideo(a);
        batch.next(0, false);
        batch.entry(1).input = "https://b23.tv/short2";
        batch.entry(1).acceptVideo(b);
        assertEquals(Collections.singletonList(Arrays.asList(0,1)),batch.resolvedDuplicates(batch.parseTargets()));
        batch.entry(1).skipDuplicate = true;
        assertEquals(Collections.singletonList(0),batch.downloadTargets(true));
        batch.entry(0).input = "";
        assertEquals(Collections.singletonList(1),batch.downloadTargets(true));
        assertEquals("https://b23.tv/short2",batch.entry(1).input);
    }

    @Test public void bvAvShortUrlShareMediaLookupButDifferentPartsAreIndependent() throws Exception {
        int[] lookups = {0};
        VideoParser parser = new VideoParser((url, headers) -> {
            if (url.contains("b23.tv")) return new HttpFetcher.Response(
                    "https://www.bilibili.com/video/BV1xx411c7mD?p=1", "");
            if (url.contains("/web-interface/view")) return new HttpFetcher.Response(url,
                    "{\"code\":0,\"data\":{\"bvid\":\"BV1xx411c7mD\",\"aid\":12,\"pages\":[{\"cid\":101},{\"cid\":102}]}}");
            if (!url.contains("/player/playurl")) throw new AssertionError(url);
            lookups[0]++;
            return new HttpFetcher.Response(url,
                    "{\"code\":0,\"data\":{\"format\":\"mp4\",\"durl\":[{\"url\":\"https://cdn.example/video.mp4\"}]}}");
        }, new BatchCache());
        ParsedResult one = parser.parse("https://b23.tv/test");
        assertSame(one, parser.parse("https://www.bilibili.com/video/av12"));
        ParsedResult two = parser.parse("https://www.bilibili.com/video/BV1xx411c7mD?p=2");
        assertFalse(WorkIdentity.same(one,two));
        assertEquals(2,lookups[0]);
    }

    @Test public void concurrentAliasesShareOneMediaRequest() throws Exception {
        java.util.concurrent.atomic.AtomicInteger lookups = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(2);
        VideoParser parser = new VideoParser((url, headers) -> {
            if (url.contains("/view?")) {
                barrier.await(2, java.util.concurrent.TimeUnit.SECONDS);
                return new HttpFetcher.Response(url,
                        "{\"code\":0,\"data\":{\"bvid\":\"BV1xx411c7mD\",\"cid\":11}}");
            }
            lookups.incrementAndGet();
            Thread.sleep(50);
            return new HttpFetcher.Response(url,
                    "{\"code\":0,\"data\":{\"durl\":[{\"url\":\"https://cdn.example/video.mp4\"}]}}");
        }, new BatchCache());
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<ParsedResult> one = workers.submit(() -> parser.parse("https://www.bilibili.com/video/av12"));
            java.util.concurrent.Future<ParsedResult> two = workers.submit(() -> parser.parse("BV1xx411c7mD"));
            assertSame(one.get(3, java.util.concurrent.TimeUnit.SECONDS), two.get(3, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, lookups.get());
        } finally { workers.shutdownNow(); }
    }
}
