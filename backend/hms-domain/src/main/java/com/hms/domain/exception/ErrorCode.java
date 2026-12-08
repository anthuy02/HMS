package com.hms.domain.exception;

/**
 * Mã lỗi chuẩn hóa cho toàn hệ thống HMS, chứa HTTP status tương ứng để ánh xạ ở API layer.
 */
public enum ErrorCode {
    // HTTP 400 - Bad Request (Lỗi cấu hình / tham số hệ thống)
    INVALID_CONFIG(400, "Cấu hình hệ thống không hợp lệ"),
    INVALID_REPORT_PERIOD(400, "Kỳ báo cáo không hợp lệ hoặc vượt quá 366 ngày"),
    MISSING_IDEMPOTENCY_KEY(400, "Thiếu Idempotency-Key bắt buộc"),

    // HTTP 403 - Forbidden (Phân quyền)
    FORBIDDEN_ACTION(403, "Không có quyền thực hiện hành động này"),

    // HTTP 404 - Not Found (Không tìm thấy thực thể) - TODO(OPEN-39)
    ENTITY_NOT_FOUND(404, "Không tìm thấy dữ liệu yêu cầu"),

    // HTTP 409 - Conflict (Xung đột trạng thái / Hết phòng / Trùng lặp / Bảo vệ Admin)
    ILLEGAL_STATE_TRANSITION(409, "Chuyển trạng thái không hợp lệ"),
    INVALID_OPERATION_STATE(409, "Trạng thái hiện tại không cho phép thực hiện thao tác này"),
    ADMIN_PROTECTION_VIOLATION(409, "Không được tự hạ quyền hoặc vô hiệu hóa tài khoản quản trị cuối cùng"),
    ROOM_NOT_AVAILABLE(409, "Không còn phòng trống khả dụng"),
    ACTIVE_RESERVATIONS_EXIST(409, "Không thể thao tác vì còn đơn đặt phòng liên kết"),
    CONCURRENT_CONFLICT(409, "Xung đột thao tác đồng thời"),
    DUPLICATE_ENTITY(409, "Dữ liệu bị trùng lặp"),

    // HTTP 422 - Unprocessable Entity (Dữ liệu nghiệp vụ không hợp lệ)
    INVALID_GUEST_INFO(422, "Thông tin khách không hợp lệ"),
    INVALID_STAY_DATES(422, "Khoảng thời gian lưu trú không hợp lệ"),
    CAPACITY_EXCEEDED(422, "Số lượng khách vượt quá sức chứa cho phép"),
    INVALID_SERVICE_CHARGE(422, "Dữ liệu dịch vụ phát sinh không hợp lệ"),
    INVALID_VOUCHER(422, "Mã voucher không hợp lệ hoặc không áp dụng được cho đơn này"),
    INVALID_PAYMENT_AMOUNT(422, "Số tiền thanh toán không khớp với số dư cần trả"),
    IDEMPOTENCY_PAYLOAD_MISMATCH(422, "Trùng Idempotency-Key nhưng nội dung yêu cầu khác nhau"),
    INVALID_USER_DATA(422, "Dữ liệu người dùng hoặc mật khẩu không hợp lệ"),
    INVALID_HOLIDAY_DATE(422, "Ngày lễ không hợp lệ hoặc rơi vào ngày 29/02"),
    INVALID_SYSTEM_CONFIG_PARAM(422, "Tham số cấu hình hệ thống ngoài miền cho phép"),
    INVALID_ROOM_DATA(422, "Dữ liệu phòng hoặc số phòng không hợp lệ"),
    INVALID_ROOM_TYPE_DATA(422, "Dữ liệu loại phòng hoặc sức chứa không hợp lệ"),

    // HTTP 502 - Bad Gateway (Lỗi cổng thanh toán) - TODO(OPEN-38)
    PAYMENT_GATEWAY_FAILED(502, "Giao dịch qua cổng thanh toán thất bại");

    private final int httpStatus;
    private final String defaultMessage;

    ErrorCode(int httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
