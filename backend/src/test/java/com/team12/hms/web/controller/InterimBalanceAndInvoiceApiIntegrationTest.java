package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.model.Invoice;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.port.InvoiceRepository;
import com.team12.hms.domain.common.ClockProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-08: Kiểm thử tích hợp số dư tạm tính 11 bước (BR-50..53, BR-55, BR-87, BR-11)
 * và hóa đơn ISSUED bất biến qua API + CSDL (BR-54, BR-79) trên PostgreSQL thật (Testcontainers).
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_billing_be08_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InterimBalanceAndInvoiceApiIntegrationTest {

    private static final String PASSWORD = "Hotel@2026";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired InvoiceRepository domainInvoiceRepo;
    @MockBean ClockProvider clock;

    private final AtomicReference<Instant> currentNow = new AtomicReference<>();
    private final List<UUID> createdInvoiceIds = new ArrayList<>();
    private final List<UUID> createdReservationIds = new ArrayList<>();
    private final List<String> createdIdempotencyKeys = new ArrayList<>();

    private String receptionist;
    private String manager;
    private String admin;
    private String housekeeper;

    @BeforeEach
    void setUp() {
        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(9, 0));
        when(clock.now()).thenAnswer(inv -> currentNow.get());
        when(clock.nowZoned()).thenAnswer(inv -> currentNow.get().atZone(ClockProvider.ZONE_VN));
        when(clock.today()).thenAnswer(inv -> currentNow.get().atZone(ClockProvider.ZONE_VN).toLocalDate());
    }

    @AfterEach
    void tearDown() {
        if (!createdInvoiceIds.isEmpty()) {
            jdbc.execute("ALTER TABLE invoices DISABLE TRIGGER trg_invoice_immutable");
            try {
                for (UUID invId : createdInvoiceIds) {
                    jdbc.update("DELETE FROM payment_transactions WHERE invoice_id = ?", invId);
                    jdbc.update("DELETE FROM invoices WHERE invoice_id = ?", invId);
                }
            } finally {
                jdbc.execute("ALTER TABLE invoices ENABLE TRIGGER trg_invoice_immutable");
            }
            createdInvoiceIds.clear();
        }
        for (UUID resId : createdReservationIds) {
            jdbc.update("DELETE FROM service_charge_lines WHERE reservation_id = ?", resId);
            jdbc.update("DELETE FROM payment_transactions WHERE reservation_id = ?", resId);
            jdbc.update("DELETE FROM cleaning_tasks WHERE reservation_id = ?", resId);
            jdbc.update("DELETE FROM reservation_holiday_nights WHERE reservation_id = ?", resId);
            jdbc.update("DELETE FROM reservations WHERE reservation_id = ?", resId);
        }
        createdReservationIds.clear();

        for (String key : createdIdempotencyKeys) {
            jdbc.update("DELETE FROM idempotency_records WHERE idempotency_key = ?", key);
        }
        createdIdempotencyKeys.clear();

        // Đưa trạng thái phòng về AVAILABLE sau khi dọn đơn
        jdbc.update("UPDATE rooms SET status = 'AVAILABLE', maintenance_reason = NULL");

        // Dọn voucher QA nếu đã nạp (không xóa phòng QAB1/QAD1/QAE1 vì ever_used=true bị trg_room_delete_guard chặn)
        jdbc.update("DELETE FROM vouchers WHERE code IN ('QAFIX570K', 'QAFIX1M')");

        // Khôi phục dữ liệu seed chuẩn (đề phòng TS04-BR55-01 sửa)
        jdbc.update("UPDATE system_config SET deposit_rate_percent = 30.00, service_fee_rate_percent = 5.00, vat_rate_percent = 10.00 WHERE id = 1");
        jdbc.update("UPDATE room_types SET base_nightly_rate = 600000 WHERE room_type_name = 'STANDARD'");
        jdbc.update("UPDATE room_types SET base_nightly_rate = 1000000 WHERE room_type_name = 'DELUXE'");
        jdbc.update("UPDATE vouchers SET type = 'PERCENT', value = 10.00, max_discount = 200000, min_nights = 2, valid_from = DATE '2026-01-01', valid_to = DATE '2026-12-31' WHERE code = 'SALE10'");
        jdbc.update("""
                INSERT INTO holidays (month_day, holiday_name)
                VALUES ('04-30', 'Ngày Giải phóng miền Nam')
                ON CONFLICT (month_day) DO NOTHING
                """);
    }

    @Test
    void ts04_br50_01_a_nightly3NightsWithChildVoucherServicesAndLateCheckout() throws Exception {
        UUID deluxeId = roomTypeId("DELUXE");
        LocalDate checkIn = LocalDate.of(2026, 6, 10);
        LocalDate checkOut = LocalDate.of(2026, 6, 13);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(deluxeId, checkIn, checkOut, 2, List.of("2018-01-01"), "SALE10");

        setClock(checkIn, LocalTime.of(14, 0));
        checkInReservation(resId);

        addServiceCharge(resId, "MINIBAR", "MB05", 2);
        addServiceCharge(resId, "LAUNDRY", "LD01", 4);

        Instant asOf = setClock(checkOut, LocalTime.of(14, 0));
        JsonNode body = getInterimBalance(resId, login("letan01"));

        assertBalance(body, resId, asOf,
                3000000, 0, 0, 300000, 0, 300000, 200000,
                3400000, 170000, 200000, 3770000, 377000, 4147000, 900000, 3247000);
    }

    @Test
    void ts04_br50_01_b_fixedVoucherAmountDueZero() throws Exception {
        loadQaFixtures();
        UUID qaBId = roomTypeId("QA_B");
        LocalDate checkIn = LocalDate.of(2026, 6, 15);
        LocalDate checkOut = LocalDate.of(2026, 6, 16);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(qaBId, checkIn, checkOut, 1, List.of(), "QAFIX570K");

        setClock(checkIn, LocalTime.of(14, 0));
        checkInReservation(resId);

        Instant asOf = setClock(checkOut, LocalTime.of(12, 0));
        JsonNode body = getInterimBalance(resId, login("letan01"));

        assertBalance(body, resId, asOf,
                770000, 0, 0, 0, 0, 0, 570000,
                200000, 10000, 0, 210000, 21000, 231000, 231000, 0);
    }

    @Test
    void ts04_br50_01_c_fixedVoucherRefundNegativeAmountDue() throws Exception {
        loadQaFixtures();
        UUID deluxeId = roomTypeId("DELUXE");
        LocalDate checkIn = LocalDate.of(2026, 6, 18);
        LocalDate checkOut = LocalDate.of(2026, 6, 19);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(deluxeId, checkIn, checkOut, 1, List.of(), "QAFIX1M");

        setClock(checkIn, LocalTime.of(14, 0));
        checkInReservation(resId);

        Instant asOf = setClock(checkOut, LocalTime.of(12, 0));
        JsonNode body = getInterimBalance(resId, login("letan01"));

        assertBalance(body, resId, asOf,
                1000000, 0, 0, 0, 0, 0, 1000000,
                0, 0, 0, 0, 0, 0, 300000, -300000);
    }

    @Test
    void ts04_br53_01_d_perLineRoundingHalfUp() throws Exception {
        loadQaFixtures();
        UUID qaDId = roomTypeId("QA_D");
        LocalDate checkIn = LocalDate.of(2026, 6, 20);
        LocalDate checkOut = LocalDate.of(2026, 6, 21);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(qaDId, checkIn, checkOut, 1, List.of(), null);

        setClock(checkIn, LocalTime.of(14, 0));
        checkInReservation(resId);

        Instant asOf = setClock(checkOut, LocalTime.of(12, 0));
        JsonNode body = getInterimBalance(resId, login("letan01"));

        assertBalance(body, resId, asOf,
                1234570, 0, 0, 0, 0, 0, 0,
                1234570, 61729, 0, 1296299, 129630, 1425929, 370371, 1055558);
    }

    @Test
    void ts04_br50_01_e_hourly5Hours() throws Exception {
        loadQaFixtures();
        UUID qaEId = roomTypeId("QA_E");
        LocalDate stayDate = LocalDate.of(2026, 6, 22);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createHourlyReservation(qaEId, stayDate, LocalTime.of(10, 0), 5, 1);

        setClock(stayDate, LocalTime.of(10, 0));
        checkInReservation(resId);

        Instant asOf = setClock(stayDate, LocalTime.of(15, 0));
        JsonNode body = getInterimBalance(resId, login("letan01"));

        assertBalance(body, resId, asOf,
                400000, 0, 0, 0, 0, 0, 0,
                400000, 20000, 0, 420000, 42000, 462000, 120000, 342000);
    }

    @Test
    void ts04_br87_01_readOnlyIdempotentAndReflectsNewServiceCharge() throws Exception {
        UUID standardId = roomTypeId("STANDARD");
        LocalDate checkIn = LocalDate.of(2026, 6, 24);
        LocalDate checkOut = LocalDate.of(2026, 6, 25);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(standardId, checkIn, checkOut, 1, List.of(), null);

        setClock(checkIn, LocalTime.of(14, 0));
        checkInReservation(resId);

        setClock(checkOut, LocalTime.of(11, 0));
        String recToken = login("letan01");

        int txCountBefore = countRows("payment_transactions");
        int invCountBefore = countRows("invoices");
        Map<String, Object> resRowBefore = jdbc.queryForMap("SELECT * FROM reservations WHERE reservation_id = ?", resId);

        JsonNode first = getInterimBalance(resId, recToken);
        JsonNode second = getInterimBalance(resId, recToken);

        assertThat(second).isEqualTo(first);
        assertThat(countRows("payment_transactions")).isEqualTo(txCountBefore);
        assertThat(countRows("invoices")).isEqualTo(invCountBefore);
        assertThat(jdbc.queryForMap("SELECT * FROM reservations WHERE reservation_id = ?", resId))
                .isEqualTo(resRowBefore);

        addServiceCharge(resId, "MINIBAR", "MB05", 1);

        JsonNode afterService = getInterimBalance(resId, recToken);
        assertThat(afterService.get("extraServicesTotal").longValue())
                .isEqualTo(first.get("extraServicesTotal").longValue() + 50000L);
        assertThat(afterService.get("totalAmount").longValue())
                .isEqualTo(first.get("totalAmount").longValue() + 55000L);
        assertThat(afterService.get("amountDue").longValue())
                .isEqualTo(first.get("amountDue").longValue() + 55000L);

        assertThat(countRows("payment_transactions")).isEqualTo(txCountBefore);
        assertThat(countRows("invoices")).isEqualTo(invCountBefore);
        assertThat(jdbc.queryForMap("SELECT * FROM reservations WHERE reservation_id = ?", resId))
                .isEqualTo(resRowBefore);
    }

    @Test
    void ts04_br87_02_invalidStatesReturn409AndUnknownIdReturns404() throws Exception {
        UUID standardId = roomTypeId("STANDARD");
        LocalDate checkIn = LocalDate.of(2026, 7, 1);
        LocalDate checkOut = LocalDate.of(2026, 7, 2);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID confirmedId = createNightlyReservation(standardId, checkIn, checkOut, 1, List.of(), null);
        String recToken = login("letan01");
        mvc.perform(get("/reservations/{id}/interim-balance", confirmedId).header("Authorization", recToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));

        UUID checkedOutId = createNightlyReservation(standardId, LocalDate.of(2026, 7, 4), LocalDate.of(2026, 7, 5), 1, List.of(), null);
        setClock(LocalDate.of(2026, 7, 4), LocalTime.of(14, 0));
        checkInReservation(checkedOutId);
        Instant checkedOutAt = setClock(LocalDate.of(2026, 7, 5), LocalTime.of(12, 0));
        jdbc.update("UPDATE reservations SET status = 'CHECKED_OUT', actual_check_out_time = ? WHERE reservation_id = ?",
                Timestamp.from(checkedOutAt), checkedOutId);
        recToken = login("letan01");
        mvc.perform(get("/reservations/{id}/interim-balance", checkedOutId).header("Authorization", recToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID cancelledId = createNightlyReservation(standardId, LocalDate.of(2026, 7, 7), LocalDate.of(2026, 7, 8), 1, List.of(), null);
        jdbc.update("UPDATE reservations SET status = 'CANCELLED', assigned_room_id = NULL, cancelled_at = ? WHERE reservation_id = ?",
                Timestamp.from(currentNow.get()), cancelledId);
        recToken = login("letan01");
        mvc.perform(get("/reservations/{id}/interim-balance", cancelledId).header("Authorization", recToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));

        mvc.perform(get("/reservations/{id}/interim-balance", UUID.randomUUID()).header("Authorization", recToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ENTITY_NOT_FOUND"));
    }

    @Test
    void ts04_br87_03_roleAuthorizationMatrix() throws Exception {
        UUID standardId = roomTypeId("STANDARD");
        LocalDate checkIn = LocalDate.of(2026, 7, 10);
        LocalDate checkOut = LocalDate.of(2026, 7, 11);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(standardId, checkIn, checkOut, 1, List.of(), null);
        setClock(checkIn, LocalTime.of(14, 0));
        checkInReservation(resId);

        setClock(checkOut, LocalTime.of(11, 0));
        mvc.perform(get("/reservations/{id}/interim-balance", resId).header("Authorization", login("letan01")))
                .andExpect(status().isOk());
        mvc.perform(get("/reservations/{id}/interim-balance", resId).header("Authorization", login("quanly01")))
                .andExpect(status().isOk());
        mvc.perform(get("/reservations/{id}/interim-balance", resId).header("Authorization", login("admin01")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/reservations/{id}/interim-balance", resId).header("Authorization", login("donphong01")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/reservations/{id}/interim-balance", resId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ts03_br11_01_lateCheckOutBoundaries() throws Exception {
        UUID standardId = roomTypeId("STANDARD");
        LocalDate checkIn = LocalDate.of(2026, 7, 15);
        LocalDate checkOut = LocalDate.of(2026, 7, 16);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(standardId, checkIn, checkOut, 1, List.of(), null);
        setClock(checkIn, LocalTime.of(14, 0));
        checkInReservation(resId);

        Object[][] cases = {
                {LocalTime.of(12, 0, 0), 0L},
                {LocalTime.of(12, 0, 1), 180000L},
                {LocalTime.of(15, 0, 0), 180000L},
                {LocalTime.of(15, 0, 1), 300000L},
                {LocalTime.of(18, 0, 0), 300000L},
                {LocalTime.of(18, 0, 1), 600000L}
        };
        for (Object[] c : cases) {
            setClock(checkOut, (LocalTime) c[0]);
            JsonNode body = getInterimBalance(resId, login("letan01"));
            assertThat(body.get("lateCheckOutSurcharge").longValue())
                    .as("lateCheckOutSurcharge at %s", c[0])
                    .isEqualTo((Long) c[1]);
        }
    }

    @Test
    void ts04_br55_01_snapshotIsolationAfterConfigAndPriceChanges() throws Exception {
        UUID deluxeId = roomTypeId("DELUXE");

        // Đơn 1: 2 đêm thường dùng voucher SALE10 (BR-40: voucher không áp chung đêm lễ)
        LocalDate checkIn1 = LocalDate.of(2026, 8, 1);
        LocalDate checkOut1 = LocalDate.of(2026, 8, 3);
        setClock(LocalDate.of(2026, 7, 20), LocalTime.of(10, 0));
        UUID resWithVoucher = createNightlyReservation(deluxeId, checkIn1, checkOut1, 2, List.of(), "SALE10");
        setClock(checkIn1, LocalTime.of(14, 0));
        checkInReservation(resWithVoucher);

        // Đơn 2: đêm 29/04 (thường) + đêm 30/04 (lễ 04-30), không voucher
        LocalDate checkIn2 = LocalDate.of(2026, 4, 29);
        LocalDate checkOut2 = LocalDate.of(2026, 5, 1);
        setClock(LocalDate.of(2026, 4, 20), LocalTime.of(10, 0));
        UUID resWithHoliday = createNightlyReservation(deluxeId, checkIn2, checkOut2, 2, List.of(), null);
        setClock(checkIn2, LocalTime.of(14, 0));
        checkInReservation(resWithHoliday);

        // Tính số dư X trước khi thay đổi cấu hình
        setClock(checkOut1, LocalTime.of(12, 0));
        String recToken = login("letan01");
        JsonNode beforeVoucher = getInterimBalance(resWithVoucher, recToken);
        assertThat(beforeVoucher.get("discount").longValue()).isEqualTo(200000L);

        setClock(checkOut2, LocalTime.of(12, 0));
        recToken = login("letan01");
        String mgrToken = login("quanly01");
        String admToken = login("admin01");
        JsonNode beforeHoliday = getInterimBalance(resWithHoliday, recToken);
        assertThat(beforeHoliday.get("holidaySurcharge").longValue()).isEqualTo(200000L);

        // 1. Quản lý đổi giá loại phòng DELUXE: 1.000.000 -> 1.500.000
        mvc.perform(put("/room-types/{id}", deluxeId)
                        .header("Authorization", mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", "DELUXE",
                                "maxCapacity", 3,
                                "baseNightlyRate", 1500000))))
                .andExpect(status().isOk());

        // 2. Admin đổi VAT 10 -> 8 và phí dịch vụ 5 -> 7
        mvc.perform(put("/config")
                        .header("Authorization", admToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "depositRatePercent", 30,
                                "serviceFeeRatePercent", 7,
                                "vatRatePercent", 8))))
                .andExpect(status().isOk());

        // 3. Quản lý sửa voucher SALE10: 10% -> 25%, trần 500.000
        mvc.perform(put("/vouchers/SALE10")
                        .header("Authorization", mgrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "code", "SALE10",
                                "type", "PERCENT",
                                "value", 25,
                                "maxDiscount", 500000,
                                "minNights", 2,
                                "validFrom", "2026-01-01",
                                "validTo", "2026-12-31"))))
                .andExpect(status().isOk());

        // 4. Admin xóa ngày lễ 04-30
        mvc.perform(delete("/holidays/04-30")
                        .header("Authorization", admToken))
                .andExpect(status().isNoContent());

        // Số dư xem lại phải bằng X từng trường (BR-55) cho cả hai đơn
        JsonNode afterHoliday = getInterimBalance(resWithHoliday, recToken);
        assertThat(afterHoliday).isEqualTo(beforeHoliday);

        setClock(checkOut1, LocalTime.of(12, 0));
        JsonNode afterVoucher = getInterimBalance(resWithVoucher, login("letan01"));
        assertThat(afterVoucher).isEqualTo(beforeVoucher);
    }

    @Test
    void ts04_br54_01_invoiceImmutableViaApiAndSql() throws Exception {
        UUID standardId = roomTypeId("STANDARD");
        LocalDate checkIn = LocalDate.of(2026, 7, 20);
        LocalDate checkOut = LocalDate.of(2026, 7, 21);

        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(standardId, checkIn, checkOut, 1, List.of(), null);
        Invoice saved = insertIssuedInvoiceViaDomainAdapter(resId);
        Map<String, Object> snapshotBefore = jdbc.queryForMap(
                "SELECT * FROM invoices WHERE invoice_id = ?", saved.getId());

        // 1. POST /invoices/{id}/pay -> 409 INVALID_OPERATION_STATE
        mvc.perform(post("/invoices/{id}/pay", saved.getId())
                        .header("Authorization", login("letan01"))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("amount", saved.getAmountDue()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));

        // 2. UPDATE invoices SET issued_at (cột không có CHECK) bằng JDBC -> trigger trg_invoice_immutable của V1 chặn, SQLSTATE 23514 (check_violation)
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE invoices SET issued_at = issued_at + interval '1 second' WHERE invoice_id = ?", saved.getId()))
                .isInstanceOf(DataAccessException.class)
                .satisfies(ex -> assertThat(extractSqlState(ex)).isEqualTo("23514"));

        // 3. DELETE FROM invoices bằng JDBC -> trigger trg_invoice_immutable của V1 chặn, SQLSTATE 23514 (check_violation)
        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM invoices WHERE invoice_id = ?", saved.getId()))
                .isInstanceOf(DataAccessException.class)
                .satisfies(ex -> assertThat(extractSqlState(ex)).isEqualTo("23514"));

        // Dòng hóa đơn giữ nguyên mọi cột
        Map<String, Object> snapshotAfter = jdbc.queryForMap(
                "SELECT * FROM invoices WHERE invoice_id = ?", saved.getId());
        assertThat(snapshotAfter).isEqualTo(snapshotBefore);
    }

    @Test
    void ts04_br54_04_getInvoiceByIdAndAuthorization() throws Exception {
        // ID không tồn tại -> 404
        String recToken = login("letan01");
        mvc.perform(get("/invoices/{id}", UUID.randomUUID()).header("Authorization", recToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ENTITY_NOT_FOUND"));

        // Tạo 1 hóa đơn ISSUED thật
        UUID standardId = roomTypeId("STANDARD");
        setClock(LocalDate.of(2026, 6, 1), LocalTime.of(10, 0));
        UUID resId = createNightlyReservation(standardId, LocalDate.of(2026, 7, 25), LocalDate.of(2026, 7, 26), 1, List.of(), null);
        Invoice saved = insertIssuedInvoiceViaDomainAdapter(resId);

        // Lễ tân -> 200 với đủ breakdown 15 trường tiền + status + issuedAt
        recToken = login("letan01");
        mvc.perform(get("/invoices/{id}", saved.getId()).header("Authorization", recToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(saved.getId().toString()))
                .andExpect(jsonPath("$.reservationId").value(resId.toString()))
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.roomCharge").value(600000))
                .andExpect(jsonPath("$.holidaySurcharge").value(0))
                .andExpect(jsonPath("$.earlyCheckInSurcharge").value(0))
                .andExpect(jsonPath("$.lateCheckOutSurcharge").value(0))
                .andExpect(jsonPath("$.extraAdultSurcharge").value(0))
                .andExpect(jsonPath("$.extraChildSurcharge").value(0))
                .andExpect(jsonPath("$.discount").value(0))
                .andExpect(jsonPath("$.serviceFeeBase").value(600000))
                .andExpect(jsonPath("$.serviceFee").value(30000))
                .andExpect(jsonPath("$.extraServicesTotal").value(0))
                .andExpect(jsonPath("$.taxableAmount").value(630000))
                .andExpect(jsonPath("$.vatAmount").value(63000))
                .andExpect(jsonPath("$.totalAmount").value(693000))
                .andExpect(jsonPath("$.depositPaid").value(180000))
                .andExpect(jsonPath("$.amountDue").value(513000))
                .andExpect(jsonPath("$.issuedAt").value(saved.getIssuedAt().toString()));

        // Admin -> 403
        mvc.perform(get("/invoices/{id}", saved.getId()).header("Authorization", login("admin01")))
                .andExpect(status().isForbidden());
    }

    // --- Helpers ---

    private Instant setClock(LocalDate date, LocalTime time) {
        Instant instant = ZonedDateTime.of(date, time, ClockProvider.ZONE_VN).toInstant();
        currentNow.set(instant);
        return instant;
    }

    private String login(String username) throws Exception {
        MvcResult r = mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
    }

    private UUID roomTypeId(String name) {
        return jdbc.queryForObject(
                "SELECT room_type_id FROM room_types WHERE room_type_name = ?", UUID.class, name);
    }

    private void loadQaFixtures() {
        jdbc.execute("""
                INSERT INTO room_types (room_type_name, max_capacity, base_nightly_rate)
                SELECT v.name, v.capacity, v.rate
                FROM (VALUES ('QA_B', 2,  770000),
                             ('QA_D', 2, 1234570),
                             ('QA_E', 2,  800000)) AS v(name, capacity, rate)
                WHERE NOT EXISTS (SELECT 1 FROM room_types t WHERE t.room_type_name = v.name)
                """);
        jdbc.execute("""
                INSERT INTO rooms (room_number, room_type_id)
                SELECT v.num, t.room_type_id
                FROM (VALUES ('QAB1', 'QA_B'), ('QAD1', 'QA_D'), ('QAE1', 'QA_E')) AS v(num, type_name)
                JOIN room_types t ON t.room_type_name = v.type_name
                WHERE NOT EXISTS (SELECT 1 FROM rooms r WHERE r.room_number = v.num AND NOT r.deleted)
                """);
        jdbc.execute("""
                INSERT INTO vouchers (code, type, value, max_discount, min_nights, valid_from, valid_to) VALUES
                    ('QAFIX570K', 'FIXED',  570000.00, NULL, 1, DATE '2026-01-01', DATE '2027-12-31'),
                    ('QAFIX1M',   'FIXED', 1000000.00, NULL, 1, DATE '2026-01-01', DATE '2027-12-31')
                ON CONFLICT (code) DO NOTHING
                """);
    }

    private UUID createNightlyReservation(
            UUID roomTypeId,
            LocalDate checkIn,
            LocalDate checkOut,
            int adults,
            List<String> childBirthDates,
            String voucherCode) throws Exception {
        String key = UUID.randomUUID().toString();
        createdIdempotencyKeys.add(key);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("roomTypeId", roomTypeId.toString());
        payload.put("bookingType", "NIGHTLY");
        payload.put("guestName", "Nguyễn Văn Khách");
        payload.put("guestPhone", "0901234567");
        payload.put("guestEmail", "khach@hms.vn");
        payload.put("vipGuest", false);
        payload.put("adultCount", adults);
        payload.put("childBirthDates", childBirthDates);
        payload.put("checkInDate", checkIn.toString());
        payload.put("checkOutDate", checkOut.toString());
        if (voucherCode != null) {
            payload.put("voucherCode", voucherCode);
        }

        MvcResult r = mvc.perform(post("/reservations")
                        .header("Authorization", login("letan01"))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(payload)))
                .andReturn();
        assertThat(r.getResponse().getStatus())
                .as("POST /reservations response: %s", r.getResponse().getContentAsString())
                .isEqualTo(201);
        UUID resId = UUID.fromString(json.readTree(r.getResponse().getContentAsByteArray()).get("id").asText());
        createdReservationIds.add(resId);
        return resId;
    }

    private UUID createHourlyReservation(
            UUID roomTypeId,
            LocalDate stayDate,
            LocalTime startTime,
            int durationHours,
            int adults) throws Exception {
        String key = UUID.randomUUID().toString();
        createdIdempotencyKeys.add(key);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("roomTypeId", roomTypeId.toString());
        payload.put("bookingType", "HOURLY");
        payload.put("guestName", "Trần Thị Giờ");
        payload.put("guestPhone", "0909876543");
        payload.put("guestEmail", "gio@hms.vn");
        payload.put("vipGuest", false);
        payload.put("adultCount", adults);
        payload.put("childBirthDates", List.of());
        payload.put("checkInDate", stayDate.toString());
        payload.put("hourlyStartTime", startTime.toString());
        payload.put("hourlyDurationHours", durationHours);

        MvcResult r = mvc.perform(post("/reservations")
                        .header("Authorization", login("letan01"))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(payload)))
                .andReturn();
        assertThat(r.getResponse().getStatus())
                .as("POST /reservations response: %s", r.getResponse().getContentAsString())
                .isEqualTo(201);
        UUID resId = UUID.fromString(json.readTree(r.getResponse().getContentAsByteArray()).get("id").asText());
        createdReservationIds.add(resId);
        return resId;
    }

    private void checkInReservation(UUID resId) throws Exception {
        UUID roomId = jdbc.queryForObject("""
                SELECT rm.room_id
                FROM rooms rm
                JOIN reservations r ON r.room_type_id = rm.room_type_id
                WHERE r.reservation_id = ? AND rm.status = 'AVAILABLE' AND NOT rm.deleted
                ORDER BY rm.room_number
                LIMIT 1
                """, UUID.class, resId);
        String key = UUID.randomUUID().toString();
        createdIdempotencyKeys.add(key);
        MvcResult res = mvc.perform(post("/reservations/{id}/check-in", resId)
                        .header("Authorization", login("letan01"))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomId", roomId.toString()))))
                .andReturn();
        assertThat(res.getResponse().getStatus())
                .as("POST /reservations/%s/check-in response: %s", resId, res.getResponse().getContentAsString())
                .isEqualTo(200);
        assertThat(json.readTree(res.getResponse().getContentAsByteArray()).get("status").asText())
                .isEqualTo("CHECKED_IN");
    }

    private void addServiceCharge(UUID resId, String serviceType, String itemCode, int quantity) throws Exception {
        mvc.perform(post("/reservations/{id}/services", resId)
                        .header("Authorization", login("letan01"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "serviceType", serviceType,
                                "itemCode", itemCode,
                                "quantity", quantity))))
                .andExpect(status().isCreated());
    }

    private JsonNode getInterimBalance(UUID resId, String bearerToken) throws Exception {
        MvcResult r = mvc.perform(get("/reservations/{id}/interim-balance", resId)
                        .header("Authorization", bearerToken))
                .andExpect(status().isOk())
                .andReturn();
        return json.readTree(r.getResponse().getContentAsByteArray());
    }

    private Invoice insertIssuedInvoiceViaDomainAdapter(UUID resId) {
        UUID clerkId = jdbc.queryForObject("SELECT user_id FROM users WHERE username = 'letan01'", UUID.class);
        UUID invoiceId = UUID.randomUUID();
        createdInvoiceIds.add(invoiceId);
        InvoiceDraft draft = new InvoiceDraft(
                resId,
                BigDecimal.valueOf(600000),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.valueOf(600000),
                BigDecimal.valueOf(30000),
                BigDecimal.ZERO,
                BigDecimal.valueOf(630000),
                BigDecimal.valueOf(63000),
                BigDecimal.valueOf(693000),
                BigDecimal.valueOf(180000),
                BigDecimal.valueOf(513000)
        );
        Invoice invoice = Invoice.issueFrom(invoiceId, draft, clerkId, Instant.parse("2026-07-21T05:00:00Z"));
        return domainInvoiceRepo.save(invoice);
    }

    private int countRows(String table) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return n == null ? 0 : n;
    }

    private static String extractSqlState(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sqlEx && sqlEx.getSQLState() != null) {
                return sqlEx.getSQLState();
            }
            cur = cur.getCause();
        }
        return null;
    }

    private static void assertBalance(
            JsonNode b,
            UUID reservationId,
            Instant asOf,
            long roomCharge,
            long holidaySurcharge,
            long earlyCheckInSurcharge,
            long lateCheckOutSurcharge,
            long extraAdultSurcharge,
            long extraChildSurcharge,
            long discount,
            long serviceFeeBase,
            long serviceFee,
            long extraServicesTotal,
            long taxableAmount,
            long vatAmount,
            long totalAmount,
            long depositPaid,
            long amountDue) {
        assertThat(b.get("reservationId").asText()).isEqualTo(reservationId.toString());
        assertThat(Instant.parse(b.get("asOf").asText())).isEqualTo(asOf);
        assertThat(b.get("roomCharge").longValue()).isEqualTo(roomCharge);
        assertThat(b.get("holidaySurcharge").longValue()).isEqualTo(holidaySurcharge);
        assertThat(b.get("earlyCheckInSurcharge").longValue()).isEqualTo(earlyCheckInSurcharge);
        assertThat(b.get("lateCheckOutSurcharge").longValue()).isEqualTo(lateCheckOutSurcharge);
        assertThat(b.get("extraAdultSurcharge").longValue()).isEqualTo(extraAdultSurcharge);
        assertThat(b.get("extraChildSurcharge").longValue()).isEqualTo(extraChildSurcharge);
        assertThat(b.get("discount").longValue()).isEqualTo(discount);
        assertThat(b.get("serviceFeeBase").longValue()).isEqualTo(serviceFeeBase);
        assertThat(b.get("serviceFee").longValue()).isEqualTo(serviceFee);
        assertThat(b.get("extraServicesTotal").longValue()).isEqualTo(extraServicesTotal);
        assertThat(b.get("taxableAmount").longValue()).isEqualTo(taxableAmount);
        assertThat(b.get("vatAmount").longValue()).isEqualTo(vatAmount);
        assertThat(b.get("totalAmount").longValue()).isEqualTo(totalAmount);
        assertThat(b.get("depositPaid").longValue()).isEqualTo(depositPaid);
        assertThat(b.get("amountDue").longValue()).isEqualTo(amountDue);
    }
}
