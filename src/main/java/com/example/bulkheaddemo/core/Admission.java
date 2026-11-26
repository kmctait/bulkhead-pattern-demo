package com.example.bulkheaddemo.core;

/**
 * The result of asking a bulkhead for a permit.
 *
 * @param admitted whether the caller may use the protected resource
 * @param reason   why the request was rejected
 * @param waitMs   how long the caller waited for a permit
 */
public record Admission(boolean admitted, String reason, long waitMs) {

    public static Admission admitted(long waitMs) {
        return new Admission(true, "admitted", waitMs);
    }

    public static Admission rejectedQueue() {
        return new Admission(false, "queue-full", 0);
    }

    public static Admission rejectedTimeout(long waitMs) {
        return new Admission(false, "wait-timeout", waitMs);
    }
}
