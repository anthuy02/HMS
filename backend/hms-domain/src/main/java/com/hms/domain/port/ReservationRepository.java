package com.hms.domain.port;

import com.hms.domain.common.TimeInterval;
import com.hms.domain.model.Reservation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port lưu trữ đơn đặt phòng (Hình 2b, BR-61, BR-63, BR-92).
 */
public interface ReservationRepository {
    Optional<Reservation> findById(UUID id);

    /**
     * Truy vấn các đơn đang chiếm phòng của loại phòng {@code roomTypeId} giao với khoảng {@code period}.
     * Hợp đồng (BR-61, BR-63): chỉ trả về các đơn ở trạng thái {@code CONFIRMED} hoặc {@code CHECKED_IN}
     * có khoảng chiếm phòng giao với {@code period}; loại trừ {@code CANCELLED}, {@code NO_SHOW}, {@code CHECKED_OUT}.
     */
    List<Reservation> findActiveByRoomTypeInPeriod(UUID roomTypeId, TimeInterval period);

    Reservation saveWithVersion(Reservation res);
}
