package com.team12.hms.qa;

import com.fasterxml.jackson.databind.JsonNode;
import com.team12.hms.application.service.NoShowScanner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 báo cáo doanh thu, tiền hoàn và cọc mất (TS07-BR122-01, TS07-BR122-02).
 * Đọc trực tiếp ví dụ A và C từ {@code money_oracles.json}, chạy qua API rồi gọi {@code GET /reports/revenue}.
 */
class Qa02Ts07ReportOracleTest extends Qa02IntegrationBase {

    @Autowired DataSource dataSource;
    @Autowired NoShowScanner noShowScanner;

    private JsonNode oracles;

    private static Path resolveQaPath(String relative) {
        Path fromBackend = Path.of("..", "e2e-tests", "qa", relative).normalize();
        if (Files.exists(fromBackend)) return fromBackend;
        return Path.of("e2e-tests", "qa", relative).normalize();
    }

    @BeforeEach
    void loadFixtures() throws Exception {
        oracles = json.readTree(resolveQaPath("oracles/money_oracles.json").toFile());
        try (Connection conn = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new FileSystemResource(resolveQaPath("fixtures/money_reference_data.sql")));
        }
    }

    @Test
    @DisplayName("TS07-BR122-01: Doanh thu A=4.147.000, C doanh thu 0 & hoàn 300.000, biên 23:59:59 và 00:00:00 theo ngày check-out")
    void ts07_br122_01_revenueExamplesAAndCAndCheckoutDateBoundary() throws Exception {
        JsonNode oracleA = findInvoiceOracle("A");
        JsonNode oracleC = findInvoiceOracle("C");
        long expectedRevA = oracleA.get("expected").get("total").asLong();          // 4.147.000
        long expectedDueA = oracleA.get("expected").get("amountDue").asLong();      // 3.247.000
        long expectedRevC = oracleC.get("expected").get("total").asLong();          // 0
        long expectedDueC = oracleC.get("expected").get("amountDue").asLong();      // -300.000
        long expectedRefundC = Math.abs(expectedDueC);                              // 300.000

        // Chọn một kỳ riêng biệt (tháng 03/2026) không trùng dữ liệu của test khác
        LocalDate bookDay = LocalDate.of(2026, 3, 1);
        LocalDate dayAOut = LocalDate.of(2026, 3, 13); // A: 10/03 -> 13/03 (3 đêm)
        LocalDate dayCOut = LocalDate.of(2026, 3, 16); // C: 15/03 -> 16/03 (1 đêm)
        LocalDate dayBnd1 = LocalDate.of(2026, 3, 20); // check-out 23:59:59 ngày 20/03
        LocalDate dayBnd2 = LocalDate.of(2026, 3, 21); // check-out 00:00:00 ngày 21/03

        UUID deluxeId = roomTypeIdByName("DELUXE");
        UUID roomA = createRoomSql(deluxeId, "AVAILABLE");
        UUID roomC = createRoomSql(deluxeId, "AVAILABLE");

        // --- Ví dụ A ---
        setClock(bookDay, LocalTime.of(9, 0));
        String clerk = login("letan01");
        Map<String, Object> bodyA = new LinkedHashMap<>();
        bodyA.put("roomTypeId", deluxeId.toString());
        bodyA.put("bookingType", "NIGHTLY");
        bodyA.put("guestName", "Report A");
        bodyA.put("guestPhone", "0901234567");
        bodyA.put("adultCount", 2);
        bodyA.put("childBirthDates", List.of(LocalDate.of(2026, 3, 10).minusYears(8).toString()));
        bodyA.put("checkInDate", "2026-03-10");
        bodyA.put("checkOutDate", dayAOut.toString());
        bodyA.put("voucherCode", "SALE10");
        UUID resA = createRes(clerk, bodyA);

        setClock(LocalDate.of(2026, 3, 10), LocalTime.of(14, 0));
        clerk = login("letan01");
        checkIn(clerk, resA, roomA);
        mvc.perform(post("/reservations/{id}/services", resA).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB05\",\"quantity\":2}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/reservations/{id}/services", resA).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"LD01\",\"quantity\":4}"))
                .andExpect(status().isCreated());

        setClock(dayAOut, LocalTime.of(14, 0));
        clerk = login("letan01");
        checkOut(clerk, resA, expectedDueA);

        // --- Ví dụ C ---
        setClock(bookDay, LocalTime.of(9, 0));
        clerk = login("letan01");
        Map<String, Object> bodyC = new LinkedHashMap<>();
        bodyC.put("roomTypeId", deluxeId.toString());
        bodyC.put("bookingType", "NIGHTLY");
        bodyC.put("guestName", "Report C");
        bodyC.put("guestPhone", "0901234567");
        bodyC.put("adultCount", 1);
        bodyC.put("checkInDate", "2026-03-15");
        bodyC.put("checkOutDate", dayCOut.toString());
        bodyC.put("voucherCode", "QAFIX1M");
        UUID resC = createRes(clerk, bodyC);

        setClock(LocalDate.of(2026, 3, 15), LocalTime.of(14, 0));
        clerk = login("letan01");
        checkIn(clerk, resC, roomC);

        setClock(dayCOut, LocalTime.of(12, 0));
        clerk = login("letan01");
        checkOut(clerk, resC, expectedDueC);

        // Kiểm báo cáo doanh thu ngày A và ngày C
        String manager = login("quanly01");
        JsonNode repA = getRevenue(manager, dayAOut, dayAOut);
        assertThat(repA.get("totalRevenue").asLong()).isEqualTo(expectedRevA);
        assertThat(repA.get("totalRefunds").asLong()).isZero();

        JsonNode repC = getRevenue(manager, dayCOut, dayCOut);
        assertThat(repC.get("totalRevenue").asLong()).isEqualTo(expectedRevC);
        assertThat(repC.get("totalRefunds").asLong()).isEqualTo(expectedRefundC);

        // --- Biên check-out 23:59:59 ngày 20/03 và 00:00:00 ngày 21/03 ---
        UUID rtBnd = createRoomTypeSql("R122B", 600000, 2);
        UUID rm1 = createRoomSql(rtBnd, "OCCUPIED");
        UUID rm2 = createRoomSql(rtBnd, "OCCUPIED");
        UUID clerkId = userId("letan01");
        // Đơn 1: checkOutDate = 20/03, trả phòng thực tế lúc 23:59:59 ngày 20/03 (trễ >18:00 -> +100% = 600k -> feeBase 1.2M -> fee 60k -> tax 1.26M -> vat 126k -> total 1.386.000, cọc 180k -> due 1.206.000)
        UUID resBnd1 = createCheckedInReservationSql(rtBnd, rm1, clerkId, dayBnd1.minusDays(1), dayBnd1,
                dayBnd1.minusDays(1).atTime(14, 0).atZone(ZONE_VN).toInstant(), 600000, 180000, 180000);
        // Đơn 2: checkOutDate = 21/03, trả phòng thực tế lúc 00:00:00 ngày 21/03 (trước 12:00 -> trễ 0 -> total 693.000, cọc 180k -> due 513.000)
        UUID resBnd2 = createCheckedInReservationSql(rtBnd, rm2, clerkId, dayBnd2.minusDays(1), dayBnd2,
                dayBnd2.minusDays(1).atTime(14, 0).atZone(ZONE_VN).toInstant(), 600000, 180000, 180000);

        setClock(dayBnd1, LocalTime.of(23, 59, 59));
        checkOut(login("letan01"), resBnd1, 1206000);
        setClock(dayBnd2, LocalTime.of(0, 0, 0));
        checkOut(login("letan01"), resBnd2, 513000);

        manager = login("quanly01");
        assertThat(getRevenue(manager, dayBnd1, dayBnd1).get("totalRevenue").asLong()).isEqualTo(1386000L);
        assertThat(getRevenue(manager, dayBnd2, dayBnd2).get("totalRevenue").asLong()).isEqualTo(693000L);

        DbInvariants.assertNone(jdbc, "TS07 BR122-01");
    }

    @Test
    @DisplayName("TS07-BR122-02: No-show cọc 180.000 + hủy H∈[12,24) cọc 180.000 -> doanh thu 0, hoàn 90.000, cọc mất 270.000")
    void ts07_br122_02_noShowAndPartialCancelForfeitedDeposits() throws Exception {
        // Kỳ riêng biệt (tháng 02/2026) để không lẫn dữ liệu
        LocalDate bookDay = LocalDate.of(2026, 2, 1);
        LocalDate stayDay = LocalDate.of(2026, 2, 10);
        LocalDate eventDay = LocalDate.of(2026, 2, 11); // 12:00 ngày 11/02 cho no-show; 14:00 ngày 10/02 - 13h = 01:00 ngày 10/02 cho hủy hoàn 50%

        UUID rt = createRoomTypeSql("R122_02", 600000, 2);
        createRoomSql(rt, "AVAILABLE");
        createRoomSql(rt, "AVAILABLE");

        setClock(bookDay, LocalTime.of(9, 0));
        String clerk = login("letan01");
        Map<String, Object> baseBody = new LinkedHashMap<>();
        baseBody.put("roomTypeId", rt.toString());
        baseBody.put("bookingType", "NIGHTLY");
        baseBody.put("guestName", "Forfeit Guest");
        baseBody.put("guestPhone", "0901234567");
        baseBody.put("adultCount", 1);
        baseBody.put("checkInDate", stayDay.toString());
        baseBody.put("checkOutDate", stayDay.plusDays(1).toString());

        UUID resNoShow = createRes(clerk, baseBody);
        UUID resCancelHalf = createRes(clerk, baseBody);

        // Hủy đơn 2 lúc 01:00 ngày 10/02 (H = 13h -> hoàn 50% = 90.000, mất cọc 90.000)
        setClock(stayDay, LocalTime.of(1, 0));
        clerk = login("letan01");
        mvc.perform(post("/reservations/{id}/cancel", resCancelHalf)
                        .header("Authorization", clerk).header("Idempotency-Key", newKey()))
                .andExpect(status().isOk());

        // Đánh dấu no-show đơn 1 lúc 12:00 ngày 11/02 (mất 100% cọc = 180.000)
        setClock(eventDay, LocalTime.of(12, 0));
        noShowScanner.scanOnce();

        String manager = login("quanly01");
        JsonNode rep = getRevenue(manager, stayDay, eventDay);
        assertThat(rep.get("totalRevenue").asLong()).isZero();
        assertThat(rep.get("totalRefunds").asLong()).isEqualTo(90000L);
        assertThat(rep.get("totalForfeitedDeposits").asLong()).isEqualTo(270000L);

        DbInvariants.assertNone(jdbc, "TS07 BR122-02");
    }

    private JsonNode findInvoiceOracle(String id) {
        for (JsonNode n : oracles.get("invoices")) {
            if (id.equals(n.get("id").asText())) return n;
        }
        throw new IllegalArgumentException("Missing oracle " + id);
    }

    private UUID createRes(String clerk, Map<String, Object> body) throws Exception {
        MvcResult r = mvc.perform(post("/reservations")
                        .header("Authorization", clerk).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(json.readTree(r.getResponse().getContentAsByteArray()).get("id").asText());
    }

    private void checkIn(String clerk, UUID resId, UUID roomId) throws Exception {
        mvc.perform(post("/reservations/{id}/check-in", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomId", roomId.toString()))))
                .andExpect(status().isOk());
    }

    private void checkOut(String clerk, UUID resId, long amountDue) throws Exception {
        mvc.perform(post("/reservations/{id}/check-out", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("paymentAmount", amountDue))))
                .andExpect(status().isOk());
    }

    private JsonNode getRevenue(String manager, LocalDate from, LocalDate to) throws Exception {
        MvcResult r = mvc.perform(get("/reports/revenue")
                        .header("Authorization", manager)
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsByteArray());
    }
}
