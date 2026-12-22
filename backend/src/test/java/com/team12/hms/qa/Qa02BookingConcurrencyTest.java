package com.team12.hms.qa;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 Concurrency Suite 1: Đặt phòng N+1 suất, bảo trì đồng thời, sửa khách đồng thời, đổi lịch tranh suất cuối.
 * Gồm C01, C02, C03, C04, C12, C20 (BR-64, BR-69, BR-27, BR-25, BR-92).
 */
class Qa02BookingConcurrencyTest extends Qa02IntegrationBase {

    private static final LocalDate BOOK_DAY = LocalDate.of(2026, 8, 1);

    @Test
    @DisplayName("C01 [TS02-BR64-01] 1 phòng, 2 luồng đặt NIGHTLY cùng khoảng -> [201, 409]")
    void c01_ts02Br64_01_singleSlotTwoThreadsNightly() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C01 (TS02-BR64-01)", rounds);
        String receptionist = login("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C01", 1800000, 4);
                createRoomSql(rt, "AVAILABLE");
                LocalDate checkIn = BOOK_DAY.plusDays(10);
                LocalDate checkOut = checkIn.plusDays(2);

                int chargesBefore = totalChargeCalls.get();
                CyclicBarrier barrier = new CyclicBarrier(2);
                List<Future<MvcResult>> futures = new ArrayList<>();
                for (int t = 0; t < 2; t++) {
                    String payload = json.writeValueAsString(nightlyPayload(rt, checkIn, checkOut, "Guest C01-" + round + "-" + t));
                    String key = newKey();
                    futures.add(pool.submit(() -> {
                        barrier.await(15, TimeUnit.SECONDS);
                        return mvc.perform(post("/reservations")
                                        .header("Authorization", receptionist)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(payload))
                                .andReturn();
                    }));
                }

                List<Integer> statuses = new ArrayList<>();
                List<String> loserCodes = new ArrayList<>();
                for (Future<MvcResult> f : futures) {
                    MvcResult r = f.get(30, TimeUnit.SECONDS);
                    int st = r.getResponse().getStatus();
                    statuses.add(st);
                    if (st != 201) {
                        loserCodes.add(extractErrorCode(r));
                    }
                }

                assertThat(statuses).as("C01 vòng %d: đa tập mã HTTP", round).containsExactlyInAnyOrder(201, 409);
                assertThat(loserCodes).as("C01 vòng %d: mã lỗi bên thua", round).containsExactly("ROOM_NOT_AVAILABLE");
                assertThat(totalChargeCalls.get() - chargesBefore).as("C01 vòng %d: số lần gọi gateway thu cọc", round).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM reservations WHERE room_type_id = ? AND status = 'CONFIRMED'", rt))
                        .as("C01 vòng %d: số đơn CONFIRMED", round).isEqualTo(1);
                assertThat(count("""
                        SELECT COUNT(*) FROM payment_transactions p
                        JOIN reservations r ON r.reservation_id = p.reservation_id
                        WHERE r.room_type_id = ? AND p.type = 'DEPOSIT_CHARGE' AND p.status = 'SUCCEEDED'
                        """, rt)).as("C01 vòng %d: đúng 1 giao dịch cọc SUCCEEDED", round).isEqualTo(1);

                DbInvariants.assertNone(jdbc, "C01 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C01 (TS02-BR64-01)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C02 [TS02-BR64-02] 3 suất (loại phòng mới, 3 phòng), 4 luồng đặt NIGHTLY -> [201x3, 409]")
    void c02_ts02Br64_02_threeSlotsFourThreadsNightly() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C02 (TS02-BR64-02)", rounds);
        String receptionist = login("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C02", 600000, 2);
                for (int i = 0; i < 3; i++) {
                    createRoomSql(rt, "AVAILABLE");
                }
                LocalDate checkIn = BOOK_DAY.plusDays(15);
                LocalDate checkOut = checkIn.plusDays(1);

