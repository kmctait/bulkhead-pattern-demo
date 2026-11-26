package com.example.bulkheaddemo.model;

import java.util.Map;

public record LoadSummary(
        String mode,
        String tenant,
        String cell,
        int requests,
        long wallMs,
        int succeeded,
        int degraded,
        int failed,
        Map<String, DependencySummary> dependencies,
        CheckoutResult sample) {
}
