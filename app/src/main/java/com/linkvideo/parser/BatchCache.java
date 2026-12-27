package com.linkvideo.parser;

import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

/** Per-batch work identity cache. Unrelated works never share a network lock. */
final class BatchCache {
    private static final class Entry { ParsedResult result; }
    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

    ParsedResult resolve(String key, Callable<ParsedResult> fetch) throws Exception {
        Entry entry = entries.computeIfAbsent(key, ignored -> new Entry());
        synchronized (entry) {
            HttpFetcher.checkInterrupted();
            if (entry.result == null) entry.result = fetch.call();
            return entry.result;
        }
    }
}
