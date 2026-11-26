package com.example.bulkheaddemo.model;

import java.util.List;
import java.util.Map;

public record BulkheadConfig(
        int maxConcurrent,
        int maxQueue,
        long maxWaitMs,
        long downstreamTimeoutMs,
        Map<String, Long> latencies,
        Map<String, List<String>> cells,
        Map<String, String> tenants) {
}
