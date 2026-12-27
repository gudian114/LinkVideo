package com.linkvideo.parser;

import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.State;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import static org.junit.Assert.*;

public class Version33Test {
    private ImagePostResult post(String first, String second) {
        return new ImagePostResult("抖音", "相册", "../小/明", "https://www.douyin.com/note/123", "",
                Arrays.asList(image(first), image(second)), "123");
    }

    private ImageResource image(String path) {
        return new ImageResource(Collections.singletonList("https://img.example/" + path), null, 10, 20);
    }

    @Test public void imageKeepsOrderAndGroupAfterSavingOrProcessDeath() throws Exception {
        ImagePostResult post = post("a", "b?old");
        Item one = Item.image(post, 1);
        Item two = Item.image(post, 2);
        one.state = State.RUNNING;
        one.finish("content://test/001", "/001.jpg", null);
        one = Item.restore(one.encode());
        two = Item.restore(two.encode());
        assertNull(one.source);
        assertEquals(State.PAUSED, two.state);
        assertEquals(one.albumKey, two.albumKey);
        assertEquals("002", two.imageName());
        assertFalse(two.albumFolder.contains(".."));
        assertEquals(2, two.albumFolder.split("/").length);
        assertTrue(two.albumFolder.endsWith("_123"));
        assertEquals("002 (1).webp", DownloadFileNaming.nextAvailableName("002", "webp",
                Collections.singleton("002.WEBP")));
        assertEquals(two.albumKey, Gallery.key(post("a?new", "b?new")));
        assertNotEquals(two.albumKey, Gallery.key(post("b", "a")));
        assertNotEquals(two.albumKey, Gallery.key(post("a", "c")));
    }

    @Test public void submissionSkipsSavedAndActiveButRecoversMissing() {
        ImagePostResult post = post("a", "b");
        Item one = Item.image(post, 1), two = Item.image(post, 2);
        one.state = State.DONE;
        two.state = State.RUNNING;
        assertNull(Gallery.prepare(post, one.albumKey, 1, one, false, false));
        assertNull(Gallery.prepare(post, two.albumKey, 2, two, false, false));
        Item replacement = Gallery.prepare(post, one.albumKey, 1, one, true, false);
        assertNotEquals(one.id, replacement.id);
        assertEquals(1, replacement.imageIndex);
        assertEquals(State.DONE, one.state);
        assertNull(Gallery.prepare(post, one.albumKey, 1, one, true, true));
    }

    @Test public void pausedRetainsPartialAndFailedOnlyDoesNotStartOtherTasks() {
        ImagePostResult post = post("a", "b");
        Item task = Item.image(post, 2);
        task.state = State.PAUSED;
        task.savedBytes = 1234;
        assertNull(Gallery.prepare(post, task.albumKey, 2, task, false, true));
        assertSame(task, Gallery.prepare(post, task.albumKey, 2, task, false, false));
        assertEquals(1234L, task.savedBytes);
        assertEquals(State.WAITING, task.state);
        assertNull(Gallery.prepare(post, task.albumKey, 2, task, false, false));
        task.state = State.VERIFY;
        assertNull(Gallery.prepare(post, task.albumKey, 2, task, false, false));
        task.state = State.RESTART;
        assertNull(Gallery.prepare(post, task.albumKey, 2, task, false, false));
        task.state = State.FAILED;
        assertSame(task, Gallery.prepare(post, task.albumKey, 2, task, false, true));
    }

    @Test public void unknownOrDuplicatePhotoPathsDoNotMaskReordering() {
        assertNotEquals(Gallery.key(post("img?id=1", "img?id=2")), Gallery.key(post("img?id=2", "img?id=1")));
    }

    @Test public void retryOnlyFailuresAndDoNotDuplicate() {
        ImagePostResult post = post("a", "b");
        Item one = Item.image(post, 1), two = Item.image(post, 2);
        one.state = State.DONE;
        two.state = State.FAILED;
        Gallery group = new Gallery(Arrays.asList(one, two));
        assertEquals(1, group.done);
        assertEquals(1, group.failed);
        assertEquals(50, group.percent());
        assertEquals(Collections.singletonList(two), group.failures());
        assertTrue(two.resume());
        assertTrue(new Gallery(group.items).failures().isEmpty());
        assertFalse(two.resume());
    }

    @Test public void oneRefreshForSiblingPhotosButNeverForReorderedAlbum() throws Exception {
        GalleryRefresh cache = new GalleryRefresh();
        ImagePostResult old = post("a", "b"), next = post("a?new", "b?new");
        assertSame(next, cache.get(Item.image(old, 1), () -> next));
        assertSame(next, cache.get(Item.image(old, 2), () -> { throw new AssertionError(); }));
        assertThrows(java.io.IOException.class, () -> cache.get(Item.image(next, 2), () -> post("b", "a")));
    }

    @Test public void legacyNoticeOnlySuppressesVersionOne() {
        assertEquals(1, NoticePolicy.migrate(true));
        assertEquals(0, NoticePolicy.migrate(false));
        assertFalse(NoticePolicy.show(true, 1, 1));
        assertTrue(NoticePolicy.show(true, 2, 1));
        assertFalse(NoticePolicy.show(false, 2, 1));
        assertFalse(NoticePolicy.show(true, 1, 2));
    }

    private String notes(String tag, String json) {
        return new UpdateManifest(1,"",33,"",26,"",1,"","原文",json)
                .releaseNotes(Locale.forLanguageTag(tag));
    }

    @Test public void v032ManifestCompatibilityAndLanguageFallback() {
        String body = "{\"schemaVersion\":1,\"packageName\":\"com.linkvideo.parser\",\"versionCode\":34,"
                + "\"versionName\":\"0.34.0\",\"minSdk\":26,\"apkUrl\":\"https://example.org/app.apk\","
                + "\"sizeBytes\":20,\"sha256\":\"0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef\","
                + "\"releaseNotes\":\"说明\",\"releaseNotesI18n\":{\"en\":\"Changes\",\"zh-Hant\":\"說明\"}}";
        UpdateManifest manifest = UpdateManifestParser.parse(body);
        assertEquals("说明", manifest.releaseNotes());
        assertEquals("Changes", manifest.releaseNotes(Locale.US));
        assertEquals("說明", manifest.releaseNotes(Locale.TAIWAN));
        assertEquals("说明", manifest.releaseNotes(Locale.SIMPLIFIED_CHINESE));
        assertEquals("說明", UpdateManifestParser.parse(manifest.rawJson()).releaseNotes(Locale.forLanguageTag("zh-MO")));
        assertEquals(UpdatePolicy.Decision.UPDATE_AVAILABLE, UpdatePolicy.evaluate(manifest,"com.linkvideo.parser",33,33));
    }

    @Test public void localizedAndLegacyNotes() {
        String json = "{\"releaseNotesI18n\":{\"zh-Hans\":\"简\",\"zh-Hant\":\"繁\",\"en\":\"English\"}}";
        assertEquals("繁", notes("zh-HK", json));
        assertEquals("繁", notes("zh-Hant", json));
        assertEquals("简", notes("zh-CN", json));
        assertEquals("English", notes("en-GB", json));
        assertEquals("原文", notes("zh-TW", "{}"));
        assertEquals("原文", notes("en", "{\"releaseNotesI18n\":{\"en\":\" \"}}"));
    }
}
