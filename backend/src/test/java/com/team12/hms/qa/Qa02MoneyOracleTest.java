package com.team12.hms.qa;

import com.fasterxml.jackson.databind.JsonNode;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 Money Oracle Test (TS04-BR50-01, TS04-BR84-01, TS04-BR85-01, TS04-BR85-02, TS03-BR10-01, TS03-BR11-01, TS02-BR21-01).
 * Đọc trực tiếp {@code ../e2e-tests/qa/oracles/money_oracles.json} và nạp {@code money_reference_data.sql}.
 * Không chép số kỳ vọng vào code, không gọi BillingService để tự tính lại.
 */
class Qa02MoneyOracleTest extends Qa02IntegrationBase {

    @Autowired
    DataSource dataSource;

    private JsonNode oracles;

    private static Path resolveQaPath(String relative) {
        Path fromBackend = Path.of("..", "e2e-tests", "qa", relative).normalize();
        if (Files.exists(fromBackend)) return fromBackend;
        return Path.of("e2e-tests", "qa", relative).normalize();
    }

    @BeforeEach
    void loadOracleAndReferenceData() throws Exception {
        oracles = json.readTree(resolveQaPath("oracles/money_oracles.json").toFile());
        try (Connection conn = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new FileSystemResource(resolveQaPath("fixtures/money_reference_data.sql")));
        }
    }

    @Test
    @DisplayName("Money Oracles A–E [TS04-BR50-01, TS04-BR84-01, TS04-BR85-02] Đủ 15 khoản, nhánh BR-84 và I1–I8")
    void invoicesAtoEMatchMoneyOraclesJson() throws Exception {
        JsonNode invoicesNode = oracles.get("invoices");
        assertThat(invoicesNode).hasSize(5);

        LocalDate baseStayDate = LocalDate.of(2026, 9, 10); // không trùng ngày lễ, trong hạn SALE10 (2026)

        for (int idx = 0; idx < invoicesNode.size(); idx++) {
            JsonNode tc = invoicesNode.get(idx);
            String id = tc.get("id").asText();
            String branch = tc.get("nhanh_BR84").asText();
            JsonNode input = tc.get("input");
            JsonNode expected = tc.get("expected");

            // Chọn loại phòng và phòng riêng (tạo thêm 1 phòng sạch cho loại tương ứng để tránh đụng phòng)
            String roomTypeName = switch (id) {
                case "A", "C" -> "DELUXE";
                case "B" -> "QA_B";
                case "D" -> "QA_D";
                case "E" -> "QA_E";
                default -> throw new IllegalArgumentException("Unknown invoice oracle: " + id);
            };
            String voucherCode = switch (id) {
                case "A" -> "SALE10";
                case "B" -> "QAFIX570K";
                case "C" -> "QAFIX1M";
                default -> null;
            };

            UUID rtId = roomTypeIdByName(roomTypeName);
            UUID roomId = createRoomSql(rtId, "AVAILABLE");
            LocalDate checkInDate = baseStayDate.plusDays(idx * 5L);
            boolean isNightly = "NIGHTLY".equals(input.get("type").asText());

            // 1. Tạo đơn qua API
            setClock(LocalDate.of(2026, 9, 1), LocalTime.of(9, 0));
            String clerk = login("letan01");

            Map<String, Object> createBody = new LinkedHashMap<>();
            createBody.put("roomTypeId", rtId.toString());
            createBody.put("bookingType", input.get("type").asText());
            createBody.put("guestName", "Oracle Guest " + id);
            createBody.put("guestPhone", "0901234567");
            createBody.put("vipGuest", input.has("vip") && input.get("vip").asBoolean());
            createBody.put("adultCount", input.get("adults").asInt());
            int child6to11 = input.get("children6to11").asInt();
            if (child6to11 > 0) {
                List<String> dobs = new ArrayList<>();
                for (int c = 0; c < child6to11; c++) {
                    dobs.add(checkInDate.minusYears(8).toString());
                }
                createBody.put("childBirthDates", dobs);
            }
            createBody.put("checkInDate", checkInDate.toString());
            LocalDate checkOutDate;
            if (isNightly) {
                int nights = input.get("nights").asInt();
                checkOutDate = checkInDate.plusDays(nights);
                createBody.put("checkOutDate", checkOutDate.toString());
            } else {
                checkOutDate = checkInDate;
                createBody.put("hourlyStartTime", "10:00");
                createBody.put("hourlyDurationHours", input.get("hours").asInt());
            }
            if (voucherCode != null) {
                createBody.put("voucherCode", voucherCode);
            }

            MvcResult createRes = mvc.perform(post("/reservations")
                            .header("Authorization", clerk)
                            .header("Idempotency-Key", newKey())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(createBody)))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID resId = UUID.fromString(json.readTree(createRes.getResponse().getContentAsByteArray()).get("id").asText());

            // 2. Check-in đúng giờ từ input
            LocalTime checkInTime = isNightly ? LocalTime.parse(input.get("checkIn").asText()) : LocalTime.of(10, 0);
            setClock(checkInDate, checkInTime);
            clerk = login("letan01");
            mvc.perform(post("/reservations/{id}/check-in", resId)
                            .header("Authorization", clerk)
                            .header("Idempotency-Key", newKey())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("roomId", roomId.toString()))))
                    .andExpect(status().isOk());

            // 3. Ghi dịch vụ nếu có
            for (JsonNode svc : input.get("services")) {
                int qty = svc.get(0).asInt();
                long unitPrice = svc.get(1).asLong();
                String itemCode = unitPrice == 50000L ? "MB05" : unitPrice == 25000L ? "LD01" : "MB01";
                mvc.perform(post("/reservations/{id}/services", resId)
                                .header("Authorization", clerk)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("itemCode", itemCode, "quantity", qty))))
                        .andExpect(status().isCreated());
            }

            // 4. Đặt đồng hồ check-out và xem số dư tạm
            LocalTime checkOutTime = isNightly ? LocalTime.parse(input.get("checkOut").asText()) : LocalTime.of(10, 0).plusHours(input.get("hours").asInt());
            setClock(checkOutDate, checkOutTime);
            clerk = login("letan01");

            MvcResult interimRes = mvc.perform(get("/reservations/{id}/interim-balance", resId)
                            .header("Authorization", clerk))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode interimJson = json.readTree(interimRes.getResponse().getContentAsByteArray());
            assertThat(interimJson.get("totalAmount").asLong())
                    .as("Ví dụ %s: interim totalAmount", id).isEqualTo(expected.get("total").asLong());
            assertThat(interimJson.get("amountDue").asLong())
                    .as("Ví dụ %s: interim amountDue", id).isEqualTo(expected.get("amountDue").asLong());

            // 5. Check-out qua API
            String coKey = newKey();
            long expectedAmountDue = expected.get("amountDue").asLong();
            MvcResult coRes = mvc.perform(post("/reservations/{id}/check-out", resId)
                            .header("Authorization", clerk)
                            .header("Idempotency-Key", coKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("paymentAmount", expectedAmountDue))))
                    .andExpect(status().isOk())
                    .andReturn();
            UUID invoiceId = UUID.fromString(json.readTree(coRes.getResponse().getContentAsByteArray()).get("invoiceId").asText());

            // 6. Đọc hóa đơn qua GET /invoices/{id} và đối chiếu đủ 15 khoản
            MvcResult invRes = mvc.perform(get("/invoices/{id}", invoiceId).header("Authorization", clerk))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode inv = json.readTree(invRes.getResponse().getContentAsByteArray());

            assertThat(inv.get("roomCharge").asLong()).as("Ví dụ %s roomCharge", id).isEqualTo(expected.get("roomCharge").asLong());
            assertThat(inv.get("holidaySurcharge").asLong()).as("Ví dụ %s holiday", id).isEqualTo(expected.get("holiday").asLong());
            assertThat(inv.get("earlyCheckInSurcharge").asLong()).as("Ví dụ %s early", id).isEqualTo(expected.get("early").asLong());
            assertThat(inv.get("lateCheckOutSurcharge").asLong()).as("Ví dụ %s late", id).isEqualTo(expected.get("late").asLong());
            assertThat(inv.get("extraAdultSurcharge").asLong()).as("Ví dụ %s extraAdult", id).isEqualTo(expected.get("extraAdult").asLong());
            assertThat(inv.get("extraChildSurcharge").asLong()).as("Ví dụ %s extraChild", id).isEqualTo(expected.get("extraChild").asLong());
            assertThat(inv.get("discount").asLong()).as("Ví dụ %s discount", id).isEqualTo(expected.get("discount").asLong());
            assertThat(inv.get("serviceFeeBase").asLong()).as("Ví dụ %s serviceFeeBase", id).isEqualTo(expected.get("serviceFeeBase").asLong());
            assertThat(inv.get("serviceFee").asLong()).as("Ví dụ %s serviceFee", id).isEqualTo(expected.get("serviceFee").asLong());
            assertThat(inv.get("extraServicesTotal").asLong()).as("Ví dụ %s services", id).isEqualTo(expected.get("services").asLong());
            assertThat(inv.get("taxableAmount").asLong()).as("Ví dụ %s taxable", id).isEqualTo(expected.get("taxable").asLong());
            assertThat(inv.get("vatAmount").asLong()).as("Ví dụ %s vat", id).isEqualTo(expected.get("vat").asLong());
            assertThat(inv.get("totalAmount").asLong()).as("Ví dụ %s total", id).isEqualTo(expected.get("total").asLong());
            assertThat(inv.get("depositPaid").asLong()).as("Ví dụ %s depositPaid", id).isEqualTo(expected.get("depositPaid").asLong());
            assertThat(inv.get("amountDue").asLong()).as("Ví dụ %s amountDue", id).isEqualTo(expected.get("amountDue").asLong());

            // 7. Kiểm nhánh gateway theo nhanh_BR84
            switch (branch) {
                case "THU" -> {
                    assertThat(chargeCallsForKey(coKey)).as("Ví dụ %s: gọi gateway thu 1 lần", id).isEqualTo(1);
                    assertThat(refundCallsForKey(coKey)).isZero();
                    assertThat(jdbc.queryForObject(
                            "SELECT amount FROM payment_transactions WHERE idempotency_key = ? AND type = 'CHECKOUT_CHARGE' AND status = 'SUCCEEDED'",
                            Long.class, coKey)).isEqualTo(expectedAmountDue);
                }
                case "KHONG_GOI_GATEWAY" -> {
                    assertThat(chargeCallsForKey(coKey)).as("Ví dụ %s: không gọi gateway", id).isZero();
                    assertThat(refundCallsForKey(coKey)).isZero();
                    assertThat(count("SELECT COUNT(*) FROM payment_transactions WHERE reservation_id = ? AND type LIKE 'CHECKOUT%'", resId))
                            .isZero();
                }
                case "HOAN" -> {
                    assertThat(refundCallsForKey(coKey)).as("Ví dụ %s: gọi gateway hoàn 1 lần", id).isEqualTo(1);
                    assertThat(chargeCallsForKey(coKey)).isZero();
                    assertThat(jdbc.queryForObject(
                            "SELECT amount FROM payment_transactions WHERE idempotency_key = ? AND type = 'CHECKOUT_REFUND' AND status = 'SUCCEEDED'",
                            Long.class, coKey)).isEqualTo(Math.abs(expectedAmountDue));
                }
                default -> throw new IllegalArgumentException(branch);
            }

            DbInvariants.assertNone(jdbc, "Money Oracle " + id);
        }
    }

    @Test
    @DisplayName("Money Boundaries API [TS03-BR10-01, TS03-BR11-01, TS02-BR21-01, TS04-BR85-01] Biên check-in sớm, check-out trễ, hoàn hủy và số tiền thanh toán")
    void apiObservableMoneyBoundariesMatchOracles() throws Exception {
        JsonNode boundaries = oracles.get("boundaries");
        UUID clerkId = userId("letan01");
        java.util.Set<String> checkedApiFns = new java.util.LinkedHashSet<>();

        // 1. Biên phụ thu check-in sớm (BR-10) và check-out trễ (BR-11) và hoàn hủy (BR-21) từ JSON
        for (JsonNode b : boundaries) {
            String fn = b.get("fn").asText();
            if ("early".equals(fn)) {
                checkedApiFns.add(fn);
                long rate = b.get("args").get(0).asLong();
                LocalTime at = LocalTime.parse(b.get("args").get(1).asText());
                long expectedEarly = b.get("expected").asLong();

                UUID rt = createRoomTypeSql("EARLY", rate, 2);
                UUID room = createRoomSql(rt, "AVAILABLE");
                LocalDate inDate = LocalDate.of(2026, 10, 5);
                setClock(LocalDate.of(2026, 10, 1), LocalTime.of(9, 0));
                String clerk = login("letan01");

                MvcResult created = mvc.perform(post("/reservations")
                                .header("Authorization", clerk).header("Idempotency-Key", newKey())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of(
                                        "roomTypeId", rt.toString(), "bookingType", "NIGHTLY",
                                        "guestName", "Early BVA", "guestPhone", "0901234567",
                                        "adultCount", 1, "checkInDate", inDate.toString(),
                                        "checkOutDate", inDate.plusDays(1).toString()))))
                        .andExpect(status().isCreated()).andReturn();
                UUID resId = UUID.fromString(json.readTree(created.getResponse().getContentAsByteArray()).get("id").asText());

                setClock(inDate, at);
                clerk = login("letan01");
                mvc.perform(post("/reservations/{id}/check-in", resId)
                                .header("Authorization", clerk).header("Idempotency-Key", newKey())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomId", room.toString()))))
                        .andExpect(status().isOk());

                setClock(inDate.plusDays(1), LocalTime.of(12, 0));
                clerk = login("letan01");
                mvc.perform(get("/reservations/{id}/interim-balance", resId).header("Authorization", clerk))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.earlyCheckInSurcharge").value(expectedEarly));
            } else if ("late".equals(fn)) {
                checkedApiFns.add(fn);
                long rate = b.get("args").get(0).asLong();
                LocalTime at = LocalTime.parse(b.get("args").get(1).asText());
                long expectedLate = b.get("expected").asLong();

                UUID rt = createRoomTypeSql("LATE", rate, 2);
                UUID room = createRoomSql(rt, "OCCUPIED");
                LocalDate inDate = LocalDate.of(2026, 10, 10);
                LocalDate outDate = inDate.plusDays(1);
                UUID resId = createCheckedInReservationSql(
                        rt, room, clerkId, inDate, outDate,
                        inDate.atTime(14, 0).atZone(ZONE_VN).toInstant(),
                        rate, 180000, 180000);

                setClock(outDate, at);
                String clerk = login("letan01");
                mvc.perform(get("/reservations/{id}/interim-balance", resId).header("Authorization", clerk))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.lateCheckOutSurcharge").value(expectedLate));
            } else if ("refund".equals(fn)) {
                checkedApiFns.add(fn);
                long depositPaid = b.get("args").get(0).asLong();
                String notice = b.get("args").get(1).asText(); // HH:MM:SS
                long expectedRefund = b.get("expected").asLong();

                // Dùng QA_D (rate 1.234.570 -> cọc 30% = 370.371)
                UUID qaD = roomTypeIdByName("QA_D");
                createRoomSql(qaD, "AVAILABLE");
                LocalDate inDate = LocalDate.of(2026, 10, 20);
                setClock(LocalDate.of(2026, 10, 1), LocalTime.of(9, 0));
                String clerk = login("letan01");

                MvcResult created = mvc.perform(post("/reservations")
                                .header("Authorization", clerk).header("Idempotency-Key", newKey())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of(
                                        "roomTypeId", qaD.toString(), "bookingType", "NIGHTLY",
                                        "guestName", "Refund BVA", "guestPhone", "0901234567",
                                        "adultCount", 1, "checkInDate", inDate.toString(),
                                        "checkOutDate", inDate.plusDays(1).toString()))))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.depositPaid").value(depositPaid))
                        .andReturn();
                UUID resId = UUID.fromString(json.readTree(created.getResponse().getContentAsByteArray()).get("id").asText());

                String[] hms = notice.split(":");
                long noticeSeconds = Long.parseLong(hms[0]) * 3600 + Long.parseLong(hms[1]) * 60 + Long.parseLong(hms[2]);
                setClock(inDate.atTime(14, 0).atZone(ZONE_VN).toInstant().minusSeconds(noticeSeconds));
                clerk = login("letan01");

                mvc.perform(post("/reservations/{id}/cancel", resId)
                                .header("Authorization", clerk).header("Idempotency-Key", newKey()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.refundAmount").value(expectedRefund));
            }
        }

        // Xác nhận tập fn đã kiểm trực tiếp qua API (các fn còn lại thuộc lớp thuần được đối chiếu trong e2e-tests/qa/README.md)
        assertThat(checkedApiFns)
                .as("QA02-F06: tập hàm biên kiểm trực tiếp qua API từ money_oracles.json")
                .containsExactlyInAnyOrder("early", "late", "refund");

        // 2. BR-85: amountDue - 1, amountDue + 1 -> 422 và không gọi gateway; amountDue -> 200
        UUID rt = createRoomTypeSql("BR85", 600000, 2);
        UUID room = createRoomSql(rt, "OCCUPIED");
        LocalDate inDate = LocalDate.of(2026, 10, 25);
        LocalDate outDate = inDate.plusDays(1);
        UUID resId = createCheckedInReservationSql(
                rt, room, clerkId, inDate, outDate,
                inDate.atTime(14, 0).atZone(ZONE_VN).toInstant(),
                600000, 180000, 180000);
        setClock(outDate, LocalTime.of(12, 0));
        String clerk = login("letan01");
        // amountDue = 513000
        String keyLow = newKey();
        String keyHigh = newKey();
        String keyExact = newKey();
        mvc.perform(post("/reservations/{id}/check-out", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", keyLow)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":512999}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/reservations/{id}/check-out", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", keyHigh)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":513001}"))
                .andExpect(status().isUnprocessableEntity());
        assertThat(chargeCallsForKey(keyLow)).isZero();
        assertThat(chargeCallsForKey(keyHigh)).isZero();

        mvc.perform(post("/reservations/{id}/check-out", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", keyExact)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":513000}"))
                .andExpect(status().isOk());
        assertThat(chargeCallsForKey(keyExact)).isEqualTo(1);

        DbInvariants.assertNone(jdbc, "Money Boundaries API");
    }
}
