package com.example.bulkheaddemo.core;

public record BulkheadSnapshot(
        String group,
        String name,
        int maxConcurrent,
        int inFlight,
        int waiting,
        int maxQueue,
        long admitted,
        long completed,
        long rejectedQueue,
        long rejectedTimeout,
        long failed,
        double averageLatencyMs,
        long maxLatencyMs,
        double utilizationPercent) {
}