                int chargesBefore = totalChargeCalls.get();
                CyclicBarrier barrier = new CyclicBarrier(4);
                List<Future<MvcResult>> futures = new ArrayList<>();
                for (int t = 0; t < 4; t++) {
                    String payload = json.writeValueAsString(nightlyPayload(rt, checkIn, checkOut, "Guest C02-" + round + "-" + t));
                    String key = newKey();
                    futures.add(pool.submit(() -> {
                        barrier.await(15, TimeUnit.SECONDS);
                        return mvc.perform(post("/reservations")
                                        .header("Authorization", receptionist)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(payload))
                                .andReturn();
                    }));
                }

                List<Integer> statuses = new ArrayList<>();
                List<String> loserCodes = new ArrayList<>();
                for (Future<MvcResult> f : futures) {
                    MvcResult r = f.get(30, TimeUnit.SECONDS);
                    int st = r.getResponse().getStatus();
                    statuses.add(st);
                    if (st != 201) {
                        loserCodes.add(extractErrorCode(r));
                    }
                }

                assertThat(statuses).as("C02 vòng %d: đa tập mã HTTP", round).containsExactlyInAnyOrder(201, 201, 201, 409);
                assertThat(loserCodes).as("C02 vòng %d: mã lỗi bên thua", round).containsExactly("ROOM_NOT_AVAILABLE");
                assertThat(totalChargeCalls.get() - chargesBefore).as("C02 vòng %d: số lần gọi gateway", round).isEqualTo(3);
                assertThat(count("SELECT COUNT(*) FROM reservations WHERE room_type_id = ? AND status = 'CONFIRMED'", rt))
                        .as("C02 vòng %d: số đơn CONFIRMED", round).isEqualTo(3);

                DbInvariants.assertNone(jdbc, "C02 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C02 (TS02-BR64-02)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C03 [QA02-C03] HOURLY N=2 suất, 3 luồng cùng khung giờ -> [201, 201, 409]")
    void c03_qa02C03_hourlyTwoSlotsThreeThreads() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C03 (QA02-C03)", rounds);
        String receptionist = login("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C03", 800000, 2);
                createRoomSql(rt, "AVAILABLE");
                createRoomSql(rt, "AVAILABLE");
                LocalDate day = BOOK_DAY.plusDays(2);

                int chargesBefore = totalChargeCalls.get();
                CyclicBarrier barrier = new CyclicBarrier(3);
                List<Future<MvcResult>> futures = new ArrayList<>();
                for (int t = 0; t < 3; t++) {
                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("roomTypeId", rt.toString());
                    body.put("bookingType", "HOURLY");
                    body.put("guestName", "Guest C03-" + round + "-" + t);
                    body.put("guestPhone", "0901234567");
                    body.put("adultCount", 1);
                    body.put("checkInDate", day.toString());
                    body.put("hourlyStartTime", "10:00");
                    body.put("hourlyDurationHours", 3);
                    String payload = json.writeValueAsString(body);
                    String key = newKey();
                    futures.add(pool.submit(() -> {
                        barrier.await(15, TimeUnit.SECONDS);
                        return mvc.perform(post("/reservations")
                                        .header("Authorization", receptionist)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(payload))
                                .andReturn();
                    }));
                }

                List<Integer> statuses = new ArrayList<>();
                List<String> loserCodes = new ArrayList<>();
                for (Future<MvcResult> f : futures) {
                    MvcResult r = f.get(30, TimeUnit.SECONDS);
                    int st = r.getResponse().getStatus();
                    statuses.add(st);
                    if (st != 201) {
                        loserCodes.add(extractErrorCode(r));
                    }
                }

                assertThat(statuses).as("C03 vòng %d: đa tập mã HTTP", round).containsExactlyInAnyOrder(201, 201, 409);
                assertThat(loserCodes).as("C03 vòng %d: mã lỗi bên thua", round).containsExactly("ROOM_NOT_AVAILABLE");
                assertThat(totalChargeCalls.get() - chargesBefore).as("C03 vòng %d: số lần gọi gateway", round).isEqualTo(2);

