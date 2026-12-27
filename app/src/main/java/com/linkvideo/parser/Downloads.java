package com.linkvideo.parser;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.Kind;
import com.linkvideo.parser.DownloadQueue.State;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Downloads {
    interface Host {
        void refresh();
        void drained();
    }

    enum Action { PAUSE, RESUME, CANCEL, REMOVE, DELETE_FILE }
    private static final int JOB_ID = 3101;
    private static Downloads instance;

    static Downloads get(Context context) {
        if (instance == null) instance = new Downloads((Application) context.getApplicationContext());
        return instance;
    }

    private final Application app;
    private final SharedPreferences prefs;
    private final DownloadStore store;
    private final ConnectivityManager connectivity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private final Map<Runnable, Runnable> listeners = new LinkedHashMap<>();
    private final DownloadQueue queue = new DownloadQueue();
    private Host host;
    private boolean starting;
    private boolean loaded;
    boolean loaded() { return loaded; }
    private long lastRefresh;
    private int revision;

    private Downloads(Application app) {
        this.app = app;
        prefs = app.getSharedPreferences("downloads", Context.MODE_PRIVATE);
        store = new DownloadStore(app);
        connectivity = app.getSystemService(ConnectivityManager.class);
        connectivity.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            @Override public void onLost(Network network) { networkChanged(); }
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) { networkChanged(); }
        }, main);
        store.load(items -> {
            queue.items.addAll(0, items);
            loaded = true;
            java.util.Map<String, GalleryRefresh> refreshes = new java.util.HashMap<>();
            for (Item item : items) if (item.albumKey != null && item.state != State.DONE)
                item.albumRefresh = refreshes.computeIfAbsent(item.albumKey, key -> new GalleryRefresh());
            networkChanged();
            notifyPages();
        });
    }

    private NetworkCapabilities network() {
        return connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
    }

    private static boolean online(NetworkCapabilities caps) {
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private static boolean mobile(NetworkCapabilities caps) {
        return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
    }

    boolean retryWhenOnline() {
        return SettingsPage.autoNetwork(app) && items().stream().anyMatch(item -> item.state == State.NETWORK);
    }

    private void networkChanged() {
        NetworkCapabilities caps = network();
        boolean connected = online(caps), metered = mobile(caps);
        boolean automatic = SettingsPage.autoNetwork(app);
        boolean allow = SettingsPage.mobileResume(app);
        boolean changed = false;
        for (Item item : items()) {
            if (item.active() && (!connected || metered && !allow && !item.allowMobile)) {
                if (!item.waitForNetwork()) continue;
            } else if (connected && item.networkReady(automatic, metered, allow)) {
                if (!item.resume()) continue;
                item.allowMobile = false;
            } else continue;
            store.save(item);
            changed = true;
        }
        if (changed) pump();
    }

    int limit() { return prefs.getInt("limit", 2); }

    void setLimit(int value) {
        prefs.edit().putInt("limit", value).apply();
        pump();
    }

    List<Item> items() { return queue.items; }

    Item find(String id) {
        if (id == null) return null;
        for (Item item : items()) if (item.id.equals(id)) return item;
        return null;
    }

    void observe(Runnable listener) { observe(listener, listener); }

    void observe(Runnable listener, Runnable progress) {
        networkChanged();
        listeners.put(listener, progress);
        listener.run();
    }

    void unobserve(Runnable listener) { listeners.remove(listener); }

    private void notifyPages() {
        for (Runnable listener : listeners.keySet()) listener.run();
    }

    void enqueue(Activity activity, List<Item> tasks) {
        for (Item item : tasks) if (!items().contains(item)) items().add(item);
        persistBatch(tasks);
        pump();
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("asked", false)
                && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("asked", true).apply();
            activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3102);
        }
    }

    List<Item> album(String key) {
        List<Item> group = new ArrayList<>();
        for (Item item : items()) if (key.equals(item.albumKey) && item.state != State.CANCELLED) group.add(item);
        return group;
    }

    void checkFiles(List<Item> records, java.util.function.Consumer<List<Item>> callback) {
        if (records.isEmpty()) callback.accept(java.util.Collections.emptyList());
        else store.checkFiles(records, callback);
    }

    private void persistBeforeStart(Item item) {
        persistBatch(java.util.Collections.singletonList(item));
    }

    private void persistBatch(List<Item> tasks) {
        NetworkCapabilities caps = network();
        for (Item item : tasks) {
            item.allowMobile = online(caps) && mobile(caps);
            if (!online(caps)) item.waitForNetwork();
            item.saving = true;
        }
        java.util.function.Consumer<Boolean> ready = ok -> {
            for (Item item : tasks) {
                item.saving = false;
                if (!ok && item.state != State.CANCELLED) {
                    item.state = State.FAILED;
                    item.setFailure(new MediaError(MediaError.Code.STORAGE, "无法保存任务，请检查存储空间"));
                }
            }
            if (ok && tasks.stream().anyMatch(item -> item.state == State.NETWORK)) networkChanged();
            pump();
        };
        if (tasks.size() == 1) store.save(tasks.get(0), ready);
        else store.saveBatch(tasks, ready);
    }

    void reset(Item item, boolean restart) {
        if (!items().contains(item) || !item.recoverable() || item.inFlight || item.refreshing || item.saving) return;
        item.refreshing = true;
        notifyPages();
        store.clearParts(item, ok -> {
            item.refreshing = false;
            if (ok) {
                item.setFailure(null);
                item.savedBytes = item.expectedBytes = 0;
                item.progress = null;
                item.state = State.PAUSED;
                if (restart && item.resume()) persistBeforeStart(item);
                else store.save(item);
            }
            pump();
        });
    }

    void refresh(Activity activity, Item item) {
        if (!item.recoverable() || item.inFlight || item.refreshing) return;
        if (!items().contains(item)) return;
        item.refreshing = true;
        notifyPages();
        boolean verify = item.state == State.VERIFY;
        workers.execute(() -> {
            try {
                ParsedResult fresh = MediaTransfer.refresh(item, new VideoParser(new AndroidHttpClient(activity, verify)));
                main.post(() -> {
                    item.refreshing = false;
                    item.source = fresh;
                    item.setFailure(null);
                    item.state = State.PAUSED;
                    if (!activity.isDestroyed() && !activity.isFinishing() && item.resume()) persistBeforeStart(item);
                    else store.save(item);
                    pump();
                });
            } catch (Exception failure) {
                main.post(() -> {
                    item.refreshing = false;
                    item.state = failure instanceof MediaTransfer.Verification ? State.VERIFY : State.FAILED;
                    item.setFailure(failure);
                    store.save(item);
                    notifyPages();
                });
            }
        });
    }

    int resumeTasks(List<Item> tasks) {
        List<Item> resumed = queue.resumeTasks(tasks);
        if (!resumed.isEmpty()) persistBatch(resumed);
        pump();
        return resumed.size();
    }

    void apply(List<Item> tasks, Action action) {
        if (action == Action.RESUME) {
            resumeTasks(tasks);
            return;
        }
        for (Item item : tasks) {
            if (item.refreshing || !items().contains(item)) continue;
            if (action == Action.PAUSE && item.pause()) {
                store.save(item);
            } else if (action == Action.CANCEL && item.cancel()) {
                store.remove(item);
                // A cancelled worker still holds a slot until its output has been cleaned up.
                if (!item.inFlight) {
                    items().remove(item);
                    store.clearParts(item, null);
                }
            } else if (item.state == State.DONE || item.state == State.FAILED) {
                if (action == Action.REMOVE) {
                    if (item.state == State.FAILED) store.clearParts(item, null);
                    items().remove(item);
                    store.remove(item);
                } else if (action == Action.DELETE_FILE && item.state == State.DONE) {
                    workers.execute(() -> deleteFile(item));
                }
            }
        }
        pump();
    }

    private void deleteFile(Item item) {
        try {
            if (app.getContentResolver().delete(Uri.parse(item.uri), null, null) == 1) {
                main.post(() -> {
                    items().remove(item);
                    store.remove(item);
                    notifyPages();
                });
                return;
            }
        } catch (RuntimeException unavailable) { }
        main.post(() -> Toast.makeText(LocalizedActivity.localized(app), R.string.delete_unavailable, Toast.LENGTH_LONG).show());
    }

    void start(Host service) {
        starting = false;
        host = service;
        networkChanged();
        pump();
    }

    void stopped(Host service) { stopped(service, false); }

    void stopped(Host service, boolean lostNetwork) {
        if (host != service) return;
        host = null;
        if (lostNetwork || !online(network())) {
            for (Item item : items()) if (item.waitForNetwork()) store.save(item);
            notifyPages();
        } else pauseAll();
    }

    private void pauseAll() {
        for (Item item : items()) if (item.pause()) store.save(item);
        notifyPages();
    }

    private void pump() {
        int generation = ++revision;
        boolean pending = false;
        for (Item item : items()) {
            if (item.active() || item.inFlight) {
                pending = true;
                break;
            }
        }
        if (!pending) {
            if (host != null) {
                // Keep the job alive until the last state change is durable.
                host.refresh();
                store.afterWrites(() -> {
                    if (host == null || generation != revision) return;
                    Host finished = host;
                    host = null;
                    finished.drained();
                });
            } else if (starting && Build.VERSION.SDK_INT >= 34) {
                app.getSystemService(JobScheduler.class).cancel(JOB_ID);
                starting = false;
            }
        } else if (host == null) {
            if (!starting && items().stream().anyMatch(Item::active)) schedule();
        } else {
            Item next;
            while ((next = queue.take(limit())) != null) {
                Item item = next;
                workers.execute(() -> transfer(item));
            }
            host.refresh();
        }
        notifyPages();
    }

    private void schedule() {
        starting = true;
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(app, DownloadJob.class))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setUserInitiated(true).build();
                if (app.getSystemService(JobScheduler.class).schedule(job) == JobScheduler.RESULT_SUCCESS) return;
            } else if (app.startForegroundService(new Intent(app, DownloadService.class)) != null) {
                return;
            }
        } catch (RuntimeException denied) { }
        starting = false;
        if (listeners.isEmpty()) {
            // A background start may be deferred until a page is visible again.
            for (Item item : items()) if (item.waitForNetwork()) store.save(item);
            return;
        }
        pauseAll();
        Toast.makeText(LocalizedActivity.localized(app), R.string.background_blocked, Toast.LENGTH_LONG).show();
    }

    private void transfer(Item item) {
        File directory = store.directory(item);
        // Never discard a saved partial just because the preference changed after pausing.
        boolean resumable = item.savedBytes > 0 || SettingsPage.resumeFiles(app)
                || ResumeFile.saved(directory)[0] > 0;
        VideoDownloader.DownloadedFile saved = null;
        Exception failure = null;
        try {
            if (item.attach()) {
                if (!resumable) ResumeFile.clearAll(directory);
                VideoDownloader.Progress progress = value -> main.post(() -> update(item, value));
                VideoParser parser = SettingsPage.refreshUrl(app) ? new VideoParser() : null;
                saved = MediaTransfer.download(item, source -> {
                    if (item.kind == Kind.IMAGE) {
                        ImagePostResult post = (ImagePostResult) source;
                        return ImageDownloader.download(app, post.images.get(0), progress, item, directory);
                    }
                    VideoResult result = (VideoResult) source;
                    return item.kind == Kind.COVER
                            ? VideoDownloader.downloadCover(app, result, progress, item, directory)
                            : VideoDownloader.download(app, result, progress, item, directory);
                }, parser, stage -> progress.update(new DownloadProgress(stage, 0, 0)));
            }
        } catch (Exception error) {
            failure = error;
        } finally {
            item.detach();
        }
        // Interrupt status must not prevent reading the final checkpoint.
        Thread.interrupted();
        if (!resumable && saved == null) {
            try { ResumeFile.clearAll(directory); }
            catch (java.io.IOException error) { failure = error; }
        }
        long[] partial = ResumeFile.saved(directory);
        VideoDownloader.DownloadedFile file = saved;
        Exception error = failure;
        main.post(() -> finish(item, file, error, partial));
    }

    private void update(Item item, DownloadProgress value) {
        long now = SystemClock.elapsedRealtime();
        if (item.state != State.RUNNING) return;
        item.update(value, now);
        if (value.downloadedBytes > 0 && now - item.lastCheckpoint >= 2000) {
            item.lastCheckpoint = now;
            item.savedBytes = value.downloadedBytes;
            item.expectedBytes = value.totalBytes;
            store.save(item);
        }
        if (value.downloadedBytes > 0 && now - lastRefresh < 500) return;
        lastRefresh = now;
        for (Runnable progress : listeners.values()) progress.run();
        if (host != null) host.refresh();
    }

    private void finish(Item item, VideoDownloader.DownloadedFile file, Exception error, long[] partial) {
        item.savedBytes = partial[0];
        item.expectedBytes = partial[1];
        if (file != null) {
            item.albumRefresh = null;
            item.finish(file.uri.toString(), file.displayPath, null);
            item.savedBytes = item.expectedBytes = 0;
        } else {
            item.finish("", "", error);
            if (item.state == State.FAILED) {
                if (error instanceof ResumeFile.Restart) item.state = State.RESTART;
                else if (error instanceof MediaTransfer.Verification) item.state = State.VERIFY;
                else if (!online(network())) item.state = State.NETWORK;
            }
        }
        if (item.state == State.CANCELLED) {
            items().remove(item);
            store.clearParts(item, null);
        } else {
            store.save(item);
            if (item.state == State.DONE) store.clearParts(item, null);
        }
        if (item.state == State.NETWORK) networkChanged();
        pump();
    }
}
