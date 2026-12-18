package com.team12.hms.application.port.in;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public interface CheckInUseCase {
    Result checkIn(UUID reservationId, UUID roomId, String idempotencyKey);

    record Result(
            UUID id,
            String reservationCode,
            String bookingType,
            String guestName,
            String guestPhone,
            String guestEmail,
            UUID roomTypeId,
            String roomTypeName,
            UUID roomId,
            String roomNumber,
            LocalDate checkInDate,
            LocalDate checkOutDate,
            String status,
            BigDecimal totalPrice,
            BigDecimal depositRequired,
            BigDecimal depositPaid
    ) {}
}
