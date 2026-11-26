package com.example.bulkheaddemo.model;

import com.example.bulkheaddemo.core.Admission;
import com.example.bulkheaddemo.core.CallStatus;
import com.example.bulkheaddemo.core.Dependency;

public record DependencyCall(
        String dependency,
        boolean critical,
        CallStatus status,
        boolean fallback,
        long latencyMs,
        long waitMs,
        String detail) {

    public boolean ok() {
        return status == CallStatus.OK;
    }

    public static DependencyCall ok(Dependency dependency, long latencyMs) {
        return new DependencyCall(dependency.id(), dependency.critical(), CallStatus.OK,
                false, latencyMs, 0, "call completed");
    }

    public static DependencyCall rejected(Dependency dependency, Admission admission, long latencyMs) {
        CallStatus status = "queue-full".equals(admission.reason())
                ? CallStatus.REJECTED_QUEUE
                : CallStatus.REJECTED_TIMEOUT;
        String detail = "queue-full".equals(admission.reason())
                ? "no permit available; queue is full"
                : "no permit available after " + admission.waitMs() + " ms";
        return new DependencyCall(dependency.id(), dependency.critical(), status,
                !dependency.critical(), latencyMs, admission.waitMs(),
                withFallback(detail, dependency));
    }

    public static DependencyCall timedOut(Dependency dependency, long latencyMs) {
        return new DependencyCall(dependency.id(), dependency.critical(), CallStatus.TIMEOUT,
                !dependency.critical(), latencyMs, 0,
                withFallback("downstream did not answer before the timeout", dependency));
    }

    public static DependencyCall error(Dependency dependency, String message, long latencyMs) {
        return new DependencyCall(dependency.id(), dependency.critical(), CallStatus.ERROR,
                !dependency.critical(), latencyMs, 0,
                withFallback("call failed: " + message, dependency));
    }

    private static String withFallback(String detail, Dependency dependency) {
        return dependency.critical() ? detail : detail + "; served cached recommendations";
    }
}
