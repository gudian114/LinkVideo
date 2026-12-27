package com.linkvideo.parser;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.State;
import android.widget.CheckBox;
import java.util.ArrayList;
import java.util.List;
import java.util.BitSet;
import java.util.Map;
import java.util.HashMap;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ImageGalleryActivity extends LocalizedActivity {
    private static final String EXTRA_RESULT = "image_post_result";
    private static final int REQUEST_STORAGE = 201;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ImagePostResult result;
    private final List<View> cards = new ArrayList<>();
    private final Runnable downloadObserver = this::renderDownloads;
    private final Map<Integer, Item> byIndex = new HashMap<>();
    private BitSet selected = new BitSet();
    private boolean selecting, checking;
    private int[] pending;
    private boolean retryOnly, copyRequested;
    private String key;
    private Downloads downloads;
    private Button select, all, save, retry;
    private TextView summary;
    private boolean destroyed;

    public static void open(Context context, ImagePostResult result) {
        Intent intent = new Intent(context, ImageGalleryActivity.class);
        intent.putExtra(EXTRA_RESULT, result);
        context.startActivity(intent);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_image_gallery);
        findViewById(R.id.downloads_button).setOnClickListener(ignored -> MainActivity.openDownloads(this));
        findViewById(R.id.gallery_back).setOnClickListener(ignored -> {
            if (selecting) clearSelection();
            else finish();
        });
        AndroidCompat.applyWindowInsets(this, R.id.gallery_root);
        result = AndroidCompat.serializableExtra(getIntent(), EXTRA_RESULT, ImagePostResult.class);
        if (result == null || result.images.isEmpty()) {
            finish();
            return;
        }
        downloads = Downloads.get(this);
        key = Gallery.key(result);
        if (state != null) {
            selecting = state.getBoolean("selecting");
            selected = BitSet.valueOf(state.getLongArray("selected"));
            pending = state.getIntArray("requested");
            retryOnly = state.getBoolean("retryOnly");
            copyRequested = state.getBoolean("copyRequested");
        }
        select = findViewById(R.id.gallery_select);
        all = findViewById(R.id.gallery_all);
        save = findViewById(R.id.gallery_download);
        retry = findViewById(R.id.gallery_retry);
        summary = findViewById(R.id.gallery_summary);
        select.setOnClickListener(v -> {
            if (selecting) clearSelection();
            else { selecting = true; renderDownloads(); }
        });
        all.setOnClickListener(v -> {
            if (selected.cardinality() == cards.size()) selected.clear();
            else selected.set(1, cards.size() + 1);
            renderDownloads();
        });
        save.setOnClickListener(v -> request(selecting ? selected.stream().toArray()
                : java.util.stream.IntStream.rangeClosed(1, cards.size()).toArray(), false));
        retry.setOnClickListener(v -> request(byIndex.values().stream().filter(i -> i.state == State.FAILED)
                .mapToInt(i -> i.imageIndex).sorted().toArray(), true));
        CaptionEditor.bind(this, result.title);
        LinearLayout left = findViewById(R.id.left_column);
        LinearLayout right = findViewById(R.id.right_column);
        for (int i = 0; i < result.images.size(); i++) {
            View card = LayoutInflater.from(this).inflate(R.layout.view_image_card,
                    i % 2 == 0 ? left : right, false);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(8);
            card.setLayoutParams(params);
            if (i % 2 == 0) left.addView(card); else right.addView(card);
            bindCard(card, result.images.get(i), i + 1);
        }
    }

    private void bindCard(View card, ImageResource image, int oneBasedIndex) {
        FrameLayout frame = card.findViewById(R.id.image_frame);
        frame.setClipToOutline(true);
        ImageView imageView = card.findViewById(R.id.gallery_image);
        ProgressBar loading = card.findViewById(R.id.image_loading);
        TextView imageStatus = card.findViewById(R.id.image_status);
        Button download = card.findViewById(R.id.image_download_button);
        Button view = card.findViewById(R.id.image_view_button);
        imageView.setContentDescription(getString(R.string.image_description) + " " + oneBasedIndex);
        view.setOnClickListener(ignored -> ImageViewerActivity.open(this, image));
        cards.add(card);
        CheckBox check = card.findViewById(R.id.image_selected);
        check.setContentDescription(imageView.getContentDescription());
        check.setOnClickListener(v -> toggle(oneBasedIndex));
        frame.setOnLongClickListener(v -> { toggle(oneBasedIndex); return true; });
        frame.setOnClickListener(v -> {
            if (selecting) toggle(oneBasedIndex);
            else ImageViewerActivity.open(this, image);
        });
        download.setOnClickListener(ignored -> {
            Item item = byIndex.get(oneBasedIndex);
            if (item != null && item.state == State.DONE) {
                new Sheet(this, R.string.gallery_copy_prompt)
                    .action(R.string.redownload, () -> request(new int[]{oneBasedIndex}, false, true)).open();
            } else if (item != null && (item.state == State.VERIFY || item.state == State.RESTART)) {
                MainActivity.openDownloads(this);
            } else request(new int[]{oneBasedIndex}, false);
        });
        frame.post(() -> {
            if (destroyed) return;
            int width = frame.getWidth();
            setFrameHeight(frame, ImageAspect.heightForWidth(width, image.width, image.height));
            loadThumbnail(image, frame, imageView, loading, imageStatus, Math.max(1, width));
        });
    }

    private void loadThumbnail(ImageResource image, FrameLayout frame, ImageView imageView,
                               ProgressBar loading, TextView imageStatus, int targetWidth) {
        executor.submit(() -> {
            try {
                ImageLoader.Payload payload = new ImageLoader(DouyinRuntimeHeaders::forRequest).load(image);
                Bitmap bitmap = decodeSampled(payload.bytes, targetWidth);
                if (bitmap == null) throw new IOException("图片格式不受支持");
                handler.post(() -> {
                    if (destroyed || isFinishing()) return;
                    if (result.images.get(0) == image) Thumbnails.remember(result, bitmap);
                    imageView.setImageBitmap(bitmap);
                    imageView.setBackgroundColor(Color.TRANSPARENT);
                    setFrameHeight(frame, ImageAspect.heightForWidth(frame.getWidth(),
                            bitmap.getWidth(), bitmap.getHeight()));
                    loading.setVisibility(View.GONE);
                    imageStatus.setVisibility(View.GONE);
                });
            } catch (Exception error) {
                handler.post(() -> {
                    if (destroyed || isFinishing()) return;
                    loading.setVisibility(View.GONE);
                    imageStatus.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void toggle(int index) {
        selecting = true;
        selected.flip(index);
        renderDownloads();
    }

    private void clearSelection() {
        selected.clear();
        selecting = false;
        renderDownloads();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("selecting", selecting);
        state.putLongArray("selected", selected.toLongArray());
        state.putIntArray("requested", pending);
        state.putBoolean("retryOnly", retryOnly);
        state.putBoolean("copyRequested", copyRequested);
        super.onSaveInstanceState(state);
    }

    private void request(int[] indices, boolean retryFailures) {
        request(indices, retryFailures, false);
    }

    private void request(int[] indices, boolean retryFailures, boolean copy) {
        if (indices.length == 0 || checking || !downloads.loaded()) return;
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            Notice.show(this, R.string.image_storage_permission_needed);
            pending = indices;
            retryOnly = retryFailures;
            copyRequested = copy;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
        } else submit(indices, copy, retryFailures);
    }

    private void submit(int[] indices, boolean copy, boolean failuresOnly) {
        if (checking || !downloads.loaded()) return;
        checking = true;
        renderDownloads();
        List<Item> completed = new ArrayList<>();
        for (int index : indices) {
            Item item = byIndex.get(index);
            if (item != null && item.state == State.DONE && !copy) completed.add(item);
        }
        downloads.checkFiles(completed, missing -> {
            if (destroyed || isFinishing()) return;
            checking = false;
            if (!missing.isEmpty()) downloads.apply(missing, Downloads.Action.REMOVE);
            indexTasks();
            List<Item> tasks = new ArrayList<>();
            GalleryRefresh refresh = new GalleryRefresh();
            for (Item sibling : byIndex.values()) {
                if (sibling.albumRefresh != null) { refresh = sibling.albumRefresh; break; }
            }
            for (int index : indices) {
                Item item = Gallery.prepare(result, key, index, byIndex.get(index), copy, failuresOnly);
                if (item == null) continue;
                item.albumRefresh = refresh;
                tasks.add(item);
            }
            if (!tasks.isEmpty()) downloads.enqueue(this, tasks);
            Notice.show(this, getString(R.string.gallery_queued, tasks.size(), indices.length - tasks.size()));
            clearSelection();
        });
    }

    private void indexTasks() {
        byIndex.clear();
        for (Item item : downloads.album(key)) byIndex.put(item.imageIndex, item);
    }

    private void renderDownloads() {
        indexTasks();
        int count = selected.cardinality(), failures = 0, done = 0;
        boolean ready = downloads.loaded() && !checking;
        for (int i = 0; i < cards.size(); i++) {
            View card = cards.get(i);
            Item item = byIndex.get(i + 1);
            Button button = card.findViewById(R.id.image_download_button);
            button.setEnabled(ready && (item == null || !item.active() && !item.inFlight && !item.refreshing && !item.saving));
            button.setText(item == null ? R.string.download_image : item.active() ? R.string.image_download_running
                    : item.state == State.DONE ? R.string.redownload : item.state == State.FAILED ? R.string.update_retry
                    : item.state == State.VERIFY || item.state == State.RESTART ? R.string.downloads_title : R.string.resume);
            CheckBox check = card.findViewById(R.id.image_selected);
            check.setVisibility(selecting ? View.VISIBLE : View.GONE);
            check.setChecked(selected.get(i + 1));
            TextView badge = card.findViewById(R.id.image_number);
            String number = Integer.toString(i + 1);
            if (item != null) {
                if (item.state == State.FAILED) failures++;
                if (item.state == State.DONE) done++;
                number += " · " + DownloadText.shortStatus(this, item);
            }
            badge.setText(number);
        }
        select.setText(selecting ? android.R.string.cancel : R.string.queue_select);
        all.setVisibility(selecting ? View.VISIBLE : View.GONE);
        all.setText(count == cards.size() ? R.string.batch_deselect_all : R.string.batch_select_all);
        summary.setText(getString(selecting ? R.string.gallery_selected : R.string.gallery_saved,
                selecting ? count : done, cards.size()));
        save.setText(getString(selecting ? R.string.gallery_download_selected : R.string.gallery_download_all,
                selecting ? count : cards.size()));
        save.setEnabled(ready && (!selecting || count > 0));
        retry.setVisibility(failures > 0 && !selecting ? View.VISIBLE : View.GONE);
        retry.setEnabled(ready);
        retry.setText(getString(R.string.gallery_retry, failures));
    }

    @Override protected void onStart() {
        super.onStart();
        if (downloads != null) downloads.observe(downloadObserver);
    }

    @Override protected void onStop() {
        if (downloads != null) downloads.unobserve(downloadObserver);
        super.onStop();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_STORAGE) return;
        int[] requested = pending;
        pending = null;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && requested != null)
            submit(requested, copyRequested, retryOnly);
        else Notice.show(this, R.string.image_storage_permission_denied);
    }

    private static Bitmap decodeSampled(byte[] bytes, int targetWidth) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        while (bounds.outWidth / sample > targetWidth * 2 && sample <= 64) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private static void setFrameHeight(View frame, int height) {
        if (height <= 0 || frame.getLayoutParams().height == height) return;
        ViewGroup.LayoutParams params = frame.getLayoutParams();
        params.height = height;
        frame.setLayoutParams(params);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        executor.shutdownNow();
        super.onDestroy();
    }
}
