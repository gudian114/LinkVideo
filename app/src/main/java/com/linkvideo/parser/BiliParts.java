package com.linkvideo.parser;

import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.State;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class BiliParts implements Serializable {
    private static final long serialVersionUID = 1L;

    static final class Part implements Serializable {
        private static final long serialVersionUID = 1L;
        final long cid;
        final int number, seconds;
        final String title;

        Part(int number, JSONObject page) {
            this.number = number;
            cid = page.optLong("cid");
            title = page.optString("part", "").trim();
            seconds = Math.max(0, page.optInt("duration", 0));
        }
    }

    final List<Part> pages;
    final int current, total;
    private final String id, title, folder, link;

    BiliParts(String id, String title, JSONArray pages, int selected) {
        this.id = id;
        total = pages.length();
        this.title = title;
        String video = id.replaceFirst("^(bvid|aid)=", "");
        if (video.matches("[0-9]+")) video = "av" + video;
        folder = Gallery.safe(title, "Bilibili") + "_" + Gallery.safe(video, "video");
        link = "https://www.bilibili.com/video/" + video + "?p=";
        List<Part> valid = new ArrayList<>();
        int index = -1;
        for (int i = 0; i < pages.length(); i++) {
            JSONObject page = pages.optJSONObject(i);
            if (page == null || page.optLong("cid", 0) <= 0) continue;
            if (i + 1 == selected) index = valid.size();
            valid.add(new Part(i + 1, page));
        }
        this.pages = Collections.unmodifiableList(valid);
        current = index;
    }

    // Batch links download one original page, even after restoring a draft.
    BiliParts(BiliParts all) {
        id = all.id;
        title = all.title;
        folder = all.folder;
        link = all.link;
        total = all.total;
        pages = Collections.singletonList(all.pages.get(all.current));
        current = 0;
    }

    String key(int index) { return id + ":" + pages.get(index).cid; }

    // Older unfinished items still have the original work ID in their source.
    static Map<String, Item> index(List<Item> tasks) {
        Map<String, Item> result = new HashMap<>();
        for (Item item : tasks) {
            if (item.kind != DownloadQueue.Kind.VIDEO || item.state == State.CANCELLED
                    || !"哔哩哔哩".equals(item.platform)) continue;
            String key = item.partKey;
            if (key == null && item.source instanceof VideoResult) key = ((VideoResult) item.source).workId;
            if (key == null || key.isEmpty()) continue;
            Item old = result.get(key);
            if (old == null || old.state == State.DONE || item.active()
                    || !old.active() && item.state != State.DONE) result.put(key, item);
        }
        return result;
    }

    static int count(boolean[] selected) {
        int count = 0;
        for (boolean checked : selected) if (checked) count++;
        return count;
    }

    boolean[] selection() {
        boolean[] selected = new boolean[pages.size()];
        selected[current] = true;
        return selected;
    }

    List<Item> selected(boolean[] selected, Map<String, Item> existing, boolean copy) {
        List<Item> tasks = new ArrayList<>();
        for (int i = 0; i < selected.length; i++) {
            if (!selected[i]) continue;
            Item item = prepare(i, existing.get(key(i)), copy);
            if (item != null) tasks.add(item);
        }
        return tasks;
    }

    Item prepare(int index, Item existing, boolean copy) {
        if (existing != null && !(copy && existing.state == State.DONE)) {
            return existing.resume() ? existing : null;
        }
        Part part = pages.get(index);
        String number = String.format(Locale.ROOT, "P%03d", part.number);
        String name = part.title.isEmpty() ? number : number + " " + part.title;
        // Persist only this part. Its media URL is resolved when a worker starts.
        VideoResult source = new VideoResult("哔哩哔哩", title + " · " + name, "", Collections.emptyList(),
                link + part.number, "", part.seconds, Collections.emptyList(), key(index));
        Item item = Item.video(source, false);
        item.partKey = source.workId;
        item.partFolder = folder;
        item.partName = Gallery.safe(name, number);
        return item;
    }
}
