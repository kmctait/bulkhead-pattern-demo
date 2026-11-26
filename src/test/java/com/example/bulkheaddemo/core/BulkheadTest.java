package com.example.bulkheaddemo.core;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class BulkheadTest {

    @Test
    void admitsUpToCapacityThenRejectsWhenQueueIsFull() {
        Bulkhead bulkhead = new Bulkhead("test", 1, 0, 50);

        Admission first = bulkhead.tryEnter();
        Admission second = bulkhead.tryEnter();

        assertThat(first.admitted()).isTrue();
        assertThat(second.admitted()).isFalse();
        assertThat(second.reason()).isEqualTo("queue-full");
        assertThat(bulkhead.inFlight()).isEqualTo(1);

        bulkhead.complete(10, true);

        assertThat(bulkhead.inFlight()).isZero();
        assertThat(bulkhead.snapshot("g").completed()).isEqualTo(1);
        assertThat(bulkhead.snapshot("g").rejectedQueue()).isEqualTo(1);
    }

    @Test
    void waitsForAPermitWithinTheQueue() throws Exception {
        Bulkhead bulkhead = new Bulkhead("test", 1, 1, 500);
        assertThat(bulkhead.tryEnter().admitted()).isTrue();

        CompletableFuture<Admission> waiter = CompletableFuture.supplyAsync(bulkhead::tryEnter);
        Thread.sleep(50);
        assertThat(bulkhead.waiting()).isEqualTo(1);

        bulkhead.complete(10, true);

        Admission admission = waiter.get(1, TimeUnit.SECONDS);
        assertThat(admission.admitted()).isTrue();
        bulkhead.complete(10, true);
    }

    @Test
    void rejectsAfterTheBoundedWaitExpires() {
        Bulkhead bulkhead = new Bulkhead("test", 1, 1, 60);
        assertThat(bulkhead.tryEnter().admitted()).isTrue();

        long started = System.nanoTime();
        Admission admission = bulkhead.tryEnter();
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        assertThat(admission.admitted()).isFalse();
        assertThat(admission.reason()).isEqualTo("wait-timeout");
        assertThat(elapsedMs).isGreaterThanOrEqualTo(40);
        bulkhead.complete(10, true);
    }

    @Test
    void resizesUpAndDownWithoutLosingInFlightCalls() {
        Bulkhead bulkhead = new Bulkhead("test", 1, 0, 0);
        assertThat(bulkhead.tryEnter().admitted()).isTrue();

        bulkhead.resize(2);
        assertThat(bulkhead.tryEnter().admitted()).isTrue();
        assertThat(bulkhead.tryEnter().admitted()).isFalse();

        bulkhead.resize(1);
        assertThat(bulkhead.tryEnter().admitted()).isFalse();

        bulkhead.complete(10, true);
        assertThat(bulkhead.tryEnter().admitted()).isFalse();

        bulkhead.complete(10, true);
        assertThat(bulkhead.tryEnter().admitted()).isTrue();
        bulkhead.complete(10, true);
    }

    @Test
    void reportsUtilizationAndResetRequiresAnIdlePool() {
        Bulkhead bulkhead = new Bulkhead("test", 4, 2, 10);
        assertThat(bulkhead.tryEnter().admitted()).isTrue();
        assertThat(bulkhead.tryEnter().admitted()).isTrue();

        assertThat(bulkhead.snapshot("g").utilizationPercent()).isEqualTo(50.0);
        assertThat(bulkhead.idle()).isFalse();

        bulkhead.complete(10, true);
        bulkhead.complete(10, true);

        assertThat(bulkhead.idle()).isTrue();
        bulkhead.resetMetrics();
        assertThat(bulkhead.snapshot("g").admitted()).isZero();
    }
}
