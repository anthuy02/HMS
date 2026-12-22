package com.team12.hms.qa;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 Boundary & Lifecycle API tests bổ sung các biên RTM còn thiếu ở mức API/DB:
 * TS01 (BR-73, BR-74, BR-76), TS02 (BR-03, BR-04, BR-05, BR-06, BR-07, BR-09, BR-32, BR-60..63),
 * TS03 (BR-11 HOURLY), TS04 (BR-02, BR-20, BR-40, BR-54), TS05 (BR-111), TS06 (BR-34..37), TS07 (BR-120).
 */
class Qa02BoundaryAndLifecycleTest extends Qa02IntegrationBase {

    @Autowired
    DataSource dataSource;

    @BeforeEach
    void loadMoneyFixtures() throws Exception {
        Path p = Path.of("..", "e2e-tests", "qa", "fixtures", "money_reference_data.sql").normalize();
        if (!Files.exists(p)) {
            p = Path.of("e2e-tests", "qa", "fixtures", "money_reference_data.sql").normalize();
        }
        try (Connection conn = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new FileSystemResource(p));
        }
    }

    @Test
    @DisplayName("TS01-BR73-01, TS01-BR74-01, TS01-BR76-01: Token 401 (BR-74), logout 2 lần (BR-73), mật khẩu chỉ lưu BCrypt (BR-76)")
    void ts01_br73_br74_br76_authTokensLogoutAndBcryptStorage() throws Exception {
        setClock(LocalDate.of(2026, 8, 1), LocalTime.of(10, 0));
        String admin = login("admin01");

        // BR-76: tạo tài khoản, kiểm phản hồi không chứa mật khẩu rõ hay hash; DB chỉ lưu BCrypt
        String uname = "br76_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String secret = "Secret@2026!";
        MvcResult createRes = mvc.perform(post("/auth/users")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "username", uname, "role", "RECEPTIONIST", "password", secret))))
                .andExpect(status().isCreated())
                .andReturn();
        String createBody = createRes.getResponse().getContentAsString();
        assertThat(createBody).doesNotContain(secret).doesNotContain("passwordHash");
        String dbHash = jdbc.queryForObject("SELECT password_hash FROM users WHERE username = ?", String.class, uname);
        assertThat(dbHash).contains("$2a$").doesNotContain(secret);

        // BR-74: không header, token rác, token hết hạn, token đã đăng xuất -> 401 cả bốn
        mvc.perform(get("/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/auth/me").header("Authorization", "Bearer invalid-junk-token"))
                .andExpect(status().isUnauthorized());

        String userToken = login(uname, secret);
        mvc.perform(post("/auth/logout").header("Authorization", userToken)).andExpect(status().isOk());
        mvc.perform(get("/auth/me").header("Authorization", userToken)).andExpect(status().isUnauthorized());

        // BR-73 (cho_xac_nhan): đăng xuất lần hai với token đã thu hồi
        int secondLogoutStatus = mvc.perform(post("/auth/logout").header("Authorization", userToken))
                .andReturn().getResponse().getStatus();
        System.out.println("[QA-02][TS01-BR73-01] second logout HTTP status=" + secondLogoutStatus);
        assertThat(secondLogoutStatus).isIn(200, 401);

        String expiringToken = login(uname, secret);
        advanceClock(Duration.ofMinutes(30));
        mvc.perform(get("/auth/me").header("Authorization", expiringToken)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("TS02-BR03-01, TS02-BR04-01..03, TS02-BR05-01, TS02-BR06-01, TS02-BR07-01..02, TS02-BR62-01: Biên ngày/giờ đặt phòng")
    void ts02_br03_to_br07_and_br62_stayDateAndTimeBoundaries() throws Exception {
        LocalDate d = LocalDate.of(2026, 11, 10);
        setClock(d, LocalTime.of(9, 0));
        String clerk = login("letan01");
        UUID rt = createRoomTypeSql("BVA_STAY", 600000, 2);
        for (int i = 0; i < 15; i++) createRoomSql(rt, "AVAILABLE");

        // BR-03 & BR-05: NIGHTLY 0, 1, 30, 31 đêm; checkOut < checkIn
        int chargesBefore = totalChargeCalls.get();
        postReservation(clerk, nightly(rt, d.plusDays(1), 0)).andExpect(status().isUnprocessableEntity());
        postReservation(clerk, nightly(rt, d.plusDays(1), -1)).andExpect(status().isUnprocessableEntity());
        postReservation(clerk, nightly(rt, d.plusDays(1), 31)).andExpect(status().isUnprocessableEntity());
        assertThat(totalChargeCalls.get()).isEqualTo(chargesBefore); // 422 không gọi gateway
        postReservation(clerk, nightly(rt, d.plusDays(1), 1)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalPrice").value(600000)); // BR-02
        postReservation(clerk, nightly(rt, d.plusDays(1), 30)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalPrice").value(18000000)); // BR-02

        // BR-04: HOURLY start 05:59, 06:00, 22:00, 22:01
        LocalDate tomorrow = d.plusDays(1);
        postReservation(clerk, hourly(rt, tomorrow, "05:59", 1)).andExpect(status().isUnprocessableEntity());
        postReservation(clerk, hourly(rt, tomorrow, "06:00", 1)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt, tomorrow, "22:00", 1)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt, tomorrow, "22:01", 1)).andExpect(status().isUnprocessableEntity());

        // BR-04: HOURLY duration 0, 1, 3, 4, 10, 11 from 08:00
        postReservation(clerk, hourly(rt, tomorrow, "08:00", 0)).andExpect(status().isUnprocessableEntity());
        postReservation(clerk, hourly(rt, tomorrow, "08:00", 1)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt, tomorrow, "08:00", 3)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt, tomorrow, "08:00", 4)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt, tomorrow, "08:00", 10)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt, tomorrow, "08:00", 11)).andExpect(status().isUnprocessableEntity());

        // BR-04: HOURLY end <= 24:00
        postReservation(clerk, hourly(rt, tomorrow, "22:00", 2)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt, tomorrow, "22:00", 3)).andExpect(status().isUnprocessableEntity());
        postReservation(clerk, hourly(rt, tomorrow, "21:00", 3)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt, tomorrow, "21:00", 4)).andExpect(status().isUnprocessableEntity());

        // BR-07: NIGHTLY checkIn=D lúc 13:59:59, 14:00:00, 23:59:59 -> cả ba 201
        for (LocalTime t : List.of(LocalTime.of(13, 59, 59), LocalTime.of(14, 0, 0), LocalTime.of(23, 59, 59))) {
            setClock(d, t);
            String tk = login("letan01");
            postReservation(tk, nightly(rt, d, 1)).andExpect(status().isCreated());
        }

        // BR-07: HOURLY 10:00:00 đặt lúc 10:00:00 -> 201; lúc 10:00:01 -> 422
        setClock(d, LocalTime.of(10, 0, 0));
        String tk10 = login("letan01");
        postReservation(tk10, hourly(rt, d, "10:00", 1)).andExpect(status().isCreated());
        setClock(d, LocalTime.of(10, 0, 1));
        postReservation(tk10, hourly(rt, d, "10:00", 1)).andExpect(status().isUnprocessableEntity());

        // BR-06: UTC 16:59:59Z (hôm nay VN = D) -> 201; 17:00:00Z (hôm nay VN = D+1) -> 422
        setClock(Instant.parse("2026-11-10T16:59:59Z"));
        String tkUtc = login("letan01");
        postReservation(tkUtc, nightly(rt, LocalDate.of(2026, 11, 10), 1)).andExpect(status().isCreated());
        setClock(Instant.parse("2026-11-10T17:00:00Z"));
        postReservation(tkUtc, nightly(rt, LocalDate.of(2026, 11, 10), 1)).andExpect(status().isUnprocessableEntity());

        // BR-62: checkIn D-1, D, D+365, D+366 -> 422, 201, 201, 422
        setClock(d, LocalTime.of(9, 0));
        String tk62 = login("letan01");
        postReservation(tk62, nightly(rt, d.minusDays(1), 1)).andExpect(status().isUnprocessableEntity());
        postReservation(tk62, nightly(rt, d, 1)).andExpect(status().isCreated());
        postReservation(tk62, nightly(rt, d.plusDays(365), 1)).andExpect(status().isCreated());
        postReservation(tk62, nightly(rt, d.plusDays(366), 1)).andExpect(status().isUnprocessableEntity());

        DbInvariants.assertNone(jdbc, "TS02 stay boundaries");
    }

    @Test
    @DisplayName("TS02-BR09-01..03, TS02-BR32-01..03, TS04-BR20-01, TS04-BR40-01..02: Biên khách, sức chứa, cọc và voucher")
    void ts02_br09_br32_and_ts04_br20_br40_boundaries() throws Exception {
        LocalDate d = LocalDate.of(2026, 11, 1);
        setClock(d, LocalTime.of(9, 0));
        String clerk = login("letan01");
        UUID rtCap2 = createRoomTypeSql("CAP2", 600000, 2);
        UUID rtCap3 = createRoomTypeSql("CAP3", 1000000, 3);
        UUID rtCap4 = createRoomTypeSql("CAP4", 1800000, 4);
        for (int i = 0; i < 15; i++) {
            createRoomSql(rtCap2, "AVAILABLE");
            createRoomSql(rtCap3, "AVAILABLE");
            createRoomSql(rtCap4, "AVAILABLE");
        }
        LocalDate stay = LocalDate.of(2026, 11, 15);

        // BR-09 guestName: "", "   ", 1, 100, 101
        for (String badName : List.of("", "   ", "A".repeat(101))) {
            Map<String, Object> b = nightly(rtCap2, stay, 1);
            b.put("guestName", badName);
            postReservation(clerk, b).andExpect(status().isUnprocessableEntity());
        }
        for (String okName : List.of("A", "B".repeat(100))) {
            Map<String, Object> b = nightly(rtCap2, stay, 1);
            b.put("guestName", okName);
            postReservation(clerk, b).andExpect(status().isCreated());
        }

        // BR-09 guestPhone: 8, 9, 11, 12 digits, letters, space
        for (String badPhone : List.of("12345678", "123456789012", "09012345a", "090 123456")) {
            Map<String, Object> b = nightly(rtCap2, stay, 1);
            b.put("guestPhone", badPhone);
            postReservation(clerk, b).andExpect(status().isUnprocessableEntity());
        }
        for (String okPhone : List.of("090123456", "09012345678")) {
            Map<String, Object> b = nightly(rtCap2, stay, 1);
            b.put("guestPhone", okPhone);
            postReservation(clerk, b).andExpect(status().isCreated());
        }

        // BR-09 guestEmail: null, "", "   " (lưu null), thiếu @, 100, 101
        for (Object blankEmail : new Object[]{null, "", "   "}) {
            Map<String, Object> b = nightly(rtCap2, stay, 1);
            if (blankEmail != null) b.put("guestEmail", blankEmail);
            MvcResult r = postReservation(clerk, b).andExpect(status().isCreated()).andReturn();
            UUID id = UUID.fromString(json.readTree(r.getResponse().getContentAsByteArray()).get("id").asText());
            assertThat(jdbc.queryForObject("SELECT guest_email FROM reservations WHERE reservation_id = ?", String.class, id)).isNull();
        }
        Map<String, Object> noAt = nightly(rtCap2, stay, 1);
        noAt.put("guestEmail", "invalidemail.com");
        postReservation(clerk, noAt).andExpect(status().isUnprocessableEntity());
        Map<String, Object> len100 = nightly(rtCap2, stay, 1);
        len100.put("guestEmail", "a".repeat(90) + "@gmail.com"); // 100 chars
        postReservation(clerk, len100).andExpect(status().isCreated());
        Map<String, Object> len101 = nightly(rtCap2, stay, 1);
        len101.put("guestEmail", "a".repeat(91) + "@gmail.com"); // 101 chars
        postReservation(clerk, len101).andExpect(status().isUnprocessableEntity());

        // BR-32 capacity boundaries
        Map<String, Object> s2 = nightly(rtCap2, stay, 1); s2.put("adultCount", 2);
        postReservation(clerk, s2).andExpect(status().isCreated());
        Map<String, Object> s3 = nightly(rtCap2, stay, 1); s3.put("adultCount", 3);
        postReservation(clerk, s3).andExpect(status().isUnprocessableEntity());
        Map<String, Object> d3 = nightly(rtCap3, stay, 1); d3.put("adultCount", 3);
        postReservation(clerk, d3).andExpect(status().isCreated());
        Map<String, Object> d4 = nightly(rtCap3, stay, 1); d4.put("adultCount", 4);
        postReservation(clerk, d4).andExpect(status().isUnprocessableEntity());
        Map<String, Object> su4 = nightly(rtCap4, stay, 1); su4.put("adultCount", 4);
        postReservation(clerk, su4).andExpect(status().isCreated());
        Map<String, Object> su5 = nightly(rtCap4, stay, 1); su5.put("adultCount", 5);
        postReservation(clerk, su5).andExpect(status().isUnprocessableEntity());

        // BR-32: 0 adults -> 422; 1 adult + 2 under6 -> 201; 1 adult + 3 under6 -> 422; HOURLY SUITE max 2
        Map<String, Object> zeroAdults = nightly(rtCap2, stay, 1); zeroAdults.put("adultCount", 0);
        postReservation(clerk, zeroAdults).andExpect(status().isUnprocessableEntity());
        Map<String, Object> twoU6 = nightly(rtCap2, stay, 1);
        twoU6.put("childBirthDates", List.of(stay.minusYears(3).toString(), stay.minusYears(4).toString()));
        postReservation(clerk, twoU6).andExpect(status().isCreated());
        Map<String, Object> threeU6 = nightly(rtCap2, stay, 1);
        threeU6.put("childBirthDates", List.of(stay.minusYears(2).toString(), stay.minusYears(3).toString(), stay.minusYears(4).toString()));
        postReservation(clerk, threeU6).andExpect(status().isUnprocessableEntity());

        Map<String, Object> h2 = hourly(rtCap4, stay, "10:00", 2); h2.put("adultCount", 2);
        postReservation(clerk, h2).andExpect(status().isCreated());
        Map<String, Object> h3 = hourly(rtCap4, stay, "10:00", 2); h3.put("adultCount", 3);
        postReservation(clerk, h3).andExpect(status().isUnprocessableEntity());

        // BR-20: depositRequired rounding HALF_UP: 1.000.005 -> 300.002; 1.234.570 -> 370.371; HOURLY 400.000 -> 120.000
        UUID rt1000005 = createRoomTypeSql("DEP_HALF", 1000005, 2);
        createRoomSql(rt1000005, "AVAILABLE");
        postReservation(clerk, nightly(rt1000005, stay, 1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.depositRequired").value(300002));
        UUID qaD = roomTypeIdByName("QA_D");
        createRoomSql(qaD, "AVAILABLE");
        postReservation(clerk, nightly(qaD, stay, 1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.depositRequired").value(370371));
        UUID qaE = roomTypeIdByName("QA_E");
        createRoomSql(qaE, "AVAILABLE");
        postReservation(clerk, hourly(qaE, stay, "10:00", 5))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.depositRequired").value(120000));

        // BR-40: QAWINDOW (2027-03-10..2027-03-20): 09/03, 10/03, 20/03, 21/03 -> 422, 201, 201, 422
        setClock(LocalDate.of(2027, 2, 1), LocalTime.of(9, 0));
        String clerk27 = login("letan01");
        for (Map.Entry<LocalDate, Integer> e : Map.of(
                LocalDate.of(2027, 3, 9), 422,
                LocalDate.of(2027, 3, 10), 201,
                LocalDate.of(2027, 3, 20), 201,
                LocalDate.of(2027, 3, 21), 422
        ).entrySet()) {
            Map<String, Object> b = nightly(rtCap2, e.getKey(), 1);
            b.put("voucherCode", "QAWINDOW");
            postReservation(clerk27, b).andExpect(status().is(e.getValue()));
        }

        // BR-40: SALE10 (minNights=2, valid 2026): 1 đêm 422, 2 đêm 201, 3 đêm 201, đêm lễ 30/04 422, HOURLY 422
        setClock(LocalDate.of(2026, 4, 1), LocalTime.of(9, 0));
        String clerk26 = login("letan01");
        Map<String, Object> v1 = nightly(rtCap2, LocalDate.of(2026, 4, 10), 1); v1.put("voucherCode", "SALE10");
        postReservation(clerk26, v1).andExpect(status().isUnprocessableEntity());
        Map<String, Object> v2 = nightly(rtCap2, LocalDate.of(2026, 4, 10), 2); v2.put("voucherCode", "SALE10");
        postReservation(clerk26, v2).andExpect(status().isCreated());
        Map<String, Object> v3 = nightly(rtCap2, LocalDate.of(2026, 4, 15), 3); v3.put("voucherCode", "SALE10");
        postReservation(clerk26, v3).andExpect(status().isCreated());
        Map<String, Object> vHol = nightly(rtCap2, LocalDate.of(2026, 4, 29), 2); vHol.put("voucherCode", "SALE10");
        postReservation(clerk26, vHol).andExpect(status().isUnprocessableEntity());
        Map<String, Object> vHourly = hourly(rtCap2, LocalDate.of(2026, 4, 10), "10:00", 2); vHourly.put("voucherCode", "SALE10");
        postReservation(clerk26, vHourly).andExpect(status().isUnprocessableEntity());

        DbInvariants.assertNone(jdbc, "TS02/TS04 boundaries");
    }

    @Test
    @DisplayName("TS02-BR60-01..02, TS02-BR61-01..02, TS02-BR63-01: Khoảng chiếm phòng, cộng dồn và bảo trì")
    void ts02_br60_br61_br63_occupancyAndSupplyRules() throws Exception {
        LocalDate d = LocalDate.of(2026, 12, 1);
        setClock(d, LocalTime.of(9, 0));
        String clerk = login("letan01");
        String manager = login("quanly01");

        // BR-60: 1 phòng: NIGHTLY trả ngày D+5 (12:00) và NIGHTLY nhận ngày D+5 (14:00) -> không xung đột;
        // HOURLY 12:00-14:00 -> 201; HOURLY 11:00-13:00 -> 409
        UUID rt1 = createRoomTypeSql("OCC1", 1800000, 4);
        createRoomSql(rt1, "AVAILABLE");
        LocalDate pivot = d.plusDays(5);
        postReservation(clerk, nightly(rt1, pivot.minusDays(1), 1)).andExpect(status().isCreated());
        postReservation(clerk, nightly(rt1, pivot, 1)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt1, pivot, "12:00", 2)).andExpect(status().isCreated());
        postReservation(clerk, hourly(rt1, pivot, "11:00", 2)).andExpect(status().isConflict());

        // BR-61: 2 phòng: đơn A đêm 10-12, đơn B đêm 12-14 -> đặt đêm 11-13 -> 201 (max concurrent = 2)
        UUID rt2 = createRoomTypeSql("OCC2", 1000000, 3);
        UUID r2a = createRoomSql(rt2, "AVAILABLE");
        UUID r2b = createRoomSql(rt2, "AVAILABLE");
        LocalDate base = d.plusDays(10);
        postReservation(clerk, nightly(rt2, base, 2)).andExpect(status().isCreated());
        postReservation(clerk, nightly(rt2, base.plusDays(2), 2)).andExpect(status().isCreated());
        postReservation(clerk, nightly(rt2, base.plusDays(1), 2)).andExpect(status().isCreated());

        // BR-61 (TS02-BR61-02): bảo trì giảm nguồn cung: 2 phòng OOS -> 0 suất; 1 phòng OOS -> 1 suất; 0 phòng OOS -> 2 suất
        UUID rt3 = createRoomTypeSql("OCC3", 1000000, 3);
        UUID r3a = createRoomSql(rt3, "AVAILABLE");
        UUID r3b = createRoomSql(rt3, "AVAILABLE");
        mvc.perform(post("/rooms/{id}/out-of-service", r3a).header("Authorization", manager)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Bao tri A\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/rooms/{id}/out-of-service", r3b).header("Authorization", manager)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Bao tri B\"}"))
                .andExpect(status().isOk());
        postReservation(clerk, nightly(rt3, base, 1)).andExpect(status().isConflict()); // 0 suất

        mvc.perform(post("/rooms/{id}/return-to-service", r3b).header("Authorization", manager))
                .andExpect(status().isOk());
        postReservation(clerk, nightly(rt3, base, 1)).andExpect(status().isCreated());  // 1 suất
        postReservation(clerk, nightly(rt3, base, 1)).andExpect(status().isConflict());

        mvc.perform(post("/rooms/{id}/return-to-service", r3a).header("Authorization", manager))
                .andExpect(status().isOk());
        postReservation(clerk, nightly(rt3, base.plusDays(3), 1)).andExpect(status().isCreated()); // 2 suất
        postReservation(clerk, nightly(rt3, base.plusDays(3), 1)).andExpect(status().isCreated());
        postReservation(clerk, nightly(rt3, base.plusDays(3), 1)).andExpect(status().isConflict());

        // BR-63 (TS02-BR63-01): hủy, NO_SHOW và CHECKED_OUT đều giải phóng suất
        UUID rt4 = createRoomTypeSql("OCC4", 1800000, 4);
        UUID r4 = createRoomSql(rt4, "AVAILABLE");
        MvcResult first = postReservation(clerk, nightly(rt4, base, 1)).andExpect(status().isCreated()).andReturn();
        UUID resId = UUID.fromString(json.readTree(first.getResponse().getContentAsByteArray()).get("id").asText());
        postReservation(clerk, nightly(rt4, base, 1)).andExpect(status().isConflict());
        mvc.perform(post("/reservations/{id}/cancel", resId).header("Authorization", clerk).header("Idempotency-Key", newKey()))
                .andExpect(status().isOk());
        MvcResult second = postReservation(clerk, nightly(rt4, base, 1)).andExpect(status().isCreated()).andReturn();
        UUID res2 = UUID.fromString(json.readTree(second.getResponse().getContentAsByteArray()).get("id").asText());
        jdbc.update("UPDATE reservations SET status = 'NO_SHOW', no_show_at = now(), deposit_forfeited = TRUE WHERE reservation_id = ?", res2);
        MvcResult third = postReservation(clerk, nightly(rt4, base, 1)).andExpect(status().isCreated()).andReturn();
        UUID res3 = UUID.fromString(json.readTree(third.getResponse().getContentAsByteArray()).get("id").asText());
        setClock(base, LocalTime.of(14, 0));
        String clerkBase = login("letan01");
        mvc.perform(post("/reservations/{id}/check-in", res3).header("Authorization", clerkBase).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("roomId", r4.toString()))))
                .andExpect(status().isOk());
        setClock(base.plusDays(1), LocalTime.of(11, 0));
        clerkBase = login("letan01");
        // 1 đêm 1.800.000 -> fee 90.000 -> taxable 1.890.000 -> vat 189.000 -> total 2.079.000, cọc 540.000 -> due 1.539.000
        mvc.perform(post("/reservations/{id}/check-out", res3).header("Authorization", clerkBase).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":1539000}"))
                .andExpect(status().isOk());
        setClock(d, LocalTime.of(9, 0));
        postReservation(login("letan01"), nightly(rt4, base, 1)).andExpect(status().isCreated());

        DbInvariants.assertNone(jdbc, "BR-60/61/63");
    }

    @Test
    @DisplayName("TS03-BR11-02, TS04-BR54-01, TS05-BR111-01, TS07-BR120-01: HOURLY trễ 0đ, hóa đơn bất biến, nhiệm vụ dọn BR-111, tình trạng phòng BR-120")
    void ts03_br11Hourly_ts04_br54_ts05_br111_ts07_br120() throws Exception {
        LocalDate d = LocalDate.of(2026, 12, 10);
        setClock(d, LocalTime.of(8, 0));
        String clerk = login("letan01");
        UUID rt = createRoomTypeSql("H_LATE", 800000, 2);
        UUID room = createRoomSql(rt, "AVAILABLE");

        // TS03-BR11-02: HOURLY 10:00..13:00 (30% = 240.000), check-out lúc 14:00 (sau 1h) -> lateCheckOutSurcharge = 0
        MvcResult created = postReservation(clerk, hourly(rt, d, "10:00", 3)).andExpect(status().isCreated()).andReturn();
        UUID resId = UUID.fromString(json.readTree(created.getResponse().getContentAsByteArray()).get("id").asText());
        setClock(d, LocalTime.of(10, 0));
        clerk = login("letan01");
        mvc.perform(post("/reservations/{id}/check-in", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomId", room.toString()))))
                .andExpect(status().isOk());

        setClock(d, LocalTime.of(14, 0)); // 1 giờ sau giờ kết thúc 13:00
        clerk = login("letan01");
        // roomCharge 240.000, fee 12.000, taxable 252.000, vat 25.200, total 277.200, deposit 72.000 -> due 205.200
        String coKey = newKey();
        MvcResult coRes = mvc.perform(post("/reservations/{id}/check-out", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", coKey)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":205200}"))
                .andExpect(status().isOk())
                .andReturn();
        UUID invId = UUID.fromString(json.readTree(coRes.getResponse().getContentAsByteArray()).get("invoiceId").asText());
        mvc.perform(get("/invoices/{id}", invId).header("Authorization", clerk))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lateCheckOutSurcharge").value(0));

        // TS05-BR111-01: đúng 1 nhiệm vụ PENDING; retry cùng key vẫn 1 nhiệm vụ
        assertThat(count("SELECT COUNT(*) FROM cleaning_tasks WHERE reservation_id = ? AND status = 'PENDING'", resId)).isEqualTo(1);
        mvc.perform(post("/reservations/{id}/check-out", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", coKey)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":205200}"))
                .andExpect(status().isOk());
        assertThat(count("SELECT COUNT(*) FROM cleaning_tasks WHERE reservation_id = ?", resId)).isEqualTo(1);

        // TS04-BR54-01: Hóa đơn ISSUED bất biến (trigger trg_invoice_immutable chặn UPDATE và DELETE)
        assertThatThrownBy(() -> jdbc.update("UPDATE invoices SET total_amount = 0 WHERE invoice_id = ?", invId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("is ISSUED and immutable (BR-54)");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM invoices WHERE invoice_id = ?", invId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("is ISSUED and immutable (BR-54)");

        // TS07-BR120-01: GET /reports/room-status khớp DB và tổng 5 trạng thái = số phòng chưa xóa
        MvcResult rsRes = mvc.perform(get("/reports/room-status").header("Authorization", clerk))
                .andExpect(status().isOk()).andReturn();
        JsonNode counts = json.readTree(rsRes.getResponse().getContentAsByteArray());
        Map<String, String> keyToDbStatus = Map.of(
                "available", "AVAILABLE",
                "reserved", "RESERVED",
                "occupied", "OCCUPIED",
                "cleaning", "CLEANING",
                "outOfService", "OUT_OF_SERVICE"
        );
        long apiSum = 0;
        for (Map.Entry<String, String> entry : keyToDbStatus.entrySet()) {
            long apiVal = counts.get(entry.getKey()).asLong();
            long dbVal = count("SELECT COUNT(*) FROM rooms WHERE NOT deleted AND status = ?", entry.getValue());
            assertThat(apiVal).as("BR-120 trạng thái %s", entry.getValue()).isEqualTo(dbVal);
            apiSum += apiVal;
        }
        assertThat(apiSum).isEqualTo(count("SELECT COUNT(*) FROM rooms WHERE NOT deleted"));
        assertThat(counts.get("total").asLong()).isEqualTo(apiSum);

        DbInvariants.assertNone(jdbc, "BR-11/54/111/120");
    }

    @Test
    @DisplayName("TS04-BR02-01 (BR-02): roomCharge trên hóa đơn của kỳ 1 đêm = 600.000 và 30 đêm = 18.000.000")
    void ts04_br02_01_invoiceRoomChargeForOneAndThirtyNights() throws Exception {
        // 05/10 đến 04/11/2026 không có đêm lễ; vào 14:00, trả 12:00 nên không có phụ thu.
        LocalDate d = LocalDate.of(2026, 10, 5);
        UUID rt = createRoomTypeSql("BR02", 600000, 2);
        UUID firstRoom = createRoomSql(rt, "AVAILABLE");
        UUID secondRoom = createRoomSql(rt, "AVAILABLE");

        // 1 đêm: 600.000 + phí 30.000 = 630.000; VAT 63.000; tổng 693.000; cọc 180.000 -> thu 513.000
        JsonNode oneNight = stayAndGetInvoice(bookNightly(rt, d, 1), firstRoom, d, 1, 513_000L);
        assertThat(oneNight.get("roomCharge").asLong()).isEqualTo(600_000L);
        assertThat(oneNight.get("totalAmount").asLong()).isEqualTo(693_000L);

        // 30 đêm: 18.000.000 + phí 900.000 = 18.900.000; VAT 1.890.000; tổng 20.790.000; cọc 5.400.000 -> thu 15.390.000
        JsonNode thirtyNights = stayAndGetInvoice(bookNightly(rt, d, 30), secondRoom, d, 30, 15_390_000L);
        assertThat(thirtyNights.get("roomCharge").asLong()).isEqualTo(18_000_000L);
        assertThat(thirtyNights.get("totalAmount").asLong()).isEqualTo(20_790_000L);

        DbInvariants.assertNone(jdbc, "TS04-BR02-01");
    }

    @Test
    @DisplayName("TS04-BR103-02 (BR-103): Đổi giá 600.000 -> 700.000, hóa đơn đơn cũ 1.200.000, đơn mới 1.400.000")
    void ts04_br103_02_invoiceKeepsOldRateAfterPriceChange() throws Exception {
        LocalDate d = LocalDate.of(2026, 10, 5);
        UUID rt = createRoomTypeSql("BR103", 600000, 2);
        UUID oldRoom = createRoomSql(rt, "AVAILABLE");
        UUID newRoom = createRoomSql(rt, "AVAILABLE");
        UUID oldReservation = bookNightly(rt, d, 2);

        String name = jdbc.queryForObject("SELECT room_type_name FROM room_types WHERE room_type_id = ?", String.class, rt);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/room-types/{id}", rt)
                        .header("Authorization", login("quanly01"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", name, "maxCapacity", 2, "baseNightlyRate", 700000))))
                .andExpect(status().isOk());
        UUID newReservation = bookNightly(rt, d, 2);

        // Đơn cũ: 1.200.000 + phí 60.000 = 1.260.000; VAT 126.000; tổng 1.386.000; cọc 360.000 -> thu 1.026.000
        assertThat(stayAndGetInvoice(oldReservation, oldRoom, d, 2, 1_026_000L).get("roomCharge").asLong())
                .isEqualTo(1_200_000L);
        // Đơn mới: 1.400.000 + phí 70.000 = 1.470.000; VAT 147.000; tổng 1.617.000; cọc 420.000 -> thu 1.197.000
        assertThat(stayAndGetInvoice(newReservation, newRoom, d, 2, 1_197_000L).get("roomCharge").asLong())
                .isEqualTo(1_400_000L);

        DbInvariants.assertNone(jdbc, "TS04-BR103-02");
    }

    /** Đặt đơn NIGHTLY lúc 09:00 ngày nhận phòng. */
    private UUID bookNightly(UUID roomTypeId, LocalDate checkIn, int nights) throws Exception {
        setClock(checkIn, LocalTime.of(9, 0));
        MvcResult created = postReservation(login("letan01"), nightly(roomTypeId, checkIn, nights))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(json.readTree(created.getResponse().getContentAsByteArray()).get("id").asText());
    }

    /** Nhận phòng 14:00, trả phòng 12:00 đúng hạn rồi đọc hóa đơn qua GET /invoices/{id}. */
    private JsonNode stayAndGetInvoice(UUID reservationId, UUID roomId, LocalDate checkIn, int nights, long amountDue) throws Exception {
        setClock(checkIn, LocalTime.of(14, 0));
        mvc.perform(post("/reservations/{id}/check-in", reservationId)
                        .header("Authorization", login("letan01")).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomId", roomId.toString()))))
                .andExpect(status().isOk());

        setClock(checkIn.plusDays(nights), LocalTime.of(12, 0));
        String clerk = login("letan01");
        MvcResult checkedOut = mvc.perform(post("/reservations/{id}/check-out", reservationId)
                        .header("Authorization", clerk).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("paymentAmount", amountDue))))
                .andExpect(status().isOk()).andReturn();
        String invoiceId = json.readTree(checkedOut.getResponse().getContentAsByteArray()).get("invoiceId").asText();
        MvcResult invoice = mvc.perform(get("/invoices/{id}", invoiceId).header("Authorization", clerk))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(invoice.getResponse().getContentAsByteArray());
    }

    private org.springframework.test.web.servlet.ResultActions postReservation(String token, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/reservations")
                .header("Authorization", token)
                .header("Idempotency-Key", newKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private Map<String, Object> nightly(UUID roomTypeId, LocalDate checkIn, int nights) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roomTypeId", roomTypeId.toString());
        m.put("bookingType", "NIGHTLY");
        m.put("guestName", "BVA Guest");
        m.put("guestPhone", "0901234567");
        m.put("adultCount", 1);
        m.put("checkInDate", checkIn.toString());
        m.put("checkOutDate", checkIn.plusDays(nights).toString());
        return m;
    }

    private Map<String, Object> hourly(UUID roomTypeId, LocalDate day, String startTime, int hours) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roomTypeId", roomTypeId.toString());
        m.put("bookingType", "HOURLY");
        m.put("guestName", "BVA Hourly");
        m.put("guestPhone", "0901234567");
        m.put("adultCount", 1);
        m.put("checkInDate", day.toString());
        m.put("hourlyStartTime", startTime);
        m.put("hourlyDurationHours", hours);
        return m;
    }
}
