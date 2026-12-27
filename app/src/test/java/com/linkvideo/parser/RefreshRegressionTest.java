package com.linkvideo.parser;

import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class RefreshRegressionTest {
    private static final String BASE = "https://www.bilibili.com/video/BV1xx411c7mD";

    private static VideoParser parser(int... heights) { return response("30/1", 90, heights); }

    private static VideoParser response(String fps, int duration, int... heights) {
        return new VideoParser((url, headers) -> {
            JSONObject data;
            if (url.contains("/view?")) {
                data = new JSONObject().put("bvid", "BV1xx411c7mD").put("title", "audit")
                        .put("duration", 300).put("pages", new JSONArray()
                                .put(new JSONObject().put("part", "Part 1").put("duration", 210).put("cid", 11))
                                .put(new JSONObject().put("part", "Part 2").put("duration", duration).put("cid", 22)));
            } else if (url.contains("fnval=16")) {
                JSONArray video = new JSONArray();
                for (int h : heights) {
                    video.put(new JSONObject().put("width", h * 16 / 9).put("height", h)
                            .put("bandwidth", h * 5000).put("frameRate", fps)
                            .put("baseUrl", "https://media.example/v" + h + ".mp4")
                            .put("codecs", "avc1.42").put("mimeType", "video/mp4"));
                }
                JSONObject audio = new JSONObject().put("baseUrl", "https://media.example/a.m4a")
                        .put("codecs", "mp4a.40.2").put("bandwidth", 128000).put("mimeType", "audio/mp4");
                data = new JSONObject().put("dash", new JSONObject().put("video", video)
                        .put("audio", new JSONArray().put(audio)));
            } else if (url.contains("fnval=0")) {
                data = new JSONObject().put("durl", new JSONArray()
                        .put(new JSONObject().put("url", "https://media.example/preview.mp4")));
            } else throw new AssertionError(url);
            return new HttpFetcher.Response(url, new JSONObject().put("code", 0).put("data", data).toString());
        });
    }

    private static VideoResult parse(VideoParser parser) throws Exception {
        return (VideoResult) parser.parse(BASE + "?p=2");
    }

    private static DownloadQueue.Item pendingPart() {
        VideoResult pending = new VideoResult("哔哩哔哩", "audit", "", java.util.Collections.emptyList(),
                BASE + "?p=2", "", 90, java.util.Collections.emptyList(), "BV1xx411c7mD:22");
        return DownloadQueue.Item.video(pending, false);
    }

    @Test public void queuedPartGetsAddressOnlyWhenTransferStarts() throws Exception {
        DownloadQueue.Item item = pendingPart();
        assertTrue(((VideoResult) item.source).streams.isEmpty());
        String url = MediaTransfer.download(item, source -> DownloadPlan.create((VideoResult) source).video.url,
                parser(1080), stage -> {});
        assertTrue(url.endsWith("/v1080.mp4"));
        assertFalse(((VideoResult) item.source).streams.isEmpty());
    }

    @Test public void manualRefreshOfWaitingPartDoesNotRequireAnOldTrack() throws Exception {
        VideoResult video = (VideoResult) MediaTransfer.refresh(pendingPart(), parser(720));
        assertEquals("BV1xx411c7mD:22", video.workId);
        assertEquals(90, video.durationSeconds, 0);
        assertTrue(DownloadPlan.create(video).requiresMux());
    }

    @Test public void movingAnEpisodeKeepsItsCidAndSavedProgress() throws Exception {
        DownloadQueue.Item item = pendingPart();
        item.source = parse(parser(720));
        item.savedBytes = 32768;
        VideoParser reordered = new VideoParser((url, headers) -> {
            JSONObject data;
            if (url.contains("/view?")) {
                data = new JSONObject().put("bvid", "BV1xx411c7mD").put("pages", new JSONArray()
                        .put(new JSONObject().put("cid", 22).put("duration", 90))
                        .put(new JSONObject().put("cid", 11).put("duration", 210)));
            } else {
                assertTrue(url, url.contains("cid=22&"));
                data = new JSONObject().put("durl", new JSONArray()
                        .put(new JSONObject().put("url", "https://media.example/right.mp4")));
            }
            return new HttpFetcher.Response(url, new JSONObject().put("code", 0).put("data", data).toString());
        });
        VideoResult fresh = (VideoResult) MediaTransfer.refresh(item, reordered);
        assertEquals("BV1xx411c7mD:22", fresh.workId);
        assertEquals(90, fresh.durationSeconds, 0);
        assertEquals(32768, item.savedBytes);
    }

    @Test public void partListKeepsOwnTitlesDurationsAndCurrentIndex() throws Exception {
        VideoResult result = parse(parser(720));
        BiliParts parts = result.parts;
        assertEquals(1, parts.current);
        assertEquals(2, parts.pages.size());
        assertEquals("Part 1", parts.pages.get(0).title);
        assertEquals(210, parts.pages.get(0).seconds);
        assertEquals(90, parts.pages.get(1).seconds);
        assertEquals("BV1xx411c7mD:11", parts.key(0));
        assertEquals(result.workId, parts.key(parts.current));
        assertNull(DownloadQueue.Item.video(result, true).partName);
    }

    @Test public void selectingOnePartStoresOnlyThatPartAndKeepsPreview() throws Exception {
        VideoResult result = parse(parser(720));
        BiliParts parts = result.parts;
        DownloadQueue.Item first = parts.prepare(0, null, false);
        DownloadQueue.Item second = parts.prepare(1, null, false);
        assertNotEquals(first.id, second.id);
        assertEquals("P001_Part_1", first.partName);
        assertEquals("P002_Part_2", second.partName);
        assertEquals("audit_BV1xx411c7mD", second.partFolder);
        assertEquals(first.partFolder, second.partFolder);
        DownloadQueue.Item restored = DownloadQueue.Item.restore(second.encode());
        assertEquals(second.partKey, restored.partKey);
        assertEquals(second.partName, restored.partName);
        assertEquals(DownloadQueue.State.PAUSED, restored.state);
        assertEquals(BASE + "?p=2", restored.source.sourceUrl());
        assertNull(((VideoResult) restored.source).parts);
        assertTrue(((VideoResult) restored.source).streams.isEmpty());
        assertNotNull(MediaSelection.preview(result));
        VideoResult fresh = (VideoResult) MediaTransfer.refresh(restored, parser(720));
        assertNull(fresh.parts);
        assertEquals(2, fresh.streams.size());
    }

    @Test public void existingPartResumesOldIdWithoutOverwritingDecisionOrProgress() throws Exception {
        VideoResult result = parse(parser(720));
        BiliParts parts = result.parts;
        DownloadQueue.Item old = DownloadQueue.Item.video(result, false);
        old.savedBytes = 999;
        old.state = DownloadQueue.State.PAUSED;
        java.util.Map<String, DownloadQueue.Item> existing = BiliParts.index(java.util.Arrays.asList(old,
                DownloadQueue.Item.video(result, true)));
        assertNull(existing.get(parts.key(0)));
        assertSame(old, parts.prepare(1, existing.get(parts.key(1)), false));
        assertEquals(999, old.savedBytes);
        assertEquals(DownloadQueue.State.WAITING, old.state);
        assertNull(parts.prepare(1, old, true));
        old.state = DownloadQueue.State.RESTART;
        assertNull(parts.prepare(1, old, true));
        old.state = DownloadQueue.State.FAILED;
        assertSame(old, parts.prepare(1, old, false));
        assertEquals(999, old.savedBytes);
    }

    @Test public void completedAndCancelledPartRecordsHaveDifferentRules() throws Exception {
        BiliParts parts = parse(parser(720)).parts;
        DownloadQueue.Item item = parts.prepare(1, null, false);
        item.state = DownloadQueue.State.RUNNING;
        item.finish("uri", "saved", null);
        assertNull(item.source);
        DownloadQueue.Item cancelled = parts.prepare(1, null, false);
        cancelled.state = DownloadQueue.State.CANCELLED;
        assertSame(item, BiliParts.index(java.util.Arrays.asList(item, cancelled)).get(parts.key(1)));
        assertNull(parts.prepare(1, item, false));
        assertNotEquals(item.id, parts.prepare(1, item, true).id);
    }

    @Test public void incompletePartMetadataKeepsOriginalNumbersAndSafePaths() throws Exception {
        JSONArray pages = new JSONArray().put(new JSONObject().put("cid", 11)).put(JSONObject.NULL)
                .put(new JSONObject().put("cid", 22).put("part", "../a/b").put("duration", -1));
        BiliParts parts = new BiliParts("BV1xx411c7mD", "../a:b", pages, 3);
        assertEquals(2, parts.pages.size());
        assertEquals(0, parts.pages.get(parts.current).seconds);
        DownloadQueue.Item last = parts.prepare(parts.current, null, false);
        assertEquals("P003_a_b", last.partName);
        assertEquals("a_b_BV1xx411c7mD", last.partFolder);
        assertEquals(BASE + "?p=3", last.source.sourceUrl());
    }

    @Test public void currentOnlyAndSelectAllWorkWithoutExpandingBatchLinks() throws Exception {
        BiliParts parts = parse(parser(720)).parts;
        boolean[] selected = parts.selection();
        assertArrayEquals(new boolean[]{false, true}, selected);
        java.util.Map<String, DownloadQueue.Item> existing = new java.util.HashMap<>();
        java.util.List<DownloadQueue.Item> tasks = parts.selected(selected, existing, false);
        assertEquals(1, tasks.size());
        assertEquals("P002_Part_2", tasks.get(0).partName);
        existing.put(tasks.get(0).partKey, tasks.get(0));
        selected[0] = true;
        tasks = parts.selected(selected, existing, false);
        assertEquals(1, tasks.size());
        assertEquals("P001_Part_1", tasks.get(0).partName);
        assertEquals(2, parts.selected(selected, java.util.Collections.emptyMap(), false).size());
        assertTrue(parts.selected(new boolean[2], existing, false).isEmpty());
    }

    @Test public void anUnavailablePartCannotFallBackToAnotherOrTouchThePartial() throws Exception {
        BiliParts parts = parse(parser(720)).parts;
        DownloadQueue.Item item = parts.prepare(1, null, false);
        item.savedBytes = 12345;
        VideoParser removed = new VideoParser((url, headers) -> {
            assertTrue(url.contains("/view?"));
            return new HttpFetcher.Response(url, new JSONObject().put("code", 0).put("data",
                    new JSONObject().put("bvid", "BV1xx411c7mD").put("pages",
                            new JSONArray().put(new JSONObject().put("cid", 11)))).toString());
        });
        MediaError failure = assertThrows(MediaError.class, () -> MediaTransfer.download(item, source -> {
            fail("A removed part must not reach the downloader");
            return null;
        }, removed, stage -> {}));
        assertEquals(MediaError.Code.CHANGED, failure.code);
        assertEquals(12345, item.savedBytes);
        assertEquals("BV1xx411c7mD:22", ((VideoResult) item.source).workId);
    }

    @Test public void completedLegacyVideoKeepsItsIdentityWithoutRetainingTheMediaUrl() throws Exception {
        VideoResult video = parse(parser(720));
        DownloadQueue.Item item = DownloadQueue.Item.video(video, false);
        item.state = DownloadQueue.State.RUNNING;
        item.finish("uri", "path", null);
        DownloadQueue.Item restored = DownloadQueue.Item.restore(item.encode());
        assertNull(restored.source);
        assertSame(restored, BiliParts.index(java.util.Collections.singletonList(restored)).get(video.workId));
    }

    @Test public void longSeriesUsesOriginalNumbersWithoutSerializingListPerTask() throws Exception {
        JSONArray pages = new JSONArray();
        for (int i = 1; i <= 500; i++) pages.put(new JSONObject().put("cid", 1000 + i).put("part", "lesson"));
        BiliParts parts = new BiliParts("BV1xx411c7mD", "course", pages, 336);
        boolean[] selected = parts.selection();
        selected[0] = selected[499] = true;
        java.util.List<DownloadQueue.Item> tasks = parts.selected(selected, java.util.Collections.emptyMap(), false);
        assertEquals(3, tasks.size());
        assertEquals("P001_lesson", tasks.get(0).partName);
        assertEquals("P336_lesson", tasks.get(1).partName);
        assertEquals("P500_lesson", tasks.get(2).partName);
        assertTrue(tasks.get(2).encode().length < 4096);
        assertEquals("BV1xx411c7mD:1500", tasks.get(2).partKey);
    }

    @Test public void draftKeepsOnlyTheRequestedPartAndNeverShrinksTheHomePicker() throws Exception {
        VideoResult home = parse(parser(720));
        BatchState.Entry row = new BatchState().entry(0);
        row.input = BASE + "?p=2";
        row.acceptVideo(home);
        row.editedCaption = "edited";
        VideoResult compact = (VideoResult) row.result;
        assertEquals(1, compact.parts.pages.size());
        assertEquals(2, home.parts.pages.size());
        assertEquals("edited", row.caption());
        assertTrue(WorkIdentity.same(home, compact));
        assertEquals(90, compact.durationSeconds, 0);
        assertEquals(MediaSelection.preview(home).url, MediaSelection.preview(compact).url);
        DownloadQueue.Item task = compact.parts.prepare(compact.parts.current, null, false);
        assertEquals("P002_Part_2", task.partName);
        assertEquals(BASE + "?p=2", task.source.sourceUrl());
        assertEquals("BV1xx411c7mD:22", task.partKey);
    }

    @Test public void coverTaskDoesNotPersistTheWholeEpisodeDirectory() throws Exception {
        VideoResult home = parse(parser(720));
        DownloadQueue.Item saved = DownloadQueue.Item.restore(DownloadQueue.Item.video(home, true).encode());
        VideoResult cover = (VideoResult) saved.source;
        assertNull(cover.parts);
        assertEquals(2, home.parts.pages.size());
        assertEquals(home.coverUrls, cover.coverUrls);
        assertTrue(WorkIdentity.same(home, cover));
        assertEquals(home.sourceUrl, cover.sourceUrl);
        assertEquals(DownloadQueue.Kind.COVER, saved.kind);
    }

    @Test public void selectedPageOwnsDurationAndIdentity() throws Exception {
        VideoResult first = (VideoResult) parser(720).parse(BASE);
        VideoResult second = parse(parser(720));
        assertEquals(210, first.durationSeconds, 0);
        assertEquals(90, second.durationSeconds, 0);
        assertFalse(WorkIdentity.same(first, second));
        assertTrue(second.title.endsWith("Part 2"));
    }

    @Test public void unknownPageLengthDoesNotShowWholeWork() throws Exception {
        assertEquals(0, parse(response("30", 0, 720)).durationSeconds, 0);
    }

    @Test public void expiredAddressWithMissingDetailsRefreshesWithoutDroppingProgress() throws Exception {
        String link = "https://www.douyin.com/video/7312345678901234567";
        VideoParser parser = new VideoParser((url, headers) -> {
            JSONObject address = new JSONObject().put("url_list", new JSONArray().put("https://media.example/new.mp4"));
            JSONObject record = new JSONObject().put("aweme_id", "7312345678901234567")
                    .put("video", new JSONObject().put("play_addr", address));
            return new HttpFetcher.Response(url, "window._ROUTER_DATA=" + record);
        });
        DownloadQueue.Item item = DownloadQueue.Item.video((VideoResult) parser.parse(link), false);
        item.savedBytes = 42800000;
        assertTrue(MediaTransfer.refresh(item, parser) instanceof VideoResult);
        AtomicInteger calls = new AtomicInteger();
        String url = MediaTransfer.download(item, source -> {
            if (calls.incrementAndGet() == 1) throw new MediaTransfer.HttpFailure(403);
            return DownloadPlan.create((VideoResult) source).video.url;
        }, parser, stage -> {});
        assertTrue(url.endsWith("/new.mp4"));
        assertEquals(42800000, item.savedBytes);
        assertEquals(2, calls.get());
    }

    @Test public void reorderedRefreshKeepsOriginalAndPreview() throws Exception {
        DownloadQueue.Item item = DownloadQueue.Item.video(parse(parser(1080)), false);
        VideoResult fresh = (VideoResult) MediaTransfer.refresh(item, response("30", 90, 720, 1080));
        assertTrue(DownloadPlan.create(fresh).video.url.endsWith("v1080.mp4"));
        assertEquals("preview", MediaSelection.preview(fresh).kind);
    }

    @Test public void coverRefreshDoesNotRequireAVideoTrackMatch() throws Exception {
        DownloadQueue.Item cover = DownloadQueue.Item.video(parse(parser(1080)), true);
        assertTrue(MediaTransfer.refresh(cover, parser(720)) instanceof VideoResult);
    }

    @Test public void singlePageWithoutDurationFallsBackToWork() throws Exception {
        VideoParser one = new VideoParser((url, headers) -> {
            JSONObject data = url.contains("/view?")
                    ? new JSONObject().put("duration", 43).put("pages", new JSONArray().put(new JSONObject().put("cid", 11)))
                    : new JSONObject().put("durl", new JSONArray().put(new JSONObject().put("url", "https://cdn.example/a.mp4")));
            return new HttpFetcher.Response(url, new JSONObject().put("code", 0).put("data", data).toString());
        });
        VideoResult single = (VideoResult) one.parse(BASE);
        assertEquals(43, single.durationSeconds, 0);
        assertNull(single.parts);
        assertNull(DownloadQueue.Item.video(single, false).partName);
        assertThrows(ParseFailure.class, () -> one.parse(BASE + "?p=2"));
    }

    @Test public void differentPartCannotReplaceSource() throws Exception {
        DownloadQueue.Item item = DownloadQueue.Item.video(parse(parser(720)), false);
        VideoParser changed = new VideoParser((url, headers) -> new HttpFetcher.Response(url,
                url.contains("/view?")
                ? "{\"code\":0,\"data\":{\"bvid\":\"BV1xx411c7mD\",\"cid\":99}}"
                : "{\"code\":0,\"data\":{\"durl\":[{\"url\":\"https://media.example/a.mp4\"}]}}"));
        MediaError failure = assertThrows(MediaError.class, () -> MediaTransfer.refresh(item, changed));
        assertEquals(MediaError.Code.CHANGED, failure.code);
    }
}
