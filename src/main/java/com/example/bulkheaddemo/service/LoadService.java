package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.core.Dependency;
import com.example.bulkheaddemo.core.IsolationMode;
import com.example.bulkheaddemo.model.CheckoutResult;
import com.example.bulkheaddemo.model.DependencyCall;
import com.example.bulkheaddemo.model.DependencySummary;
import com.example.bulkheaddemo.model.LoadSummary;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
public class LoadService {

    private final CheckoutService checkoutService;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public LoadService(CheckoutService checkoutService) {
        this.checkoutService = checkoutService;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public LoadSummary run(IsolationMode mode, String tenant, int requests) {
        return run(mode, tenant, requests, null);
    }

    public LoadSummary run(
            IsolationMode mode, String tenant, int requests,
            Long recommendationsLatencyOverrideMs) {
        if (requests < 1 || requests > 32) {
            throw new IllegalArgumentException("requests must be between 1 and 32");
        }

        long started = System.nanoTime();
        List<CompletableFuture<CheckoutResult>> futures = IntStream.range(0, requests)
                .mapToObj(index -> CompletableFuture.supplyAsync(
                        () -> checkoutService.checkout(
                                tenant, mode, recommendationsLatencyOverrideMs), executor))
                .toList();

        List<CheckoutResult> results = futures.stream()
                .map(CompletableFuture::join)
                .toList();

        long wallMs = (System.nanoTime() - started) / 1_000_000;
        return summarize(mode, tenant, results, wallMs);
    }

    private LoadSummary summarize(
            IsolationMode mode,
            String tenant,
            List<CheckoutResult> results,
            long wallMs) {

        Map<String, List<DependencyCall>> byDependency = results.stream()
                .flatMap(result -> result.calls().stream())
                .collect(Collectors.groupingBy(
                        DependencyCall::dependency, LinkedHashMap::new, Collectors.toList()));

        Map<String, DependencySummary> dependencies = new LinkedHashMap<>();
        for (Dependency dependency : Dependency.values()) {
            dependencies.put(dependency.id(), DependencySummaries.summarize(
                    dependency, byDependency.getOrDefault(dependency.id(), List.of())));
        }

        int succeeded = (int) results.stream()
                .filter(result -> result.success() && !result.degraded())
                .count();
        int degraded = (int) results.stream()
                .filter(result -> result.success() && result.degraded())
                .count();
        int failed = (int) results.stream()
                .filter(result -> !result.success())
                .count();

        CheckoutResult sample = results.stream()
                .filter(result -> !result.success())
                .findFirst()
                .orElseGet(() -> results.stream()
                        .filter(CheckoutResult::degraded)
                        .findFirst()
                        .orElse(results.get(0)));

        return new LoadSummary(
                mode.name(),
                tenant,
                results.get(0).cell(),
                results.size(),
                wallMs,
                succeeded,
                degraded,
                failed,
                dependencies,
                sample);
    }
}
