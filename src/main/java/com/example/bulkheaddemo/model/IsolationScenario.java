package com.example.bulkheaddemo.model;

public record IsolationScenario(
        String mode,
        String tenant,
        String cell,
        int batchSize,
        int checkouts,
        long slowRecommendationsMs,
        DependencySummary batch,
        LoadSummary load,
        long wallMs,
        String verdict) {
}
