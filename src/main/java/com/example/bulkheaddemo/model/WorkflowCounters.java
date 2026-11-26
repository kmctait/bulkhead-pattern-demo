package com.example.bulkheaddemo.model;

public record WorkflowCounters(
        long checkouts,
        long succeeded,
        long degraded,
        long failed) {
}
