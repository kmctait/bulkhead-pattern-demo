package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.core.Admission;
import com.example.bulkheaddemo.core.Bulkhead;
import com.example.bulkheaddemo.core.BulkheadGroup;
import com.example.bulkheaddemo.core.Dependency;
import com.example.bulkheaddemo.core.IsolationMode;
import com.example.bulkheaddemo.model.BulkheadEvent;
import com.example.bulkheaddemo.model.CheckoutResult;
import com.example.bulkheaddemo.model.DependencyCall;
import com.example.bulkheaddemo.model.WorkflowCounters;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.Collectors;

/**
 * Runs a checkout workflow that calls three dependencies concurrently. Each
 * call must obtain a permit from the relevant bulkhead before it may use the
 * simulated connection.
 */
@Service
public class CheckoutService {

    private final BulkheadManager bulkheads;
    private final DependencySimulator simulator;
    private final EventLog eventLog;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    private final LongAdder checkouts = new LongAdder();
    private final LongAdder succeeded = new LongAdder();
    private final LongAdder degraded = new LongAdder();
    private final LongAdder failed = new LongAdder();

    public CheckoutService(
            BulkheadManager bulkheads,
            DependencySimulator simulator,
            EventLog eventLog) {
        this.bulkheads = bulkheads;
        this.simulator = simulator;
        this.eventLog = eventLog;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public CheckoutResult checkout(String tenant, IsolationMode mode) {
        return checkout(tenant, mode, null);
    }

    /**
     * @param recommendationsLatencyOverrideMs when set, only the recommendations
     *                                          call uses this latency. Used by the
     *                                          scenarios to simulate a slow dependency
     *                                          without slowing every request.
     */
    public CheckoutResult checkout(
            String tenant, IsolationMode mode, Long recommendationsLatencyOverrideMs) {
        String cell = bulkheads.requireTenant(tenant);
        BulkheadGroup group = bulkheads.resolve(mode, tenant);

        long started = System.nanoTime();
        List<CompletableFuture<DependencyCall>> futures = new ArrayList<>();
        for (Dependency dependency : Dependency.values()) {
            Long override = dependency == Dependency.RECOMMENDATIONS
                    ? recommendationsLatencyOverrideMs
                    : null;
            futures.add(CompletableFuture.supplyAsync(
                    () -> call(group.forDependency(dependency), dependency, override), executor));
        }

        List<DependencyCall> calls = futures.stream()
                .map(CompletableFuture::join)
                .toList();

        long totalMs = elapsedMs(started);
        boolean criticalFailure = calls.stream()
                .anyMatch(call -> call.critical() && !call.ok());
        boolean anyFallback = calls.stream().anyMatch(DependencyCall::fallback);
        boolean success = !criticalFailure;

        checkouts.increment();
        if (!success) {
            failed.increment();
        } else if (anyFallback) {
            degraded.increment();
        } else {
            succeeded.increment();
        }

        String detail = calls.stream()
                .map(call -> call.dependency() + "=" + call.status())
                .collect(Collectors.joining(", "));
        eventLog.add(new BulkheadEvent(Instant.now(), tenant, cell, mode.name(),
                success, anyFallback, totalMs, detail));

        return new CheckoutResult(
                UUID.randomUUID().toString(),
                tenant,
                cell,
                mode.name(),
                success,
                anyFallback,
                totalMs,
                calls,
                Instant.now());
    }

    /** Runs a single dependency call, used by the background batch scenario. */
    public DependencyCall callDependency(String tenant, IsolationMode mode, Dependency dependency) {
        return callDependency(tenant, mode, dependency, null);
    }

    public DependencyCall callDependency(
            String tenant, IsolationMode mode, Dependency dependency, Long latencyOverrideMs) {
        bulkheads.requireTenant(tenant);
        BulkheadGroup group = bulkheads.resolve(mode, tenant);
        return call(group.forDependency(dependency), dependency, latencyOverrideMs);
    }

    public WorkflowCounters counters() {
        return new WorkflowCounters(
                checkouts.sum(), succeeded.sum(), degraded.sum(), failed.sum());
    }

    private DependencyCall call(
            Bulkhead bulkhead, Dependency dependency, Long latencyOverrideMs) {
        long started = System.nanoTime();
        long deadline = started + TimeUnit.MILLISECONDS.toNanos(simulator.downstreamTimeoutMs());

        Admission admission = bulkhead.tryEnter();
        if (!admission.admitted()) {
            return DependencyCall.rejected(dependency, admission, elapsedMs(started));
        }

        boolean success = false;
        try {
            long latency = latencyOverrideMs == null
                    ? simulator.latencyFor(dependency)
                    : latencyOverrideMs;
            long remainingMs = Math.max(0,
                    TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()));
            if (latency > remainingMs) {
                sleep(remainingMs);
                return DependencyCall.timedOut(dependency, elapsedMs(started));
            }
            sleep(latency);
            success = true;
            return DependencyCall.ok(dependency, elapsedMs(started));
        } catch (RuntimeException e) {
            return DependencyCall.error(dependency, e.getMessage(), elapsedMs(started));
        } finally {
            bulkhead.complete(elapsedMs(started), success);
        }
    }

    private void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("call interrupted", e);
        }
    }

    private long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
