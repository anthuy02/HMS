package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.common.ClockProvider;
import com.team12.hms.application.service.NoShowScanner;
import com.team12.hms.infrastructure.domainport.JpaReservationRepositoryAdapter;
import com.team12.hms.infrastructure.payment.MockPaymentGatewayAdapter;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-06: Kiểm thử tích hợp đầy đủ trên PostgreSQL 17 thật (Testcontainers) cho vòng đời đơn đặt phòng:
 * hủy đơn (BR-21..24, BR-26, BR-90, OPEN-32), đổi lịch (BR-25, BR-55, BR-63, BR-90),
 * sửa thông tin khách (BR-27, BR-09), gán/bỏ gán phòng trước (BR-08, BR-65) và quét no-show (BR-24).
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_lifecycle_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReservationLifecycleApiIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDate BOOK_DAY = LocalDate.of(2026, 6, 1);
    private static final LocalDate D = LocalDate.of(2026, 6, 10);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired NoShowScanner noShowScanner;
    @Autowired MockPaymentGatewayAdapter paymentGateway;
    @Autowired RoomRepository roomRepository;
    @SpyBean JpaReservationRepositoryAdapter reservationAdapter;
    @MockBean ClockProvider clock;

    private String receptionist;
    private String manager;
    private String admin;
    private String housekeeper;

    private UUID standardId;
    private UUID deluxeId;
    private UUID suiteId;
    private UUID qaDId;

    @BeforeAll
    void loadMoneyReferenceData() throws Exception {
        Path fixture = Path.of("e2e-tests/qa/fixtures/money_reference_data.sql");
        if (!Files.exists(fixture)) {
            fixture = Path.of("../e2e-tests/qa/fixtures/money_reference_data.sql");
        }
        String sql = Files.readString(fixture);
        String cleaned = sql.replaceAll("(?m)^--.*$", "");
        for (String stmt : cleaned.split(";")) {
            String trimmed = stmt.strip();
            if (!trimmed.isEmpty()) {
                jdbc.execute(trimmed);
            }
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        Mockito.reset(reservationAdapter);
        paymentGateway.reset();
        when(clock.getBusinessZone()).thenReturn(ZONE);
        at(BOOK_DAY, LocalTime.of(9, 0));
        receptionist = login("letan01");
        manager = login("quanly01");
        admin = login("admin01");
        housekeeper = login("donphong01");

        standardId = roomTypeId("STANDARD");
        deluxeId = roomTypeId("DELUXE");
        suiteId = roomTypeId("SUITE");
        qaDId = roomTypeId("QA_D");
    }

    @AfterEach
    void cleanUp() {
        Mockito.reset(reservationAdapter);
        paymentGateway.reset();
        jdbc.execute("truncate table cleaning_tasks, service_charge_lines, payment_transactions, "
                + "invoices, reservation_holiday_nights, reservations, idempotency_records cascade");
        jdbc.update("update rooms set status = 'AVAILABLE', maintenance_reason = null");
        jdbc.update("update room_types set base_nightly_rate = 1000000 where room_type_name = 'DELUXE'");
        jdbc.update("update system_config set deposit_rate_percent = 30.00, service_fee_rate_percent = 5.00, vat_rate_percent = 10.00 where id = 1");
    }

    // ------------------------------------------------------------------ TS02-BR21-01

    @Test
    void ts02Br21_01_cancelRefundBoundariesAndDepositForfeited() throws Exception {
        // QA_D = 1.234.570 -> cọc 30% = 370.371
        record Case(LocalDate date, LocalTime time, long refund, long depositAfter, boolean forfeited, int refundTxCount) {}
        List<Case> cases = List.of(
                new Case(D.minusDays(1), LocalTime.of(14, 0, 0), 370371L, 0L, false, 1),       // H = 24:00:00 -> 100%
                new Case(D.minusDays(1), LocalTime.of(14, 0, 1), 185186L, 185185L, true, 1),   // H = 23:59:59 -> 50% HALF_UP
                new Case(D, LocalTime.of(2, 0, 0), 185186L, 185185L, true, 1),                 // H = 12:00:00 -> 50% HALF_UP
                new Case(D, LocalTime.of(2, 0, 1), 0L, 370371L, true, 0)                       // H = 11:59:59 -> 0%
        );

        for (Case c : cases) {
            at(BOOK_DAY, LocalTime.of(9, 0));
            UUID resId = createNightly(qaDId, D, D.plusDays(1), null);
            assertThat(depositPaid(resId)).isEqualByComparingTo("370371");

            Instant cancelInstant = at(c.date(), c.time());
            mvc.perform(cancel(resId, key()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.reservationId").value(resId.toString()))
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.refundAmount").value(c.refund()))
                    .andExpect(jsonPath("$.depositPaid").value(c.depositAfter()))
                    .andExpect(jsonPath("$.depositForfeited").value(c.forfeited()))
                    .andExpect(jsonPath("$.cancelledAt").value(cancelInstant.toString()));

            assertThat(depositPaid(resId)).isEqualByComparingTo(BigDecimal.valueOf(c.depositAfter()));
            assertThat(depositForfeited(resId)).isEqualTo(c.forfeited());
            assertThat(countTx(resId, "DEPOSIT_REFUND", "SUCCEEDED")).isEqualTo(c.refundTxCount());
        }
    }

    // ------------------------------------------------------------------ TS02-BR22-01

    @Test
    void ts02Br22_01_cancelAfterStandardCheckInBeforeNoShow() throws Exception {
        List<Instant> moments = List.of(
                D.atTime(14, 0, 0).atZone(ZONE).toInstant(),
                D.atTime(14, 0, 1).atZone(ZONE).toInstant(),
                D.plusDays(1).atTime(11, 59, 59).atZone(ZONE).toInstant()
        );
        for (Instant moment : moments) {
            at(BOOK_DAY, LocalTime.of(9, 0));
            UUID resId = createNightly(standardId, D, D.plusDays(1), null);
            when(clock.now()).thenReturn(moment);

            mvc.perform(cancel(resId, key()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.refundAmount").value(0))
                    .andExpect(jsonPath("$.depositForfeited").value(true));
        }
    }

    // ------------------------------------------------------------------ TS02-BR23-01

    @Test
    void ts02Br23_01_cancelNonConfirmedStatusesRejectedWith409() throws Exception {
        // 1. CHECKED_IN
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID checkedInId = createNightly(standardId, D, D.plusDays(1), null);
        at(D, LocalTime.of(14, 0));
        mvc.perform(checkIn(checkedInId, roomId("101"), key())).andExpect(status().isOk());

        // 2. CHECKED_OUT
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID checkedOutId = createNightly(standardId, D, D.plusDays(1), null);
        at(D, LocalTime.of(14, 0));
        mvc.perform(checkIn(checkedOutId, roomId("102"), key())).andExpect(status().isOk());
        at(D.plusDays(1), LocalTime.of(10, 0));
        // STANDARD 1 đêm: 600.000 + 5% phí (30.000) + 10% VAT (63.000) - cọc 180.000 = 513.000
        mvc.perform(post("/reservations/{id}/check-out", checkedOutId)
                        .header("Authorization", receptionist)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("paymentAmount", 513000))))
                .andExpect(status().isOk());

        // 3. CANCELLED
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID cancelledId = createNightly(deluxeId, D, D.plusDays(1), null);
        mvc.perform(cancel(cancelledId, key())).andExpect(status().isOk());

        // 4. NO_SHOW
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID noShowId = createNightly(deluxeId, D, D.plusDays(1), null);
        at(D.plusDays(1), LocalTime.of(12, 0, 0));
        assertThat(noShowScanner.scanOnce()).isEqualTo(1);

        at(D, LocalTime.of(10, 0));
        for (UUID id : List.of(checkedInId, checkedOutId, cancelledId, noShowId)) {
            String statusBefore = reservationStatus(id);
            BigDecimal paidBefore = depositPaid(id);
            int txBefore = countAllTx(id);

            mvc.perform(cancel(id, key()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"));

            assertThat(reservationStatus(id)).isEqualTo(statusBefore);
            assertThat(depositPaid(id)).isEqualByComparingTo(paidBefore);
            assertThat(countAllTx(id)).isEqualTo(txBefore);
        }
    }

    // ------------------------------------------------------------------ TS03-BR24-01

    @Test
    void ts03Br24_01_cancelAtExactNoShowDeadlineRejectedWith409() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID res1 = createNightly(standardId, D, D.plusDays(1), null);
        UUID res2 = createNightly(standardId, D, D.plusDays(1), null);

        at(D.plusDays(1), LocalTime.of(11, 59, 59));
        mvc.perform(cancel(res1, key())).andExpect(status().isOk());

        at(D.plusDays(1), LocalTime.of(12, 0, 0));
        mvc.perform(cancel(res2, key()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"));
        assertThat(reservationStatus(res2)).isEqualTo("CONFIRMED");
    }

    // ------------------------------------------------------------------ TS02-BR24-03

    @Test
    void ts02Br24_03_noShowScannerNightlyBoundaryAndRoomRelease() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(standardId, D, D.plusDays(1), null);
        UUID room = roomId("101");
        BigDecimal paidBefore = depositPaid(resId);
        mvc.perform(preAssign(resId, room)).andExpect(status().isOk());

        at(D.plusDays(1), LocalTime.of(11, 59, 59));
        assertThat(noShowScanner.scanOnce()).isZero();
        assertThat(reservationStatus(resId)).isEqualTo("CONFIRMED");
        assertThat(roomStatus(room)).isEqualTo("RESERVED");

        Instant deadline = at(D.plusDays(1), LocalTime.of(12, 0, 0));
        assertThat(noShowScanner.scanOnce()).isEqualTo(1);
        assertThat(reservationStatus(resId)).isEqualTo("NO_SHOW");
        assertThat(jdbc.queryForObject("select no_show_at from reservations where reservation_id = ?",
                Timestamp.class, resId).toInstant()).isEqualTo(deadline);
        assertThat(depositForfeited(resId)).isTrue();
        assertThat(depositPaid(resId)).isEqualByComparingTo(paidBefore);
        assertThat(roomStatus(room)).isEqualTo("AVAILABLE");
        assertThat(assignedRoom(resId)).isNull();

        assertThat(noShowScanner.scanOnce()).isZero();
    }

    // ------------------------------------------------------------------ TS02-BR24-04

    @Test
    void ts02Br24_04_noShowScannerHourlyBoundary() throws Exception {
        at(D, LocalTime.of(9, 0));
        UUID resId = createHourly(standardId, D, "10:00", 2);

        at(D, LocalTime.of(10, 59, 59));
        assertThat(noShowScanner.scanOnce()).isZero();
        assertThat(reservationStatus(resId)).isEqualTo("CONFIRMED");

        at(D, LocalTime.of(11, 0, 0));
        assertThat(noShowScanner.scanOnce()).isEqualTo(1);
        assertThat(reservationStatus(resId)).isEqualTo("NO_SHOW");
    }

    // ------------------------------------------------------------------ TS02-BR90-01

    @Test
    void ts02Br90_01_idempotencyForCancelAndReschedule() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resCancel = createNightly(standardId, D, D.plusDays(1), null);
        UUID resResched = createNightly(standardId, D, D.plusDays(2), null);

        // Thiếu Idempotency-Key -> 400; không phải UUID -> 400
        mvc.perform(post("/reservations/{id}/cancel", resCancel).header("Authorization", receptionist))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        mvc.perform(cancel(resCancel, "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));

        // Hủy 2 lần cùng key -> trả đúng body lần 1, chỉ 1 giao dịch DEPOSIT_REFUND
        String cancelKey = key();
        String cancelFirst = mvc.perform(cancel(resCancel, cancelKey)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String cancelSecond = mvc.perform(cancel(resCancel, cancelKey)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(cancelSecond)).isEqualTo(json.readTree(cancelFirst));
        assertThat(countTx(resCancel, "DEPOSIT_REFUND", "SUCCEEDED")).isEqualTo(1);

        // Đổi lịch 2 lần cùng key cùng body -> trả đúng body lần 1, không thêm giao dịch
        String reschedKey = key();
        String body1 = json.writeValueAsString(Map.of(
                "checkInDate", D.plusDays(2).toString(),
                "checkOutDate", D.plusDays(5).toString()));
        String reschedFirst = mvc.perform(reschedule(resResched, reschedKey, body1)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int txAfterFirst = countAllTx(resResched);
        String reschedSecond = mvc.perform(reschedule(resResched, reschedKey, body1)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(reschedSecond)).isEqualTo(json.readTree(reschedFirst));
        assertThat(countAllTx(resResched)).isEqualTo(txAfterFirst);

        // Đổi lịch cùng key khác body -> 422
        String body2 = json.writeValueAsString(Map.of(
                "checkInDate", D.plusDays(3).toString(),
                "checkOutDate", D.plusDays(6).toString()));
        mvc.perform(reschedule(resResched, reschedKey, body2))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    }

    // ------------------------------------------------------------------ TS02-BR25-01

    @Test
    void ts02Br25_01_rescheduleBoundaryAt24Hours() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resOk = createNightly(standardId, D, D.plusDays(1), null);
        UUID resLate = createNightly(standardId, D, D.plusDays(1), null);
        BigDecimal latePaidBefore = depositPaid(resLate);

        at(D.minusDays(1), LocalTime.of(14, 0, 0)); // H = 24:00:00
        mvc.perform(reschedule(resOk, key(), rescheduleBody(D.plusDays(3), D.plusDays(5), false, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkInDate").value(D.plusDays(3).toString()))
                .andExpect(jsonPath("$.checkOutDate").value(D.plusDays(5).toString()));

        at(D.minusDays(1), LocalTime.of(14, 0, 1)); // H = 23:59:59
        mvc.perform(reschedule(resLate, key(), rescheduleBody(D.plusDays(3), D.plusDays(5), false, null)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(checkInDate(resLate)).isEqualTo(D);
        assertThat(checkOutDate(resLate)).isEqualTo(D.plusDays(1));
        assertThat(depositPaid(resLate)).isEqualByComparingTo(latePaidBefore);
    }

    // ------------------------------------------------------------------ TS02-BR25-02

    @Test
    void ts02Br25_02_rescheduleExcludesSelfAndRejectsOverlapWithOther() throws Exception {
        // Đảm bảo SUITE chỉ có 1 phòng hoạt động (đặt các phòng SUITE khác OUT_OF_SERVICE nếu có)
        List<RoomEntity> suiteRooms = roomRepository.findAll().stream()
                .filter(r -> r.getRoomType().getRoomTypeId().equals(suiteId) && !r.isDeleted())
                .toList();
        assertThat(suiteRooms).isNotEmpty();
        for (int i = 1; i < suiteRooms.size(); i++) {
            RoomEntity extra = suiteRooms.get(i);
            extra.setStatus("OUT_OF_SERVICE");
            extra.setMaintenanceReason("Test 1 room");
            roomRepository.saveAndFlush(extra);
        }

        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resX = createNightly(suiteId, D, D.plusDays(2), null);
        UUID resY = createNightly(suiteId, D.plusDays(5), D.plusDays(7), null);
        assertThat(resY).isNotNull();

        // Đổi X sang D+1 -> D+3 (giao với chính khoảng cũ của X) -> 200
        mvc.perform(reschedule(resX, key(), rescheduleBody(D.plusDays(1), D.plusDays(3), false, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkInDate").value(D.plusDays(1).toString()))
                .andExpect(jsonPath("$.checkOutDate").value(D.plusDays(3).toString()));

        // Đổi X sang D+5 -> D+7 (trùng đơn Y) -> 409 ROOM_NOT_AVAILABLE, lịch X giữ nguyên
        mvc.perform(reschedule(resX, key(), rescheduleBody(D.plusDays(5), D.plusDays(7), false, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_AVAILABLE"));
        assertThat(checkInDate(resX)).isEqualTo(D.plusDays(1));
        assertThat(checkOutDate(resX)).isEqualTo(D.plusDays(3));
    }

    // ------------------------------------------------------------------ TS02-BR25-06

    @Test
    void ts02Br25_06_rescheduleRoomFullFirstSendIsRetryableWithNewKey() throws Exception {
        List<RoomEntity> suiteRooms = roomRepository.findAll().stream()
                .filter(r -> r.getRoomType().getRoomTypeId().equals(suiteId) && !r.isDeleted())
                .toList();
        assertThat(suiteRooms).isNotEmpty();
        for (int i = 1; i < suiteRooms.size(); i++) {
            RoomEntity extra = suiteRooms.get(i);
            extra.setStatus("OUT_OF_SERVICE");
            extra.setMaintenanceReason("Test 1 room");
            roomRepository.saveAndFlush(extra);
        }

        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resX = createNightly(suiteId, D, D.plusDays(2), null);
        UUID assignedSuiteRoom = suiteRooms.get(0).getRoomId();
        mvc.perform(preAssign(resX, assignedSuiteRoom)).andExpect(status().isOk());
        UUID resY = createNightly(suiteId, D.plusDays(5), D.plusDays(7), null);
        assertThat(resY).isNotNull();

        BigDecimal paidBefore = depositPaid(resX);
        BigDecimal snapRateBefore = snapNightlyRate(resX);
        String snapVoucherBefore = snapVoucherCode(resX);
        String k1 = key();

        // Review PR #39: kỳ đích 3 đêm (X đang 2 đêm) nên chênh lệch cọc > 0. Nếu kiểm tồn phòng bị dời xuống sau bước
        // xử lý tiền thì K1 sẽ có giao dịch thu thêm; kỳ 2 đêm (chênh lệch 0) không phân biệt được hai thứ tự này.
        mvc.perform(reschedule(resX, k1, rescheduleBody(D.plusDays(5), D.plusDays(8), false, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_AVAILABLE"));

        // Lịch, cọc, snapshot và phòng gán của X giữ nguyên; không có giao dịch nào gắn với K1
        assertThat(checkInDate(resX)).isEqualTo(D);
        assertThat(checkOutDate(resX)).isEqualTo(D.plusDays(2));
        assertThat(depositPaid(resX)).isEqualByComparingTo(paidBefore);
        assertThat(snapNightlyRate(resX)).isEqualByComparingTo(snapRateBefore);
        assertThat(snapVoucherCode(resX)).isEqualTo(snapVoucherBefore);
        assertThat(assignedRoom(resX)).isEqualTo(assignedSuiteRoom);
        Integer txForK1 = jdbc.queryForObject(
                "select count(*) from payment_transactions where idempotency_key = ?", Integer.class, k1);
        assertThat(txForK1).isZero();

        // Đối chứng dương: cùng dữ liệu, đổi sang kỳ 3 đêm còn trống với key mới K2 -> 200 và có đúng một giao dịch thu
        // chênh lệch SUCCEEDED gắn với K2. Chứng minh kỳ 3 đêm thực sự sinh khoản thu khi qua được bước kiểm tồn phòng.
        String k2 = key();
        mvc.perform(reschedule(resX, k2, rescheduleBody(D.plusDays(1), D.plusDays(4), false, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkInDate").value(D.plusDays(1).toString()))
                .andExpect(jsonPath("$.checkOutDate").value(D.plusDays(4).toString()));
        assertThat(checkInDate(resX)).isEqualTo(D.plusDays(1));
        assertThat(checkOutDate(resX)).isEqualTo(D.plusDays(4));
        Integer chargeForK2 = jdbc.queryForObject(
                "select count(*) from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_CHARGE' and status = 'SUCCEEDED'",
                Integer.class, k2);
        assertThat(chargeForK2).isEqualTo(1);
        assertThat(depositPaid(resX)).isGreaterThan(paidBefore);
    }

    // ------------------------------------------------------------------ TS02-BR25-03

    @Test
    void ts02Br25_03_rescheduleGatewayFailurePreservesAllState() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(deluxeId, D, D.plusDays(1), null);
        UUID room = roomId("201");
        mvc.perform(preAssign(resId, room)).andExpect(status().isOk());

        BigDecimal reqBefore = depositRequired(resId);
        BigDecimal paidBefore = depositPaid(resId);
        BigDecimal snapRateBefore = snapNightlyRate(resId);
        int succeededBefore = countSucceededTx(resId);

        paymentGateway.forceNextFailure();
        mvc.perform(reschedule(resId, key(), rescheduleBody(D.plusDays(2), D.plusDays(4), false, null)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("PAYMENT_GATEWAY_FAILED"));

        assertThat(checkInDate(resId)).isEqualTo(D);
        assertThat(checkOutDate(resId)).isEqualTo(D.plusDays(1));
        assertThat(depositRequired(resId)).isEqualByComparingTo(reqBefore);
        assertThat(depositPaid(resId)).isEqualByComparingTo(paidBefore);
        assertThat(snapNightlyRate(resId)).isEqualByComparingTo(snapRateBefore);
        assertThat(assignedRoom(resId)).isEqualTo(room);
        assertThat(roomStatus(room)).isEqualTo("RESERVED");
        assertThat(countSucceededTx(resId)).isEqualTo(succeededBefore);
    }

    // ------------------------------------------------------------------ TS02-BR25-04

    @Test
    void ts02Br25_04_rescheduleRejectsHourlyAndForbiddenFields() throws Exception {
        at(D, LocalTime.of(8, 0));
        UUID hourlyId = createHourly(standardId, D, "10:00", 2);
        mvc.perform(reschedule(hourlyId, key(), rescheduleBody(D.plusDays(2), D.plusDays(3), false, null)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(checkInDate(hourlyId)).isEqualTo(D);

        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID nightlyId = createNightly(standardId, D, D.plusDays(2), null);

        String withRoomType = json.writeValueAsString(Map.of(
                "checkInDate", D.plusDays(3).toString(),
                "checkOutDate", D.plusDays(5).toString(),
                "roomTypeId", deluxeId.toString()));
        mvc.perform(reschedule(nightlyId, key(), withRoomType)).andExpect(status().isUnprocessableEntity());

        String withAdultCount = json.writeValueAsString(Map.of(
                "checkInDate", D.plusDays(3).toString(),
                "checkOutDate", D.plusDays(5).toString(),
                "adultCount", 2));
        mvc.perform(reschedule(nightlyId, key(), withAdultCount)).andExpect(status().isUnprocessableEntity());

        assertThat(checkInDate(nightlyId)).isEqualTo(D);
        assertThat(checkOutDate(nightlyId)).isEqualTo(D.plusDays(2));
    }

    // ------------------------------------------------------------------ TS02-BR25-05

    @Test
    void ts02Br25_05_rescheduleVoucherSemantics() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(deluxeId, D, D.plusDays(2), "SALE10");
        assertThat(snapVoucherCode(resId)).isEqualTo("SALE10");

        // Bỏ trường voucherCode với khoảng mới 1 đêm (SALE10 đòi minNights=2) -> 422, giữ lịch cũ
        mvc.perform(reschedule(resId, key(), rescheduleBody(D.plusDays(3), D.plusDays(4), false, null)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(checkInDate(resId)).isEqualTo(D);
        assertThat(checkOutDate(resId)).isEqualTo(D.plusDays(2));
        assertThat(snapVoucherCode(resId)).isEqualTo("SALE10");

        // Gửi "" với khoảng mới 1 đêm -> 200, snap_voucher_code null
        mvc.perform(reschedule(resId, key(), rescheduleBody(D.plusDays(3), D.plusDays(4), true, "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapVoucherCode").doesNotExist());
        assertThat(snapVoucherCode(resId)).isNull();

        // Gửi "OFF300K" -> 200, snap_voucher_code OFF300K
        mvc.perform(reschedule(resId, key(), rescheduleBody(D.plusDays(5), D.plusDays(6), true, "OFF300K")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapVoucherCode").value("OFF300K"));
        assertThat(snapVoucherCode(resId)).isEqualTo("OFF300K");

        // Gửi null tường minh -> 422
        String explicitNull = "{\"checkInDate\":\"" + D.plusDays(7) + "\",\"checkOutDate\":\"" + D.plusDays(8)
                + "\",\"voucherCode\":null}";
        mvc.perform(reschedule(resId, key(), explicitNull))
                .andExpect(status().isUnprocessableEntity());
        assertThat(snapVoucherCode(resId)).isEqualTo("OFF300K");
    }

    // ------------------------------------------------------------------ TS02-BR26-02

    @Test
    void ts02Br26_02_depositLedgerAcrossRescheduleAndCancel() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(deluxeId, D, D.plusDays(1), null);
        assertThat(depositPaid(resId)).isEqualByComparingTo("300000");

        // Đổi thành 2 đêm -> depositPaid 600.000 (+300.000)
        mvc.perform(reschedule(resId, key(), rescheduleBody(D.plusDays(2), D.plusDays(4), false, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depositPaid").value(600000));

        // Đổi về 1 đêm -> depositPaid 300.000 (-300.000)
        mvc.perform(reschedule(resId, key(), rescheduleBody(D.plusDays(5), D.plusDays(6), false, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depositPaid").value(300000));

        // Hủy khi H >= 24 -> depositPaid 0 (-300.000)
        mvc.perform(cancel(resId, key()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refundAmount").value(300000))
                .andExpect(jsonPath("$.depositPaid").value(0))
                .andExpect(jsonPath("$.depositForfeited").value(false));

        BigDecimal totalCharged = sumTx(resId, "DEPOSIT_CHARGE");
        BigDecimal totalRefunded = sumTx(resId, "DEPOSIT_REFUND");
        assertThat(totalCharged).isEqualByComparingTo("600000");
        assertThat(totalRefunded).isEqualByComparingTo("600000");
        assertThat(countTx(resId, "DEPOSIT_CHARGE", "SUCCEEDED")).isEqualTo(2);
        assertThat(countTx(resId, "DEPOSIT_REFUND", "SUCCEEDED")).isEqualTo(2);
    }

    // ------------------------------------------------------------------ TS02-BR55-02

    @Test
    void ts02Br55_02_rescheduleRefreshesPricingSnapshotFromCurrentRatesAndConfig() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(deluxeId, D, D.plusDays(2), null);
        assertThat(depositPaid(resId)).isEqualByComparingTo("600000"); // 2 * 1.000.000 * 30%

        // Quản lý đổi giá DELUXE 1.000.000 -> 1.200.000
        mvc.perform(put("/room-types/{id}", deluxeId)
                        .header("Authorization", manager)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", "DELUXE", "maxCapacity", 3, "baseNightlyRate", 1200000))))
                .andExpect(status().isOk());

        // Admin đổi tỷ lệ cọc 30 -> 40
        mvc.perform(put("/config")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "depositRatePercent", 40,
                                "serviceFeeRatePercent", 5,
                                "vatRatePercent", 10))))
                .andExpect(status().isOk());

        // Đổi lịch sang 2 đêm khác -> 2 * 1.200.000 * 40% = 960.000; thu thêm 360.000
        String reschedKey = key();
        mvc.perform(reschedule(resId, reschedKey, rescheduleBody(D.plusDays(5), D.plusDays(7), false, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapNightlyRate").value(1200000))
                .andExpect(jsonPath("$.snapDepositRatePercent").value(40.0))
                .andExpect(jsonPath("$.depositRequired").value(960000))
                .andExpect(jsonPath("$.depositPaid").value(960000));

        assertThat(snapNightlyRate(resId)).isEqualByComparingTo("1200000");
        assertThat(jdbc.queryForObject("select snap_deposit_rate_percent from reservations where reservation_id = ?",
                BigDecimal.class, resId)).isEqualByComparingTo("40.00");
        assertThat(depositRequired(resId)).isEqualByComparingTo("960000");
        assertThat(jdbc.queryForObject(
                "select amount from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_CHARGE' and status = 'SUCCEEDED'",
                BigDecimal.class, reschedKey)).isEqualByComparingTo("360000");
    }

    // ------------------------------------------------------------------ TS02-BR08-01

    @Test
    void ts02Br08_01_preAssignUnassignAndCancelRelease() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(standardId, D, D.plusDays(1), null);
        UUID room = roomId("101");

        // Gán trước
        mvc.perform(preAssign(resId, room))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedRoomId").value(room.toString()))
                .andExpect(jsonPath("$.roomId").value(room.toString()));
        assertThat(roomStatus(room)).isEqualTo("RESERVED");
        assertThat(assignedRoom(resId)).isEqualTo(room);

        // Bỏ gán
        mvc.perform(unassign(resId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedRoomId").doesNotExist());
        assertThat(roomStatus(room)).isEqualTo("AVAILABLE");
        assertThat(assignedRoom(resId)).isNull();

        // Gán lại rồi hủy đơn
        mvc.perform(preAssign(resId, room)).andExpect(status().isOk());
        assertThat(roomStatus(room)).isEqualTo("RESERVED");

        mvc.perform(cancel(resId, key())).andExpect(status().isOk());
        assertThat(roomStatus(room)).isEqualTo("AVAILABLE");
        assertThat(assignedRoom(resId)).isNull();
    }

    // ------------------------------------------------------------------ TS02-BR08-02

    @Test
    void ts02Br08_02_preAssignedRoomReleasedOnNoShowRescheduleAndOccupiedOnCheckIn() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resNoShow = createNightly(standardId, D, D.plusDays(1), null);
        UUID resResched = createNightly(standardId, D, D.plusDays(1), null);
        UUID resCheckIn = createNightly(standardId, D, D.plusDays(1), null);
        UUID room101 = roomId("101");
        UUID room102 = roomId("102");
        UUID room103 = roomId("103");

        mvc.perform(preAssign(resNoShow, room101)).andExpect(status().isOk());
        mvc.perform(preAssign(resResched, room102)).andExpect(status().isOk());
        mvc.perform(preAssign(resCheckIn, room103)).andExpect(status().isOk());

        // 1. Đổi lịch (H >= 24) -> phòng về AVAILABLE, bỏ gán
        mvc.perform(reschedule(resResched, key(), rescheduleBody(D.plusDays(5), D.plusDays(6), false, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedRoomId").doesNotExist());
        assertThat(roomStatus(room102)).isEqualTo("AVAILABLE");
        assertThat(assignedRoom(resResched)).isNull();

        // 2. Check-in -> phòng thành OCCUPIED
        at(D, LocalTime.of(14, 0));
        mvc.perform(checkIn(resCheckIn, null, key())).andExpect(status().isOk());
        assertThat(roomStatus(room103)).isEqualTo("OCCUPIED");

        // 3. No-show qua scanOnce -> phòng về AVAILABLE, bỏ gán
        at(D.plusDays(1), LocalTime.of(12, 0));
        assertThat(noShowScanner.scanOnce()).isEqualTo(1);
        assertThat(reservationStatus(resNoShow)).isEqualTo("NO_SHOW");
        assertThat(roomStatus(room101)).isEqualTo("AVAILABLE");
        assertThat(assignedRoom(resNoShow)).isNull();
    }

    // ------------------------------------------------------------------ TS02-BR08-03

    @Test
    void ts02Br08_03_preAssignRejectsInvalidStatesAndMissingRoom() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID res1 = createNightly(standardId, D, D.plusDays(1), null);
        UUID res2 = createNightly(standardId, D, D.plusDays(1), null);
        UUID resCancelled = createNightly(deluxeId, D, D.plusDays(1), null);
        mvc.perform(cancel(resCancelled, key())).andExpect(status().isOk());

        UUID room101 = roomId("101");
        UUID room102 = roomId("102");
        UUID room103 = roomId("103");
        UUID room201 = roomId("201"); // DELUXE

        // Đặt 102 thành OUT_OF_SERVICE
        jdbc.update("update rooms set status = 'OUT_OF_SERVICE', maintenance_reason = 'Bao tri' where room_id = ?", room102);

        // Gán 103 cho res2 (RESERVED cho đơn khác)
        mvc.perform(preAssign(res2, room103)).andExpect(status().isOk());

        // Phòng khác loại -> 409
        mvc.perform(preAssign(res1, room201)).andExpect(status().isConflict());
        // Phòng OUT_OF_SERVICE -> 409
        mvc.perform(preAssign(res1, room102)).andExpect(status().isConflict());
        // Phòng đã RESERVED cho đơn khác -> 409
        mvc.perform(preAssign(res1, room103)).andExpect(status().isConflict());
        // Đơn đã gán -> 409
        mvc.perform(preAssign(res2, room101)).andExpect(status().isConflict());
        // Đơn CANCELLED -> 409
        mvc.perform(preAssign(resCancelled, room201)).andExpect(status().isConflict());
        // Phòng không tồn tại -> 404
        mvc.perform(preAssign(res1, UUID.randomUUID())).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ TS02-BR27-01

    @Test
    void ts02Br27_01_updateGuestAllowedOnlyForConfirmedAndCheckedIn() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID confirmedId = createNightly(standardId, D, D.plusDays(1), null);
        BigDecimal reqBefore = depositRequired(confirmedId);
        BigDecimal paidBefore = depositPaid(confirmedId);
        BigDecimal rateBefore = snapNightlyRate(confirmedId);

        // CONFIRMED -> 200
        mvc.perform(updateGuest(confirmedId, receptionist, guestBody("Tran Thi B", "0912345678", "b@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guestName").value("Tran Thi B"))
                .andExpect(jsonPath("$.guestPhone").value("0912345678"))
                .andExpect(jsonPath("$.guestEmail").value("b@example.com"));
        assertThat(depositRequired(confirmedId)).isEqualByComparingTo(reqBefore);
        assertThat(depositPaid(confirmedId)).isEqualByComparingTo(paidBefore);
        assertThat(snapNightlyRate(confirmedId)).isEqualByComparingTo(rateBefore);
        assertThat(reservationStatus(confirmedId)).isEqualTo("CONFIRMED");

        // CHECKED_IN -> 200
        at(D, LocalTime.of(14, 0));
        mvc.perform(checkIn(confirmedId, roomId("101"), key())).andExpect(status().isOk());
        mvc.perform(updateGuest(confirmedId, manager, guestBody("Le Van C", "0987654321", "c@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guestName").value("Le Van C"))
                .andExpect(jsonPath("$.status").value("CHECKED_IN"));
        assertThat(depositRequired(confirmedId)).isEqualByComparingTo(reqBefore);
        assertThat(depositPaid(confirmedId)).isEqualByComparingTo(paidBefore);
        assertThat(snapNightlyRate(confirmedId)).isEqualByComparingTo(rateBefore);

        // CHECKED_OUT -> 409
        at(D.plusDays(1), LocalTime.of(10, 0));
        mvc.perform(post("/reservations/{id}/check-out", confirmedId)
                        .header("Authorization", receptionist)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("paymentAmount", 513000))))
                .andExpect(status().isOk());
        mvc.perform(updateGuest(confirmedId, receptionist, guestBody("After Out", "0901112222", null)))
                .andExpect(status().isConflict());

        // CANCELLED -> 409
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID cancelledId = createNightly(deluxeId, D, D.plusDays(1), null);
        mvc.perform(cancel(cancelledId, key())).andExpect(status().isOk());
        mvc.perform(updateGuest(cancelledId, receptionist, guestBody("After Cancel", "0901112222", null)))
                .andExpect(status().isConflict());

        // NO_SHOW -> 409
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID noShowId = createNightly(deluxeId, D, D.plusDays(1), null);
        at(D.plusDays(1), LocalTime.of(12, 0));
        assertThat(noShowScanner.scanOnce()).isEqualTo(1);
        mvc.perform(updateGuest(noShowId, receptionist, guestBody("After NoShow", "0901112222", null)))
                .andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ TS02-BR27-02

    @Test
    void ts02Br27_02_updateGuestForbiddenFieldsRolesAndBr09Boundaries() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(standardId, D, D.plusDays(1), null);

        // Trường cấm -> 422
        mvc.perform(updateGuest(resId, receptionist, json.writeValueAsString(Map.of(
                "guestName", "Valid", "guestPhone", "0901234567", "roomTypeId", deluxeId.toString()))))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(updateGuest(resId, receptionist, json.writeValueAsString(Map.of(
                "guestName", "Valid", "guestPhone", "0901234567", "adultCount", 2))))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(updateGuest(resId, receptionist, json.writeValueAsString(Map.of(
                "guestName", "Valid", "guestPhone", "0901234567", "checkInDate", D.plusDays(1).toString()))))
                .andExpect(status().isUnprocessableEntity());

        // Admin và Dọn phòng -> 403
        String validBody = guestBody("Valid Name", "0901234567", "ok@example.com");
        mvc.perform(updateGuest(resId, admin, validBody)).andExpect(status().isForbidden());
        mvc.perform(updateGuest(resId, housekeeper, validBody)).andExpect(status().isForbidden());

        // Biên BR-09: tên rỗng -> 422; email sai dạng -> 422; email toàn khoảng trắng -> 200 lưu null
        mvc.perform(updateGuest(resId, receptionist, guestBody("   ", "0901234567", null)))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(updateGuest(resId, receptionist, guestBody("Valid Name", "0901234567", "not-an-email")))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(updateGuest(resId, receptionist, guestBody("Valid Name", "0901234567", "   ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guestEmail").doesNotExist());
        assertThat(jdbc.queryForObject("select guest_email from reservations where reservation_id = ?",
                String.class, resId)).isNull();
    }

    // ------------------------------------------------------------------ PR32-T3 (R2)

    @Test
    void pr32T3_pendingCancelBlocksGuestUpdateAndPreAssignUntilRetryCompletes() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(deluxeId, D, D.plusDays(1), null);
        assertThat(depositPaid(resId)).isEqualByComparingTo("300000");

        String cancelKey = key();
        AtomicBoolean failOnce = new AtomicBoolean(true);
        doAnswer(inv -> {
            if (failOnce.compareAndSet(true, false)) {
                throw new RuntimeException("Simulated step-4 failure during cancel");
            }
            return inv.callRealMethod();
        }).when(reservationAdapter).saveWithVersion(argThat(r -> r != null && resId.equals(r.getId())));

        // Lần hủy đầu: bước 3 hoàn cọc đã commit, bước 4 hỏng -> lỗi 5xx
        boolean failedAsExpected = false;
        try {
            int statusCode = mvc.perform(cancel(resId, cancelKey)).andReturn().getResponse().getStatus();
            assertThat(statusCode).isGreaterThanOrEqualTo(500);
            failedAsExpected = true;
        } catch (jakarta.servlet.ServletException ex) {
            failedAsExpected = true;
        }
        assertThat(failedAsExpected).isTrue();
        Mockito.reset(reservationAdapter);

        // Đã có đúng 1 giao dịch DEPOSIT_REFUND SUCCEEDED với key K
        assertThat(jdbc.queryForObject(
                "select count(*) from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_REFUND' and status = 'SUCCEEDED'",
                Integer.class, cancelKey)).isEqualTo(1);
        long versionBefore = jdbc.queryForObject("select version from reservations where reservation_id = ?", Long.class, resId);
        String nameBefore = jdbc.queryForObject("select guest_name from reservations where reservation_id = ?", String.class, resId);

        // PUT /guest -> 409, version và tên khách không đổi
        mvc.perform(updateGuest(resId, receptionist, guestBody("Blocked Name", "0909999999", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));
        assertThat(jdbc.queryForObject("select version from reservations where reservation_id = ?", Long.class, resId))
                .isEqualTo(versionBefore);
        assertThat(jdbc.queryForObject("select guest_name from reservations where reservation_id = ?", String.class, resId))
                .isEqualTo(nameBefore);

        // POST /pre-assign -> 409
        UUID room201 = roomId("201");
        mvc.perform(preAssign(resId, room201))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));
        assertThat(assignedRoom(resId)).isNull();
        assertThat(roomStatus(room201)).isEqualTo("AVAILABLE");

        // Hủy lại với cùng key K -> 200: CANCELLED, depositPaid = 0, vẫn đúng 1 giao dịch hoàn
        mvc.perform(cancel(resId, cancelKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refundAmount").value(300000))
                .andExpect(jsonPath("$.depositPaid").value(0));
        assertThat(reservationStatus(resId)).isEqualTo("CANCELLED");
        assertThat(depositPaid(resId)).isEqualByComparingTo("0");
        assertThat(countTx(resId, "DEPOSIT_REFUND", "SUCCEEDED")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ PR32-T4 (R2)

    @Test
    void pr32T4_pendingRescheduleBlocksGuestUpdateUntilRetryCompletes() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(deluxeId, D, D.plusDays(1), null);
        assertThat(depositPaid(resId)).isEqualByComparingTo("300000");

        String reschedKey = key();
        String body = rescheduleBody(D.plusDays(2), D.plusDays(4), false, null);
        AtomicBoolean failOnce = new AtomicBoolean(true);
        doAnswer(inv -> {
            if (failOnce.compareAndSet(true, false)) {
                throw new RuntimeException("Simulated step-4 failure during reschedule");
            }
            return inv.callRealMethod();
        }).when(reservationAdapter).saveWithVersion(argThat(r -> r != null && resId.equals(r.getId())));

        boolean failedAsExpected = false;
        try {
            int statusCode = mvc.perform(reschedule(resId, reschedKey, body)).andReturn().getResponse().getStatus();
            assertThat(statusCode).isGreaterThanOrEqualTo(500);
            failedAsExpected = true;
        } catch (jakarta.servlet.ServletException ex) {
            failedAsExpected = true;
        }
        assertThat(failedAsExpected).isTrue();
        Mockito.reset(reservationAdapter);

        // Giao dịch thu thêm cọc K2 đã commit SUCCEEDED
        assertThat(jdbc.queryForObject(
                "select count(*) from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_CHARGE' and status = 'SUCCEEDED'",
                Integer.class, reschedKey)).isEqualTo(1);

        // PUT /guest -> 409
        mvc.perform(updateGuest(resId, receptionist, guestBody("Blocked Name", "0909999999", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));

        // Đổi lịch lại cùng K2 cùng body -> 200, ngày mới, đúng 1 giao dịch DEPOSIT_CHARGE với K2
        mvc.perform(reschedule(resId, reschedKey, body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkInDate").value(D.plusDays(2).toString()))
                .andExpect(jsonPath("$.checkOutDate").value(D.plusDays(4).toString()))
                .andExpect(jsonPath("$.depositPaid").value(600000));
        assertThat(checkInDate(resId)).isEqualTo(D.plusDays(2));
        assertThat(checkOutDate(resId)).isEqualTo(D.plusDays(4));
        assertThat(jdbc.queryForObject(
                "select count(*) from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_CHARGE' and status = 'SUCCEEDED'",
                Integer.class, reschedKey)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ PR32-T5 (R2)

    @Test
    void pr32T5_normalReservationAllowsGuestUpdatePreAssignAndUnassign() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(standardId, D, D.plusDays(1), null);
        UUID room = roomId("101");

        mvc.perform(updateGuest(resId, receptionist, guestBody("Normal Guest", "0905556666", "normal@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guestName").value("Normal Guest"));
        mvc.perform(preAssign(resId, room))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedRoomId").value(room.toString()));
        mvc.perform(unassign(resId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedRoomId").doesNotExist());
    }

    // ------------------------------------------------------------------ PR32-T6 (R3)

    @Test
    void pr32T6_getReservationAndListReturnPersistedSnapshotFields() throws Exception {
        at(BOOK_DAY, LocalTime.of(9, 0));
        UUID resId = createNightly(deluxeId, D, D.plusDays(2), "SALE10");

        // Lần 1: SALE10
        String byId1 = mvc.perform(get("/reservations/{id}", resId).header("Authorization", receptionist))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode node1 = json.readTree(byId1);
        assertSnapshotMatchesDb(resId, node1, "SALE10", "PERCENT", new BigDecimal("10"), new BigDecimal("200000"));

        String list1 = mvc.perform(get("/reservations").header("Authorization", receptionist))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode fromList1 = findInArrayById(json.readTree(list1), resId);
        assertSnapshotMatchesDb(resId, fromList1, "SALE10", "PERCENT", new BigDecimal("10"), new BigDecimal("200000"));

        // Đổi lịch thay sang OFF300K
        mvc.perform(reschedule(resId, key(), rescheduleBody(D.plusDays(3), D.plusDays(5), true, "OFF300K")))
                .andExpect(status().isOk());

        // Lần 2: OFF300K
        String byId2 = mvc.perform(get("/reservations/{id}", resId).header("Authorization", receptionist))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode node2 = json.readTree(byId2);
        assertSnapshotMatchesDb(resId, node2, "OFF300K", "FIXED", new BigDecimal("300000"), null);

        String list2 = mvc.perform(get("/reservations").header("Authorization", receptionist))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode fromList2 = findInArrayById(json.readTree(list2), resId);
        assertSnapshotMatchesDb(resId, fromList2, "OFF300K", "FIXED", new BigDecimal("300000"), null);
    }

    private JsonNode findInArrayById(JsonNode array, UUID id) {
        for (JsonNode item : array) {
            if (id.toString().equals(item.get("id").asText())) {
                return item;
            }
        }
        throw new AssertionError("Không tìm thấy đơn " + id + " trong GET /reservations");
    }

    private void assertSnapshotMatchesDb(UUID resId, JsonNode dto, String expectedCode, String expectedType,
                                         BigDecimal expectedValue, BigDecimal expectedMaxDiscount) {
        Map<String, Object> db = jdbc.queryForMap("""
                select snap_nightly_rate, snap_voucher_code, snap_voucher_type, snap_voucher_value,
                       snap_voucher_max_discount, snap_deposit_rate_percent, snap_service_fee_rate_percent,
                       snap_vat_rate_percent, assigned_room_id
                from reservations where reservation_id = ?
                """, resId);

        assertThat(dto.get("snapVoucherCode").asText()).isEqualTo(expectedCode).isEqualTo(db.get("snap_voucher_code"));
        assertThat(dto.get("snapVoucherType").asText()).isEqualTo(expectedType).isEqualTo(db.get("snap_voucher_type"));
        assertThat(dto.get("snapVoucherValue").decimalValue())
                .isEqualByComparingTo(expectedValue)
                .isEqualByComparingTo((BigDecimal) db.get("snap_voucher_value"));
        if (expectedMaxDiscount == null) {
            assertThat(dto.get("snapVoucherMaxDiscount").isNull()).isTrue();
            assertThat(db.get("snap_voucher_max_discount")).isNull();
        } else {
            assertThat(dto.get("snapVoucherMaxDiscount").decimalValue())
                    .isEqualByComparingTo(expectedMaxDiscount)
                    .isEqualByComparingTo((BigDecimal) db.get("snap_voucher_max_discount"));
        }
        assertThat(dto.get("snapNightlyRate").decimalValue()).isEqualByComparingTo((BigDecimal) db.get("snap_nightly_rate"));
        assertThat(dto.get("snapDepositRatePercent").decimalValue())
                .isEqualByComparingTo("30")
                .isEqualByComparingTo((BigDecimal) db.get("snap_deposit_rate_percent"));
        assertThat(dto.get("snapServiceFeeRatePercent").decimalValue())
                .isEqualByComparingTo("5")
                .isEqualByComparingTo((BigDecimal) db.get("snap_service_fee_rate_percent"));
        assertThat(dto.get("snapVatRatePercent").decimalValue())
                .isEqualByComparingTo("10")
                .isEqualByComparingTo((BigDecimal) db.get("snap_vat_rate_percent"));
        assertThat(dto.get("assignedRoomId").isNull()).isTrue();
        assertThat(db.get("assigned_room_id")).isNull();
    }

    // ------------------------------------------------------------------ PR32-T7 (R4)

    @Test
    void pr32T7_pendingCancelSkippedByNoShowScannerAtNightlyDeadline() throws Exception {
        at(D.minusDays(1), LocalTime.of(14, 0, 0)); // H = 24:00:00 -> hoàn 100% (300.000)
        UUID resId = createNightly(deluxeId, D, D.plusDays(1), null);
        assertThat(depositPaid(resId)).isEqualByComparingTo("300000");

        String cancelKey = key();
        AtomicBoolean failOnce = new AtomicBoolean(true);
        doAnswer(inv -> {
            if (failOnce.compareAndSet(true, false)) {
                throw new RuntimeException("Simulated step-4 failure during cancel");
            }
            return inv.callRealMethod();
        }).when(reservationAdapter).saveWithVersion(argThat(r -> r != null && resId.equals(r.getId())));

        boolean failedAsExpected = false;
        try {
            int statusCode = mvc.perform(cancel(resId, cancelKey)).andReturn().getResponse().getStatus();
            assertThat(statusCode).isGreaterThanOrEqualTo(500);
            failedAsExpected = true;
        } catch (jakarta.servlet.ServletException ex) {
            failedAsExpected = true;
        }
        assertThat(failedAsExpected).isTrue();
        Mockito.reset(reservationAdapter);

        long versionBefore = jdbc.queryForObject("select version from reservations where reservation_id = ?", Long.class, resId);
        assertThat(jdbc.queryForObject(
                "select count(*) from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_REFUND' and status = 'SUCCEEDED'",
                Integer.class, cancelKey)).isEqualTo(1);

        // PR32-T7: đặt đồng hồ sang D+1 12:00:00, gọi scanOnce() -> bỏ qua đơn có giao dịch tiền dở dang
        at(D.plusDays(1), LocalTime.of(12, 0, 0));
        assertThat(noShowScanner.scanOnce()).isZero();
        assertThat(reservationStatus(resId)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("select version from reservations where reservation_id = ?", Long.class, resId))
                .isEqualTo(versionBefore);
        assertThat(jdbc.queryForObject("select no_show_at from reservations where reservation_id = ?", Timestamp.class, resId))
                .isNull();
        assertThat(depositForfeited(resId)).isFalse();
        assertThat(jdbc.queryForObject(
                "select count(*) from payment_transactions where idempotency_key = ? and type = 'DEPOSIT_REFUND' and status = 'SUCCEEDED'",
                Integer.class, cancelKey)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ PR32-T8 (R4)

    @Test
    void pr32T8_pendingCancelSkippedAtNoShowDeadlineThenCompletesOnRetryWithin24hTtl() throws Exception {
        // Đơn HOURLY bắt đầu D 10:00 (mốc no-show D 11:00). Hủy lần đầu lúc D-1 22:00 (H = 12h -> hoàn 50%),
        // khoảng cách tới mốc no-show là 13 giờ (< TTL 24 giờ của Idempotency-Key theo BR-90),
        // nên thử lại cùng key K lúc D 11:00 dùng lockedTimestamp đã chốt và hoàn tất 200.
        at(D.minusDays(1), LocalTime.of(22, 0, 0));
        UUID resId = createHourly(deluxeId, D, "10:00", 2); // DELUXE 2h = 300k, cọc 30% = 90k -> hoàn 50% = 45k
        assertThat(depositPaid(resId)).isEqualByComparingTo("90000");

        String cancelKey = key();
        AtomicBoolean failOnce = new AtomicBoolean(true);
        doAnswer(inv -> {
            if (failOnce.compareAndSet(true, false)) {
                throw new RuntimeException("Simulated step-4 failure during hourly cancel");
            }
            return inv.callRealMethod();
        }).when(reservationAdapter).saveWithVersion(argThat(r -> r != null && resId.equals(r.getId())));

        boolean failedAsExpected = false;
        try {
            int statusCode = mvc.perform(cancel(resId, cancelKey)).andReturn().getResponse().getStatus();
            assertThat(statusCode).isGreaterThanOrEqualTo(500);
            failedAsExpected = true;
        } catch (jakarta.servlet.ServletException ex) {
            failedAsExpected = true;
        }
        assertThat(failedAsExpected).isTrue();
        Mockito.reset(reservationAdapter);

        // Tại đúng mốc no-show D 11:00:00 (13h sau lần hủy đầu): scanOnce() phải bỏ qua (trả 0)
        at(D, LocalTime.of(11, 0, 0));
        assertThat(noShowScanner.scanOnce()).isZero();
        assertThat(reservationStatus(resId)).isEqualTo("CONFIRMED");

        // Thử lại hủy cùng key K lúc D 11:00:00 -> 200 (domain dùng lockedTimestamp D-1 22:00), đúng 1 giao dịch hoàn
        mvc.perform(cancel(resId, cancelKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refundAmount").value(45000))
                .andExpect(jsonPath("$.depositPaid").value(45000));
        assertThat(reservationStatus(resId)).isEqualTo("CANCELLED");
        assertThat(depositPaid(resId)).isEqualByComparingTo("45000");
        assertThat(countTx(resId, "DEPOSIT_REFUND", "SUCCEEDED")).isEqualTo(1);

        // scanOnce() sau đó trả 0
        assertThat(noShowScanner.scanOnce()).isZero();
    }

    // ------------------------------------------------------------------ PR32-T13 (R5)

    @Test
    void pr32T13_pendingCancelBlocksCheckInUntilRetryCompletes() throws Exception {
        at(D.minusDays(1), LocalTime.of(14, 0, 0)); // H = 24:00:00 -> hoàn 100% (300.000)
        UUID resId = createNightly(deluxeId, D, D.plusDays(1), null);
        UUID room201 = roomId("201");
        mvc.perform(preAssign(resId, room201)).andExpect(status().isOk());

        String cancelKey = key();
        AtomicBoolean failOnce = new AtomicBoolean(true);
        doAnswer(inv -> {
            if (failOnce.compareAndSet(true, false)) {
                throw new RuntimeException("Simulated step-4 failure during cancel");
            }
            return inv.callRealMethod();
        }).when(reservationAdapter).saveWithVersion(argThat(r -> r != null && resId.equals(r.getId())));

        boolean failedAsExpected = false;
        try {
            int statusCode = mvc.perform(cancel(resId, cancelKey)).andReturn().getResponse().getStatus();
            assertThat(statusCode).isGreaterThanOrEqualTo(500);
            failedAsExpected = true;
        } catch (jakarta.servlet.ServletException ex) {
            failedAsExpected = true;
        }
        assertThat(failedAsExpected).isTrue();
        Mockito.reset(reservationAdapter);

        // Chuyển đồng hồ vào cửa sổ check-in (D 00:00:00, 10h sau lần hủy đầu -> vẫn trong TTL 24h của BR-90)
        at(D, LocalTime.of(0, 0, 0));
        mvc.perform(checkIn(resId, null, key()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));
        assertThat(reservationStatus(resId)).isEqualTo("CONFIRMED");
        assertThat(roomStatus(room201)).isEqualTo("RESERVED");
        assertThat(assignedRoom(resId)).isEqualTo(room201);

        // Hủy lại với cùng key K -> 200, hoàn tất hủy và trả phòng về AVAILABLE
        mvc.perform(cancel(resId, cancelKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refundAmount").value(300000))
                .andExpect(jsonPath("$.depositPaid").value(0));
        assertThat(reservationStatus(resId)).isEqualTo("CANCELLED");
        assertThat(roomStatus(room201)).isEqualTo("AVAILABLE");
        assertThat(assignedRoom(resId)).isNull();
        assertThat(countTx(resId, "DEPOSIT_REFUND", "SUCCEEDED")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private UUID createNightly(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut, String voucher) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roomTypeId", roomTypeId.toString());
        body.put("bookingType", "NIGHTLY");
        body.put("guestName", "Nguyen Van A");
        body.put("guestPhone", "0901234567");
        body.put("guestEmail", "a@example.com");
        body.put("adultCount", 1);
        body.put("checkInDate", checkIn.toString());
        body.put("checkOutDate", checkOut.toString());
        if (voucher != null) {
            body.put("voucherCode", voucher);
        }
        String resp = mvc.perform(post("/reservations")
                        .header("Authorization", receptionist)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(resp).get("id").asText());
    }

    private UUID createHourly(UUID roomTypeId, LocalDate day, String startTime, int hours) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roomTypeId", roomTypeId.toString());
        body.put("bookingType", "HOURLY");
        body.put("guestName", "Nguyen Van A");
        body.put("guestPhone", "0901234567");
        body.put("adultCount", 1);
        body.put("checkInDate", day.toString());
        body.put("hourlyStartTime", startTime);
        body.put("hourlyDurationHours", hours);
        String resp = mvc.perform(post("/reservations")
                        .header("Authorization", receptionist)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(resp).get("id").asText());
    }

    private MockHttpServletRequestBuilder cancel(UUID id, String idemKey) {
        return post("/reservations/{id}/cancel", id)
                .header("Authorization", receptionist)
                .header("Idempotency-Key", idemKey);
    }

    private MockHttpServletRequestBuilder reschedule(UUID id, String idemKey, String body) {
        return put("/reservations/{id}/reschedule", id)
                .header("Authorization", receptionist)
                .header("Idempotency-Key", idemKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private MockHttpServletRequestBuilder updateGuest(UUID id, String auth, String body) {
        return put("/reservations/{id}/guest", id)
                .header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private MockHttpServletRequestBuilder preAssign(UUID id, UUID roomId) throws Exception {
        return post("/reservations/{id}/pre-assign", id)
                .header("Authorization", receptionist)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("roomId", roomId.toString())));
    }

    private MockHttpServletRequestBuilder unassign(UUID id) {
        return delete("/reservations/{id}/pre-assign", id)
                .header("Authorization", receptionist);
    }

    private MockHttpServletRequestBuilder checkIn(UUID id, UUID roomId, String idemKey) throws Exception {
        var req = post("/reservations/{id}/check-in", id)
                .header("Authorization", receptionist)
                .header("Idempotency-Key", idemKey);
        if (roomId != null) {
            req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("roomId", roomId)));
        }
        return req;
    }

    private String rescheduleBody(LocalDate in, LocalDate out, boolean includeVoucher, String voucher) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("checkInDate", in.toString());
        m.put("checkOutDate", out.toString());
        if (includeVoucher) {
            m.put("voucherCode", voucher);
        }
        return json.writeValueAsString(m);
    }

    private String guestBody(String name, String phone, String email) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("guestName", name);
        m.put("guestPhone", phone);
        if (email != null) {
            m.put("guestEmail", email);
        }
        return json.writeValueAsString(m);
    }

    private String login(String username) throws Exception {
        String response = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", "Hotel@2026"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode root = json.readTree(response);
        return "Bearer " + root.get("token").asText();
    }

    private Instant at(LocalDate date, LocalTime time) {
        Instant instant = date.atTime(time).atZone(ZONE).toInstant();
        when(clock.now()).thenReturn(instant);
        return instant;
    }

    private UUID roomTypeId(String name) {
        return jdbc.queryForObject("select room_type_id from room_types where room_type_name = ?", UUID.class, name);
    }

    private UUID roomId(String number) {
        return jdbc.queryForObject("select room_id from rooms where room_number = ? and not deleted", UUID.class, number);
    }

    private String roomStatus(UUID id) {
        return jdbc.queryForObject("select status from rooms where room_id = ?", String.class, id);
    }

    private String reservationStatus(UUID id) {
        return jdbc.queryForObject("select status from reservations where reservation_id = ?", String.class, id);
    }

    private UUID assignedRoom(UUID id) {
        return jdbc.queryForObject("select assigned_room_id from reservations where reservation_id = ?", UUID.class, id);
    }

    private BigDecimal depositRequired(UUID id) {
        return jdbc.queryForObject("select deposit_required from reservations where reservation_id = ?", BigDecimal.class, id);
    }

    private BigDecimal depositPaid(UUID id) {
        return jdbc.queryForObject("select deposit_paid from reservations where reservation_id = ?", BigDecimal.class, id);
    }

    private boolean depositForfeited(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select deposit_forfeited from reservations where reservation_id = ?", Boolean.class, id));
    }

    private BigDecimal snapNightlyRate(UUID id) {
        return jdbc.queryForObject("select snap_nightly_rate from reservations where reservation_id = ?", BigDecimal.class, id);
    }

    private String snapVoucherCode(UUID id) {
        return jdbc.queryForObject("select snap_voucher_code from reservations where reservation_id = ?", String.class, id);
    }

    private LocalDate checkInDate(UUID id) {
        return jdbc.queryForObject("select check_in_date from reservations where reservation_id = ?", LocalDate.class, id);
    }

    private LocalDate checkOutDate(UUID id) {
        return jdbc.queryForObject("select check_out_date from reservations where reservation_id = ?", LocalDate.class, id);
    }

    private int countTx(UUID resId, String type, String status) {
        Integer n = jdbc.queryForObject(
                "select count(*) from payment_transactions where reservation_id = ? and type = ? and status = ?",
                Integer.class, resId, type, status);
        return n == null ? 0 : n;
    }

    private int countSucceededTx(UUID resId) {
        Integer n = jdbc.queryForObject(
                "select count(*) from payment_transactions where reservation_id = ? and status = 'SUCCEEDED'",
                Integer.class, resId);
        return n == null ? 0 : n;
    }

    private int countAllTx(UUID resId) {
        Integer n = jdbc.queryForObject(
                "select count(*) from payment_transactions where reservation_id = ?",
                Integer.class, resId);
        return n == null ? 0 : n;
    }

    private BigDecimal sumTx(UUID resId, String type) {
        BigDecimal sum = jdbc.queryForObject(
                "select coalesce(sum(amount), 0) from payment_transactions where reservation_id = ? and type = ? and status = 'SUCCEEDED'",
                BigDecimal.class, resId, type);
        return sum == null ? BigDecimal.ZERO : sum;
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }
}
