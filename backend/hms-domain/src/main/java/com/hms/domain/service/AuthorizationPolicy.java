package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ForbiddenException;
import com.hms.domain.model.Action;
import com.hms.domain.model.PermissionLevel;
import com.hms.domain.model.Role;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * Pure Domain Service phân quyền theo ma trận BR-75, BR-79, BR-124.
 */
public class AuthorizationPolicy {

    @Requirement({"BR-75", "BR-79", "BR-124"})
    public PermissionLevel getPermission(Role role, Action action) {
        Objects.requireNonNull(role, "Vai trò không được null");
        Objects.requireNonNull(action, "Hành động không được null");

        if (action == Action.AUTH) {
            // Hàng 1: Đăng nhập, đăng xuất (TODO(OPEN-23))
            if (role == Role.ADMIN) {
                return PermissionLevel.FULL; // Hàng 1, cột ADMIN: Có
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // Hàng 1, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.FULL; // Hàng 1, cột RECEPTIONIST: Có
            } else {
                return PermissionLevel.FULL; // Hàng 1, cột HOUSEKEEPER: Có
            }
        } else if (action == Action.MANAGE_USER) {
            // Hàng 2: Quản lý tài khoản, vai trò, phân quyền
            if (role == Role.ADMIN) {
                return PermissionLevel.FULL; // Hàng 2, cột ADMIN: Có
            } else if (role == Role.MANAGER) {
                return PermissionLevel.NONE; // Hàng 2, cột MANAGER: Không
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.NONE; // Hàng 2, cột RECEPTIONIST: Không
            } else {
                return PermissionLevel.NONE; // Hàng 2, cột HOUSEKEEPER: Không
            }
        } else if (action == Action.MANAGE_CONFIG) {
            // Hàng 3: Cấu hình hệ thống và danh mục dịch vụ
            if (role == Role.ADMIN) {
                return PermissionLevel.FULL; // Hàng 3, cột ADMIN: Có
            } else if (role == Role.MANAGER) {
                return PermissionLevel.VIEW; // Hàng 3, cột MANAGER: Xem
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.VIEW; // Hàng 3, cột RECEPTIONIST: Xem
            } else {
                return PermissionLevel.NONE; // Hàng 3, cột HOUSEKEEPER: Không
            }
        } else if (action == Action.MANAGE_ROOMS) {
            // Hàng 4: Tạo, sửa, xóa phòng và loại phòng; đặt OUT_OF_SERVICE
            if (role == Role.ADMIN) {
                return PermissionLevel.FULL; // Hàng 4, cột ADMIN: Có
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // Hàng 4, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.VIEW; // Hàng 4, cột RECEPTIONIST: Xem
            } else {
                return PermissionLevel.VIEW; // Hàng 4, cột HOUSEKEEPER: Xem
            }
        } else if (action == Action.MANAGE_PRICING_VOUCHER) {
            // Hàng 5: Giá phòng, voucher (TODO(OPEN-23))
            if (role == Role.ADMIN) {
                return PermissionLevel.VIEW; // Hàng 5, cột ADMIN: Xem
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // Hàng 5, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.VIEW; // Hàng 5, cột RECEPTIONIST: Xem
            } else {
                return PermissionLevel.NONE; // Hàng 5, cột HOUSEKEEPER: Không
            }
        } else if (action == Action.VIEW_ROOMS) {
            // Hàng 6: Xem trạng thái phòng
            if (role == Role.ADMIN) {
                return PermissionLevel.FULL; // Hàng 6, cột ADMIN: Có
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // Hàng 6, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.FULL; // Hàng 6, cột RECEPTIONIST: Có
            } else {
                return PermissionLevel.FULL; // Hàng 6, cột HOUSEKEEPER: Có
            }
        } else if (action == Action.MANAGE_RESERVATION) {
            // Hàng 7: Tìm phòng, đặt, hủy, đổi lịch, gán trước phòng, sửa thông tin khách
            if (role == Role.ADMIN) {
                return PermissionLevel.NONE; // Hàng 7, cột ADMIN: Không
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // Hàng 7, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.FULL; // Hàng 7, cột RECEPTIONIST: Có
            } else {
                return PermissionLevel.NONE; // Hàng 7, cột HOUSEKEEPER: Không
            }
        } else if (action == Action.CHECK_IN_OUT) {
            // Hàng 8: Check-in, check-out
            if (role == Role.ADMIN) {
                return PermissionLevel.NONE; // Hàng 8, cột ADMIN: Không
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // Hàng 8, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.FULL; // Hàng 8, cột RECEPTIONIST: Có
            } else {
                return PermissionLevel.NONE; // Hàng 8, cột HOUSEKEEPER: Không
            }
        } else if (action == Action.MANAGE_SERVICE_CHARGE) {
            // Hàng 9: Thêm dịch vụ, ghi nhận thanh toán, xem số dư, xuất hóa đơn
            if (role == Role.ADMIN) {
                return PermissionLevel.NONE; // Hàng 9, cột ADMIN: Không
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // Hàng 9, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.FULL; // Hàng 9, cột RECEPTIONIST: Có
            } else {
                return PermissionLevel.NONE; // Hàng 9, cột HOUSEKEEPER: Không
            }
        } else if (action == Action.ASSIGN_CLEANING_TASK) {
            // Hàng 10: Giao nhiệm vụ dọn phòng (TODO(OPEN-23))
            if (role == Role.ADMIN) {
                return PermissionLevel.NONE; // Hàng 10, cột ADMIN: Không
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // Hàng 10, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.FULL; // Hàng 10, cột RECEPTIONIST: Có
            } else {
                return PermissionLevel.NONE; // Hàng 10, cột HOUSEKEEPER: Không
            }
        } else if (action == Action.UPDATE_CLEANING_TASK) {
            // Hàng 11: Xem nhiệm vụ dọn phòng; cập nhật trạng thái dọn (CLEANING sang AVAILABLE)
            if (role == Role.ADMIN) {
                return PermissionLevel.NONE; // Hàng 11, cột ADMIN: Không
            } else if (role == Role.MANAGER) {
                return PermissionLevel.VIEW; // Hàng 11, cột MANAGER: Xem
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.VIEW; // Hàng 11, cột RECEPTIONIST: Xem
            } else {
                return PermissionLevel.FULL; // Hàng 11, cột HOUSEKEEPER: Có
            }
        } else if (action == Action.VIEW_DASHBOARD) {
            // Hàng 12: Dashboard và báo cáo
            if (role == Role.ADMIN) {
                return PermissionLevel.FULL;       // Hàng 12, cột ADMIN: Có
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL;       // Hàng 12, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.RESTRICTED; // Hàng 12, cột RECEPTIONIST: Hạn chế (BR-124)
            } else {
                return PermissionLevel.NONE;       // Hàng 12, cột HOUSEKEEPER: Không
            }
        } else {
            // Hàng 12b (Action.VIEW_REVENUE_REPORT): Báo cáo doanh thu, tiền hoàn, cọc mất (BR-124)
            if (role == Role.ADMIN) {
                return PermissionLevel.FULL; // BR-124, cột ADMIN: Có
            } else if (role == Role.MANAGER) {
                return PermissionLevel.FULL; // BR-124, cột MANAGER: Có
            } else if (role == Role.RECEPTIONIST) {
                return PermissionLevel.NONE; // BR-124, cột RECEPTIONIST: Không (403)
            } else {
                return PermissionLevel.NONE; // BR-124, cột HOUSEKEEPER: Không (403)
            }
        }
    }

