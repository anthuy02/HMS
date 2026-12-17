package com.team12.hms.application.service;

import com.hms.domain.exception.DomainException;
import com.hms.domain.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReservationCreateGateTest {

    @Test
    void safeConcurrencyLeavesThreeConnectionsPerRequest() {
        assertThat(ReservationCreateGate.safeConcurrency(3)).isEqualTo(1);
        assertThat(ReservationCreateGate.safeConcurrency(5)).isEqualTo(1);
        assertThat(ReservationCreateGate.safeConcurrency(6)).isEqualTo(2);
        assertThat(ReservationCreateGate.safeConcurrency(10)).isEqualTo(3);
    }


    @Test
    void forPoolFailsFastWhenPoolCannotServeEvenOneRequest() {
        assertThatThrownBy(() -> ReservationCreateGate.forPool(1, 1000, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("maximum-pool-size=1");
        assertThatThrownBy(() -> ReservationCreateGate.forPool(0, 1000, null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ReservationCreateGate.forPool(2, 1000, null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(ReservationCreateGate.forPool(3, 1000, null)).isNotNull();
    }

    @Test
    void forPoolRejectsOverrideOutsideSafeRange() {
        for (int bad : new int[] {0, -1, 4}) {
            assertThatThrownBy(() -> ReservationCreateGate.forPool(10, 1000, bad))
                    .as("override %d với pool 10", bad)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("create-max-concurrency");
        }
        assertThatThrownBy(() -> ReservationCreateGate.forPool(5, 1000, 2)).isInstanceOf(IllegalStateException.class);
        assertThat(ReservationCreateGate.forPool(10, 1000, 3)).isNotNull();
        assertThat(ReservationCreateGate.forPool(10, 1000, 1)).isNotNull();
    }
    @Test
    void neverRunsMoreThanTheLimitAtOnce() throws Exception {
        ReservationCreateGate gate = new ReservationCreateGate(2, 5_000);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            java.util.List<Future<Integer>> fs = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                fs.add(pool.submit(() -> gate.run(() -> {
                    peak.accumulateAndGet(running.incrementAndGet(), Math::max);
                    try { Thread.sleep(30); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    running.decrementAndGet();
                    return 1;
                })));
            }
            for (Future<Integer> f : fs) assertThat(f.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(peak.get()).isLessThanOrEqualTo(2);
    }

    @Test
    void releasesPermitWhenActionThrowsAndTimesOutWith409WhileFull() throws Exception {
        ReservationCreateGate gate = new ReservationCreateGate(1, 100);
        assertThatThrownBy(() -> gate.run(() -> { throw new IllegalStateException("boom"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(gate.run(() -> "ok")).isEqualTo("ok");   // permit đã được trả

        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            pool.submit(() -> gate.run(() -> {
                holding.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                return null;
            }));
            assertThat(holding.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> gate.run(() -> "late")).isInstanceOf(DomainException.class)
                    .satisfies(e -> assertThat(((DomainException) e).getErrorCode()).isEqualTo(ErrorCode.CONCURRENT_CONFLICT));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }
}
