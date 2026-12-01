package org.pcrc.mobile;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class JobExecutorTest {
    @Test public void admits100AndUsesTwoWorkers() throws Exception {
        JobExecutor executor = new JobExecutor();
        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger maxRunning = new AtomicInteger();

        for (int i = 0; i < JobExecutor.MAX_QUEUED; i++) {
            final String id = "job-" + i;
            assertTrue(executor.admit(id, "resource-" + i, () -> {
                int now = running.incrementAndGet();
                maxRunning.accumulateAndGet(now, Math::max);
                entered.countDown();
                try {
                    release.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    running.decrementAndGet();
                }
            }));
        }
        assertEquals(JobExecutor.MAX_QUEUED, executor.queuedCount());
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        assertEquals(2, maxRunning.get());
        release.countDown();

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (executor.queuedCount() != 0 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(0, executor.queuedCount());
        executor.close();
    }
}