    @Requirement({"BR-75", "BR-79"})
    public boolean isAllowed(Role role, Action action, boolean writeOperation) {
        // TODO(OPEN-24): Dựng trên getPermission, không viết lại ma trận lần hai
        PermissionLevel level = getPermission(role, action);
        if (level == PermissionLevel.FULL) {
            return true;
        } else if (level == PermissionLevel.VIEW || level == PermissionLevel.RESTRICTED) {
            return !writeOperation; // BR-79: VIEW/RESTRICTED chỉ cho phép đọc (GET), ghi trả false (403)
        } else {
            return false; // BR-75: NONE từ chối mọi thao tác
        }
    }

    @Requirement({"BR-75", "BR-124"})
    public void validateDashboardAccess(Role role, LocalDate from, LocalDate to, Instant now, ZoneId zone) {
        Objects.requireNonNull(role, "Vai trò không được null");
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        // P5-P01, BR-77: Không requireNonNull cho from/to để phân quyền (403) chạy trước kiểm dữ liệu kỳ (400)

        // TODO(OPEN-24): Kiểm tra quyền Dashboard và phạm vi hôm nay cho Lễ tân theo BR-124 (đường duy nhất cho VIEW_DASHBOARD)
        PermissionLevel level = getPermission(role, Action.VIEW_DASHBOARD);
        if (level == PermissionLevel.NONE) {
            throw new ForbiddenException("Vai trò không có quyền xem Dashboard");
        }
        if (level == PermissionLevel.RESTRICTED) {
            LocalDate today = now.atZone(zone).toLocalDate();
            // P5-P01: So sánh null-safe; thiếu ngày đối với Lễ tân cũng bị từ chối 403 vì chưa xác định là hôm nay
            if (!today.equals(from) || !today.equals(to)) {
                throw new ForbiddenException("Lễ tân chỉ được xem thống kê vận hành của ngày hôm nay");
            }
        }
        // FULL (ADMIN, MANAGER): return ngay không đọc from/to; kỳ báo cáo do ReportCalculator.validateReportPeriod kiểm (400)
    }
}
