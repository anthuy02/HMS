package com.team12.hms.application.service;

import java.util.UUID;

/**
 * Mã đơn hiển thị. Lược đồ v2 không có cột reservation_code (SRS Table 6) nên mã được suy ra xác định từ
 * reservation_id: cùng một đơn luôn có cùng mã ở POST, GET chi tiết và GET danh sách.
 */
public final class ReservationCodes {
    private ReservationCodes() {}

    public static String of(UUID reservationId) {
        return "RES-" + reservationId.toString().substring(0, 8).toUpperCase();
    }
}
