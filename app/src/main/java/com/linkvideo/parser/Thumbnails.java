package com.linkvideo.parser;

import android.graphics.Bitmap;
import android.util.LruCache;
import android.widget.ImageView;

/** Reuse covers already decoded for the on-screen preview without re-fetching download URLs. */
final class Thumbnails {
    private static final LruCache<String, Bitmap> cache = new LruCache<>(32);

    static void remember(ParsedResult source, Bitmap cover) {
        String key = WorkIdentity.key(source);
        int size = Math.max(cover.getWidth(), cover.getHeight());
        if (key.isEmpty() || size == 0) return;
        cache.put(key, Bitmap.createScaledBitmap(cover, Math.max(1, cover.getWidth() * 192 / size),
                Math.max(1, cover.getHeight() * 192 / size), true));
    }

    static void bind(ImageView view, ParsedResult source, boolean video) {
        Bitmap bitmap = source == null ? null : cache.get(WorkIdentity.key(source));
        view.setScaleType(bitmap == null ? ImageView.ScaleType.CENTER : ImageView.ScaleType.CENTER_CROP);
        if (bitmap != null) view.setImageBitmap(bitmap);
        else view.setImageResource(video ? R.drawable.ic_lv_video : R.drawable.ic_lv_image);
    }
}