                DbInvariants.assertNone(jdbc, "C03 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C03 (QA02-C03)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C04 [TS05-BR69-04] Phòng duy nhất: bảo trì OUT_OF_SERVICE đồng thời với đặt phòng -> đúng 1 thắng, I1 đạt")
    void c04_ts05Br69_04_maintenanceVsBookingSingleRoom() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C04 (TS05-BR69-04)", rounds);
        String receptionist = login("letan01");
        String manager = login("quanly01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C04", 1800000, 4);
                UUID room = createRoomSql(rt, "AVAILABLE");
                LocalDate checkIn = BOOK_DAY.plusDays(5);
                LocalDate checkOut = checkIn.plusDays(1);

                int chargesBefore = totalChargeCalls.get();
                CyclicBarrier barrier = new CyclicBarrier(2);
                String bookBody = json.writeValueAsString(nightlyPayload(rt, checkIn, checkOut, "Guest C04-" + round));
                String oosBody = json.writeValueAsString(Map.of("reason", "Bao tri dinh ky " + round));
                String key = newKey();

                Future<MvcResult> bookFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations")
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", key)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bookBody))
                            .andReturn();
                });

                Future<MvcResult> oosFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/rooms/{id}/out-of-service", room)
                                    .header("Authorization", manager)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(oosBody))
                            .andReturn();
                });

                MvcResult bookRes = bookFuture.get(30, TimeUnit.SECONDS);
                MvcResult oosRes = oosFuture.get(30, TimeUnit.SECONDS);
                int bookSt = bookRes.getResponse().getStatus();
                int oosSt = oosRes.getResponse().getStatus();

                boolean bookingWon = (bookSt == 201 && oosSt == 409);
                boolean oosWon = (bookSt == 409 && oosSt == 200);
                assertThat(bookingWon || oosWon)
                        .as("C04 vòng %d: kỳ vọng (201,409) hoặc (409,200), thực tế book=%d (%s), oos=%d (%s)",
                                round, bookSt, extractErrorCode(bookRes), oosSt, extractErrorCode(oosRes))
                        .isTrue();

                if (bookingWon) {
                    assertThat(totalChargeCalls.get() - chargesBefore).as("C04 vòng %d", round).isEqualTo(1);
                    assertThat(jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room))
                            .isEqualTo("AVAILABLE");
                } else {
                    assertThat(extractErrorCode(bookRes)).isEqualTo("ROOM_NOT_AVAILABLE");
                    assertThat(totalChargeCalls.get() - chargesBefore).as("C04 vòng %d", round).isZero();
                    assertThat(jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room))
                            .isEqualTo("OUT_OF_SERVICE");
                }

                DbInvariants.assertNone(jdbc, "C04 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C04 (TS05-BR69-04)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C12 [TS02-BR27-03] Hai lần sửa khách đồng thời cùng version -> [200, 409]")
    void c12_ts02Br27_03_concurrentUpdateGuest() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C12 (TS02-BR27-03)", rounds);
        String receptionist = login("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C12", 600000, 2);
                createRoomSql(rt, "AVAILABLE");
                UUID resId = createNightlyViaApi(receptionist, rt, BOOK_DAY.plusDays(4), BOOK_DAY.plusDays(5));

                CyclicBarrier afterRead = new CyclicBarrier(2);
                doAnswer(inv -> {
                    Object res = inv.callRealMethod();
                    afterRead.await(15, TimeUnit.SECONDS);
                    return res;
                }).when(reservationAdapter).findById(eq(resId));

                String b1 = json.writeValueAsString(Map.of("guestName", "Guest One " + round, "guestPhone", "0901111111"));
                String b2 = json.writeValueAsString(Map.of("guestName", "Guest Two " + round, "guestPhone", "0902222222"));

                Future<MvcResult> f1 = pool.submit(() -> mvc.perform(put("/reservations/{id}/guest", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(b1))
                        .andReturn());
                Future<MvcResult> f2 = pool.submit(() -> mvc.perform(put("/reservations/{id}/guest", resId)
                                .header("Authorization", receptionist)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(b2))
                        .andReturn());

                MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                Mockito.reset(reservationAdapter);

                assertThat(List.of(r1.getResponse().getStatus(), r2.getResponse().getStatus()))
                        .as("C12 vòng %d: đa tập mã HTTP", round)
                        .containsExactlyInAnyOrder(200, 409);
                MvcResult loser = r1.getResponse().getStatus() == 200 ? r2 : r1;
                assertThat(extractErrorCode(loser)).as("C12 vòng %d: mã lỗi bên thua", round).isEqualTo("CONCURRENT_CONFLICT");

                DbInvariants.assertNone(jdbc, "C12 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C12 (TS02-BR27-03)", completedRounds);
        } finally {
            Mockito.reset(reservationAdapter);
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C20 [QA02-C20] Đổi lịch vào suất cuối đồng thời với đặt mới cùng khoảng (BR-92, BR-25)")
    void c20_qa02C20_rescheduleVsCreateLastSlot() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C20 (QA02-C20)", rounds);
        String receptionist = login("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                setClock(BOOK_DAY, LocalTime.of(9, 0));
                UUID rt = createRoomTypeSql("C20", 1000000, 2);
                createRoomSql(rt, "AVAILABLE");
                LocalDate origIn = BOOK_DAY.plusDays(10);
                LocalDate origOut = origIn.plusDays(1);
                LocalDate targetIn = BOOK_DAY.plusDays(20);
                LocalDate targetOut = targetIn.plusDays(2); // tăng từ 1 -> 2 đêm (có thu thêm cọc)

                UUID existingRes = createNightlyViaApi(receptionist, rt, origIn, origOut);

                CyclicBarrier barrier = new CyclicBarrier(2);
                String reschedBody = json.writeValueAsString(Map.of(
                        "checkInDate", targetIn.toString(),
                        "checkOutDate", targetOut.toString()
                ));
                String createBody = json.writeValueAsString(nightlyPayload(rt, targetIn, targetOut, "Guest C20 New " + round));
                String reschedKey = newKey();
                String createKey = newKey();

                Future<MvcResult> reschedFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(put("/reservations/{id}/reschedule", existingRes)
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", reschedKey)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(reschedBody))
                            .andReturn();
                });

                Future<MvcResult> createFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/reservations")
                                    .header("Authorization", receptionist)
                                    .header("Idempotency-Key", createKey)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(createBody))
                            .andReturn();
                });

                MvcResult reschedRes = reschedFuture.get(30, TimeUnit.SECONDS);
                MvcResult createRes = createFuture.get(30, TimeUnit.SECONDS);
                int rs = reschedRes.getResponse().getStatus();
                int cs = createRes.getResponse().getStatus();

                boolean reschedWon = (rs == 200 && cs == 409);
                boolean createWon = (rs == 409 && cs == 201);
                assertThat(reschedWon || createWon)
                        .as("C20 vòng %d: kỳ vọng (200,409) hoặc (409,201), thực tế reschedule=%d (%s), create=%d (%s)",
                                round, rs, extractErrorCode(reschedRes), cs, extractErrorCode(createRes))
                        .isTrue();

                DbInvariants.assertNone(jdbc, "C20 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C20 (QA02-C20)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    private Map<String, Object> nightlyPayload(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut, String guestName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roomTypeId", roomTypeId.toString());
        body.put("bookingType", "NIGHTLY");
        body.put("guestName", guestName);
        body.put("guestPhone", "0901234567");
        body.put("adultCount", 1);
        body.put("checkInDate", checkIn.toString());
        body.put("checkOutDate", checkOut.toString());
        return body;
    }

    private UUID createNightlyViaApi(String token, UUID roomTypeId, LocalDate checkIn, LocalDate checkOut) throws Exception {
        MvcResult res = mvc.perform(post("/reservations")
                        .header("Authorization", token)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(nightlyPayload(roomTypeId, checkIn, checkOut, "Init Guest"))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(json.readTree(res.getResponse().getContentAsByteArray()).get("id").asText());
    }
}
