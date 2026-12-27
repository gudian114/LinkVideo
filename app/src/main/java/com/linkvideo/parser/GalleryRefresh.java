package com.linkvideo.parser;

// Shared by unfinished children of the same album, never across interactive verification sessions.
final class GalleryRefresh {
    interface Load { ImagePostResult get() throws Exception; }
    private ImagePostResult latest;
    private long refreshedAt;

    synchronized ImagePostResult get(DownloadQueue.Item item, Load load) throws Exception {
        HttpFetcher.checkInterrupted();
        int index = item.imageIndex - 1;
        ImagePostResult old = (ImagePostResult) item.source;
        if (latest != null && System.nanoTime() - refreshedAt < 60_000_000_000L
                && !latest.images.get(index).urls.equals(old.images.get(0).urls)) return latest;
        ImagePostResult fresh = load.get();
        if (!WorkIdentity.same(old, fresh) || !item.albumKey.equals(Gallery.key(fresh))) {
            throw new MediaError(MediaError.Code.CHANGED, "原图集已发生变化");
        }
        latest = fresh;
        refreshedAt = System.nanoTime();
        return fresh;
    }
}
