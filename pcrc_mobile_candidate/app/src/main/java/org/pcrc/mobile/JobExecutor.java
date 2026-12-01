package org.pcrc.mobile;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Two independent workers with a durable admission queue and resource-scoped
 * exclusion. Jobs using different resource keys may run at the same time.
 */
public final class JobExecutor implements AutoCloseable {
    public static final int MAX_QUEUED = 100;
    private final ExecutorService workers;
    private final BlockingQueue<Job> queue = new ArrayBlockingQueue<>(MAX_QUEUED);
    private final AtomicInteger admitted = new AtomicInteger();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Set<String> activeResources = ConcurrentHashMap.newKeySet();
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final JobDatabase database;

    public JobExecutor() {
        this(null);
    }

    public JobExecutor(JobDatabase database) {
        this.database = database;
        ThreadFactory factory = runnable -> {
            Thread t = new Thread(runnable, "pcrc-worker");
            t.setDaemon(true);
            return t;
        };
        workers = Executors.newFixedThreadPool(2, factory);
        workers.submit(this::workerLoop);
        workers.submit(this::workerLoop);
    }

    public boolean admit(String jobId, String resourceKey, Runnable operation) {
        return admitPersistent(jobId, "", "{}", resourceKey, 0L, operation);
    }

    public boolean admitPersistent(String jobId, String missionId, String envelopeJson,
                                   String resourceKey, long expiresAt, Runnable operation) {
        return admitPersistent(jobId, missionId, envelopeJson, resourceKey, expiresAt,
                missionId + ":" + jobId, operation);
    }

    public boolean admitPersistent(String jobId, String missionId, String envelopeJson,
                                   String resourceKey, long expiresAt, String effectKey,
                                   Runnable operation) {
        if (closed.get() || jobId == null || resourceKey == null
                || effectKey == null || effectKey.isEmpty() || operation == null) {
            return false;
        }
        synchronized (this) {
            if (admitted.get() >= MAX_QUEUED || jobs.containsKey(jobId)) return false;
            if (database != null && !database.upsert(jobId, missionId, envelopeJson,
                    "QUEUED", effectKey, resourceKey, expiresAt)) {
                return false;
            }
            Job job = new Job(jobId, resourceKey, expiresAt, operation);
            if (!queue.offer(job)) return false;
            jobs.put(jobId, job);
            admitted.incrementAndGet();
            return true;
        }
    }

    public boolean restore(JobDatabase.JobRecord record, Runnable operation) {
        if (record == null || operation == null || closed.get()) return false;
        synchronized (this) {
            if (admitted.get() >= MAX_QUEUED || jobs.containsKey(record.jobId)) return false;
            Job job = new Job(record.jobId, record.resourceKey, record.expiresAt, operation);
            if (!queue.offer(job)) return false;
            jobs.put(job.jobId, job);
            admitted.incrementAndGet();
            return true;
        }
    }

    private void workerLoop() {
        while (!closed.get()) {
            Job job;
            try {
                job = queue.poll(500, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                if (closed.get()) return;
                continue;
            }
            if (job == null) continue;
            if (job.expiresAt > 0 && job.expiresAt <= System.currentTimeMillis()) {
                finish(job, "FAILED");
                if (database != null) database.markResult(job.jobId, "FAILED",
                        "{}", "authorization expired");
                continue;
            }
            if (!activeResources.add(job.resourceKey)) {
                // Keep the job admitted and durable while a conflicting resource is busy.
                if (!queue.offer(job)) {
                    Thread.yield();
                }
                try { Thread.sleep(25L); } catch (InterruptedException ignored) {
                    if (closed.get()) return;
                }
                continue;
            }
            if (database != null) {
                if (!database.claim(job.jobId)) {
                    activeResources.remove(job.resourceKey);
                    finish(job, "DONE");
                    continue;
                }
                database.markState(job.jobId, "RUNNING");
            }
            try {
                job.operation.run();
                if (database != null) {
                    String state = database.stateOf(job.jobId);
                    if (state == null || "RUNNING".equals(state) || "CLAIMED".equals(state)) {
                        database.markResult(job.jobId, "DONE", "{}", null);
                    }
                }
                finish(job, "DONE");
            } catch (Throwable failure) {
                if (database != null) {
                    String state = database.stateOf(job.jobId);
                    if (!"VERIFYING".equals(state) && !"DONE".equals(state)) {
                        database.markResult(job.jobId, "FAILED", "{}", failure.toString());
                    }
                }
                finish(job, "FAILED");
            } finally {
                activeResources.remove(job.resourceKey);
            }
        }
    }

    private void finish(Job job, String ignoredState) {
        jobs.remove(job.jobId);
        admitted.decrementAndGet();
    }

    public int queuedCount() { return admitted.get(); }
    public int workerCount() { return 2; }
    public int activeResourceCount() { return activeResources.size(); }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        workers.shutdownNow();
        queue.clear();
        activeResources.clear();
        jobs.clear();
        admitted.set(0);
    }

    private static final class Job {
        final String jobId;
        final String resourceKey;
        final long expiresAt;
        final Runnable operation;

        Job(String jobId, String resourceKey, long expiresAt, Runnable operation) {
            this.jobId = jobId;
            this.resourceKey = resourceKey;
            this.expiresAt = expiresAt;
            this.operation = operation;
        }
    }
}
