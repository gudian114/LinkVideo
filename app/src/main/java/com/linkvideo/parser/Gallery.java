package com.linkvideo.parser;

import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.State;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class Gallery {
    final List<Item> items;
    int done, failed, running, queued, pending;

    Gallery(List<Item> items) {
        this.items = items;
        for (Item task : items) {
            switch (task.state) {
                case DONE: done++; break;
                case FAILED: failed++; break;
                case RUNNING: running++; break;
                case WAITING: queued++; break;
                default: pending++; break;
            }
        }
    }

    static Map<String, List<Item>> byAlbum(List<Item> tasks) {
        Map<String, List<Item>> groups = new HashMap<>();
        for (Item item : tasks) {
            if (item.albumKey != null && item.state != State.CANCELLED) {
                groups.computeIfAbsent(item.albumKey, key -> new ArrayList<>()).add(item);
            }
        }
        return groups;
    }

    long speed() {
        long speed = 0;
        for (Item item : items) if (item.state == State.RUNNING) speed += item.speed;
        return speed;
    }

    int percent() { return items.isEmpty() ? 0 : done * 100 / items.size(); }

    List<Item> failures() {
        List<Item> result = new ArrayList<>();
        for (Item item : items) if (item.state == State.FAILED) result.add(item);
        return result;
    }

    static Item prepare(ImagePostResult post, String key, int index, Item existing,
                        boolean replaceSaved, boolean failuresOnly) {
        if (failuresOnly && (existing == null || existing.state != State.FAILED)) return null;
        if (existing == null || existing.state == State.DONE && replaceSaved) return Item.image(post, index, key);
        return existing.resume() ? existing : null;
    }

    // Ignore expiring query strings and CDN host changes, but never silently reorder photos.
    static String key(ImagePostResult post) {
        StringBuilder signature = new StringBuilder(WorkIdentity.key(post));
        java.util.Set<String> paths = new java.util.HashSet<>();
        java.util.Set<String> ambiguous = new java.util.HashSet<>();
        for (ImageResource image : post.images) {
            String path = URI.create(image.primaryUrl()).getRawPath();
            if (!paths.add(path)) ambiguous.add(path);
        }
        for (ImageResource image : post.images) {
            String path = URI.create(image.primaryUrl()).getRawPath();
            if (path == null || path.length() <= 1 || ambiguous.contains(path)) path = image.primaryUrl();
            signature.append('\n').append(path).append(':').append(image.width).append('x').append(image.height);
        }
        return UUID.nameUUIDFromBytes(signature.toString().getBytes(StandardCharsets.UTF_8)).toString();
    }

    static String folder(ImagePostResult post, String key) {
        return safe(post.platform, "其他") + "/" + safe(post.author, "未知作者") + "_" +
                safe(post.workId, key.substring(0, 12));
    }

    static String safe(String value, String fallback) {
        if (value == null) return fallback;
        String clean = value.replaceAll("[^\\p{L}\\p{N}_-]+", "_").replaceAll("^_+|_+$", "");
        if (clean.isEmpty()) return fallback;
        return clean.substring(0, clean.offsetByCodePoints(0, Math.min(36, clean.codePointCount(0, clean.length()))));
    }
}
