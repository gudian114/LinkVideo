package com.linkvideo.parser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;

final class DownloadQueue {
    // QUALITY is only a serialized value from the original v0.36 build.
    enum State { WAITING, RUNNING, PAUSED, NETWORK, VERIFY, RESTART, QUALITY, DONE, FAILED, CANCELLED }
    enum Kind { VIDEO, COVER, IMAGE }

    final List<Item> items = new ArrayList<>();

    List<Item> resumeTasks(List<Item> tasks) {
        List<Item> resumed = new ArrayList<>();
        Collection<Item> known = tasks.size() > 1 ? new HashSet<>(items) : items;
        for (Item item : tasks) {
            if (known.contains(item) && item.resume()) resumed.add(item);
        }
        return resumed;
    }

    Item take(int limit) {
        Item next = null;
        for (Item item : items) {
            if (item.inFlight && --limit <= 0) return null;
            if (next == null && item.state == State.WAITING && !item.saving) next = item;
        }
        if (next != null) {
            next.state = State.RUNNING;
            next.inFlight = true;
        }
        return next;
    }

    static final class Item implements Serializable {
        private static final long serialVersionUID = 1L;
        final String id = UUID.randomUUID().toString();
        final String title, platform;
        final Kind kind;
        final int imageIndex;
        String albumKey, albumFolder;
        String partKey, partFolder, partName;
        transient GalleryRefresh albumRefresh;
        volatile ParsedResult source;
        long savedBytes, expectedBytes;
        transient boolean saving;
        transient boolean refreshing;
        transient boolean allowMobile;
        transient long lastCheckpoint;
        State state = State.WAITING;
        String uri = "", path = "", error = "";
        MediaError.Code errorCode = MediaError.Code.UNKNOWN;
        transient DownloadProgress progress;
        transient long speed;
        transient boolean inFlight;
        private transient long sampleTime, sampleBytes;
        private transient Thread worker;
        private transient boolean publishing;

        private Item(ParsedResult source, Kind kind, int imageIndex) {
            this.source = source;
            this.kind = kind;
            this.imageIndex = imageIndex;
            title = source.title();
            platform = source.platform();
        }

        static Item video(VideoResult video, boolean cover) {
            if (cover && video.parts != null) video = video.withParts(null);
            return new Item(video, cover ? Kind.COVER : Kind.VIDEO, 0);
        }

        static Item image(ImagePostResult post, int index) {
            return image(post, index, Gallery.key(post));
        }

        static Item image(ImagePostResult post, int index, String key) {
            Item item = new Item(new ImagePostResult(post.platform, post.title, post.author, post.sourceUrl,
                    post.note, Collections.singletonList(post.images.get(index - 1)), post.workId), Kind.IMAGE, index);
            item.albumKey = key;
            item.albumFolder = Gallery.folder(post, key);
            return item;
        }

        String imageName() {
            return albumKey == null ? null : String.format(java.util.Locale.ROOT, "%03d", imageIndex);
        }

        boolean recoverable() {
            return state == State.PAUSED || state == State.NETWORK || state == State.FAILED
                    || needsDecision();
        }

        boolean needsDecision() {
            return state == State.VERIFY || state == State.RESTART;
        }

        boolean active() {
            return state == State.WAITING || state == State.RUNNING;
        }

        // Only the worker binding and final publication race with UI commands.
        synchronized boolean attach() {
            if (state != State.RUNNING) return false;
            worker = Thread.currentThread();
            return true;
        }

        synchronized void detach() { worker = null; }

        synchronized void beginPublish() {
            if (state != State.RUNNING || Thread.currentThread().isInterrupted()) {
                throw new CancellationException();
            }
            publishing = true;
        }

        synchronized boolean pause() {
            if ((!active() && state != State.NETWORK) || publishing) return false;
            state = State.PAUSED;
            if (worker != null) worker.interrupt();
            return true;
        }

        synchronized boolean waitForNetwork() {
            if (!active() || !pause()) return false;
            allowMobile = false;
            state = State.NETWORK;
            return true;
        }

        boolean networkReady(boolean auto, boolean mobile, boolean allowMobile) {
            return state == State.NETWORK && !inFlight && !refreshing && auto && (!mobile || allowMobile);
        }

        synchronized boolean cancel() {
            if (refreshing || (!recoverable() && !pause())) return false;
            state = State.CANCELLED;
            return true;
        }

        boolean resume() {
            if (inFlight || refreshing || saving || !recoverable() || needsDecision()) return false;
            state = State.WAITING;
            setFailure(null);
            progress = null;
            speed = 0;
            return true;
        }

        void setFailure(Exception failure) {
            errorCode = MediaError.codeOf(failure);
            error = failure == null || failure.getMessage() == null ? "" : failure.getMessage();
        }

        void finish(String uri, String path, Exception failure) {
            inFlight = publishing = false;
            if (state != State.RUNNING) return;
            this.uri = uri;
            this.path = path;
            state = uri.isEmpty() ? State.FAILED : State.DONE;
            setFailure(failure);
            if (state == State.DONE) {
                if (kind == Kind.VIDEO && "哔哩哔哩".equals(platform) && source instanceof VideoResult) {
                    partKey = ((VideoResult) source).workId;
                }
                source = null;
            }
        }

        void update(DownloadProgress next, long now) {
            if (state != State.RUNNING) return;
            if (progress == null || progress.stage != next.stage
                    || next.downloadedBytes < progress.downloadedBytes) {
                sampleTime = now;
                sampleBytes = next.downloadedBytes;
                speed = 0;
            } else if (now - sampleTime >= 500) {
                speed = (next.downloadedBytes - sampleBytes) * 1000 / (now - sampleTime);
                sampleTime = now;
                sampleBytes = next.downloadedBytes;
            }
            progress = next;
        }

        long secondsLeft() {
            if (speed <= 0 || progress.totalBytes <= 0) return -1;
            return Math.max(0, (progress.totalBytes - progress.downloadedBytes + speed - 1) / speed);
        }

        String kindLabel() {
            return kind == Kind.VIDEO ? "视频" : kind == Kind.COVER ? "封面" : "图片 " + imageIndex;
        }

        byte[] encode() throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(this);
            }
            return bytes.toByteArray();
        }

        static Item restore(byte[] data) throws IOException, ClassNotFoundException {
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(data))) {
                Item item = (Item) in.readObject();
                if (item.state == State.QUALITY) {
                    item.state = State.PAUSED;
                    item.setFailure(null);
                }
                if (item.active()) item.state = State.PAUSED;
                // Records through v0.33 only stored a localized string.
                if (item.errorCode == null) {
                    item.errorCode = item.state == State.VERIFY ? MediaError.Code.VERIFY
                            : item.state == State.RESTART ? MediaError.Code.INCOMPLETE : MediaError.Code.UNKNOWN;
                }
                return item;
            }
        }
    }
}
