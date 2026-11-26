package com.example.bulkheaddemo.model;

import java.util.Map;

public record BulkheadConfigRequest(
        int maxConcurrent,
        int maxQueue,
        long maxWaitMs,
        long downstreamTimeoutMs,
        Map<String, Long> latencies) {
}
