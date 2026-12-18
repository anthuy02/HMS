package com.team12.hms.application.port.in;

import com.team12.hms.domain.reservation.Reservation;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface ReservationUseCase {
    List<Reservation> getAllReservations();
    Optional<Reservation> getById(UUID id);
    Map<String, Object> checkAvailability(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut);
    /** BR-90, BR-91: tạo đơn, kiểm tồn, thu cọc qua cổng thanh toán, lưu idempotency. */
    ReservationDetail createReservation(CreateReservationCommand command, UUID actorId, String idempotencyKey);
    Map<String, Object> cancelReservation(UUID id);
}
