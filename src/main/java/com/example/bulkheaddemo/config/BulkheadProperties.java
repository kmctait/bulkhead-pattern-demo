package com.example.bulkheaddemo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "bulkhead")
public record BulkheadProperties(
        int maxConcurrent,
        int maxQueue,
        long maxWaitMs,
        long downstreamTimeoutMs,
        Map<String, Long> latencies,
        Map<String, Cell> cells) {

    public record Cell(List<String> tenants) {
    }
}
