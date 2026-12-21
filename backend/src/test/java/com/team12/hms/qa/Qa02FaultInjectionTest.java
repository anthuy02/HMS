package com.team12.hms.qa;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 Fault Injection BR-91 và Idempotency/Retry BR-90 (F01–F12).
 * Tiêm lỗi bằng {@code @SpyBean} lên adapter thật và {@code @MockBean PaymentGateway}.
 */
class Qa02FaultInjectionTest extends Qa02IntegrationBase {

    private static final LocalDate BOOK_DAY = LocalDate.of(2026, 8, 1);
    private static final LocalDate STAY_IN = LocalDate.of(2026, 8, 10);
    private static final LocalDate STAY_OUT = LocalDate.of(2026, 8, 11);

    private record CheckoutFixture(UUID roomId, UUID reservationId, long expectedAmountDue) {}

    private CheckoutFixture createCheckoutFixture(String branch) {
        UUID clerkId = userId("letan01");
        UUID rt = createRoomTypeSql("FI_" + branch, 600000, 2);
        UUID room = createRoomSql(rt, "OCCUPIED");
        // 1 đêm 600.000 -> serviceFee 30.000 -> taxable 630.000 -> VAT 63.000 -> total = 693.000
        long deposit = switch (branch) {
            case "CHARGE" -> 180000L; // amountDue = +513.000
            case "ZERO" -> 693000L;   // amountDue = 0
            case "REFUND" -> 800000L; // amountDue = -107.000
            default -> throw new IllegalArgumentException(branch);
        };
        long amountDue = 693000L - deposit;
        UUID res = createCheckedInReservationSql(
                rt, room, clerkId, STAY_IN, STAY_OUT,
                STAY_IN.atTime(14, 0).atZone(ZONE_VN).toInstant(),
                600000, 180000, deposit
        );
        return new CheckoutFixture(room, res, amountDue);
    }

    // ------------------------------------------------------------------ F01: Step 1 fault

