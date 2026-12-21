package com.team12.hms.qa;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 bổ sung đầy đủ biên cho TS06 (BR-34, BR-35, BR-36, BR-37, BR-110) và TS04-BR31-01 (biên tuổi trẻ em qua API).
 */
class Qa02Ts06ServiceBoundaryTest extends Qa02IntegrationBase {

    @Test
    @DisplayName("TS06-BR34-01, TS06-BR35-01: Minibar MB05 (50.000) và Giặt ủi LD01 (25.000) số lượng 0, 1, 99, 100")
    void ts06_br34_01_and_br35_01_minibarAndLaundryQuantityBoundaries() throws Exception {
        LocalDate d = LocalDate.of(2026, 8, 10);
        setClock(d, LocalTime.of(15, 0));
        String clerk = login("letan01");
        UUID clerkId = userId("letan01");
        UUID rt = createRoomTypeSql("TS06_34", 600000, 2);
        UUID room = createRoomSql(rt, "OCCUPIED");
        UUID resId = createCheckedInReservationSql(
                rt, room, clerkId, d, d.plusDays(1),
                d.atTime(14, 0).atZone(ZONE_VN).toInstant(), 600000, 180000, 180000
        );

        // TS06-BR34-01: MB05 giá 50.000, số lượng 0, 1, 99, 100 -> 422, 201, 201, 422; dòng lưu unit_price_snapshot = 50000
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB05\",\"quantity\":0}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB05\",\"quantity\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPriceSnapshot").value(50000))
                .andExpect(jsonPath("$.lineTotal").value(50000));
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB05\",\"quantity\":99}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPriceSnapshot").value(50000))
                .andExpect(jsonPath("$.lineTotal").value(4950000));
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB05\",\"quantity\":100}"))
                .andExpect(status().isUnprocessableEntity());

        assertThat(count("SELECT COUNT(*) FROM service_charge_lines WHERE reservation_id = ? AND item_code = 'MB05' AND unit_price_snapshot = 50000", resId))
                .isEqualTo(2);

        // TS06-BR35-01: LD01 giá 25.000, số lượng 0, 1, 99, 100 -> 422, 201, 201, 422
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"LD01\",\"quantity\":0}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"LD01\",\"quantity\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPriceSnapshot").value(25000));
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"LD01\",\"quantity\":99}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPriceSnapshot").value(25000));
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"LD01\",\"quantity\":100}"))
                .andExpect(status().isUnprocessableEntity());

        DbInvariants.assertNone(jdbc, "TS06 BR34/35");
    }

    @Test
    @DisplayName("TS06-BR36-01, TS06-BR36-02: Hư hao số tiền 0, 1, 50M, 50M+1 và ghi chú rỗng, trắng, 200, 201 ký tự")
    void ts06_br36_01_and_02_damageAmountAndNoteBoundaries() throws Exception {
        LocalDate d = LocalDate.of(2026, 8, 12);
        setClock(d, LocalTime.of(15, 0));
        String clerk = login("letan01");
        UUID clerkId = userId("letan01");
        UUID rt = createRoomTypeSql("TS06_36", 600000, 2);
        UUID room = createRoomSql(rt, "OCCUPIED");
        UUID resId = createCheckedInReservationSql(
                rt, room, clerkId, d, d.plusDays(1),
                d.atTime(14, 0).atZone(ZONE_VN).toInstant(), 600000, 180000, 180000
        );

        // TS06-BR36-01: số tiền 0 -> 422; 1 -> 201; 50.000.000 -> 201; 50.000.001 -> 422
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "DAMAGE", "amount", 0, "note", "Ghi chu hop le"))))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "DAMAGE", "amount", 1, "note", "Hu hao nho"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPriceSnapshot").value(1));
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "DAMAGE", "amount", 50000000, "note", "Hu hao lon"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPriceSnapshot").value(50000000));
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "DAMAGE", "amount", 50000001, "note", "Vuot tran"))))
                .andExpect(status().isUnprocessableEntity());

        // TS06-BR36-02: ghi chú rỗng -> 422; toàn khoảng trắng -> 422; 200 ký tự -> 201; 201 ký tự -> 422
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "DAMAGE", "amount", 100000, "note", ""))))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "DAMAGE", "amount", 100000, "note", "     "))))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "DAMAGE", "amount", 100000, "note", "N".repeat(200)))))
                .andExpect(status().isCreated());
        mvc.perform(post("/reservations/{id}/services", resId).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "DAMAGE", "amount", 100000, "note", "N".repeat(201)))))
                .andExpect(status().isUnprocessableEntity());

        DbInvariants.assertNone(jdbc, "TS06 BR36");
    }

    @Test
    @DisplayName("TS06-BR37-01: Thêm dịch vụ trên đủ 5 trạng thái đơn (CHECKED_IN 201; 4 trạng thái còn lại 409)")
    void ts06_br37_01_addServiceAcrossAllFiveReservationStatuses() throws Exception {
        LocalDate d = LocalDate.of(2026, 8, 15);
        setClock(d, LocalTime.of(15, 0));
        String clerk = login("letan01");
        UUID clerkId = userId("letan01");
        UUID rt = createRoomTypeSql("TS06_37", 600000, 2);

        // 1. CHECKED_IN -> 201
        UUID rIn = createRoomSql(rt, "OCCUPIED");
        UUID resIn = createCheckedInReservationSql(rt, rIn, clerkId, d, d.plusDays(1),
                d.atTime(14, 0).atZone(ZONE_VN).toInstant(), 600000, 0, 0);
        mvc.perform(post("/reservations/{id}/services", resIn).header("Authorization", clerk)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB01\",\"quantity\":1}"))
                .andExpect(status().isCreated());

        // 2. CONFIRMED, 3. CHECKED_OUT, 4. CANCELLED, 5. NO_SHOW -> 409, 0 dòng tạo mới
        UUID resConfirmed = insertSimpleReservationSql(rt, null, clerkId, "CONFIRMED", d, d.plusDays(1));
        UUID rOut = createRoomSql(rt, "CLEANING");
        UUID resCheckedOut = insertCheckedOutWithInvoiceAndTaskSql(rt, rOut, clerkId, d, d.plusDays(1));
        UUID resCancelled = insertSimpleReservationSql(rt, null, clerkId, "CANCELLED", d, d.plusDays(1));
        UUID resNoShow = insertSimpleReservationSql(rt, null, clerkId, "NO_SHOW", d, d.plusDays(1));

        for (UUID rejected : List.of(resConfirmed, resCheckedOut, resCancelled, resNoShow)) {
            mvc.perform(post("/reservations/{id}/services", rejected).header("Authorization", clerk)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB01\",\"quantity\":1}"))
                    .andExpect(status().isConflict());
            assertThat(count("SELECT COUNT(*) FROM service_charge_lines WHERE reservation_id = ?", rejected)).isZero();
        }

        DbInvariants.assertNone(jdbc, "TS06 BR37");
    }

    @Test
    @DisplayName("TS04-BR31-01: Biên tuổi trẻ em tại ngày check-in D (5 tuổi miễn phí, 6 tuổi 100k, 11 tuổi 100k, 12 tuổi tính người lớn)")
    void ts04_br31_01_childAgeBoundariesAtCheckInDate() throws Exception {
        LocalDate bookDay = LocalDate.of(2026, 8, 1);
        LocalDate checkIn = LocalDate.of(2026, 8, 20);
        LocalDate checkOut = checkIn.plusDays(1);
        setClock(bookDay, LocalTime.of(9, 0));
        String clerk = login("letan01");

        UUID rt = createRoomTypeSql("BR31", 1000000, 4);
        for (int i = 0; i < 4; i++) createRoomSql(rt, "AVAILABLE");

        // 2 người lớn sẵn có + 1 trẻ sinh đúng 6 năm trước D (6 tuổi -> 100.000/đêm, extraAdult=0)
        UUID resAge6 = createWithChild(clerk, rt, checkIn, checkOut, 2, checkIn.minusYears(6));
        assertThat(jdbc.queryForObject("SELECT adult_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge6)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT child_6to11_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge6)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT child_under6_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge6)).isZero();

        // Sinh muộn hơn 1 ngày so với mốc 6 năm (5 tuổi -> miễn phí, child_under6_count=1)
        UUID resAge5 = createWithChild(clerk, rt, checkIn, checkOut, 2, checkIn.minusYears(6).plusDays(1));
        assertThat(jdbc.queryForObject("SELECT adult_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge5)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT child_6to11_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge5)).isZero();
        assertThat(jdbc.queryForObject("SELECT child_under6_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge5)).isEqualTo(1);

        // Sinh đúng 12 năm trước D (12 tuổi -> tính người lớn: adult_count = 3 -> phụ thu 200.000/đêm)
        UUID resAge12 = createWithChild(clerk, rt, checkIn, checkOut, 2, checkIn.minusYears(12));
        assertThat(jdbc.queryForObject("SELECT adult_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge12)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT child_6to11_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge12)).isZero();

        // Sinh muộn hơn 1 ngày so với mốc 12 năm (11 tuổi -> 100.000/đêm, child_6to11_count=1)
        UUID resAge11 = createWithChild(clerk, rt, checkIn, checkOut, 2, checkIn.minusYears(12).plusDays(1));
        assertThat(jdbc.queryForObject("SELECT adult_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge11)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT child_6to11_count FROM reservations WHERE reservation_id = ?", Integer.class, resAge11)).isEqualTo(1);

        // Check-in và kiểm phụ thu trên interim-balance
        setClock(checkIn, LocalTime.of(14, 0));
        clerk = login("letan01");
        UUID[] rooms = {createRoomSql(rt, "AVAILABLE"), createRoomSql(rt, "AVAILABLE"), createRoomSql(rt, "AVAILABLE"), createRoomSql(rt, "AVAILABLE")};
        checkInAndCheckSurcharges(clerk, resAge6, rooms[0], 0, 100000);
        checkInAndCheckSurcharges(clerk, resAge5, rooms[1], 0, 0);
        checkInAndCheckSurcharges(clerk, resAge12, rooms[2], 200000, 0);
        checkInAndCheckSurcharges(clerk, resAge11, rooms[3], 0, 100000);

        DbInvariants.assertNone(jdbc, "TS04 BR31");
    }

    private UUID createWithChild(String clerk, UUID rt, LocalDate in, LocalDate out, int adults, LocalDate childDob) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roomTypeId", rt.toString());
        body.put("bookingType", "NIGHTLY");
        body.put("guestName", "BR31 Guest");
        body.put("guestPhone", "0901234567");
        body.put("adultCount", adults);
        body.put("childBirthDates", List.of(childDob.toString()));
        body.put("checkInDate", in.toString());
        body.put("checkOutDate", out.toString());
        MvcResult r = mvc.perform(post("/reservations")
                        .header("Authorization", clerk).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(json.readTree(r.getResponse().getContentAsByteArray()).get("id").asText());
    }

    private void checkInAndCheckSurcharges(String clerk, UUID resId, UUID roomId, long expectedAdult, long expectedChild) throws Exception {
        mvc.perform(post("/reservations/{id}/check-in", resId)
                        .header("Authorization", clerk).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomId", roomId.toString()))))
                .andExpect(status().isOk());
        mvc.perform(get("/reservations/{id}/interim-balance", resId).header("Authorization", clerk))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extraAdultSurcharge").value(expectedAdult))
                .andExpect(jsonPath("$.extraChildSurcharge").value(expectedChild));
    }

    private UUID insertSimpleReservationSql(UUID rt, UUID roomId, UUID clerkId, String status, LocalDate in, LocalDate out) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO reservations (
                    reservation_id, booking_type, room_type_id, assigned_room_id, created_by_user_id,
                    status, guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                    cancelled_at, no_show_at, deposit_required, deposit_paid,
                    snap_nightly_rate, snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                ) VALUES (?, 'NIGHTLY', ?, ?, ?, ?, 'TS06 Guest', '0901234567', 1, ?, ?,
                    CASE WHEN ? = 'CANCELLED' THEN now() END,
                    CASE WHEN ? = 'NO_SHOW' THEN now() END,
                    0, 0, 600000, 30, 5, 10)
                """, id, rt, roomId, clerkId, status, in, out, status, status);
        return id;
    }

    private UUID insertCheckedOutWithInvoiceAndTaskSql(UUID rt, UUID roomId, UUID clerkId, LocalDate in, LocalDate out) {
        UUID resId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO reservations (
                    reservation_id, booking_type, room_type_id, assigned_room_id, created_by_user_id,
                    status, guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                    actual_check_in_time, actual_check_out_time, deposit_required, deposit_paid,
                    snap_nightly_rate, snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                ) VALUES (?, 'NIGHTLY', ?, ?, ?, 'CHECKED_OUT', 'TS06 Out', '0901234567', 1, ?, ?,
                    TIMESTAMPTZ '2026-08-15 14:00:00+07', TIMESTAMPTZ '2026-08-16 12:00:00+07',
                    0, 0, 600000, 30, 5, 10)
                """, resId, rt, roomId, clerkId, in, out);
        UUID invId = jdbc.queryForObject("""
                INSERT INTO invoices (
                    reservation_id, issued_by_user_id, status, room_charge, service_fee_base,
                    service_fee, taxable_amount, vat_amount, total_amount, deposit_paid, amount_due
                ) VALUES (?, ?, 'ISSUED', 600000, 600000, 30000, 630000, 63000, 693000, 0, 693000)
                RETURNING invoice_id
                """, UUID.class, resId, clerkId);
        String k = newKey();
        jdbc.update("""
                INSERT INTO payment_transactions (
                    transaction_id, reservation_id, invoice_id, created_by_user_id,
                    type, amount, status, idempotency_key
                ) VALUES (?, ?, ?, ?, 'CHECKOUT_CHARGE', 693000, 'SUCCEEDED', ?)
                """, "TX-" + k, resId, invId, clerkId, k);
        jdbc.update("INSERT INTO cleaning_tasks (room_id, reservation_id, status) VALUES (?, ?, 'PENDING')", roomId, resId);
        return resId;
    }
}
