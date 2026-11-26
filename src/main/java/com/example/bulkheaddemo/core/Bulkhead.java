package com.example.bulkheaddemo.core;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;

/**
 * A bounded pool of permits that models a per-dependency connection pool or
 * thread pool. Callers either acquire a permit immediately, wait for one in a
 * bounded queue, or are rejected.
 *
 * <p>The pool is resizable at runtime. Reducing capacity below the current
 * number of users makes the available permits negative, so new callers wait
 * until enough in-flight calls finish.</p>
 */
public final class Bulkhead {

    private final String name;
    private final ResizableSemaphore permits;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger waiting = new AtomicInteger();

    private final LongAdder admitted = new LongAdder();
    private final LongAdder completed = new LongAdder();
    private final LongAdder rejectedQueue = new LongAdder();
    private final LongAdder rejectedTimeout = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder totalLatencyMs = new LongAdder();
    private final LongAccumulator maxLatencyMs = new LongAccumulator(Long::max, 0);

    private volatile int maxConcurrent;
    private volatile int maxQueue;
    private volatile long maxWaitMs;

    public Bulkhead(String name, int maxConcurrent, int maxQueue, long maxWaitMs) {
        if (maxConcurrent < 1) {
            throw new IllegalArgumentException("maxConcurrent must be at least 1");
        }
        if (maxQueue < 0) {
            throw new IllegalArgumentException("maxQueue must not be negative");
        }
        if (maxWaitMs < 0) {
            throw new IllegalArgumentException("maxWaitMs must not be negative");
        }
        this.name = name;
        this.maxConcurrent = maxConcurrent;
        this.maxQueue = maxQueue;
        this.maxWaitMs = maxWaitMs;
        this.permits = new ResizableSemaphore(maxConcurrent);
    }

    public Admission tryEnter() {
        if (permits.tryAcquire()) {
            admitted.increment();
            inFlight.incrementAndGet();
            return Admission.admitted(0);
        }

        int queued = waiting.incrementAndGet();
        if (queued > maxQueue) {
            waiting.decrementAndGet();
            rejectedQueue.increment();
            return Admission.rejectedQueue();
        }

        long started = System.nanoTime();
        try {
            if (permits.tryAcquire(maxWaitMs, TimeUnit.MILLISECONDS)) {
                admitted.increment();
                inFlight.incrementAndGet();
                return Admission.admitted(elapsedMs(started));
            }
            rejectedTimeout.increment();
            return Admission.rejectedTimeout(elapsedMs(started));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            rejectedTimeout.increment();
            return Admission.rejectedTimeout(elapsedMs(started));
        } finally {
            waiting.decrementAndGet();
        }
    }

    /** Records the outcome of an admitted call, then returns its permit. */
    public void complete(long latencyMs, boolean success) {
        if (success) {
            completed.increment();
        } else {
            failed.increment();
        }
        totalLatencyMs.add(Math.max(0, latencyMs));
        maxLatencyMs.accumulate(Math.max(0, latencyMs));
        inFlight.decrementAndGet();
        permits.release();
    }

    public synchronized void resize(int newMaxConcurrent) {
        if (newMaxConcurrent < 1) {
            throw new IllegalArgumentException("maxConcurrent must be at least 1");
        }
        int delta = newMaxConcurrent - maxConcurrent;
        if (delta > 0) {
            permits.release(delta);
        } else if (delta < 0) {
            permits.reduce(-delta);
        }
        maxConcurrent = newMaxConcurrent;
    }

    public void setMaxQueue(int newMaxQueue) {
        if (newMaxQueue < 0) {
            throw new IllegalArgumentException("maxQueue must not be negative");
        }
        maxQueue = newMaxQueue;
    }

    public void setMaxWaitMs(long newMaxWaitMs) {
        if (newMaxWaitMs < 0) {
            throw new IllegalArgumentException("maxWaitMs must not be negative");
        }
        maxWaitMs = newMaxWaitMs;
    }

    public String name() {
        return name;
    }

    public int maxConcurrent() {
        return maxConcurrent;
    }

    public int maxQueue() {
        return maxQueue;
    }

    public long maxWaitMs() {
        return maxWaitMs;
    }

    public int inFlight() {
        return inFlight.get();
    }

    public int waiting() {
        return waiting.get();
    }

    public boolean idle() {
        return inFlight.get() == 0 && waiting.get() == 0;
    }

    public void resetMetrics() {
        admitted.reset();
        completed.reset();
        rejectedQueue.reset();
        rejectedTimeout.reset();
        failed.reset();
        totalLatencyMs.reset();
        maxLatencyMs.reset();
    }

    public BulkheadSnapshot snapshot(String group) {
        long finished = completed.sum() + failed.sum();
        double average = finished == 0 ? 0 : (double) totalLatencyMs.sum() / finished;
        double utilization = Math.min(100.0, inFlight.get() * 100.0 / maxConcurrent);
        return new BulkheadSnapshot(
                group,
                name,
                maxConcurrent,
                inFlight.get(),
                waiting.get(),
                maxQueue,
                admitted.sum(),
                completed.sum(),
                rejectedQueue.sum(),
                rejectedTimeout.sum(),
                failed.sum(),
                average,
                maxLatencyMs.get(),
                utilization);
    }

    private long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /** Semaphore exposes reducePermits only to subclasses. */
    private static final class ResizableSemaphore extends Semaphore {

        private ResizableSemaphore(int permits) {
            super(permits, true);
        }

        private void reduce(int reduction) {
            reducePermits(reduction);
        }
    }
}
