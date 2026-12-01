package org.pcrc.mobile;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

public final class JobExecutor implements AutoCloseable {
    public static final int MAX_QUEUED = 100;
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private final AtomicInteger queued = new AtomicInteger();
    private final Set<String> activeResources = ConcurrentHashMap.newKeySet();
    private final Map<String, Future<?>> jobs = new ConcurrentHashMap<>();

    public boolean admit(String jobId, String resourceKey, Runnable operation) {
        if (jobId == null || resourceKey == null || operation == null) return false;
        if (queued.get() >= MAX_QUEUED) return false;
        if (!activeResources.add(resourceKey)) return false;
        queued.incrementAndGet();
        Future<?> f = workers.submit(() -> {
            try {
                operation.run();
            } finally {
                activeResources.remove(resourceKey);
                queued.decrementAndGet();
                jobs.remove(jobId);
            }
        });
        jobs.put(jobId, f);
        return true;
    }

    public int queuedCount() { return queued.get(); }
    public int workerCount() { return 2; }

    @Override public void close() {
        workers.shutdownNow();
        activeResources.clear();
        jobs.clear();
    }
}
