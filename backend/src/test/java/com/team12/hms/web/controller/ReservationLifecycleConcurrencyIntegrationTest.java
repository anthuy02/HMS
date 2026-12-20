package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.common.ClockProvider;
import com.team12.hms.application.service.NoShowScanner;
import com.team12.hms.infrastructure.domainport.JpaReservationRepositoryAdapter;
import com.team12.hms.infrastructure.domainport.JpaRoomRepositoryAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-06: Kiểm thử đồng thời (50 vòng mỗi kịch bản) trên PostgreSQL 17 thật (Testcontainers):
 * - TS02-BR08-04: 2 đơn CONFIRMED cùng gán 1 phòng AVAILABLE đồng thời
 * - TS02-BR27-03: 2 lần sửa thông tin khách đồng thời trên cùng đơn
 * - TS03-BR92-01: hủy và check-in đồng thời trên cùng đơn (tại 14:00 ngày D và tại 01:00 ngày D có hoàn cọc 50%)
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_lifecycle_concurrency_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReservationLifecycleConcurrencyIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDate BOOK_DAY = LocalDate.of(2026, 7, 1);
    private static final LocalDate D = LocalDate.of(2026, 7, 10);
    private static final int ROUNDS = 50;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired NoShowScanner noShowScanner;
    @MockBean ClockProvider clock;
    @SpyBean JpaRoomRepositoryAdapter roomAdapter;
    @SpyBean JpaReservationRepositoryAdapter reservationAdapter;

    private String receptionist;
    private UUID standardId;
    private UUID deluxeId;
    private UUID room101;
    private UUID room201;

    @BeforeEach
    void setUp() throws Exception {
        Mockito.reset(roomAdapter, reservationAdapter);
        when(clock.getBusinessZone()).thenReturn(ZONE);
        at(BOOK_DAY, LocalTime.of(9, 0));
        receptionist = login("letan01");
        standardId = jdbc.queryForObject("select room_type_id from room_types where room_type_name = 'STANDARD'", UUID.class);
        deluxeId = jdbc.queryForObject("select room_type_id from room_types where room_type_name = 'DELUXE'", UUID.class);
        room101 = jdbc.queryForObject("select room_id from rooms where room_number = '101' and not deleted", UUID.class);
        room201 = jdbc.queryForObject("select room_id from rooms where room_number = '201' and not deleted", UUID.class);
    }

    @AfterEach
    void cleanUp() {
        Mockito.reset(roomAdapter, reservationAdapter);
        jdbc.update("delete from cleaning_tasks");
        jdbc.update("delete from service_charge_lines");
        jdbc.update("delete from payment_transactions");
        jdbc.update("delete from invoices");
        jdbc.update("delete from reservation_holiday_nights");
        jdbc.update("delete from reservations");
        jdbc.update("delete from idempotency_records");
        jdbc.update("update rooms set status = 'AVAILABLE', maintenance_reason = null");
    }

    // ------------------------------------------------------------------ TS02-BR08-04

    @Test
    void ts02Br08_04_concurrentPreAssignSameRoom50Rounds() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                at(BOOK_DAY, LocalTime.of(9, 0));
                UUID resA = createNightly(standardId, D, D.plusDays(1));
                UUID resB = createNightly(standardId, D, D.plusDays(1));

                CyclicBarrier afterRoomRead = new CyclicBarrier(2);
                doAnswer(inv -> {
                    Object res = inv.callRealMethod();
                    afterRoomRead.await(10, TimeUnit.SECONDS);
                    return res;
                }).when(roomAdapter).findById(eq(room101));

                String payload = json.writeValueAsString(Map.of("roomId", room101.toString()));
                Future<Integer> f1 = pool.submit(() -> mvc.perform(post("/reservations/{id}/pre-assign", resA)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn().getResponse().getStatus());
                Future<Integer> f2 = pool.submit(() -> mvc.perform(post("/reservations/{id}/pre-assign", resB)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn().getResponse().getStatus());

                int s1 = f1.get(20, TimeUnit.SECONDS);
                int s2 = f2.get(20, TimeUnit.SECONDS);
                assertThat(List.of(s1, s2))
                        .as("Vòng %d: đúng 1 thành công (200) và 1 xung đột (409)", round)
                        .containsExactlyInAnyOrder(200, 409);

                assertThat(roomStatus(room101)).isEqualTo("RESERVED");
                Integer linkedCount = jdbc.queryForObject(
                        "select count(*) from reservations where assigned_room_id = ?", Integer.class, room101);
                assertThat(linkedCount).as("Vòng %d: phòng RESERVED chỉ gắn đúng 1 đơn", round).isEqualTo(1);

                Mockito.reset(roomAdapter);
                cleanRound();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ TS02-BR27-03

    @Test
    void ts02Br27_03_concurrentUpdateGuestSameReservation50Rounds() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                at(BOOK_DAY, LocalTime.of(9, 0));
                UUID resId = createNightly(standardId, D, D.plusDays(1));
                long versionBefore = reservationVersion(resId);

                CyclicBarrier afterRead = new CyclicBarrier(2);
                doAnswer(inv -> {
                    Object res = inv.callRealMethod();
                    afterRead.await(10, TimeUnit.SECONDS);
                    return res;
                }).when(reservationAdapter).findById(eq(resId));

                String body1 = json.writeValueAsString(Map.of("guestName", "Guest One " + round, "guestPhone", "0901111111"));
                String body2 = json.writeValueAsString(Map.of("guestName", "Guest Two " + round, "guestPhone", "0902222222"));

                Future<Integer> f1 = pool.submit(() -> mvc.perform(put("/reservations/{id}/guest", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body1))
                        .andReturn().getResponse().getStatus());
                Future<Integer> f2 = pool.submit(() -> mvc.perform(put("/reservations/{id}/guest", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body2))
                        .andReturn().getResponse().getStatus());

                int s1 = f1.get(20, TimeUnit.SECONDS);
                int s2 = f2.get(20, TimeUnit.SECONDS);
                assertThat(List.of(s1, s2))
                        .as("Vòng %d: đúng 1 thành công (200) và 1 xung đột (409)", round)
                        .containsExactlyInAnyOrder(200, 409);

                String expectedWinner = s1 == 200 ? "Guest One " + round : "Guest Two " + round;
                String dbName = jdbc.queryForObject(
                        "select guest_name from reservations where reservation_id = ?", String.class, resId);
                assertThat(dbName).isEqualTo(expectedWinner);
                assertThat(reservationVersion(resId)).isEqualTo(versionBefore + 1);

                Mockito.reset(reservationAdapter);
                cleanRound();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ TS03-BR92-01

    @Test
    void ts03Br92_01_concurrentCancelAndCheckInAt1400DayD50Rounds() throws Exception {
        runCancelVsCheckInRace(LocalTime.of(14, 0), 0);
    }

    @Test
    void ts03Br92_01_concurrentCancelAndCheckInWithRefundAt0100DayD50Rounds() throws Exception {
        // 01:00 ngày D: trong cửa sổ check-in [00:00, D+1 12:00) và H = 13h (12 <= H < 24 -> hoàn 50%)
        runCancelVsCheckInRace(LocalTime.of(1, 0), 1);
    }

    private void runCancelVsCheckInRace(LocalTime raceTime, int expectedRefundTxWhenCancelWins) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                at(BOOK_DAY, LocalTime.of(9, 0));
                UUID resId = createNightly(standardId, D, D.plusDays(1));
                at(D, raceTime);

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                AtomicReference<String> checkInBody = new AtomicReference<>(
                        json.writeValueAsString(Map.of("roomId", room101.toString())));

                Future<Integer> cancelFuture = pool.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    return mvc.perform(post("/reservations/{id}/cancel", resId)
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", UUID.randomUUID().toString()))
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> checkInFuture = pool.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    return mvc.perform(post("/reservations/{id}/check-in", resId)
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", UUID.randomUUID().toString())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(checkInBody.get()))
                            .andReturn().getResponse().getStatus();
                });

                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                start.countDown();

                int cancelStatus = cancelFuture.get(20, TimeUnit.SECONDS);
                int checkInStatus = checkInFuture.get(20, TimeUnit.SECONDS);
                assertThat(List.of(cancelStatus, checkInStatus))
                        .as("Vòng %d (%s): đúng 1 bên 200 và 1 bên 409, không có 500", round, raceTime)
                        .containsExactlyInAnyOrder(200, 409);

                String dbStatus = jdbc.queryForObject(
                        "select status from reservations where reservation_id = ?", String.class, resId);
                int refundTxCount = jdbc.queryForObject(
                        "select count(*) from payment_transactions where reservation_id = ? and type = 'DEPOSIT_REFUND' and status = 'SUCCEEDED'",
                        Integer.class, resId);
                String rStatus = roomStatus(room101);

                if (cancelStatus == 200) {
                    assertThat(dbStatus).isEqualTo("CANCELLED");
                    assertThat(refundTxCount).isEqualTo(expectedRefundTxWhenCancelWins);
                    assertThat(rStatus).isNotEqualTo("OCCUPIED");
                } else {
                    assertThat(dbStatus).isEqualTo("CHECKED_IN");
                    assertThat(refundTxCount).isZero();
                    assertThat(rStatus).isEqualTo("OCCUPIED");
                }

                cleanRound();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ PR32-T1 (R1)

    @Test
    void pr32T1_concurrentUnassignAndCancel50RoundsNoDeadlockOrOrphanRefund() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                at(BOOK_DAY, LocalTime.of(9, 0));
                UUID resId = createNightly(standardId, D, D.plusDays(1));
                mvc.perform(post("/reservations/{id}/pre-assign", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomId", room101.toString()))))
                        .andExpect(status().isOk());

                String cancelKey = UUID.randomUUID().toString();
                CyclicBarrier start = new CyclicBarrier(2);

                Future<Integer> unassignFuture = pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(delete("/reservations/{id}/pre-assign", resId)
                                    .header("Authorization", receptionist))
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> cancelFuture = pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/cancel", resId)
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", cancelKey))
                            .andReturn().getResponse().getStatus();
                });

                int unassignStatus = unassignFuture.get(20, TimeUnit.SECONDS);
                int cancelStatus = cancelFuture.get(20, TimeUnit.SECONDS);

                assertThat(unassignStatus)
                        .as("Vòng %d: DELETE /pre-assign phải trả 200 hoặc 409, không 500", round)
                        .isIn(200, 409);
                assertThat(cancelStatus)
                        .as("Vòng %d: POST /cancel phải trả 200 hoặc 409, không 500", round)
                        .isIn(200, 409);

                Integer refundForKey = jdbc.queryForObject(
                        "select count(*) from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_REFUND' and status = 'SUCCEEDED'",
                        Integer.class, cancelKey);
                Integer totalRefunds = jdbc.queryForObject(
                        "select count(*) from payment_transactions where reservation_id = ? and type = 'DEPOSIT_REFUND' and status = 'SUCCEEDED'",
                        Integer.class, resId);
                assertThat(totalRefunds).as("Vòng %d: tổng số giao dịch hoàn <= 1", round).isLessThanOrEqualTo(1);

                if (refundForKey != null && refundForKey > 0) {
                    assertThat(jdbc.queryForObject("select status from reservations where reservation_id = ?", String.class, resId))
                            .isEqualTo("CANCELLED");
                    assertThat(jdbc.queryForObject("select deposit_paid from reservations where reservation_id = ?", BigDecimal.class, resId))
                            .isEqualByComparingTo("0");
                    assertThat(roomStatus(room101)).isEqualTo("AVAILABLE");
                    assertThat(jdbc.queryForObject("select assigned_room_id from reservations where reservation_id = ?", UUID.class, resId))
                            .isNull();
                }
                if (cancelStatus == 409) {
                    assertThat(refundForKey).as("Vòng %d: hủy 409 thì không được có giao dịch hoàn", round).isZero();
                }

                cleanRound();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ PR32-T2 (R1)

    @Test
    void pr32T2_concurrentUnassignAndReschedule50RoundsNoDeadlockOrOrphanCharge() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                at(BOOK_DAY, LocalTime.of(9, 0));
                UUID resId = createNightly(deluxeId, D, D.plusDays(1));
                mvc.perform(post("/reservations/{id}/pre-assign", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomId", room201.toString()))))
                        .andExpect(status().isOk());

                String reschedKey = UUID.randomUUID().toString();
                LocalDate newIn = D.plusDays(2);
                LocalDate newOut = D.plusDays(4);
                String reschedBody = json.writeValueAsString(Map.of(
                        "checkInDate", newIn.toString(),
                        "checkOutDate", newOut.toString()));
                CyclicBarrier start = new CyclicBarrier(2);

                Future<Integer> unassignFuture = pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(delete("/reservations/{id}/pre-assign", resId)
                                    .header("Authorization", receptionist))
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> reschedFuture = pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(put("/reservations/{id}/reschedule", resId)
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", reschedKey)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(reschedBody))
                            .andReturn().getResponse().getStatus();
                });

                int unassignStatus = unassignFuture.get(20, TimeUnit.SECONDS);
                int reschedStatus = reschedFuture.get(20, TimeUnit.SECONDS);

                assertThat(unassignStatus)
                        .as("Vòng %d: DELETE /pre-assign phải trả 200 hoặc 409, không 500", round)
                        .isIn(200, 409);
                assertThat(reschedStatus)
                        .as("Vòng %d: PUT /reschedule phải trả 200 hoặc 409, không 500", round)
                        .isIn(200, 409);

                Integer chargeForKey = jdbc.queryForObject(
                        "select count(*) from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_CHARGE' and status = 'SUCCEEDED'",
                        Integer.class, reschedKey);
                if (chargeForKey != null && chargeForKey > 0) {
                    assertThat(jdbc.queryForObject("select check_in_date from reservations where reservation_id = ?", LocalDate.class, resId))
                            .as("Vòng %d: đã thu cọc đổi lịch thì đơn phải ở ngày mới", round)
                            .isEqualTo(newIn);
                    assertThat(jdbc.queryForObject("select check_out_date from reservations where reservation_id = ?", LocalDate.class, resId))
                            .isEqualTo(newOut);
                    assertThat(jdbc.queryForObject("select deposit_paid from reservations where reservation_id = ?", BigDecimal.class, resId))
                            .isEqualByComparingTo("600000");
                    assertThat(roomStatus(room201)).isEqualTo("AVAILABLE");
                    assertThat(jdbc.queryForObject("select assigned_room_id from reservations where reservation_id = ?", UUID.class, resId))
                            .isNull();
                }

                cleanRound();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ PR32-T10 (R4)

    @Test
    void pr32T10_concurrentCancelAndNoShowScanner50Rounds() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        ThreadLocal<Instant> perThreadClock = new ThreadLocal<>();
        AtomicReference<Instant> defaultClock = new AtomicReference<>(BOOK_DAY.atTime(9, 0).atZone(ZONE).toInstant());
        when(clock.now()).thenAnswer(inv -> {
            Instant specific = perThreadClock.get();
            return specific != null ? specific : defaultClock.get();
        });

        try {
            Instant cancelInstant = D.plusDays(1).atTime(11, 59, 59).atZone(ZONE).toInstant();
            Instant scannerInstant = D.plusDays(1).atTime(12, 0, 0).atZone(ZONE).toInstant();

            for (int round = 0; round < ROUNDS; round++) {
                defaultClock.set(BOOK_DAY.atTime(9, 0).atZone(ZONE).toInstant());
                UUID resId = createNightly(standardId, D, D.plusDays(1));
                mvc.perform(post("/reservations/{id}/pre-assign", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomId", room101.toString()))))
                        .andExpect(status().isOk());

                CyclicBarrier start = new CyclicBarrier(2);
                Future<Integer> cancelFuture = pool.submit(() -> {
                    perThreadClock.set(cancelInstant);
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        return mvc.perform(post("/reservations/{id}/cancel", resId)
                                        .header("Authorization", receptionist)
                                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                                .andReturn().getResponse().getStatus();
                    } finally {
                        perThreadClock.remove();
                    }
                });

                Future<Integer> scanFuture = pool.submit(() -> {
                    perThreadClock.set(scannerInstant);
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        return noShowScanner.scanOnce();
                    } finally {
                        perThreadClock.remove();
                    }
                });

                int cancelStatus = cancelFuture.get(20, TimeUnit.SECONDS);
                int scanned = scanFuture.get(20, TimeUnit.SECONDS);

                assertThat(cancelStatus)
                        .as("Vòng %d: POST /cancel phải trả 200 hoặc 409, không 500", round)
                        .isIn(200, 409);
                assertThat(scanned).as("Vòng %d: scanOnce trả 0 hoặc 1", round).isIn(0, 1);

                String dbStatus = jdbc.queryForObject(
                        "select status from reservations where reservation_id = ?", String.class, resId);
                if (cancelStatus == 200) {
                    assertThat(dbStatus).isEqualTo("CANCELLED");
                    assertThat(scanned).isZero();
                } else {
                    assertThat(dbStatus).isEqualTo("NO_SHOW");
                    assertThat(scanned).isEqualTo(1);
                }
                assertThat(roomStatus(room101)).isEqualTo("AVAILABLE");
                assertThat(jdbc.queryForObject(
                        "select assigned_room_id from reservations where reservation_id = ?", UUID.class, resId))
                        .isNull();
                Integer refundCount = jdbc.queryForObject(
                        "select count(*) from payment_transactions where reservation_id = ? and type = 'DEPOSIT_REFUND'",
                        Integer.class, resId);
                assertThat(refundCount).isZero();

                cleanRound();
            }
        } finally {
            pool.shutdownNow();
            at(BOOK_DAY, LocalTime.of(9, 0));
        }
    }

    // ------------------------------------------------------------------ PR32-T11 (R5)

    @Test
    void pr32T11_concurrentCheckInAndUnassignPreAssignedRoom50Rounds() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                at(BOOK_DAY, LocalTime.of(9, 0));
                UUID resId = createNightly(standardId, D, D.plusDays(1));
                mvc.perform(post("/reservations/{id}/pre-assign", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomId", room101.toString()))))
                        .andExpect(status().isOk());

                at(D, LocalTime.of(14, 0));
                CyclicBarrier start = new CyclicBarrier(2);

                Future<Integer> checkInFuture = pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-in", resId)
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", UUID.randomUUID().toString()))
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> unassignFuture = pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(delete("/reservations/{id}/pre-assign", resId)
                                    .header("Authorization", receptionist))
                            .andReturn().getResponse().getStatus();
                });

                int checkInStatus = checkInFuture.get(20, TimeUnit.SECONDS);
                int unassignStatus = unassignFuture.get(20, TimeUnit.SECONDS);

                assertThat(checkInStatus).as("Vòng %d: không có 500 ở check-in", round).isLessThan(500);
                assertThat(unassignStatus).as("Vòng %d: không có 500 ở unassign", round).isLessThan(500);

                String dbStatus = jdbc.queryForObject(
                        "select status from reservations where reservation_id = ?", String.class, resId);
                UUID dbRoom = jdbc.queryForObject(
                        "select assigned_room_id from reservations where reservation_id = ?", UUID.class, resId);

                if (checkInStatus == 200) {
                    assertThat(unassignStatus).isEqualTo(409);
                    assertThat(dbStatus).isEqualTo("CHECKED_IN");
                    assertThat(dbRoom).isEqualTo(room101);
                    assertThat(roomStatus(room101)).isEqualTo("OCCUPIED");
                } else {
                    assertThat(unassignStatus).isEqualTo(200);
                    assertThat(checkInStatus).isBetween(400, 499);
                    assertThat(dbStatus).isEqualTo("CONFIRMED");
                    assertThat(dbRoom).isNull();
                    assertThat(roomStatus(room101)).isEqualTo("AVAILABLE");
                }

                cleanRound();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ PR32-T12 (R5)

    @Test
    void pr32T12_concurrentCheckInAndCancelWithPreAssignedRoomAt0100DayD50Rounds() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                at(BOOK_DAY, LocalTime.of(9, 0));
                UUID resId = createNightly(standardId, D, D.plusDays(1));
                mvc.perform(post("/reservations/{id}/pre-assign", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomId", room101.toString()))))
                        .andExpect(status().isOk());

                // 01:00 ngày D: trong cửa sổ check-in [00:00, D+1 12:00) và H = 13h -> hoàn 50%
                at(D, LocalTime.of(1, 0));
                CyclicBarrier start = new CyclicBarrier(2);

                Future<Integer> checkInFuture = pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-in", resId)
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", UUID.randomUUID().toString()))
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> cancelFuture = pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/cancel", resId)
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", UUID.randomUUID().toString()))
                            .andReturn().getResponse().getStatus();
                });

                int checkInStatus = checkInFuture.get(20, TimeUnit.SECONDS);
                int cancelStatus = cancelFuture.get(20, TimeUnit.SECONDS);

                assertThat(List.of(checkInStatus, cancelStatus))
                        .as("Vòng %d: đúng 1 bên 200 và 1 bên 409, không 500", round)
                        .containsExactlyInAnyOrder(200, 409);

                String dbStatus = jdbc.queryForObject(
                        "select status from reservations where reservation_id = ?", String.class, resId);
                Integer refundCount = jdbc.queryForObject(
                        "select count(*) from payment_transactions where reservation_id = ? and type = 'DEPOSIT_REFUND' and status = 'SUCCEEDED'",
                        Integer.class, resId);

                if (cancelStatus == 200) {
                    assertThat(dbStatus).isEqualTo("CANCELLED");
                    assertThat(refundCount).isEqualTo(1);
                    assertThat(roomStatus(room101)).isEqualTo("AVAILABLE");
                    assertThat(jdbc.queryForObject(
                            "select assigned_room_id from reservations where reservation_id = ?", UUID.class, resId))
                            .isNull();
                } else {
                    assertThat(dbStatus).isEqualTo("CHECKED_IN");
                    assertThat(refundCount).isZero();
                    assertThat(roomStatus(room101)).isEqualTo("OCCUPIED");
                }

                cleanRound();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ helpers

    private void cleanRound() {
        jdbc.update("delete from cleaning_tasks");
        jdbc.update("delete from service_charge_lines");
        jdbc.update("delete from payment_transactions");
        jdbc.update("delete from invoices");
        jdbc.update("delete from reservation_holiday_nights");
        jdbc.update("delete from reservations");
        jdbc.update("delete from idempotency_records");
        jdbc.update("update rooms set status = 'AVAILABLE', maintenance_reason = null");
    }

    private UUID createNightly(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roomTypeId", roomTypeId.toString());
        body.put("bookingType", "NIGHTLY");
        body.put("guestName", "Race Guest");
        body.put("guestPhone", "0901234567");
        body.put("adultCount", 1);
        body.put("checkInDate", checkIn.toString());
        body.put("checkOutDate", checkOut.toString());
        String resp = mvc.perform(post("/reservations")
                        .header("Authorization", receptionist)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(resp).get("id").asText());
    }

    private String login(String username) throws Exception {
        String response = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", "Hotel@2026"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("token").asText();
    }

    private Instant at(LocalDate date, LocalTime time) {
        Instant instant = date.atTime(time).atZone(ZONE).toInstant();
        when(clock.now()).thenReturn(instant);
        return instant;
    }

    private String roomStatus(UUID id) {
        return jdbc.queryForObject("select status from rooms where room_id = ?", String.class, id);
    }

    private long reservationVersion(UUID id) {
        return jdbc.queryForObject("select version from reservations where reservation_id = ?", Long.class, id);
    }
}
