package com.team12.hms.qa;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 RBAC Matrix (TS01-BR75-01, BR-79) và thứ tự kiểm tra 401 -> 403 -> 400/422 (TS01-BR77-01).
 * Đọc trực tiếp {@code ../e2e-tests/qa/oracles/rbac_matrix.csv} lúc chạy; gọi mọi thao tác và endpoint
 * của từng dòng gộp, tự assert đủ endpoint trong cột {@code api}, và kiểm phạm vi Hạn chế của Dọn phòng.
 */
class Qa02RbacMatrixTest extends Qa02IntegrationBase {

    @FunctionalInterface
    interface RequestFactory {
        MockHttpServletRequestBuilder build() throws Exception;
    }

    record RbacRequest(String signature, RequestFactory factory) {}

    private static Path resolveRbacCsv() {
        Path fromBackend = Path.of("..", "e2e-tests", "qa", "oracles", "rbac_matrix.csv").normalize();
        if (Files.exists(fromBackend)) return fromBackend;
        return Path.of("e2e-tests", "qa", "oracles", "rbac_matrix.csv").normalize();
    }

    @Test
    @DisplayName("RBAC Matrix [TS01-BR75-01, TS01-BR79-01] Kiểm đủ 20 hành động (mọi endpoint gộp) x 4 vai trò + không token")
    void rbacMatrixMatchesCsvForAllRolesAndUnauthenticated() throws Exception {
        setClock(LocalDate.of(2026, 8, 1), LocalTime.of(10, 0));
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("admin", login("admin01"));
        tokens.put("quan_ly", login("quanly01"));
        tokens.put("le_tan", login("letan01"));
        tokens.put("don_phong", login("donphong01"));

        UUID rbacRt = createRoomTypeSql("RBAC", 700000, 2);
        UUID dummyId = UUID.randomUUID();
        UUID clerkId = userId("letan01");
        UUID hk1Id = userId("donphong01");
        UUID hk2Id = userId("donphong02");

        // Dựng 3 nhiệm vụ dọn phòng để kiểm ô "Hạn chế" của donphong01 (chỉ thấy việc của mình + việc chưa giao)
        UUID taskOwn = createTaskForRbac(rbacRt, clerkId, hk1Id);
        UUID taskOther = createTaskForRbac(rbacRt, clerkId, hk2Id);
        UUID taskUnassigned = createTaskForRbac(rbacRt, clerkId, null);

        Map<String, List<RbacRequest>> actionMap = new LinkedHashMap<>();
        actionMap.put("Quản lý tài khoản và vai trò", List.of(
                new RbacRequest("GET /auth/users", () -> get("/auth/users")),
                new RbacRequest("POST /auth/users", () -> post("/auth/users")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"x\",\"role\":\"ADMIN\",\"password\":\"123\"}")),
                new RbacRequest("PUT /auth/users/{id}", () -> put("/auth/users/{id}", dummyId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"MANAGER\"}")),
                new RbacRequest("PATCH /auth/users/{id}/toggle-active", () -> patch("/auth/users/{id}/toggle-active", dummyId))
        ));
        actionMap.put("Đọc cấu hình và ngày lễ", List.of(
                new RbacRequest("GET /config", () -> get("/config")),
                new RbacRequest("GET /holidays", () -> get("/holidays"))
        ));
        actionMap.put("Sửa cấu hình và ngày lễ", List.of(
                new RbacRequest("PUT /config", () -> put("/config")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\":30,\"serviceFeeRatePercent\":5,\"vatRatePercent\":10}")),
                new RbacRequest("POST /holidays", () -> post("/holidays")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"monthDay\":\"02-29\",\"name\":\"Invalid\"}")),
                new RbacRequest("PUT /holidays/{monthDay}", () -> put("/holidays/{monthDay}", "11-20")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"monthDay\":\"11-20\",\"name\":\"Test\"}")),
                new RbacRequest("DELETE /holidays/{monthDay}", () -> delete("/holidays/{monthDay}", "11-20"))
        ));
        actionMap.put("Đọc danh mục dịch vụ", List.of(
                new RbacRequest("GET /service-catalog", () -> get("/service-catalog"))
        ));
        actionMap.put("Sửa danh mục dịch vụ", List.of(
                new RbacRequest("POST /service-catalog", () -> post("/service-catalog")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"X\",\"name\":\"\",\"category\":\"MINIBAR\",\"unitPrice\":0,\"active\":true}")),
                new RbacRequest("PUT /service-catalog/{code}", () -> put("/service-catalog/{code}", "NOPE99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"category\":\"MINIBAR\",\"unitPrice\":0,\"active\":true}"))
        ));
        actionMap.put("Đọc phòng và trạng thái phòng", List.of(
                new RbacRequest("GET /rooms", () -> get("/rooms"))
        ));
        actionMap.put("Tạo sửa xóa phòng; bảo trì", List.of(
                new RbacRequest("POST /rooms", () -> post("/rooms")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roomNumber\":\"\",\"roomTypeId\":\"" + rbacRt + "\"}")),
                new RbacRequest("PUT /rooms/{id}", () -> put("/rooms/{id}", dummyId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roomNumber\":\"\",\"roomTypeId\":\"" + rbacRt + "\"}")),
                new RbacRequest("DELETE /rooms/{id}", () -> delete("/rooms/{id}", dummyId)),
                new RbacRequest("POST /rooms/{id}/out-of-service", () -> post("/rooms/{id}/out-of-service", dummyId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Bao tri\"}")),
                new RbacRequest("POST /rooms/{id}/return-to-service", () -> post("/rooms/{id}/return-to-service", dummyId))
        ));
        actionMap.put("Sửa loại phòng và giữ nguyên giá", List.of(
                new RbacRequest("PUT /room-types/{id}", () -> put("/room-types/{id}", rbacRt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"RBAC_KEEP_" + rbacRt.toString().substring(0, 6).toUpperCase() + "\",\"maxCapacity\":2,\"baseNightlyRate\":700000}"))
        ));
        actionMap.put("Đọc giá phòng", List.of(
                new RbacRequest("GET /room-types", () -> get("/room-types"))
        ));
        actionMap.put("Đổi giá phòng", List.of(
                new RbacRequest("PUT /room-types/{id}", () -> put("/room-types/{id}", rbacRt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"RBAC_PRICE_" + rbacRt.toString().substring(0, 6).toUpperCase() + "\",\"maxCapacity\":2,\"baseNightlyRate\":710000}"))
        ));
        actionMap.put("Đọc voucher", List.of(
                new RbacRequest("GET /vouchers", () -> get("/vouchers"))
        ));
        actionMap.put("Tạo sửa voucher", List.of(
                new RbacRequest("POST /vouchers", () -> post("/vouchers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"\",\"type\":\"FIXED\",\"value\":0,\"minNights\":0,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}")),
                new RbacRequest("PUT /vouchers/{code}", () -> put("/vouchers/{code}", "NOPE99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"NOPE99\",\"type\":\"FIXED\",\"value\":0,\"minNights\":0,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
        ));
        actionMap.put("Tìm phòng; đặt; hủy; đổi lịch; gán phòng; sửa khách", List.of(
                new RbacRequest("GET /reservations", () -> get("/reservations")),
                new RbacRequest("GET /reservations/check-availability", () -> get("/reservations/check-availability")
                        .param("roomTypeId", rbacRt.toString()).param("checkIn", "2026-09-01").param("checkOut", "2026-09-02")),
                new RbacRequest("POST /reservations", () -> post("/reservations")
                        .header("Idempotency-Key", newKey()).contentType(MediaType.APPLICATION_JSON).content("{}")),
                new RbacRequest("POST /reservations/{id}/cancel", () -> post("/reservations/{id}/cancel", dummyId)
                        .header("Idempotency-Key", newKey())),
                new RbacRequest("PUT /reservations/{id}/reschedule", () -> put("/reservations/{id}/reschedule", dummyId)
                        .header("Idempotency-Key", newKey()).contentType(MediaType.APPLICATION_JSON).content("{}")),
                new RbacRequest("POST /reservations/{id}/pre-assign", () -> post("/reservations/{id}/pre-assign", dummyId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roomId\":\"" + dummyId + "\"}")),
                new RbacRequest("DELETE /reservations/{id}/pre-assign", () -> delete("/reservations/{id}/pre-assign", dummyId)),
                new RbacRequest("PUT /reservations/{id}/guest", () -> put("/reservations/{id}/guest", dummyId)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
        ));
        actionMap.put("Check-in; check-out", List.of(
                new RbacRequest("POST /reservations/{id}/check-in", () -> post("/reservations/{id}/check-in", dummyId)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roomId\":\"" + dummyId + "\"}")),
                new RbacRequest("POST /reservations/{id}/check-out", () -> post("/reservations/{id}/check-out", dummyId)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":0}"))
        ));
        actionMap.put("Thêm dịch vụ; xem số dư; hóa đơn", List.of(
                new RbacRequest("POST /reservations/{id}/services", () -> post("/reservations/{id}/services", dummyId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB01\",\"quantity\":1}")),
                new RbacRequest("GET /reservations/{id}/interim-balance", () -> get("/reservations/{id}/interim-balance", dummyId)),
                new RbacRequest("GET /invoices", () -> get("/invoices"))
        ));
        actionMap.put("Giao việc dọn", List.of(
                new RbacRequest("PATCH /cleaning-tasks/{id}/assignee", () -> patch("/cleaning-tasks/{id}/assignee", dummyId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"housekeeperId\":\"" + dummyId + "\"}"))
        ));
        actionMap.put("Xem việc dọn", List.of(
                new RbacRequest("GET /cleaning-tasks", () -> get("/cleaning-tasks"))
        ));
        actionMap.put("Nhận và hoàn tất việc dọn", List.of(
                new RbacRequest("PATCH /cleaning-tasks/{id}/status", () -> patch("/cleaning-tasks/{id}/status", dummyId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
        ));
        actionMap.put("Báo cáo doanh thu và thống kê theo kỳ", List.of(
                new RbacRequest("GET /reports/revenue", () -> get("/reports/revenue")
                        .param("from", "2026-08-01").param("to", "2026-08-01")),
                new RbacRequest("GET /reports/bookings", () -> get("/reports/bookings")
                        .param("from", "2026-08-01").param("to", "2026-08-01"))
        ));
        actionMap.put("Vận hành hôm nay", List.of(
                new RbacRequest("GET /reports/today-operations", () -> get("/reports/today-operations")),
                new RbacRequest("GET /reports/room-status", () -> get("/reports/room-status"))
        ));

        List<String> lines = Files.readAllLines(resolveRbacCsv(), StandardCharsets.UTF_8);
        assertThat(lines).hasSizeGreaterThan(1);

        List<String> unmapped = new ArrayList<>();
        int checkedRows = 0;
        int totalRequestsChecked = 0;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty()) continue;
            String[] cols = parseCsvLine(line);
            String action = cols[0].replace("\uFEFF", "");
            String apiCol = cols.length > 5 ? cols[5].trim() : "";

            List<RbacRequest> requests = actionMap.get(action);
            if (requests == null || requests.isEmpty()) {
                unmapped.add(action);
                continue;
            }
            checkedRows++;

            // Tự assert mọi endpoint có dạng "METHOD /path" trong cột api đều có trong danh sách request
            Set<String> signatures = requests.stream().map(RbacRequest::signature).collect(Collectors.toSet());
            if (!apiCol.isEmpty()) {
                for (String token : apiCol.split(";")) {
                    String trimmed = token.trim();
                    if (trimmed.contains(" ")) {
                        assertThat(signatures)
                                .as("RBAC [%s] thiếu endpoint '%s' từ cột api của CSV", action, trimmed)
                                .contains(trimmed);
                    } else if (trimmed.startsWith("/")) {
                        assertThat(signatures)
                                .as("RBAC [%s] phải có ít nhất 1 request khớp path '%s'", action, trimmed)
                                .anyMatch(sig -> sig.contains(trimmed));
                    }
                }
            }

            String[] roleKeys = {"admin", "quan_ly", "le_tan", "don_phong"};
            for (RbacRequest req : requests) {
                totalRequestsChecked++;
                // 1. Không token -> 401
                int unauthStatus = mvc.perform(req.factory().build()).andReturn().getResponse().getStatus();
                assertThat(unauthStatus)
                        .as("RBAC [%s -> %s] không token phải trả 401", action, req.signature())
                        .isEqualTo(401);

                // 2. 4 vai trò theo cột 1..4
                for (int r = 0; r < 4; r++) {
                    String expectedCell = cols[r + 1].trim();
                    String roleKey = roleKeys[r];
                    MvcResult res = mvc.perform(req.factory().build().header("Authorization", tokens.get(roleKey))).andReturn();
                    int actualStatus = res.getResponse().getStatus();
                    if ("403".equals(expectedCell)) {
                        assertThat(actualStatus)
                                .as("RBAC [%s -> %s] vai trò %s kỳ vọng 403", action, req.signature(), roleKey)
                                .isEqualTo(403);
                    } else {
                        assertThat(actualStatus)
                                .as("RBAC [%s -> %s] vai trò %s (%s) không được trả 401/403",
                                        action, req.signature(), roleKey, expectedCell)
                                .isNotIn(401, 403);
                    }

                    // Ô "Hạn chế" (Xem việc dọn của Dọn phòng): chỉ thấy nhiệm vụ của mình và nhiệm vụ chưa giao
                    if ("Hạn chế".equals(expectedCell) && "don_phong".equals(roleKey)) {
                        assertThat(actualStatus).isEqualTo(200);
                        JsonNode arr = json.readTree(res.getResponse().getContentAsByteArray());
                        List<String> visibleIds = new ArrayList<>();
                        arr.forEach(node -> visibleIds.add(node.get("id").asText()));
                        assertThat(visibleIds)
                                .as("BR-113: donphong01 phải thấy việc của mình và việc chưa giao, không thấy việc của donphong02")
                                .contains(taskOwn.toString(), taskUnassigned.toString())
                                .doesNotContain(taskOther.toString());
                    }
                }
            }
        }

        assertThat(unmapped).as("Mọi dòng trong rbac_matrix.csv phải được ánh xạ").isEmpty();
        assertThat(checkedRows).isEqualTo(20);
        assertThat(totalRequestsChecked).isGreaterThanOrEqualTo(35);
        DbInvariants.assertNone(jdbc, "RBAC Matrix");
    }

    @Test
    @DisplayName("BR-77 [TS01-BR77-01] Thứ tự 401 -> 403 -> 400/422 trên 3 endpoint (gồm endpoint tiền check-out)")
    void br77_authThenAuthzThenValidationOrdering() throws Exception {
        setClock(LocalDate.of(2026, 8, 1), LocalTime.of(10, 0));
        String expiredAdmin = login("admin01");
        String expiredHousekeeper = login("donphong01");
        advanceClock(Duration.ofMinutes(30));
        String freshAdmin = login("admin01");
        String freshReceptionist = login("letan01");
        String freshHousekeeper = login("donphong01");

        UUID anyRes = UUID.randomUUID();

        // Endpoint 1 (tiền): POST /reservations/{id}/check-out
        mvc.perform(post("/reservations/{id}/check-out", anyRes)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/reservations/{id}/check-out", anyRes)
                        .header("Authorization", expiredAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/reservations/{id}/check-out", anyRes)
                        .header("Authorization", freshAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/reservations/{id}/check-out", anyRes)
                        .header("Authorization", freshReceptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isBadRequest());

        // Endpoint 2 (đặt phòng): POST /reservations
        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/reservations").header("Authorization", expiredHousekeeper)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/reservations").header("Authorization", freshHousekeeper)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/reservations").header("Authorization", freshReceptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isBadRequest());

        // Endpoint 3 (quản trị): POST /auth/users
        mvc.perform(post("/auth/users").contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/users").header("Authorization", expiredHousekeeper)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/users").header("Authorization", freshReceptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/auth/users").header("Authorization", freshAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isBadRequest());
    }

    private UUID createTaskForRbac(UUID roomTypeId, UUID clerkId, UUID assigneeId) {
        UUID roomId = createRoomSql(roomTypeId, "CLEANING");
        UUID resId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO reservations (
                    reservation_id, booking_type, room_type_id, assigned_room_id, created_by_user_id,
                    status, guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                    actual_check_in_time, actual_check_out_time, deposit_required, deposit_paid,
                    snap_nightly_rate, snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                ) VALUES (?, 'NIGHTLY', ?, ?, ?, 'CHECKED_OUT', 'RBAC HK', '0901234567', 1,
                          DATE '2026-07-28', DATE '2026-07-29',
                          TIMESTAMPTZ '2026-07-28 14:00:00+07', TIMESTAMPTZ '2026-07-29 12:00:00+07',
                          0, 0, 700000, 30, 5, 10)
                """, resId, roomTypeId, roomId, clerkId);
        UUID invId = jdbc.queryForObject("""
                INSERT INTO invoices (
                    reservation_id, issued_by_user_id, status, room_charge, service_fee_base,
                    service_fee, taxable_amount, vat_amount, total_amount, deposit_paid, amount_due
                ) VALUES (?, ?, 'ISSUED', 700000, 700000, 35000, 735000, 73500, 808500, 0, 808500)
                RETURNING invoice_id
                """, UUID.class, resId, clerkId);
        String k = newKey();
        jdbc.update("""
                INSERT INTO payment_transactions (
                    transaction_id, reservation_id, invoice_id, created_by_user_id,
                    type, amount, status, idempotency_key
                ) VALUES (?, ?, ?, ?, 'CHECKOUT_CHARGE', 808500, 'SUCCEEDED', ?)
                """, "TX-" + k, resId, invId, clerkId, k);
        return jdbc.queryForObject(
                "INSERT INTO cleaning_tasks (room_id, reservation_id, assigned_housekeeper_id, status) VALUES (?, ?, ?, 'PENDING') RETURNING task_id",
                UUID.class, roomId, resId, assigneeId
        );
    }

    private static String[] parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                fields.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        fields.add(sb.toString());
        return fields.toArray(new String[0]);
    }
}
