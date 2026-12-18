package com.team12.hms.application.port.in;

import com.hms.domain.model.Reservation;

import java.math.BigDecimal;

/** Đơn vừa tạo kèm tên loại phòng và tiền phòng trước giảm giá (BR-50, BR-53). */
public record ReservationDetail(Reservation reservation, String roomTypeName, BigDecimal roomCharge) {
}