    @Test
    @DisplayName("F01 [TS04-BR91-01] Lỗi ở bước 1 (khóa/đọc đơn) cho 3 nhánh -> không đổi gì, retry cùng key thành công")
    void f01_ts04Br91_01_step1FailureAndRetryAllBranches() throws Exception {
        setClock(STAY_OUT, LocalTime.of(11, 0));
        String token = login("letan01");

        for (String branch : List.of("CHARGE", "ZERO", "REFUND")) {
            CheckoutFixture fx = createCheckoutFixture(branch);
            String key = newKey();

            doThrow(new IllegalStateException("Simulated step-1 DB lock failure"))
                    .doCallRealMethod()
                    .when(reservationAdapter).findByIdForUpdate(fx.reservationId());

            assertThrows(Exception.class, () -> mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                    .header("Authorization", token)
                    .header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue())))));

            Mockito.reset(reservationAdapter);

            assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?", String.class, fx.reservationId()))
                    .as("F01 (%s): đơn giữ CHECKED_IN", branch).isEqualTo("CHECKED_IN");
            assertThat(jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, fx.roomId()))
                    .as("F01 (%s): phòng giữ OCCUPIED", branch).isEqualTo("OCCUPIED");
            assertThat(chargeCallsForKey(key)).isZero();
            assertThat(refundCallsForKey(key)).isZero();
            assertThat(count("SELECT COUNT(*) FROM idempotency_records WHERE idempotency_key = ? AND response_status IS NOT NULL", key))
                    .isZero();
            DbInvariants.assertNone(jdbc, "F01 after fault " + branch);

            // Retry cùng key -> hoàn tất bình thường
            mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                            .header("Authorization", token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue()))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CHECKED_OUT"));

            assertThat(count("SELECT COUNT(*) FROM invoices WHERE reservation_id = ?", fx.reservationId())).isEqualTo(1);
            DbInvariants.assertNone(jdbc, "F01 after retry " + branch);
        }
    }

    // ------------------------------------------------------------------ F02: Step 2 fault

    @Test
    @DisplayName("F02 [TS04-BR91-01] Lỗi ở bước 2 (lưu dữ liệu bước 2 cùng key) -> không đổi gì, retry giữ t1 (BR-11, BR-91)")
    void f02_ts04Br91_01_step2FailureAndRetry() throws Exception {
        // BR_v1.2.md:164: Thời điểm check-out thực tế t được chốt ở lần gọi đầu tiên của idempotency key (t1 = 11:55),
        // nên retry ở t2 = 12:05 (qua mốc trễ 12:00) vẫn giữ t = t1 và không phát sinh phụ thu trễ.
        // Phép tính tay (BR-11, BR-50) tại t1 = 11:55:
        //   roomCharge = 600.000; late(11:55) = 0; serviceFeeBase = 600.000;
        //   serviceFee = R(5% * 600.000) = 30.000; taxable = 630.000;
        //   vat = R(10% * 630.000) = 63.000; total = 693.000; depositPaid = 180.000; amountDue = 513.000.
        Instant t1 = setClock(STAY_OUT, LocalTime.of(11, 55));
        String token = login("letan01");
        CheckoutFixture fx = createCheckoutFixture("CHARGE");
        String key = newKey();

        doThrow(new IllegalStateException("Simulated step-2 save failure"))
                .doCallRealMethod()
                .when(idempotencyStoreAdapter).saveInProgressData(anyString(), anyString());

        assertThrows(Exception.class, () -> mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                .header("Authorization", token)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue())))));

        Mockito.reset(idempotencyStoreAdapter);

        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?", String.class, fx.reservationId()))
                .isEqualTo("CHECKED_IN");
        assertThat(chargeCallsForKey(key)).isZero();
        assertThat(count("SELECT COUNT(*) FROM idempotency_records WHERE idempotency_key = ? AND response_status IS NOT NULL", key))
                .isZero();
        DbInvariants.assertNone(jdbc, "F02 after fault");

        // Đổi thời gian sang t2 = 12:05 (sau mốc trễ 12:00) rồi retry cùng key
        Instant t2 = setClock(STAY_OUT, LocalTime.of(12, 5));
        mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                        .header("Authorization", token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("paymentAmount", 513000))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CHECKED_OUT"))
                .andExpect(jsonPath("$.amountDue").value(513000));

        Instant actualOut = jdbc.queryForObject(
                "SELECT actual_check_out_time FROM reservations WHERE reservation_id = ?",
                java.sql.Timestamp.class, fx.reservationId()
        ).toInstant();
        long lateSurcharge = jdbc.queryForObject(
                "SELECT late_check_out_surcharge FROM invoices WHERE reservation_id = ?",
                Long.class, fx.reservationId()
        );
        long totalAmount = jdbc.queryForObject(
                "SELECT total_amount FROM invoices WHERE reservation_id = ?",
                Long.class, fx.reservationId()
        );
        long amountDue = jdbc.queryForObject(
                "SELECT amount_due FROM invoices WHERE reservation_id = ?",
                Long.class, fx.reservationId()
        );

        assertThat(actualOut)
                .as("F02 (BR_v1.2.md:164): t phải chốt theo lần gọi đầu t1=%s (không đổi sang t2=%s)", t1, t2)
                .isEqualTo(t1);
        assertThat(lateSurcharge).as("F02: phụ thu trễ tại t1=11:55 phải = 0").isZero();
        assertThat(totalAmount).as("F02: tổng hóa đơn tính theo t1 = 693.000").isEqualTo(693000L);
        assertThat(amountDue).as("F02: amountDue tính theo t1 = 513.000").isEqualTo(513000L);
        assertThat(chargeCallsForKey(key)).as("F02: gateway thu đúng 1 lần").isEqualTo(1);

        DbInvariants.assertNone(jdbc, "F02 after retry");
    }

    // ------------------------------------------------------------------ F03: Step 3 gateway failure

    @Test
    @DisplayName("F03 [TS04-BR84-02, TS04-BR54-02] Bước 3 gateway lỗi (thu và hoàn) -> giữ CHECKED_IN/OCCUPIED, 0 hóa đơn, FAILED")
    void f03_ts04Br84_02_gatewayFailureChargeAndRefund() throws Exception {
        setClock(STAY_OUT, LocalTime.of(11, 0));
        String token = login("letan01");

        for (String branch : List.of("CHARGE", "REFUND")) {
            CheckoutFixture fx = createCheckoutFixture(branch);
            String key = newKey();
            gatewayFailCharge = "CHARGE".equals(branch);
            gatewayFailRefund = "REFUND".equals(branch);

            MvcResult failRes = mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                            .header("Authorization", token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue()))))
                    .andReturn();

            int failStatus = failRes.getResponse().getStatus();
            System.out.println("[QA-02][F03][" + branch + "] gateway failure HTTP status=" + failStatus
                    + " code=" + extractErrorCode(failRes));
            // cho_xac_nhan: hms-domain dùng 502; kiểm tra không phải 2xx và ghi nhận mã thực tế
            assertThat(failStatus).isEqualTo(502);

            assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?", String.class, fx.reservationId()))
                    .isEqualTo("CHECKED_IN");
            assertThat(jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, fx.roomId()))
                    .isEqualTo("OCCUPIED");
            assertThat(count("SELECT COUNT(*) FROM invoices WHERE reservation_id = ?", fx.reservationId())).isZero();
            assertThat(count("SELECT COUNT(*) FROM cleaning_tasks WHERE reservation_id = ?", fx.reservationId())).isZero();
            assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE idempotency_key = ? AND status = 'FAILED'", key))
                    .isEqualTo(1);
            DbInvariants.assertNone(jdbc, "F03 after gateway fail " + branch);

            // Retry cùng key sau khi gateway hồi phục (OPEN-41: gọi lại gateway và ghi đè dòng FAILED -> SUCCEEDED)
            gatewayFailCharge = false;
            gatewayFailRefund = false;
            mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                            .header("Authorization", token)
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue()))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CHECKED_OUT"));

            assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE idempotency_key = ? AND status = 'SUCCEEDED'", key))
                    .isEqualTo(1);
            DbInvariants.assertNone(jdbc, "F03 after retry " + branch);
        }
    }

    // ------------------------------------------------------------------ F04 & F05: Step 4 faults (4 points) + Retry same key

    @Test
    @DisplayName("F04 & F05 [TS04-BR91-01, TS04-BR91-02] Tiêm lỗi bước 4 tại cả 4 điểm + retry cùng key sau đổi giờ")
    void f04_f05_ts04Br91_step4AllFourFaultPointsAndSameKeyRetry() throws Exception {
        List<String> faultPoints = List.of("INVOICE_SAVE", "RESERVATION_SAVE", "ROOM_SAVE", "CLEANING_TASK_SAVE");

        for (String faultPoint : faultPoints) {
            for (String branch : List.of("CHARGE", "ZERO", "REFUND")) {
                Instant t1 = setClock(STAY_OUT, LocalTime.of(11, 0)); // trước 12:00 -> phụ thu trễ = 0
                String token = login("letan01");
                CheckoutFixture fx = createCheckoutFixture(branch);
                String key = newKey();

                // Tiêm lỗi tại đúng điểm đang test
                switch (faultPoint) {
                    case "INVOICE_SAVE" -> doAnswer(inv -> {
                        jdbc.execute("SELECT 1 / 0");
                        return inv.callRealMethod();
                    }).doCallRealMethod().when(invoiceAdapter).save(any());
                    case "RESERVATION_SAVE" -> doAnswer(inv -> {
                        jdbc.execute("SELECT 1 / 0");
                        return inv.callRealMethod();
                    }).doCallRealMethod().when(reservationAdapter).saveWithVersion(any());
                    case "ROOM_SAVE" -> doAnswer(inv -> {
                        jdbc.execute("SELECT 1 / 0");
                        return inv.callRealMethod();
                    }).doCallRealMethod().when(roomAdapter).saveWithVersion(any());
                    case "CLEANING_TASK_SAVE" -> doAnswer(inv -> {
                        jdbc.execute("SELECT 1 / 0");
                        return inv.callRealMethod();
                    }).doCallRealMethod().when(cleaningTaskAdapter).saveWithVersion(any());
                    default -> throw new IllegalArgumentException(faultPoint);
                }

                assertThrows(Exception.class, () -> mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                        .header("Authorization", token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue())))));

                Mockito.reset(invoiceAdapter, reservationAdapter, roomAdapter, cleaningTaskAdapter);

                // Kiểm F04: bước 4 rollback toàn bộ
                assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?", String.class, fx.reservationId()))
                        .as("F04 [%s/%s]: đơn giữ CHECKED_IN", faultPoint, branch).isEqualTo("CHECKED_IN");
                assertThat(jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, fx.roomId()))
                        .as("F04 [%s/%s]: phòng giữ OCCUPIED", faultPoint, branch).isEqualTo("OCCUPIED");
                assertThat(count("SELECT COUNT(*) FROM invoices WHERE reservation_id = ?", fx.reservationId()))
                        .as("F04 [%s/%s]: 0 hóa đơn", faultPoint, branch).isZero();
                assertThat(count("SELECT COUNT(*) FROM cleaning_tasks WHERE reservation_id = ?", fx.reservationId()))
                        .as("F04 [%s/%s]: 0 nhiệm vụ dọn", faultPoint, branch).isZero();

                if ("ZERO".equals(branch)) {
                    assertThat(chargeCallsForKey(key)).isZero();
                    assertThat(refundCallsForKey(key)).isZero();
                    DbInvariants.assertNone(jdbc, "F04 ZERO " + faultPoint);
                } else {
                    String expectedType = "CHARGE".equals(branch) ? "CHECKOUT_CHARGE" : "CHECKOUT_REFUND";
                    assertThat(count(
                            "SELECT COUNT(*) FROM payment_transactions WHERE idempotency_key = ? AND type = ? AND status = 'SUCCEEDED'",
                            key, expectedType))
                            .as("F04 [%s/%s]: giao dịch SUCCEEDED vẫn còn nguyên", faultPoint, branch)
                            .isEqualTo(1);
                    List<DbInvariants.Violation> violations = DbInvariants.findViolations(jdbc);
                    assertThat(violations)
                            .as("F04 [%s/%s]: I8 phải báo đúng 1 dòng", faultPoint, branch)
                            .hasSize(1)
                            .allMatch(v -> "I8".equals(v.invariantId()));
                }

                // Kiểm F05: đổi ClockProvider sang 19:00 (trễ 100% nếu tính lại) rồi retry cùng key
                setClock(STAY_OUT, LocalTime.of(19, 0));
                String retryToken = login("letan01");
                MvcResult retryRes = mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                                .header("Authorization", retryToken)
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue()))))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("CHECKED_OUT"))
                        .andExpect(jsonPath("$.amountDue").value(fx.expectedAmountDue()))
                        .andReturn();

                // Gateway không bị gọi lần hai
                if ("CHARGE".equals(branch)) {
                    assertThat(chargeCallsForKey(key)).as("F05 [%s/CHARGE]: không gọi gateway lần 2", faultPoint).isEqualTo(1);
                } else if ("REFUND".equals(branch)) {
                    assertThat(refundCallsForKey(key)).as("F05 [%s/REFUND]: không gọi gateway lần 2", faultPoint).isEqualTo(1);
                } else {
                    assertThat(chargeCallsForKey(key)).isZero();
                    assertThat(refundCallsForKey(key)).isZero();
                }

                // t và phụ thu trễ giữ nguyên lần đầu (t1 = 11:00, late = 0)
                Instant actualOut = jdbc.queryForObject(
                        "SELECT actual_check_out_time FROM reservations WHERE reservation_id = ?",
                        java.sql.Timestamp.class, fx.reservationId()
                ).toInstant();
                long lateSurcharge = jdbc.queryForObject(
                        "SELECT late_check_out_surcharge FROM invoices WHERE reservation_id = ?",
                        Long.class, fx.reservationId()
                );
                assertThat(actualOut).as("F05 [%s/%s]: t giữ nguyên lần đầu", faultPoint, branch).isEqualTo(t1);
                assertThat(lateSurcharge).as("F05 [%s/%s]: phụ thu trễ giữ nguyên = 0", faultPoint, branch).isZero();
                assertThat(count("SELECT COUNT(*) FROM invoices WHERE reservation_id = ?", fx.reservationId())).isEqualTo(1);
                assertThat(count("SELECT COUNT(*) FROM cleaning_tasks WHERE reservation_id = ?", fx.reservationId())).isEqualTo(1);

                DbInvariants.assertNone(jdbc, "F05 after retry " + faultPoint + "/" + branch);
            }
        }
    }

    // ------------------------------------------------------------------ F06: Step 4 fault -> Retry with different key

    @Test
    @DisplayName("F06 [TS04-BR91-02] Sau lỗi bước 4, retry với key khác -> 409 (OPEN-44), không có giao dịch mới")
    void f06_ts04Br91_02_retryWithDifferentKeyReturns409() throws Exception {
        setClock(STAY_OUT, LocalTime.of(11, 0));
        String token = login("letan01");
        CheckoutFixture fx = createCheckoutFixture("CHARGE");
        String firstKey = newKey();
        String otherKey = newKey();

        doAnswer(inv -> {
            jdbc.execute("SELECT 1 / 0");
            return inv.callRealMethod();
        }).doCallRealMethod().when(invoiceAdapter).save(any());

        assertThrows(Exception.class, () -> mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                .header("Authorization", token)
                .header("Idempotency-Key", firstKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue())))));

        Mockito.reset(invoiceAdapter);

        // Retry với key khác -> 409
        mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                        .header("Authorization", token)
                        .header("Idempotency-Key", otherKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue()))))
                .andExpect(status().isConflict());

        assertThat(chargeCallsForKey(otherKey)).isZero();
        assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE reservation_id = ? AND type = 'CHECKOUT_CHARGE'", fx.reservationId()))
                .isEqualTo(1);

        // Hoàn tất lại bằng key gốc để DB sạch I8
        mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                        .header("Authorization", token)
                        .header("Idempotency-Key", firstKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue()))))
                .andExpect(status().isOk());
        DbInvariants.assertNone(jdbc, "F06 cleanup");
    }

    // ------------------------------------------------------------------ F07: Create reservation gateway fail + retry

    @Test
    @DisplayName("F07 [TS02-BR26-01] Tạo đơn: gateway thu cọc lỗi -> 0 đơn; retry cùng key khi gateway hồi phục -> 1 đơn")
    void f07_ts02Br26_01_createReservationGatewayFailureAndRetry() throws Exception {
        setClock(BOOK_DAY, LocalTime.of(9, 0));
        String token = login("letan01");
        UUID rt = createRoomTypeSql("F07", 600000, 2);
        createRoomSql(rt, "AVAILABLE");
        String key = newKey();
        String body = json.writeValueAsString(nightlyBody(rt, STAY_IN, STAY_OUT));

        gatewayFailCharge = true;
        MvcResult failRes = mvc.perform(post("/reservations")
                        .header("Authorization", token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        System.out.println("[QA-02][F07] create gateway fail status=" + failRes.getResponse().getStatus()
                + " code=" + extractErrorCode(failRes));
        assertThat(failRes.getResponse().getStatus()).isEqualTo(502);
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE room_type_id = ?", rt)).isZero();
        DbInvariants.assertNone(jdbc, "F07 after fail");

        gatewayFailCharge = false;
        mvc.perform(post("/reservations")
                        .header("Authorization", token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE room_type_id = ? AND status = 'CONFIRMED'", rt)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE idempotency_key = ? AND status = 'SUCCEEDED'", key)).isEqualTo(1);
        DbInvariants.assertNone(jdbc, "F07 after retry");
    }

    // ------------------------------------------------------------------ F08: Create reservation step 4 fail + retry

    @Test
    @DisplayName("F08 [QA02-F08] Tạo đơn: gateway thành công, lưu đơn lỗi -> giao dịch SUCCEEDED chưa gắn đơn; retry không thu lần 2")
    void f08_qa02F08_createReservationSaveFailAfterGatewaySuccess() throws Exception {
        setClock(BOOK_DAY, LocalTime.of(9, 0));
        String token = login("letan01");
        UUID rt = createRoomTypeSql("F08", 600000, 2);
        createRoomSql(rt, "AVAILABLE");
        String key = newKey();
        String body = json.writeValueAsString(nightlyBody(rt, STAY_IN, STAY_OUT));

        doAnswer(inv -> {
            jdbc.execute("SELECT 1 / 0");
            return inv.callRealMethod();
        }).doCallRealMethod().when(reservationAdapter).saveWithVersion(any());

        assertThrows(Exception.class, () -> mvc.perform(post("/reservations")
                .header("Authorization", token)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)));

        Mockito.reset(reservationAdapter);

        assertThat(count("SELECT COUNT(*) FROM reservations WHERE room_type_id = ?", rt)).isZero();
        assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE idempotency_key = ? AND type = 'DEPOSIT_CHARGE' AND status = 'SUCCEEDED' AND reservation_id IS NULL", key))
                .isEqualTo(1);
        assertThat(chargeCallsForKey(key)).isEqualTo(1);

        // Retry cùng key -> tạo đơn thành công, không gọi gateway lần 2
        mvc.perform(post("/reservations")
                        .header("Authorization", token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        assertThat(chargeCallsForKey(key)).as("F08: không thu cọc lần 2").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE room_type_id = ? AND status = 'CONFIRMED'", rt)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE idempotency_key = ? AND reservation_id IS NOT NULL", key))
                .isEqualTo(1);
        DbInvariants.assertNone(jdbc, "F08 after retry");
    }

    // ------------------------------------------------------------------ F09: Reschedule extra deposit gateway fail

    @Test
    @DisplayName("F09 [TS02-BR25-03] Đổi lịch cần thu thêm cọc, gateway lỗi -> lịch, giá, cọc, phòng gán giữ nguyên")
    void f09_ts02Br25_03_rescheduleExtraDepositGatewayFail() throws Exception {
        setClock(BOOK_DAY, LocalTime.of(9, 0));
        String token = login("letan01");
        UUID rt = createRoomTypeSql("F09", 600000, 2);
        UUID room = createRoomSql(rt, "AVAILABLE");

        MvcResult created = mvc.perform(post("/reservations")
                        .header("Authorization", token)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(nightlyBody(rt, STAY_IN, STAY_OUT))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID resId = UUID.fromString(json.readTree(created.getResponse().getContentAsByteArray()).get("id").asText());

        // Gán trước phòng
        mvc.perform(post("/reservations/{id}/pre-assign", resId)
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomId", room.toString()))))
                .andExpect(status().isOk());

        // Đổi sang 3 đêm (thu thêm cọc) khi gateway lỗi
        gatewayFailCharge = true;
        MvcResult failRes = mvc.perform(put("/reservations/{id}/reschedule", resId)
                        .header("Authorization", token)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "checkInDate", STAY_IN.plusDays(2).toString(),
                                "checkOutDate", STAY_IN.plusDays(5).toString()
                        ))))
                .andReturn();
        System.out.println("[QA-02][F09] reschedule gateway fail status=" + failRes.getResponse().getStatus()
                + " code=" + extractErrorCode(failRes));
        assertThat(failRes.getResponse().getStatus()).isEqualTo(502);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT check_in_date, check_out_date, deposit_required, deposit_paid, assigned_room_id FROM reservations WHERE reservation_id = ?",
                resId);
        assertThat(row.get("check_in_date").toString()).isEqualTo(STAY_IN.toString());
        assertThat(row.get("check_out_date").toString()).isEqualTo(STAY_OUT.toString());
        assertThat(((Number) row.get("deposit_required")).longValue()).isEqualTo(180000L);
        assertThat(((Number) row.get("deposit_paid")).longValue()).isEqualTo(180000L);
        assertThat(row.get("assigned_room_id")).isEqualTo(room);
        DbInvariants.assertNone(jdbc, "F09");
    }

    // ------------------------------------------------------------------ F10: Cancel with refund step 4 fail + retry

    @Test
    @DisplayName("F10 [QA02-F10] Hủy có hoàn: gateway hoàn thành công, lưu trạng thái lỗi -> retry không hoàn lần 2, I5 đạt")
    void f10_qa02F10_cancelRefundStep4FailAndRetry() throws Exception {
        setClock(BOOK_DAY, LocalTime.of(9, 0));
        String token = login("letan01");
        UUID rt = createRoomTypeSql("F10", 600000, 2);
        createRoomSql(rt, "AVAILABLE");

        MvcResult created = mvc.perform(post("/reservations")
                        .header("Authorization", token)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(nightlyBody(rt, STAY_IN, STAY_OUT))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID resId = UUID.fromString(json.readTree(created.getResponse().getContentAsByteArray()).get("id").asText());

        String cancelKey = newKey();
        doAnswer(inv -> {
            jdbc.execute("SELECT 1 / 0");
            return inv.callRealMethod();
        }).doCallRealMethod().when(reservationAdapter).saveWithVersion(any());

        assertThrows(Exception.class, () -> mvc.perform(post("/reservations/{id}/cancel", resId)
                .header("Authorization", token)
                .header("Idempotency-Key", cancelKey)));

        Mockito.reset(reservationAdapter);

        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?", String.class, resId))
                .isEqualTo("CONFIRMED");
        assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE idempotency_key = ? AND type = 'DEPOSIT_REFUND' AND status = 'SUCCEEDED'", cancelKey))
                .isEqualTo(1);
        assertThat(refundCallsForKey(cancelKey)).isEqualTo(1);

        // Retry cùng key -> CANCELLED, không hoàn lần 2, I5 đạt
        mvc.perform(post("/reservations/{id}/cancel", resId)
                        .header("Authorization", token)
                        .header("Idempotency-Key", cancelKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(refundCallsForKey(cancelKey)).as("F10: không hoàn lần 2").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT deposit_paid FROM reservations WHERE reservation_id = ?", Long.class, resId))
                .isZero();
        DbInvariants.assertNone(jdbc, "F10 after retry");
    }

    // ------------------------------------------------------------------ F11: BR-90 across all 5 mutating endpoints

    @Test
    @DisplayName("F11 [TS04-BR90-01] Idempotency 5 thao tác: thiếu key 400; cùng key cùng body replay; cùng key khác body 422")
    void f11_ts04Br90_01_idempotencyMatrixFiveOperations() throws Exception {
        setClock(BOOK_DAY, LocalTime.of(9, 0));
        String token = login("letan01");
        UUID rt = createRoomTypeSql("F11", 600000, 2);
        UUID room1 = createRoomSql(rt, "AVAILABLE");
        UUID room2 = createRoomSql(rt, "AVAILABLE");

        // 1. Create reservation
        String createBody = json.writeValueAsString(nightlyBody(rt, STAY_IN, STAY_OUT));
        String createBodyDiff = json.writeValueAsString(nightlyBody(rt, STAY_IN, STAY_OUT.plusDays(1)));
        String createKey = newKey();
        mvc.perform(post("/reservations").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        MvcResult c1 = mvc.perform(post("/reservations").header("Authorization", token).header("Idempotency-Key", createKey)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated()).andReturn();
        MvcResult c2 = mvc.perform(post("/reservations").header("Authorization", token).header("Idempotency-Key", createKey)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated()).andReturn();
        assertThat(json.readTree(c2.getResponse().getContentAsByteArray()))
                .isEqualTo(json.readTree(c1.getResponse().getContentAsByteArray()));
        assertThat(chargeCallsForKey(createKey)).isEqualTo(1);
        mvc.perform(post("/reservations").header("Authorization", token).header("Idempotency-Key", createKey)
                        .contentType(MediaType.APPLICATION_JSON).content(createBodyDiff))
                .andExpect(status().isUnprocessableEntity());
        UUID res1 = UUID.fromString(json.readTree(c1.getResponse().getContentAsByteArray()).get("id").asText());

        // 2. Reschedule
        String reschedBody = json.writeValueAsString(Map.of("checkInDate", STAY_IN.plusDays(1).toString(), "checkOutDate", STAY_IN.plusDays(3).toString()));
        String reschedBodyDiff = json.writeValueAsString(Map.of("checkInDate", STAY_IN.plusDays(2).toString(), "checkOutDate", STAY_IN.plusDays(4).toString()));
        String reschedKey = newKey();
        mvc.perform(put("/reservations/{id}/reschedule", res1).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(reschedBody))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        MvcResult rs1 = mvc.perform(put("/reservations/{id}/reschedule", res1).header("Authorization", token).header("Idempotency-Key", reschedKey)
                        .contentType(MediaType.APPLICATION_JSON).content(reschedBody))
                .andExpect(status().isOk()).andReturn();
        MvcResult rs2 = mvc.perform(put("/reservations/{id}/reschedule", res1).header("Authorization", token).header("Idempotency-Key", reschedKey)
                        .contentType(MediaType.APPLICATION_JSON).content(reschedBody))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(rs2.getResponse().getContentAsByteArray()))
                .isEqualTo(json.readTree(rs1.getResponse().getContentAsByteArray()));
        assertThat(chargeCallsForKey(reschedKey)).isEqualTo(1);
        mvc.perform(put("/reservations/{id}/reschedule", res1).header("Authorization", token).header("Idempotency-Key", reschedKey)
                        .contentType(MediaType.APPLICATION_JSON).content(reschedBodyDiff))
                .andExpect(status().isUnprocessableEntity());

        // 3. Cancel (tạo đơn thứ 2 để hủy)
        MvcResult cForCancel = mvc.perform(post("/reservations").header("Authorization", token).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(nightlyBody(rt, STAY_IN, STAY_OUT))))
                .andExpect(status().isCreated()).andReturn();
        UUID resToCancel = UUID.fromString(json.readTree(cForCancel.getResponse().getContentAsByteArray()).get("id").asText());
        String cancelKey = newKey();
        mvc.perform(post("/reservations/{id}/cancel", resToCancel).header("Authorization", token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        MvcResult can1 = mvc.perform(post("/reservations/{id}/cancel", resToCancel).header("Authorization", token).header("Idempotency-Key", cancelKey))
                .andExpect(status().isOk()).andReturn();
        MvcResult can2 = mvc.perform(post("/reservations/{id}/cancel", resToCancel).header("Authorization", token).header("Idempotency-Key", cancelKey))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(can2.getResponse().getContentAsByteArray()))
                .isEqualTo(json.readTree(can1.getResponse().getContentAsByteArray()));
        assertThat(refundCallsForKey(cancelKey)).isEqualTo(1);
        // Cùng key nhưng khác đơn (khác payload hash) -> 422
        mvc.perform(post("/reservations/{id}/cancel", res1).header("Authorization", token).header("Idempotency-Key", cancelKey))
                .andExpect(status().isUnprocessableEntity());

        // 4. Check-in (trên res1 đã đổi lịch sang STAY_IN+1 .. STAY_IN+3)
        setClock(STAY_IN.plusDays(1), LocalTime.of(14, 0));
        String ciToken = login("letan01");
        String ciBody = json.writeValueAsString(Map.of("roomId", room1.toString()));
        String ciBodyDiff = json.writeValueAsString(Map.of("roomId", room2.toString()));
        String ciKey = newKey();
        mvc.perform(post("/reservations/{id}/check-in", res1).header("Authorization", ciToken)
                        .contentType(MediaType.APPLICATION_JSON).content(ciBody))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        MvcResult in1 = mvc.perform(post("/reservations/{id}/check-in", res1).header("Authorization", ciToken).header("Idempotency-Key", ciKey)
                        .contentType(MediaType.APPLICATION_JSON).content(ciBody))
                .andExpect(status().isOk()).andReturn();
        MvcResult in2 = mvc.perform(post("/reservations/{id}/check-in", res1).header("Authorization", ciToken).header("Idempotency-Key", ciKey)
                        .contentType(MediaType.APPLICATION_JSON).content(ciBody))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(in2.getResponse().getContentAsByteArray()))
                .isEqualTo(json.readTree(in1.getResponse().getContentAsByteArray()));
        mvc.perform(post("/reservations/{id}/check-in", res1).header("Authorization", ciToken).header("Idempotency-Key", ciKey)
                        .contentType(MediaType.APPLICATION_JSON).content(ciBodyDiff))
                .andExpect(status().isUnprocessableEntity());

        // 5. Check-out (res1: 2 đêm * 600.000 = 1.200.000 -> fee 60.000 -> taxable 1.260.000 -> vat 126.000 -> total 1.386.000; cọc 360.000 -> amountDue = 1.026.000)
        setClock(STAY_IN.plusDays(3), LocalTime.of(11, 0));
        String coToken = login("letan01");
        String coBody = json.writeValueAsString(Map.of("paymentAmount", 1026000));
        String coBodyDiff = json.writeValueAsString(Map.of("paymentAmount", 1026001));
        String coKey = newKey();
        mvc.perform(post("/reservations/{id}/check-out", res1).header("Authorization", coToken)
                        .contentType(MediaType.APPLICATION_JSON).content(coBody))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        MvcResult out1 = mvc.perform(post("/reservations/{id}/check-out", res1).header("Authorization", coToken).header("Idempotency-Key", coKey)
                        .contentType(MediaType.APPLICATION_JSON).content(coBody))
                .andExpect(status().isOk()).andReturn();
        MvcResult out2 = mvc.perform(post("/reservations/{id}/check-out", res1).header("Authorization", coToken).header("Idempotency-Key", coKey)
                        .contentType(MediaType.APPLICATION_JSON).content(coBody))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(out2.getResponse().getContentAsByteArray()))
                .isEqualTo(json.readTree(out1.getResponse().getContentAsByteArray()));
        assertThat(chargeCallsForKey(coKey)).isEqualTo(1);
        mvc.perform(post("/reservations/{id}/check-out", res1).header("Authorization", coToken).header("Idempotency-Key", coKey)
                        .contentType(MediaType.APPLICATION_JSON).content(coBodyDiff))
                .andExpect(status().isUnprocessableEntity());

        DbInvariants.assertNone(jdbc, "F11");
    }

    // ------------------------------------------------------------------ F12: BR-90 24h TTL boundary

    @Test
    @DisplayName("F12 [TS04-BR90-02] Gọi lại cùng key lúc T+23:59:59 (replay) và T+24:00:00 (409, không có giao dịch mới)")
    void f12_ts04Br90_02_idempotencyTtl24HourBoundary() throws Exception {
        Instant t0 = setClock(STAY_OUT, LocalTime.of(11, 0, 0));
        String token0 = login("letan01");
        CheckoutFixture fx = createCheckoutFixture("CHARGE");
        String key = newKey();
        String body = json.writeValueAsString(Map.of("paymentAmount", fx.expectedAmountDue()));

        MvcResult first = mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                        .header("Authorization", token0)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode firstJson = json.readTree(first.getResponse().getContentAsByteArray());
        assertThat(chargeCallsForKey(key)).isEqualTo(1);

        // T + 23:59:59 -> vẫn trong TTL 24h -> replay kết quả lần đầu
        setClock(t0.plus(Duration.ofHours(24).minusSeconds(1)));
        String tokenNear = login("letan01");
        MvcResult near = mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                        .header("Authorization", tokenNear)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(json.readTree(near.getResponse().getContentAsByteArray())).isEqualTo(firstJson);
        assertThat(chargeCallsForKey(key)).isEqualTo(1);

        // T + 24:00:00 -> hết hạn (mốc kết thúc mở OPEN-30) -> 409 theo BR-66, không có giao dịch mới
        setClock(t0.plus(Duration.ofHours(24)));
        String tokenExpired = login("letan01");
        mvc.perform(post("/reservations/{id}/check-out", fx.reservationId())
                        .header("Authorization", tokenExpired)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict());

        assertThat(chargeCallsForKey(key)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE reservation_id = ? AND type = 'CHECKOUT_CHARGE'", fx.reservationId()))
                .isEqualTo(1);
        DbInvariants.assertNone(jdbc, "F12");
    }

    private Map<String, Object> nightlyBody(UUID roomTypeId, LocalDate in, LocalDate out) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roomTypeId", roomTypeId.toString());
        m.put("bookingType", "NIGHTLY");
        m.put("guestName", "Fault Injection Guest");
        m.put("guestPhone", "0901234567");
        m.put("adultCount", 1);
        m.put("checkInDate", in.toString());
        m.put("checkOutDate", out.toString());
        return m;
    }
}
