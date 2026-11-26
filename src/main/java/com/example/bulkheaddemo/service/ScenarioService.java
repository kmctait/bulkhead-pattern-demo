package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.core.Dependency;
import com.example.bulkheaddemo.core.IsolationMode;
import com.example.bulkheaddemo.model.CellScenario;
import com.example.bulkheaddemo.model.CheckoutResult;
import com.example.bulkheaddemo.model.ComparisonScenario;
import com.example.bulkheaddemo.model.DependencyCall;
import com.example.bulkheaddemo.model.DependencySummary;
import com.example.bulkheaddemo.model.IsolationScenario;
import com.example.bulkheaddemo.model.LoadSummary;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

/**
 * Orchestrates the three demo scenarios so they are deterministic and can be
 * triggered from curl as well as the dashboard.
 */
@Service
public class ScenarioService {

    private final CheckoutService checkoutService;
    private final LoadService loadService;
    private final BulkheadManager bulkheads;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public ScenarioService(
            CheckoutService checkoutService,
            LoadService loadService,
            BulkheadManager bulkheads) {
        this.checkoutService = checkoutService;
        this.loadService = loadService;
        this.bulkheads = bulkheads;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /**
     * Fills the recommendations pool with a background batch, then runs
     * checkout traffic while the batch is still holding permits.
     */
    public IsolationScenario isolation(
            IsolationMode mode, String tenant, int batchSize, int checkouts) {
        return isolation(mode, tenant, batchSize, checkouts, 1_500);
    }

    public IsolationScenario isolation(
            IsolationMode mode, String tenant, int batchSize, int checkouts,
            long slowRecommendationsMs) {
        validateSizes(batchSize, checkouts, slowRecommendationsMs);
        String cell = bulkheads.requireTenant(tenant);

        long started = System.nanoTime();
        List<CompletableFuture<DependencyCall>> batchFutures = IntStream.range(0, batchSize)
                .mapToObj(index -> CompletableFuture.supplyAsync(
                        () -> checkoutService.callDependency(
                                tenant, mode, Dependency.RECOMMENDATIONS, slowRecommendationsMs),
                        executor))
                .toList();

        sleep(200);

        LoadSummary load = loadService.run(mode, tenant, checkouts);
        List<DependencyCall> batchCalls = batchFutures.stream()
                .map(CompletableFuture::join)
                .toList();

        DependencySummary batch = DependencySummaries.summarize(
                Dependency.RECOMMENDATIONS, batchCalls);
        long wallMs = (System.nanoTime() - started) / 1_000_000;
        return new IsolationScenario(
                mode.name(), tenant, cell, batchSize, checkouts, slowRecommendationsMs,
                batch, load, wallMs, verdict(load, checkouts));
    }

    public ComparisonScenario compare(String tenant, int batchSize, int checkouts) {
        return compare(tenant, batchSize, checkouts, 1_500);
    }

    public ComparisonScenario compare(
            String tenant, int batchSize, int checkouts, long slowRecommendationsMs) {
        IsolationScenario shared = isolation(
                IsolationMode.SHARED, tenant, batchSize, checkouts, slowRecommendationsMs);
        IsolationScenario bulkhead = isolation(
                IsolationMode.BULKHEAD, tenant, batchSize, checkouts, slowRecommendationsMs);

        String verdict = "Shared pool: " + shared.load().failed() + "/" + checkouts
                + " checkouts failed. Per-dependency bulkheads: "
                + bulkhead.load().failed() + "/" + checkouts
                + " failed. Both layouts use the same total number of permits; only the partitioning changed.";
        return new ComparisonScenario(shared, bulkhead, verdict);
    }

    /**
     * Floods one cell, then checks a tenant in the same cell and a tenant in a
     * different cell while the flood is still in progress.
     */
    public CellScenario cells(
            String noisyTenant, String cellMateTenant, String quietTenant, int requests) {
        return cells(noisyTenant, cellMateTenant, quietTenant, requests, 1_500);
    }

    public CellScenario cells(
            String noisyTenant, String cellMateTenant, String quietTenant,
            int requests, long slowRecommendationsMs) {
        if (requests < 1 || requests > 24) {
            throw new IllegalArgumentException("requests must be between 1 and 24");
        }
        if (slowRecommendationsMs < 100 || slowRecommendationsMs > 10_000) {
            throw new IllegalArgumentException(
                    "slowRecommendationsMs must be between 100 and 10000");
        }
        String noisyCell = bulkheads.requireTenant(noisyTenant);
        String cellMateCell = bulkheads.requireTenant(cellMateTenant);
        String quietCell = bulkheads.requireTenant(quietTenant);

        if (!noisyCell.equals(cellMateCell)) {
            throw new IllegalArgumentException(
                    "Noisy tenant and cell-mate tenant must share a cell");
        }
        if (noisyCell.equals(quietCell)) {
            throw new IllegalArgumentException(
                    "Quiet tenant must be in a different cell from the noisy tenant");
        }

        long started = System.nanoTime();
        CompletableFuture<LoadSummary> noisyFuture = CompletableFuture.supplyAsync(
                () -> loadService.run(
                        IsolationMode.CELL, noisyTenant, requests, slowRecommendationsMs),
                executor);

        sleep(200);

        CompletableFuture<CheckoutResult> cellMateFuture = CompletableFuture.supplyAsync(
                () -> checkoutService.checkout(cellMateTenant, IsolationMode.CELL), executor);
        CompletableFuture<CheckoutResult> quietFuture = CompletableFuture.supplyAsync(
                () -> checkoutService.checkout(quietTenant, IsolationMode.CELL), executor);

        LoadSummary noisyLoad = noisyFuture.join();
        CheckoutResult cellMateCheckout = cellMateFuture.join();
        CheckoutResult quietCheckout = quietFuture.join();

        String verdict = "Cell " + noisyCell + " saw " + noisyLoad.failed()
                + " failed and " + noisyLoad.degraded() + " degraded checkouts. "
                + cellMateTenant + " shares that cell and " + state(cellMateCheckout) + "; "
                + quietTenant + " is in " + quietCell + " and " + state(quietCheckout) + ".";

        long wallMs = (System.nanoTime() - started) / 1_000_000;
        return new CellScenario(
                noisyTenant, cellMateTenant, quietTenant,
                noisyCell, cellMateCell, quietCell, slowRecommendationsMs,
                noisyLoad, cellMateCheckout, quietCheckout,
                wallMs, verdict);
    }

    private static String verdict(LoadSummary load, int checkouts) {
        if (load.failed() == 0) {
            return "All " + checkouts + " checkouts completed"
                    + (load.degraded() > 0
                    ? " (" + load.degraded() + " with a degraded recommendations section)."
                    : ".");
        }
        return load.failed() + " of " + checkouts
                + " checkouts failed: a slow dependency exhausted the pool before "
                + "critical calls could get a permit.";
    }

    private static String state(CheckoutResult checkout) {
        if (!checkout.success()) {
            return "failed";
        }
        return checkout.degraded()
                ? "completed with a degraded recommendations section"
                : "completed normally";
    }

    private static void validateSizes(
            int batchSize, int checkouts, long slowRecommendationsMs) {
        if (batchSize < 1 || batchSize > 24) {
            throw new IllegalArgumentException("batchSize must be between 1 and 24");
        }
        if (checkouts < 1 || checkouts > 24) {
            throw new IllegalArgumentException("checkouts must be between 1 and 24");
        }
        if (slowRecommendationsMs < 100 || slowRecommendationsMs > 10_000) {
            throw new IllegalArgumentException(
                    "slowRecommendationsMs must be between 100 and 10000");
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("scenario interrupted", e);
        }
    }
}
