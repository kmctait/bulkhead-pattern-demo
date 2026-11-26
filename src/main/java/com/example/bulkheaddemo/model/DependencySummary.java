package com.example.bulkheaddemo.model;

public record DependencySummary(
        String dependency,
        long ok,
        long rejectedQueue,
        long rejectedTimeout,
        long timeout,
        long errors,
        long fallback,
        double averageLatencyMs,
        long maxLatencyMs) {
}
