package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.config.BulkheadProperties;
import com.example.bulkheaddemo.core.Dependency;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Holds the simulated downstream latency for each dependency. */
@Component
public class DependencySimulator {

    private final Map<Dependency, AtomicLong> latencies = new EnumMap<>(Dependency.class);
    private volatile long downstreamTimeoutMs;

    public DependencySimulator(BulkheadProperties properties) {
        this.downstreamTimeoutMs = properties.downstreamTimeoutMs();
        validateTimeout(downstreamTimeoutMs);

        Map<String, Long> configured = properties.latencies() == null ? Map.of() : properties.latencies();
        for (Dependency dependency : Dependency.values()) {
            long latency = configured.getOrDefault(dependency.id(), defaultLatency(dependency));
            validateLatency(latency, dependency);
            latencies.put(dependency, new AtomicLong(latency));
        }
    }

    public long latencyFor(Dependency dependency) {
        return latencies.get(dependency).get();
    }

    public long downstreamTimeoutMs() {
        return downstreamTimeoutMs;
    }

    public void update(Map<String, Long> newLatencies, long newTimeoutMs) {
        validateUpdate(newLatencies, newTimeoutMs);
        for (Dependency dependency : Dependency.values()) {
            latencies.get(dependency).set(newLatencies.get(dependency.id()));
        }
        this.downstreamTimeoutMs = newTimeoutMs;
    }

    public void validateUpdate(Map<String, Long> newLatencies, long newTimeoutMs) {
        if (newLatencies == null) {
            throw new IllegalArgumentException("latencies must be provided");
        }
        validateTimeout(newTimeoutMs);
        for (Dependency dependency : Dependency.values()) {
            Long latency = newLatencies.get(dependency.id());
            if (latency == null) {
                throw new IllegalArgumentException("Missing latency for " + dependency.id());
            }
            validateLatency(latency, dependency);
        }
        for (String key : newLatencies.keySet()) {
            boolean known = false;
            for (Dependency dependency : Dependency.values()) {
                if (dependency.id().equals(key)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                throw new IllegalArgumentException("Unknown dependency: " + key);
            }
        }
    }

    public Map<String, Long> snapshot() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (Dependency dependency : Dependency.values()) {
            result.put(dependency.id(), latencyFor(dependency));
        }
        return result;
    }

    private static void validateTimeout(long timeoutMs) {
        if (timeoutMs < 100 || timeoutMs > 10_000) {
            throw new IllegalArgumentException("downstreamTimeoutMs must be between 100 and 10000");
        }
    }

    private static void validateLatency(long latency, Dependency dependency) {
        if (latency < 0 || latency > 10_000) {
            throw new IllegalArgumentException(
                    "Latency for " + dependency.id() + " must be between 0 and 10000 ms");
        }
    }

    private static long defaultLatency(Dependency dependency) {
        return switch (dependency) {
            case INVENTORY -> 80;
            case PRICING -> 120;
            case RECOMMENDATIONS -> 200;
        };
    }
}
