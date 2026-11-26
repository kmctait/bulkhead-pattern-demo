package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.model.MetricsSnapshot;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class MetricsService {

    private final BulkheadManager bulkheads;
    private final CheckoutService checkoutService;
    private final DependencySimulator simulator;

    public MetricsService(
            BulkheadManager bulkheads,
            CheckoutService checkoutService,
            DependencySimulator simulator) {
        this.bulkheads = bulkheads;
        this.checkoutService = checkoutService;
        this.simulator = simulator;
    }

    public MetricsSnapshot snapshot() {
        return new MetricsSnapshot(
                bulkheads.groupsSnapshot(),
                bulkheads.tenantCells(),
                checkoutService.counters(),
                bulkheads.totalInFlight(),
                bulkheads.totalWaiting(),
                simulator.downstreamTimeoutMs(),
                simulator.snapshot(),
                Instant.now());
    }
}
