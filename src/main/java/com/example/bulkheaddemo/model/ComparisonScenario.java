package com.example.bulkheaddemo.model;

public record ComparisonScenario(
        IsolationScenario shared,
        IsolationScenario bulkhead,
        String verdict) {
}
