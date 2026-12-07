package com.hms.application;

import java.time.LocalDate;

/**
 * Lệnh đầu vào đổi lịch đơn đặt phòng theo đêm (Hình 2a, BR-25, OPEN-7).
 * Quy ước {@code voucherCode} (OPEN-7):
 * {@code null} = giữ voucher cũ; chuỗi rỗng/blank {@code ""} = gỡ voucher; chuỗi khác rỗng = áp mã mới.
 */
public record RescheduleCmd(
    LocalDate newCheckInDate,
    LocalDate newCheckOutDate,
    String voucherCode
) {
}
