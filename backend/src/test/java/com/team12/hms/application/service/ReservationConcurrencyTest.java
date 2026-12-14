package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.RoomNotAvailableException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.ReservationStatus;
import com.team12.hms.application.port.in.CreateReservationCommand;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BR-91, BR-92: N + 1 luồng cùng đặt N suất cuối cùng của một loại phòng. Môi trường bộ nhớ mô phỏng khóa bi quan
 * theo loại phòng; bản chạy trên PostgreSQL thật nằm ở {@code ReservationCreateApiIntegrationTest}.
 */
class ReservationConcurrencyTest {
    static final LocalDate STAY_IN = LocalDate.of(2026, 12, 20);

    private record Outcome(boolean created, Throwable error) {}

    private static CreateReservationCommand stay(UUID type) {
        return new CreateReservationCommand(type, BookingType.NIGHTLY, "Nguyen Van A", "0901234567", null,
                false, 1, null, STAY_IN, STAY_IN.plusDays(1), null, null, null);
    }

    private static List<Outcome> raceAll(List<Callable<Boolean>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CyclicBarrier startLine = new CyclicBarrier(tasks.size());
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (Callable<Boolean> task : tasks) {
                futures.add(pool.submit(() -> {
                    startLine.await(10, TimeUnit.SECONDS);
                    try {
                        return new Outcome(task.call(), null);
                    } catch (Throwable t) {
                        return new Outcome(false, t);
                    }
                }));
            }
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> f : futures) outcomes.add(f.get(30, TimeUnit.SECONDS));
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    /** SUITE chỉ có 1 phòng (N = 1): 2 luồng, đúng 1 thành công và 1 nhận 409. */
    @RepeatedTest(25)
    void twoThreadsRaceForTheLastSuite() throws Exception {
        BookingFixture f = new BookingFixture();
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            tasks.add(() -> {
                f.app.createReservation(stay(f.suiteId), f.actor, UUID.randomUUID().toString());
                return true;
            });
        }
        List<Outcome> outcomes = raceAll(tasks);

        assertThat(outcomes.stream().filter(Outcome::created)).hasSize(1);
        List<Throwable> failures = outcomes.stream().filter(o -> !o.created()).map(Outcome::error).toList();
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0)).isInstanceOf(RoomNotAvailableException.class);
        assertThat(((RoomNotAvailableException) failures.get(0)).getErrorCode().getHttpStatus()).isEqualTo(409);

        assertThat(f.confirmedCount()).isEqualTo(1);
        assertThat(f.gateway.charges.get()).isEqualTo(1); // luồng thua không bị thu cọc
    }

    /** STANDARD có 3 phòng (N = 3): 4 luồng, đúng 3 thành công và 1 nhận 409. */
    @ParameterizedTest
    @ValueSource(ints = {3})
    void nPlusOneThreadsRaceForTheLastNStandardRooms(int n) throws Exception {
        for (int round = 0; round < 20; round++) {
            BookingFixture f = new BookingFixture();
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < n + 1; i++) {
                tasks.add(() -> {
                    f.app.createReservation(stay(f.standardId), f.actor, UUID.randomUUID().toString());
                    return true;
                });
            }
            List<Outcome> outcomes = raceAll(tasks);

            assertThat(outcomes.stream().filter(Outcome::created)).hasSize(n);
            assertThat(outcomes.stream().filter(o -> !o.created()))
                    .hasSize(1).allSatisfy(o -> assertThat(o.error()).isInstanceOf(RoomNotAvailableException.class));
            assertThat(f.confirmedCount()).isEqualTo(n);
            assertThat(f.reservations.all()).allSatisfy(r -> {
                assertThat(r.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
                assertThat(r.getDepositPaid()).isEqualByComparingTo(r.getDepositRequired());
            });
            assertThat(f.gateway.charges.get()).isEqualTo(n);
        }
    }

    @Test
    void differentRoomTypesDoNotBlockEachOther() throws Exception {
        BookingFixture f = new BookingFixture();
        List<Callable<Boolean>> tasks = List.of(
                () -> f.app.createReservation(stay(f.suiteId), f.actor, UUID.randomUUID().toString()) != null,
                () -> f.app.createReservation(stay(f.standardId), f.actor, UUID.randomUUID().toString()) != null);
        assertThat(raceAll(tasks)).allSatisfy(o -> assertThat(o.created()).isTrue());
    }

    /** Hai lần gọi đồng thời cùng key + cùng nội dung: chỉ một đơn và một lần thu cọc (BR-90). */
    @RepeatedTest(25)
    void sameKeyRacedTwiceCreatesOneReservationAndChargesOnce() throws Exception {
        BookingFixture f = new BookingFixture();
        String key = UUID.randomUUID().toString();
        CreateReservationCommand c = stay(f.suiteId);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            tasks.add(() -> {
                f.app.createReservation(c, f.actor, key);
                return true;
            });
        }
        List<Outcome> outcomes = raceAll(tasks);

        assertThat(outcomes.stream().filter(Outcome::created)).hasSizeBetween(1, 2);
        outcomes.stream().filter(o -> !o.created()).forEach(o -> {
            assertThat(o.error()).isInstanceOf(ConflictException.class);
            assertThat(((ConflictException) o.error()).getErrorCode()).isEqualTo(ErrorCode.CONCURRENT_CONFLICT);
        });
        assertThat(f.reservations.all()).hasSize(1);
        assertThat(f.gateway.charges.get()).isEqualTo(1);
    }
}
