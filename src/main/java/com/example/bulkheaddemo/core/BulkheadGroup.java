package com.example.bulkheaddemo.core;

import java.util.List;
import java.util.Map;

public record BulkheadGroup(
        String name,
        String mode,
        Map<Dependency, Bulkhead> byDependency) {

    public Bulkhead forDependency(Dependency dependency) {
        Bulkhead bulkhead = byDependency.get(dependency);
        if (bulkhead == null) {
            throw new IllegalArgumentException("No bulkhead for " + dependency);
        }
        return bulkhead;
    }

    /** The distinct pools in this group (one for SHARED, one per dependency otherwise). */
    public List<Bulkhead> distinctBulkheads() {
        return byDependency.values().stream().distinct().toList();
    }
}
