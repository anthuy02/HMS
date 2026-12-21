package com.team12.hms.application.port.in;

import com.hms.application.RescheduleCmd;
import com.hms.domain.model.GuestInfo;
import com.team12.hms.domain.reservation.Reservation;

import java.math.BigDecimal;
import java.time.Instant;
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
    /** BR-21..24, BR-26, BR-90, BR-91: hủy đơn qua hms-domain, hoàn cọc theo H, trả phòng RESERVED. */
    CancelResult cancelReservation(UUID id, UUID actorId, String idempotencyKey);
    /** BR-25, BR-26, BR-55, BR-63, BR-90, BR-91: đổi lịch đơn NIGHTLY khi H >= 24h. */
    ReservationView rescheduleReservation(UUID id, RescheduleCmd command, UUID actorId, String idempotencyKey);
    /** BR-27, BR-09, BR-92: sửa thông tin khách cho đơn CONFIRMED hoặc CHECKED_IN. */
    ReservationView updateGuest(UUID id, GuestInfo guestInfo);
    /** BR-08, BR-65, BR-92: gán trước một phòng AVAILABLE cùng loại cho đơn CONFIRMED. */
    ReservationView preAssignRoom(UUID id, UUID roomId);
    /** BR-08, BR-65, BR-92: bỏ gán phòng trước của đơn CONFIRMED, trả phòng về AVAILABLE. */
    ReservationView unassignRoom(UUID id);

    record CancelResult(
            UUID reservationId,
            String status,
            BigDecimal refundAmount,
            BigDecimal depositPaid,
            boolean depositForfeited,
            Instant cancelledAt
    ) {}

    record ReservationView(
            com.hms.domain.model.Reservation reservation,
            String roomTypeName,
            String roomNumber,
            BigDecimal roomCharge
    ) {}
}
