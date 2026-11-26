package com.example.bulkheaddemo.service;

import com.example.bulkheaddemo.core.CallStatus;
import com.example.bulkheaddemo.core.Dependency;
import com.example.bulkheaddemo.model.DependencyCall;
import com.example.bulkheaddemo.model.DependencySummary;

import java.util.List;

final class DependencySummaries {

    private DependencySummaries() {
    }

    static DependencySummary summarize(Dependency dependency, List<DependencyCall> calls) {
        long ok = 0;
        long rejectedQueue = 0;
        long rejectedTimeout = 0;
        long timeout = 0;
        long errors = 0;
        long fallback = 0;
        long totalLatency = 0;
        long maxLatency = 0;

        for (DependencyCall call : calls) {
            totalLatency += call.latencyMs();
            maxLatency = Math.max(maxLatency, call.latencyMs());
            if (call.fallback()) {
                fallback++;
            }
            CallStatus status = call.status();
            switch (status) {
                case OK -> ok++;
                case REJECTED_QUEUE -> rejectedQueue++;
                case REJECTED_TIMEOUT -> rejectedTimeout++;
                case TIMEOUT -> timeout++;
                case ERROR -> errors++;
            }
        }

        double average = calls.isEmpty() ? 0 : (double) totalLatency / calls.size();
        return new DependencySummary(dependency.id(), ok, rejectedQueue, rejectedTimeout,
                timeout, errors, fallback, average, maxLatency);
    }
}
