package com.team12.hms.qa;

import com.fasterxml.jackson.databind.JsonNode;
import com.team12.hms.application.service.NoShowScanner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 Concurrency Suite 2: Check-in tranh phòng, Check-out đồng thời (thu/hoàn/cùng key),
 * Hủy vs No-show và Hủy vs Check-in.
 * Gồm C05, C06, C07, C08, C09, C10, C11, C21 (BR-82, BR-86, BR-90, BR-92).
 */
class Qa02StayLifecycleConcurrencyTest extends Qa02IntegrationBase {

    private static final LocalDate BOOK_DAY = LocalDate.of(2026, 8, 1);
    private static final LocalDate CHECKIN_DAY = LocalDate.of(2026, 8, 10);

    @Autowired
    NoShowScanner noShowScanner;

    @Test
    @DisplayName("C05 [TS03-BR82-01 (a)] 2 đơn CONFIRMED check-in cùng 1 phòng -> [200, 409]")
    void c05_ts03Br82_01a_twoReservationsSameRoom() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C05 (TS03-BR82-01a)", rounds);
        String receptionist = login("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C05", 600000, 2);
                UUID room1 = createRoomSql(rt, "AVAILABLE");
                createRoomSql(rt, "AVAILABLE"); // đủ 2 suất để tạo 2 đơn
                UUID res1 = createNightlyViaApi(receptionist, rt, CHECKIN_DAY, CHECKIN_DAY.plusDays(1));
                UUID res2 = createNightlyViaApi(receptionist, rt, CHECKIN_DAY, CHECKIN_DAY.plusDays(1));

                setClock(CHECKIN_DAY, LocalTime.of(14, 0));
                String token = login("letan01");
                CyclicBarrier barrier = new CyclicBarrier(2);
                String body = json.writeValueAsString(Map.of("roomId", room1.toString()));

