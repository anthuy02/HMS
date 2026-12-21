package com.team12.hms.qa;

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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 RBAC Matrix (TS01-BR75-01, BR-79) và thứ tự kiểm tra 401 -> 403 -> 400/422 (TS01-BR77-01).
 * Đọc trực tiếp {@code ../e2e-tests/qa/oracles/rbac_matrix.csv} lúc chạy; fail nếu bất kỳ dòng CSV nào chưa được ánh xạ.
 */
class Qa02RbacMatrixTest extends Qa02IntegrationBase {

    @FunctionalInterface
    interface RequestFactory {
        MockHttpServletRequestBuilder build() throws Exception;
    }

    private static Path resolveRbacCsv() {
        Path fromBackend = Path.of("..", "e2e-tests", "qa", "oracles", "rbac_matrix.csv").normalize();
        if (Files.exists(fromBackend)) return fromBackend;
        return Path.of("e2e-tests", "qa", "oracles", "rbac_matrix.csv").normalize();
    }

    @Test
    @DisplayName("RBAC Matrix [TS01-BR75-01, TS01-BR79-01] Kiểm đủ 20 hành động x 4 vai trò + không token từ rbac_matrix.csv")
    void rbacMatrixMatchesCsvForAllRolesAndUnauthenticated() throws Exception {
        setClock(LocalDate.of(2026, 8, 1), LocalTime.of(10, 0));
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("admin", login("admin01"));
        tokens.put("quan_ly", login("quanly01"));
        tokens.put("le_tan", login("letan01"));
        tokens.put("don_phong", login("donphong01"));

        // Tạo dữ liệu mẫu riêng cho RBAC để không làm bẩn seed
        UUID rbacRt = createRoomTypeSql("RBAC", 700000, 2);
        UUID dummyId = UUID.randomUUID();

        Map<String, RequestFactory> actionMap = new LinkedHashMap<>();
        actionMap.put("Quản lý tài khoản và vai trò", () -> get("/auth/users"));
        actionMap.put("Đọc cấu hình và ngày lễ", () -> get("/config"));
        actionMap.put("Sửa cấu hình và ngày lễ", () -> put("/config")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"depositRatePercent\":30,\"serviceFeeRatePercent\":5,\"vatRatePercent\":10}"));
        actionMap.put("Đọc danh mục dịch vụ", () -> get("/service-catalog"));
        actionMap.put("Sửa danh mục dịch vụ", () -> post("/service-catalog")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"X\",\"name\":\"\",\"category\":\"MINIBAR\",\"unitPrice\":0,\"active\":true}"));
        actionMap.put("Đọc phòng và trạng thái phòng", () -> get("/rooms"));
        actionMap.put("Tạo sửa xóa phòng; bảo trì", () -> post("/rooms")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roomNumber\":\"\",\"roomTypeId\":\"" + rbacRt + "\"}"));
        actionMap.put("Sửa loại phòng và giữ nguyên giá", () -> put("/room-types/{id}", rbacRt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"RBAC_KEEP_" + rbacRt.toString().substring(0, 6).toUpperCase() + "\",\"maxCapacity\":2,\"baseNightlyRate\":700000}"));
        actionMap.put("Đọc giá phòng", () -> get("/room-types"));
        actionMap.put("Đổi giá phòng", () -> put("/room-types/{id}", rbacRt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"RBAC_PRICE_" + rbacRt.toString().substring(0, 6).toUpperCase() + "\",\"maxCapacity\":2,\"baseNightlyRate\":710000}"));
        actionMap.put("Đọc voucher", () -> get("/vouchers"));
        actionMap.put("Tạo sửa voucher", () -> post("/vouchers")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"\",\"type\":\"FIXED\",\"value\":0,\"minNights\":0,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"));
        actionMap.put("Tìm phòng; đặt; hủy; đổi lịch; gán phòng; sửa khách", () -> get("/reservations"));
        actionMap.put("Check-in; check-out", () -> post("/reservations/{id}/check-in", dummyId)
                .header("Idempotency-Key", newKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roomId\":\"" + dummyId + "\"}"));
        actionMap.put("Thêm dịch vụ; xem số dư; hóa đơn", () -> get("/invoices"));
        actionMap.put("Giao việc dọn", () -> patch("/cleaning-tasks/{id}/assignee", dummyId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"housekeeperId\":\"" + dummyId + "\"}"));
        actionMap.put("Xem việc dọn", () -> get("/cleaning-tasks"));
        actionMap.put("Nhận và hoàn tất việc dọn", () -> patch("/cleaning-tasks/{id}/status", dummyId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"IN_PROGRESS\"}"));
        actionMap.put("Báo cáo doanh thu và thống kê theo kỳ", () -> get("/reports/revenue")
                .param("from", "2026-08-01").param("to", "2026-08-01"));
        actionMap.put("Vận hành hôm nay", () -> get("/reports/today-operations"));

        List<String> lines = Files.readAllLines(resolveRbacCsv(), StandardCharsets.UTF_8);
        assertThat(lines).hasSizeGreaterThan(1);

        List<String> unmapped = new ArrayList<>();
        int checkedRows = 0;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty()) continue;
            String[] cols = parseCsvLine(line);
            String action = cols[0].replace("\uFEFF", "");
            RequestFactory factory = actionMap.get(action);
            if (factory == null) {
                unmapped.add(action);
                continue;
            }
            checkedRows++;

            // 1. Không token -> 401 cho mọi request
            int unauthStatus = mvc.perform(factory.build()).andReturn().getResponse().getStatus();
            assertThat(unauthStatus)
                    .as("RBAC [%s] không token phải trả 401", action)
                    .isEqualTo(401);

            // 2. 4 vai trò theo cột 1..4: admin, quan_ly, le_tan, don_phong
            String[] roleKeys = {"admin", "quan_ly", "le_tan", "don_phong"};
            for (int r = 0; r < 4; r++) {
                String expectedCell = cols[r + 1].trim();
                String roleKey = roleKeys[r];
                MvcResult res = mvc.perform(factory.build().header("Authorization", tokens.get(roleKey))).andReturn();
                int actualStatus = res.getResponse().getStatus();
                if ("403".equals(expectedCell)) {
                    assertThat(actualStatus)
                            .as("RBAC [%s] vai trò %s kỳ vọng 403", action, roleKey)
                            .isEqualTo(403);
                } else {
                    // OK hoặc Hạn chế: không được trả 401 hoặc 403
                    assertThat(actualStatus)
                            .as("RBAC [%s] vai trò %s (%s) không được trả 401/403", action, roleKey, expectedCell)
                            .isNotIn(401, 403);
                }
            }
        }

        assertThat(unmapped).as("Mọi dòng trong rbac_matrix.csv phải được ánh xạ").isEmpty();
        assertThat(checkedRows).isEqualTo(20);
        DbInvariants.assertNone(jdbc, "RBAC Matrix");
    }

    @Test
    @DisplayName("BR-77 [TS01-BR77-01] Thứ tự 401 -> 403 -> 400/422 trên 3 endpoint (gồm endpoint tiền check-out)")
    void br77_authThenAuthzThenValidationOrdering() throws Exception {
        setClock(LocalDate.of(2026, 8, 1), LocalTime.of(10, 0));
        String admin = login("admin01");
        String receptionist = login("letan01");
        String housekeeper = login("donphong01");

        // Token hết hạn: cấp rồi tiến đồng hồ đúng 30 phút (BR-72)
        String expiredAdmin = login("admin01");
        String expiredHousekeeper = login("donphong01");
        advanceClock(Duration.ofMinutes(30));
        String freshAdmin = login("admin01");
        String freshReceptionist = login("letan01");
        String freshHousekeeper = login("donphong01");

        UUID anyRes = UUID.randomUUID();

        // Endpoint 1 (tiền): POST /reservations/{id}/check-out (MANAGER, RECEPTIONIST)
        // (1) không token + body sai -> 401
        mvc.perform(post("/reservations/{id}/check-out", anyRes)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isUnauthorized());
        // (2) token hết hạn + vai trò sai (ADMIN) -> 401
        mvc.perform(post("/reservations/{id}/check-out", anyRes)
                        .header("Authorization", expiredAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isUnauthorized());
        // (3) vai trò sai (ADMIN) + thiếu key + body sai -> 403
        mvc.perform(post("/reservations/{id}/check-out", anyRes)
                        .header("Authorization", freshAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isForbidden());
        // (4) vai trò đúng (RECEPTIONIST) + thiếu key -> 400
        mvc.perform(post("/reservations/{id}/check-out", anyRes)
                        .header("Authorization", freshReceptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isBadRequest());

        // Endpoint 2 (đặt phòng - tiền cọc): POST /reservations (MANAGER, RECEPTIONIST)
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

        // Endpoint 3 (quản trị): POST /auth/users (ADMIN)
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
