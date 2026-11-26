package com.example.bulkheaddemo.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record MetricsSnapshot(
        List<GroupSnapshot> groups,
        Map<String, String> tenants,
        WorkflowCounters workflow,
        int totalInFlight,
        int totalWaiting,
        long downstreamTimeoutMs,
        Map<String, Long> latencies,
        Instant at) {
}
