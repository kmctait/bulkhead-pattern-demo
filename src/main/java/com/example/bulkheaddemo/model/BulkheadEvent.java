package com.example.bulkheaddemo.model;

import java.time.Instant;

public record BulkheadEvent(
        Instant at,
        String tenant,
        String cell,
        String mode,
        boolean success,
        boolean degraded,
        long totalMs,
        String detail) {
}
