package com.linkvideo.parser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;

/** Queue state and events belong to the UI thread. Workers only parse input snapshots. */
final class BatchRunner {
    interface Task {
        ParsedResult parse(int index, VideoParser.ProgressListener progress) throws Exception;
    }
    interface Events {
        void progress(int index, int percent);
        void finished(int index, ParsedResult result, Exception error);
        void complete();
    }

    static final int LIMIT = 3;
    private final Executor workers, ui;
    private final List<Job> pending = new ArrayList<>();
    private final List<Job> running = new ArrayList<>();
    private Task task;
    private Events events;

    private static final class Job {
        final String platform;
        final List<Integer> rows = new ArrayList<>();
        FutureTask<Void> work;
        boolean cancelled;
        ParsedResult result;
        Exception failure;

        Job(String platform) { this.platform = platform; }
    }

    BatchRunner(Executor workers, Executor ui) {
        this.workers = workers;
        this.ui = ui;
    }

    void start(List<Integer> targets, List<String> inputs, boolean smart, Task parse, Events listener) {
        task = parse;
        events = listener;
        Map<String, Job> links = new HashMap<>();
        for (int i : targets) {
            String input = inputs.get(i);
            String platform = "";
            String key = null;
            try {
                platform = LinkInput.parse(input).platform;
                if (smart) key = WorkIdentity.link(input);
            } catch (Exception invalid) {
                // Let the normal parser report the error against this row.
            }
            Job job = links.get(key);
            if (job == null) {
                job = new Job(platform);
                pending.add(job);
                if (key != null) links.put(key, job);
            }
            job.rows.add(i);
        }
        dispatch();
    }

    private void dispatch() {
        for (int i = 0; i < pending.size() && running.size() < LIMIT; ) {
            Job job = pending.get(i);
            int available = "抖音".equals(job.platform) ? 1 : 2;
            for (Job active : running) if (active.platform.equals(job.platform)) available--;
            if (available <= 0) { i++; continue; }
            pending.remove(i);
            running.add(job);
            launch(job, task, events);
        }
    }

    private void launch(Job job, Task parse, Events listener) {
        for (int i : job.rows) listener.progress(i, 0);
        job.work = new FutureTask<>(() -> {
            try {
                job.result = parse.parse(job.rows.get(0), percent -> {
                    HttpFetcher.checkInterrupted();
                    if (percent != 0) ui.execute(() -> {
                        if (running.contains(job) && !job.cancelled) {
                            for (int i : job.rows) listener.progress(i, percent);
                        }
                    });
                });
            } catch (Exception failure) {
                job.failure = failure;
            }
            return null;
        });
        workers.execute(() -> {
            job.work.run();
            // A cancelled HTTP request may still be unwinding. Keep its slot until it actually exits.
            ui.execute(() -> finish(job, listener));
        });
    }

    private void finish(Job job, Events listener) {
        running.remove(job);
        if (!job.cancelled) {
            for (int i : job.rows) listener.finished(i, job.result, job.failure);
        }
        dispatch();
        if (events != null && pending.isEmpty() && running.isEmpty()) {
            Events done = events;
            task = null;
            events = null;
            done.complete();
        }
    }

    void cancel() {
        pending.clear();
        task = null;
        events = null;
        for (Job job : running) {
            job.cancelled = true;
            job.work.cancel(true);
        }
    }
}
