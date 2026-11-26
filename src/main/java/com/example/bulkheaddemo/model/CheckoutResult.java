package com.example.bulkheaddemo.model;

import java.time.Instant;
import java.util.List;

public record CheckoutResult(
        String requestId,
        String tenant,
        String cell,
        String mode,
        boolean success,
        boolean degraded,
        long totalMs,
        List<DependencyCall> calls,
        Instant at) {
}
