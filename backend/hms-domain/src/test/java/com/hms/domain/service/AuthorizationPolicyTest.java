package com.hms.domain.service;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ForbiddenException;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.model.Action;
import com.hms.domain.model.PermissionLevel;
import com.hms.domain.model.Role;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthorizationPolicyTest {

    private static final ZoneId ZONE = BusinessZone.ZONE;
    private final AuthorizationPolicy policy = new AuthorizationPolicy();
    private final ReportCalculator reportCalculator = new ReportCalculator();

    private static Instant vn(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, ZONE).toInstant();
    }

    @Test
    @DisplayName("BR-75, BR-79, BR-124: Decision Table đủ 52 ô (13 Action × 4 Role) đối chiếu trực tiếp Ma trận phân quyền BR")
    void getPermission_all52CellsFromBrMatrix() {
        // Hàng 1: Đăng nhập, đăng xuất (AUTH)
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.ADMIN, Action.AUTH));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.AUTH));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.RECEPTIONIST, Action.AUTH));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.HOUSEKEEPER, Action.AUTH));

        // Hàng 2: Quản lý tài khoản, vai trò, phân quyền (MANAGE_USER)
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.ADMIN, Action.MANAGE_USER));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.MANAGER, Action.MANAGE_USER));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.RECEPTIONIST, Action.MANAGE_USER));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.MANAGE_USER));

        // Hàng 3: Cấu hình hệ thống và danh mục dịch vụ (MANAGE_CONFIG)
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.ADMIN, Action.MANAGE_CONFIG));
        assertEquals(PermissionLevel.VIEW, policy.getPermission(Role.MANAGER, Action.MANAGE_CONFIG));
        assertEquals(PermissionLevel.VIEW, policy.getPermission(Role.RECEPTIONIST, Action.MANAGE_CONFIG));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.MANAGE_CONFIG));

        // Hàng 4: Tạo, sửa, xóa phòng và loại phòng; đặt OUT_OF_SERVICE (MANAGE_ROOMS)
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.ADMIN, Action.MANAGE_ROOMS));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.MANAGE_ROOMS));
        assertEquals(PermissionLevel.VIEW, policy.getPermission(Role.RECEPTIONIST, Action.MANAGE_ROOMS));
        assertEquals(PermissionLevel.VIEW, policy.getPermission(Role.HOUSEKEEPER, Action.MANAGE_ROOMS));

        // Hàng 5: Giá phòng, voucher (MANAGE_PRICING_VOUCHER)
        assertEquals(PermissionLevel.VIEW, policy.getPermission(Role.ADMIN, Action.MANAGE_PRICING_VOUCHER));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.MANAGE_PRICING_VOUCHER));
        assertEquals(PermissionLevel.VIEW, policy.getPermission(Role.RECEPTIONIST, Action.MANAGE_PRICING_VOUCHER));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.MANAGE_PRICING_VOUCHER));

        // Hàng 6: Xem trạng thái phòng (VIEW_ROOMS)
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.ADMIN, Action.VIEW_ROOMS));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.VIEW_ROOMS));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.RECEPTIONIST, Action.VIEW_ROOMS));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.HOUSEKEEPER, Action.VIEW_ROOMS));

        // Hàng 7: Tìm phòng, đặt, hủy, đổi lịch, gán trước phòng, sửa thông tin khách (MANAGE_RESERVATION)
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.ADMIN, Action.MANAGE_RESERVATION));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.MANAGE_RESERVATION));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.RECEPTIONIST, Action.MANAGE_RESERVATION));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.MANAGE_RESERVATION));

        // Hàng 8: Check-in, check-out (CHECK_IN_OUT)
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.ADMIN, Action.CHECK_IN_OUT));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.CHECK_IN_OUT));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.RECEPTIONIST, Action.CHECK_IN_OUT));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.CHECK_IN_OUT));

        // Hàng 9: Thêm dịch vụ, ghi nhận thanh toán, xem số dư, xuất hóa đơn (MANAGE_SERVICE_CHARGE)
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.ADMIN, Action.MANAGE_SERVICE_CHARGE));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.MANAGE_SERVICE_CHARGE));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.RECEPTIONIST, Action.MANAGE_SERVICE_CHARGE));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.MANAGE_SERVICE_CHARGE));

        // Hàng 10: Giao nhiệm vụ dọn phòng (ASSIGN_CLEANING_TASK)
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.ADMIN, Action.ASSIGN_CLEANING_TASK));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.ASSIGN_CLEANING_TASK));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.RECEPTIONIST, Action.ASSIGN_CLEANING_TASK));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.ASSIGN_CLEANING_TASK));

        // Hàng 11: Xem nhiệm vụ dọn phòng; cập nhật trạng thái dọn (UPDATE_CLEANING_TASK)
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.ADMIN, Action.UPDATE_CLEANING_TASK));
        assertEquals(PermissionLevel.VIEW, policy.getPermission(Role.MANAGER, Action.UPDATE_CLEANING_TASK));
        assertEquals(PermissionLevel.VIEW, policy.getPermission(Role.RECEPTIONIST, Action.UPDATE_CLEANING_TASK));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.HOUSEKEEPER, Action.UPDATE_CLEANING_TASK));

        // Hàng 12: Dashboard và báo cáo (VIEW_DASHBOARD)
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.ADMIN, Action.VIEW_DASHBOARD));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.VIEW_DASHBOARD));
        assertEquals(PermissionLevel.RESTRICTED, policy.getPermission(Role.RECEPTIONIST, Action.VIEW_DASHBOARD));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.VIEW_DASHBOARD));

        // Hàng 12b: Báo cáo doanh thu, tiền hoàn, cọc mất (VIEW_REVENUE_REPORT - BR-124)
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.ADMIN, Action.VIEW_REVENUE_REPORT));
        assertEquals(PermissionLevel.FULL, policy.getPermission(Role.MANAGER, Action.VIEW_REVENUE_REPORT));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.RECEPTIONIST, Action.VIEW_REVENUE_REPORT));
        assertEquals(PermissionLevel.NONE, policy.getPermission(Role.HOUSEKEEPER, Action.VIEW_REVENUE_REPORT));
    }

    @Test
    @DisplayName("BR-75, BR-79: isAllowed cho cả 4 PermissionLevel (đọc/ghi) và 3 ví dụ BR-79")
    void isAllowed_allLevelsAndBr79Examples() {
        // FULL: đọc true, ghi true
        assertTrue(policy.isAllowed(Role.MANAGER, Action.MANAGE_PRICING_VOUCHER, false));
        assertTrue(policy.isAllowed(Role.MANAGER, Action.MANAGE_PRICING_VOUCHER, true));

        // VIEW: đọc true, ghi false (Ví dụ 1 BR-79: Lễ tân GET giá phòng ok, PUT 403)
        assertTrue(policy.isAllowed(Role.RECEPTIONIST, Action.MANAGE_PRICING_VOUCHER, false));
        assertFalse(policy.isAllowed(Role.RECEPTIONIST, Action.MANAGE_PRICING_VOUCHER, true));

        // Ví dụ 2 BR-79: Dọn phòng GET trạng thái phòng ok, POST đặt phòng 403
        assertTrue(policy.isAllowed(Role.HOUSEKEEPER, Action.VIEW_ROOMS, false));
        assertFalse(policy.isAllowed(Role.HOUSEKEEPER, Action.MANAGE_RESERVATION, false));
        assertFalse(policy.isAllowed(Role.HOUSEKEEPER, Action.MANAGE_RESERVATION, true));

        // Ví dụ 3 BR-79: Quản lý GET nhiệm vụ dọn ok, PATCH nhiệm vụ dọn 403
        assertTrue(policy.isAllowed(Role.MANAGER, Action.UPDATE_CLEANING_TASK, false));
        assertFalse(policy.isAllowed(Role.MANAGER, Action.UPDATE_CLEANING_TASK, true));

        // RESTRICTED: đọc true (chỉ phản ánh ô RESTRICTED), ghi false
        assertTrue(policy.isAllowed(Role.RECEPTIONIST, Action.VIEW_DASHBOARD, false));
        assertFalse(policy.isAllowed(Role.RECEPTIONIST, Action.VIEW_DASHBOARD, true));
    }

    @Test
    @DisplayName("BR-124, BR-123, BR-77 (P5-P01, P5-P06): validateDashboardAccess, thiếu ngày null và phân biệt isAllowed vs validateDashboardAccess")
    void validateDashboardAccess_boundariesAndNullDates() {
        Instant now = vn(2026, 10, 15, 10, 0, 0);
        LocalDate today = LocalDate.of(2026, 10, 15);
        LocalDate yesterday = LocalDate.of(2026, 10, 14);
        LocalDate tomorrow = LocalDate.of(2026, 10, 16);

        // Lễ tân không xem doanh thu (403)
        assertFalse(policy.isAllowed(Role.RECEPTIONIST, Action.VIEW_REVENUE_REPORT, false));

        // Lễ tân xem vận hành hôm nay -> thành công
        assertDoesNotThrow(() -> policy.validateDashboardAccess(Role.RECEPTIONIST, today, today, now, ZONE));

        // Lễ tân xem kỳ hôm qua hoặc to khác hôm nay -> 403
        ForbiddenException exYesterday = assertThrows(ForbiddenException.class,
            () -> policy.validateDashboardAccess(Role.RECEPTIONIST, yesterday, yesterday, now, ZONE));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exYesterday.getErrorCode());

        ForbiddenException exToTomorrow = assertThrows(ForbiddenException.class,
            () -> policy.validateDashboardAccess(Role.RECEPTIONIST, today, tomorrow, now, ZONE));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exToTomorrow.getErrorCode());

        // P5-P06 minh họa: isAllowed(RECEPTIONIST, VIEW_DASHBOARD, false) = true, còn validateDashboardAccess hôm qua -> 403
        assertTrue(policy.isAllowed(Role.RECEPTIONIST, Action.VIEW_DASHBOARD, false));

        // Dọn phòng không xem Dashboard -> 403
        ForbiddenException exHousekeeper = assertThrows(ForbiddenException.class,
            () -> policy.validateDashboardAccess(Role.HOUSEKEEPER, today, today, now, ZONE));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exHousekeeper.getErrorCode());

        // Admin và Quản lý xem đầy đủ cả kỳ nhiều ngày và doanh thu
        assertDoesNotThrow(() -> policy.validateDashboardAccess(Role.ADMIN, yesterday, tomorrow, now, ZONE));
        assertDoesNotThrow(() -> policy.validateDashboardAccess(Role.MANAGER, yesterday, tomorrow, now, ZONE));
        assertTrue(policy.isAllowed(Role.ADMIN, Action.VIEW_REVENUE_REPORT, false));
        assertTrue(policy.isAllowed(Role.MANAGER, Action.VIEW_REVENUE_REPORT, false));

        // P5-P01: ADMIN/MANAGER thiếu ngày -> validateDashboardAccess KHÔNG ném; validateReportPeriod trả 400 (BR-77)
        assertDoesNotThrow(() -> policy.validateDashboardAccess(Role.ADMIN, null, today, now, ZONE));
        InvalidConfigException exMissingFrom = assertThrows(InvalidConfigException.class,
            () -> reportCalculator.validateReportPeriod(null, today));
        assertEquals(ErrorCode.INVALID_REPORT_PERIOD, exMissingFrom.getErrorCode());

        assertDoesNotThrow(() -> policy.validateDashboardAccess(Role.MANAGER, LocalDate.of(2026, 10, 1), null, now, ZONE));

        // P5-P01: RECEPTIONIST thiếu from hoặc to -> 403
        ForbiddenException exRecNullFrom = assertThrows(ForbiddenException.class,
            () -> policy.validateDashboardAccess(Role.RECEPTIONIST, null, today, now, ZONE));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exRecNullFrom.getErrorCode());

        ForbiddenException exRecNullTo = assertThrows(ForbiddenException.class,
            () -> policy.validateDashboardAccess(Role.RECEPTIONIST, today, null, now, ZONE));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exRecNullTo.getErrorCode());

        // P5-F02: Biên chuyển ngày theo Asia/Ho_Chi_Minh (00:00:00 VN = 17:00 UTC hôm trước)
        Instant startOfDayVn = vn(2026, 10, 15, 0, 0, 0);
        assertDoesNotThrow(() -> policy.validateDashboardAccess(Role.RECEPTIONIST, today, today, startOfDayVn, ZONE));

        ForbiddenException exUtcYesterday = assertThrows(ForbiddenException.class,
            () -> policy.validateDashboardAccess(Role.RECEPTIONIST, yesterday, yesterday, startOfDayVn, ZONE));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exUtcYesterday.getErrorCode());

        Instant endOfDayVn = vn(2026, 10, 15, 23, 59, 59);
        assertDoesNotThrow(() -> policy.validateDashboardAccess(Role.RECEPTIONIST, today, today, endOfDayVn, ZONE));

        ForbiddenException exEndOfDayTomorrow = assertThrows(ForbiddenException.class,
            () -> policy.validateDashboardAccess(Role.RECEPTIONIST, tomorrow, tomorrow, endOfDayVn, ZONE));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exEndOfDayTomorrow.getErrorCode());
    }
}