                Future<MvcResult> f1 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-in", res1)
                                    .header("Authorization", token)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });
                Future<MvcResult> f2 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-in", res2)
                                    .header("Authorization", token)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });

                MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                assertThat(List.of(r1.getResponse().getStatus(), r2.getResponse().getStatus()))
                        .as("C05 vòng %d: đa tập mã HTTP", round)
                        .containsExactlyInAnyOrder(200, 409);

                assertThat(jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room1))
                        .isEqualTo("OCCUPIED");
                assertThat(count("SELECT COUNT(*) FROM reservations WHERE assigned_room_id = ? AND status = 'CHECKED_IN'", room1))
                        .isEqualTo(1);

                DbInvariants.assertNone(jdbc, "C05 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C05 (TS03-BR82-01a)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C06 [TS03-BR82-01 (b)] Cùng 1 đơn check-in vào 2 phòng khác nhau, key khác nhau -> [200, 409]")
    void c06_ts03Br82_01b_sameReservationTwoRooms() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C06 (TS03-BR82-01b)", rounds);
        String receptionist = login("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C06", 600000, 2);
                UUID room1 = createRoomSql(rt, "AVAILABLE");
                UUID room2 = createRoomSql(rt, "AVAILABLE");
                UUID res = createNightlyViaApi(receptionist, rt, CHECKIN_DAY, CHECKIN_DAY.plusDays(1));

                setClock(CHECKIN_DAY, LocalTime.of(14, 0));
                String token = login("letan01");
                CyclicBarrier barrier = new CyclicBarrier(2);
                String body1 = json.writeValueAsString(Map.of("roomId", room1.toString()));
                String body2 = json.writeValueAsString(Map.of("roomId", room2.toString()));

                Future<MvcResult> f1 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-in", res)
                                    .header("Authorization", token)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body1))
                            .andReturn();
                });
                Future<MvcResult> f2 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-in", res)
                                    .header("Authorization", token)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body2))
                            .andReturn();
                });

                MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                assertThat(List.of(r1.getResponse().getStatus(), r2.getResponse().getStatus()))
                        .as("C06 vòng %d: đa tập mã HTTP", round)
                        .containsExactlyInAnyOrder(200, 409);

                String st1 = jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room1);
                String st2 = jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room2);
                assertThat(List.of(st1, st2)).as("C06 vòng %d: 1 phòng OCCUPIED, 1 phòng AVAILABLE", round)
                        .containsExactlyInAnyOrder("OCCUPIED", "AVAILABLE");

                DbInvariants.assertNone(jdbc, "C06 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C06 (TS03-BR82-01b)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C07 [TS03-BR82-01 (c)] 4 đơn CONFIRMED check-in cùng 1 phòng -> [200, 409x3]")
    void c07_ts03Br82_01c_fourReservationsOneRoom() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C07 (TS03-BR82-01c)", rounds);
        String receptionist = login("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C07", 600000, 2);
                UUID targetRoom = createRoomSql(rt, "AVAILABLE");
                for (int i = 0; i < 3; i++) {
                    createRoomSql(rt, "AVAILABLE");
                }
                List<UUID> resIds = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    resIds.add(createNightlyViaApi(receptionist, rt, CHECKIN_DAY, CHECKIN_DAY.plusDays(1)));
                }

                setClock(CHECKIN_DAY, LocalTime.of(14, 0));
                String token = login("letan01");
                CyclicBarrier barrier = new CyclicBarrier(4);
                String body = json.writeValueAsString(Map.of("roomId", targetRoom.toString()));

                List<Future<MvcResult>> futures = new ArrayList<>();
                for (UUID resId : resIds) {
                    futures.add(pool.submit(() -> {
                        barrier.await(15, TimeUnit.SECONDS);
                        return mvc.perform(post("/reservations/{id}/check-in", resId)
                                        .header("Authorization", token)
                                        .header("Idempotency-Key", newKey())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                .andReturn();
                    }));
                }

                List<Integer> statuses = new ArrayList<>();
                for (Future<MvcResult> f : futures) {
                    statuses.add(f.get(30, TimeUnit.SECONDS).getResponse().getStatus());
                }
                assertThat(statuses).as("C07 vòng %d: 1x200 và 3x409", round)
                        .containsExactlyInAnyOrder(200, 409, 409, 409);
                assertThat(count("SELECT COUNT(*) FROM reservations WHERE assigned_room_id = ? AND status = 'CHECKED_IN'", targetRoom))
                        .isEqualTo(1);

                DbInvariants.assertNone(jdbc, "C07 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C07 (TS03-BR82-01c)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C08 [TS04-BR86-02] Hai thu ngân check-out cùng đơn, khác key, nhánh thu -> [200, 409]")
    void c08_ts04Br86_02_concurrentCheckoutChargeBranch() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C08 (TS04-BR86-02)", rounds);
        UUID clerkId = userId("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                LocalDate outDay = CHECKIN_DAY.plusDays(1);
                setClock(outDay, LocalTime.of(11, 0));
                String clerkToken = login("letan01");
                String managerToken = login("quanly01");

                UUID rt = createRoomTypeSql("C08", 600000, 2);
                UUID room = createRoomSql(rt, "OCCUPIED");
                // 1 đêm 600.000 -> serviceFee 30.000 -> taxable 630.000 -> VAT 63.000 -> total 693.000, cọc 180.000 -> amountDue = 513.000
                UUID res = createCheckedInReservationSql(
                        rt, room, clerkId, CHECKIN_DAY, outDay,
                        CHECKIN_DAY.atTime(14, 0).atZone(ZONE_VN).toInstant(),
                        600000, 180000, 180000
                );

                int chargesBefore = totalChargeCalls.get();
                CyclicBarrier barrier = new CyclicBarrier(2);
                String body = json.writeValueAsString(Map.of("paymentAmount", 513000));

                Future<MvcResult> f1 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-out", res)
                                    .header("Authorization", clerkToken)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });
                Future<MvcResult> f2 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-out", res)
                                    .header("Authorization", managerToken)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });

                MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                assertThat(List.of(r1.getResponse().getStatus(), r2.getResponse().getStatus()))
                        .as("C08 vòng %d: đa tập mã HTTP", round)
                        .containsExactlyInAnyOrder(200, 409);

                assertThat(totalChargeCalls.get() - chargesBefore).as("C08 vòng %d: gateway thu đúng 1 lần", round).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM invoices WHERE reservation_id = ?", res)).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM cleaning_tasks WHERE reservation_id = ?", res)).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE reservation_id = ? AND type = 'CHECKOUT_CHARGE' AND status = 'SUCCEEDED'", res))
                        .isEqualTo(1);

                DbInvariants.assertNone(jdbc, "C08 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C08 (TS04-BR86-02)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C09 [QA02-C09] Hai thu ngân check-out cùng đơn, khác key, nhánh hoàn (amountDue < 0) -> hoàn đúng 1 lần")
    void c09_qa02C09_concurrentCheckoutRefundBranch() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C09 (QA02-C09)", rounds);
        UUID clerkId = userId("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                LocalDate outDay = CHECKIN_DAY.plusDays(1);
                setClock(outDay, LocalTime.of(11, 0));
                String clerkToken = login("letan01");
                String managerToken = login("quanly01");

                UUID rt = createRoomTypeSql("C09", 600000, 2);
                UUID room = createRoomSql(rt, "OCCUPIED");
                // total = 693.000, cọc 800.000 -> amountDue = -107.000 (hoàn 107.000)
                UUID res = createCheckedInReservationSql(
                        rt, room, clerkId, CHECKIN_DAY, outDay,
                        CHECKIN_DAY.atTime(14, 0).atZone(ZONE_VN).toInstant(),
                        600000, 180000, 800000
                );

                int refundsBefore = totalRefundCalls.get();
                CyclicBarrier barrier = new CyclicBarrier(2);
                String body = json.writeValueAsString(Map.of("paymentAmount", -107000));

                Future<MvcResult> f1 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-out", res)
                                    .header("Authorization", clerkToken)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });
                Future<MvcResult> f2 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-out", res)
                                    .header("Authorization", managerToken)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });

                MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                assertThat(List.of(r1.getResponse().getStatus(), r2.getResponse().getStatus()))
                        .as("C09 vòng %d: đa tập mã HTTP", round)
                        .containsExactlyInAnyOrder(200, 409);

                assertThat(totalRefundCalls.get() - refundsBefore).as("C09 vòng %d: gateway hoàn đúng 1 lần", round).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM invoices WHERE reservation_id = ?", res)).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE reservation_id = ? AND type = 'CHECKOUT_REFUND' AND status = 'SUCCEEDED'", res))
                        .isEqualTo(1);

                DbInvariants.assertNone(jdbc, "C09 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C09 (QA02-C09)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C10 [TS03-BR92-01 (a)] Hủy và no-show cùng lúc tại đúng 12:00:00 ngày kế -> no-show thắng, 0 hoàn tiền")
    void c10_ts03Br92_01a_cancelVsNoShowAtExactNoon() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C10 (TS03-BR92-01a)", rounds);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                String bookToken = login("letan01");
                UUID rt = createRoomTypeSql("C10", 600000, 2);
                UUID room = createRoomSql(rt, "AVAILABLE");
                UUID res = createNightlyViaApi(bookToken, rt, CHECKIN_DAY, CHECKIN_DAY.plusDays(1));
                mvc.perform(post("/reservations/{id}/pre-assign", res)
                                .header("Authorization", bookToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomId", room.toString()))))
                        .andExpect(status().isOk());

                // Đúng 12:00:00 ngày D+1: theo BR-24, no-show thắng, hủy phải bị từ chối 409
                setClock(CHECKIN_DAY.plusDays(1), LocalTime.of(12, 0, 0));
                String raceToken = login("letan01");
                int refundsBefore = totalRefundCalls.get();
                CyclicBarrier barrier = new CyclicBarrier(2);

                Future<MvcResult> cancelFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/cancel", res)
                                    .header("Authorization", raceToken)
                                    .header("Idempotency-Key", newKey()))
                            .andReturn();
                });
                Future<Integer> scanFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return noShowScanner.scanOnce();
                });

                MvcResult cancelRes = cancelFuture.get(30, TimeUnit.SECONDS);
                int scanned = scanFuture.get(30, TimeUnit.SECONDS);

                assertThat(cancelRes.getResponse().getStatus())
                        .as("C10 vòng %d: hủy tại 12:00:00 phải bị 409 (no-show thắng theo BR-24)", round)
                        .isEqualTo(409);
                assertThat(scanned).as("C10 vòng %d: scanner đánh dấu đơn thành NO_SHOW", round).isGreaterThanOrEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?", String.class, res))
                        .as("C10 vòng %d: trạng thái đơn là NO_SHOW", round).isEqualTo("NO_SHOW");
                assertThat(jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room))
                        .isEqualTo("AVAILABLE");
                assertThat(totalRefundCalls.get() - refundsBefore).as("C10 vòng %d: 0 hoàn tiền", round).isZero();

                DbInvariants.assertNone(jdbc, "C10 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C10 (TS03-BR92-01a)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C11 [TS03-BR92-01 (b)] Hủy (còn hoàn 50%) và check-in cùng lúc -> đúng 1 chuyển trạng thái")
    void c11_ts03Br92_01b_cancelWithRefundVsCheckIn() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C11 (TS03-BR92-01b)", rounds);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                String bookToken = login("letan01");
                UUID rt = createRoomTypeSql("C11", 600000, 2);
                UUID room = createRoomSql(rt, "AVAILABLE");
                UUID res = createNightlyViaApi(bookToken, rt, CHECKIN_DAY, CHECKIN_DAY.plusDays(1));

                // 01:00 ngày check-in: trong cửa sổ check-in [00:00, D+1 12:00) và H = 13h -> hoàn 50%
                setClock(CHECKIN_DAY, LocalTime.of(1, 0));
                String raceToken = login("letan01");
                int refundsBefore = totalRefundCalls.get();
                CyclicBarrier barrier = new CyclicBarrier(2);
                String checkInBody = json.writeValueAsString(Map.of("roomId", room.toString()));

                Future<MvcResult> cancelFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/cancel", res)
                                    .header("Authorization", raceToken)
                                    .header("Idempotency-Key", newKey()))
                            .andReturn();
                });
                Future<MvcResult> checkInFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-in", res)
                                    .header("Authorization", raceToken)
                                    .header("Idempotency-Key", newKey())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(checkInBody))
                            .andReturn();
                });

                MvcResult cancelRes = cancelFuture.get(30, TimeUnit.SECONDS);
                MvcResult checkInRes = checkInFuture.get(30, TimeUnit.SECONDS);
                int cancelSt = cancelRes.getResponse().getStatus();
                int checkInSt = checkInRes.getResponse().getStatus();

                assertThat(List.of(cancelSt, checkInSt))
                        .as("C11 vòng %d: đa tập mã HTTP", round)
                        .containsExactlyInAnyOrder(200, 409);

                String dbStatus = jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?", String.class, res);
                String roomSt = jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room);
                if (cancelSt == 200) {
                    assertThat(dbStatus).isEqualTo("CANCELLED");
                    assertThat(roomSt).isNotEqualTo("OCCUPIED");
                    assertThat(totalRefundCalls.get() - refundsBefore).as("C11 vòng %d: hoàn đúng 1 lần", round).isEqualTo(1);
                } else {
                    assertThat(dbStatus).isEqualTo("CHECKED_IN");
                    assertThat(roomSt).isEqualTo("OCCUPIED");
                    assertThat(totalRefundCalls.get() - refundsBefore).as("C11 vòng %d: 0 hoàn tiền", round).isZero();
                }

                DbInvariants.assertNone(jdbc, "C11 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C11 (TS03-BR92-01b)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C21 [QA02-C21] Cùng Idempotency-Key và body gửi đồng thời 2 lần cho check-out (BR-90)")
    void c21_qa02C21_concurrentSameKeyCheckout() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C21 (QA02-C21)", rounds);
        UUID clerkId = userId("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                LocalDate outDay = CHECKIN_DAY.plusDays(1);
                setClock(outDay, LocalTime.of(11, 0));
                String clerkToken = login("letan01");

                UUID rt = createRoomTypeSql("C21", 600000, 2);
                UUID room = createRoomSql(rt, "OCCUPIED");
                UUID res = createCheckedInReservationSql(
                        rt, room, clerkId, CHECKIN_DAY, outDay,
                        CHECKIN_DAY.atTime(14, 0).atZone(ZONE_VN).toInstant(),
                        600000, 180000, 180000
                );

                String sharedKey = newKey();
                String body = json.writeValueAsString(Map.of("paymentAmount", 513000));
                CyclicBarrier barrier = new CyclicBarrier(2);

                Future<MvcResult> f1 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-out", res)
                                    .header("Authorization", clerkToken)
                                    .header("Idempotency-Key", sharedKey)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });
                Future<MvcResult> f2 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations/{id}/check-out", res)
                                    .header("Authorization", clerkToken)
                                    .header("Idempotency-Key", sharedKey)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });

                MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                int s1 = r1.getResponse().getStatus();
                int s2 = r2.getResponse().getStatus();

                boolean bothOk = (s1 == 200 && s2 == 200);
                boolean okAndConflict = (s1 == 200 && s2 == 409) || (s1 == 409 && s2 == 200);
                assertThat(bothOk || okAndConflict)
                        .as("C21 vòng %d: kỳ vọng [200,200] hoặc [200,409], thực tế [%d, %d]", round, s1, s2)
                        .isTrue();

                if (bothOk) {
                    JsonNode j1 = json.readTree(r1.getResponse().getContentAsByteArray());
                    JsonNode j2 = json.readTree(r2.getResponse().getContentAsByteArray());
                    assertThat(j2).as("C21 vòng %d: hai phản hồi 200 phải giống hệt nhau", round).isEqualTo(j1);
                } else {
                    MvcResult conflictRes = s1 == 409 ? r1 : r2;
                    assertThat(extractErrorCode(conflictRes))
                            .as("C21 vòng %d: mã lỗi 409 khi cùng key đang xử lý", round)
                            .isIn("IDEMPOTENCY_IN_PROGRESS", "CONCURRENT_CONFLICT", "INVALID_OPERATION_STATE");
                }

                assertThat(chargeCallsForKey(sharedKey)).as("C21 vòng %d: gateway gọi đúng 1 lần", round).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM invoices WHERE reservation_id = ?", res)).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE reservation_id = ? AND type = 'CHECKOUT_CHARGE' AND status = 'SUCCEEDED'", res))
                        .isEqualTo(1);

                DbInvariants.assertNone(jdbc, "C21 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C21 (QA02-C21)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID createNightlyViaApi(String token, UUID roomTypeId, LocalDate checkIn, LocalDate checkOut) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roomTypeId", roomTypeId.toString());
        body.put("bookingType", "NIGHTLY");
        body.put("guestName", "Stay Race Guest");
        body.put("guestPhone", "0901234567");
        body.put("adultCount", 1);
        body.put("checkInDate", checkIn.toString());
        body.put("checkOutDate", checkOut.toString());
        MvcResult res = mvc.perform(post("/reservations")
                        .header("Authorization", token)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(json.readTree(res.getResponse().getContentAsByteArray()).get("id").asText());
    }
}
