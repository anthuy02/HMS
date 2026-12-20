package com.team12.hms.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.application.IdempotencyGuard;
import com.hms.domain.common.ClockProvider;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.Room;
import com.hms.domain.port.IdempotencyStore;
import com.hms.domain.port.PaymentTransactionRepository;
import com.hms.domain.port.ReservationRepository;
import com.hms.domain.port.RoomRepository;
import com.hms.domain.service.CancellationPolicy;
import com.team12.hms.application.port.in.CheckInUseCase;
import com.team12.hms.application.port.out.ReservationPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

@Service
public class CheckInAppService implements CheckInUseCase {
    private final ReservationRepository reservations;
    private final RoomRepository rooms;
    private final ReservationPort reservationView;
    private final IdempotencyStore idempotency;
    private final IdempotencyGuard guard;
    private final PendingPaymentGuard pendingPaymentGuard;
    private final ClockProvider clock;
    private final ObjectMapper json;
    private final CancellationPolicy cancellationPolicy = new CancellationPolicy();

    public CheckInAppService(ReservationRepository reservations, RoomRepository rooms,
                             ReservationPort reservationView, IdempotencyStore idempotency,
                             PaymentTransactionRepository payments, PendingPaymentGuard pendingPaymentGuard,
                             ClockProvider clock, ObjectMapper json) {
        this.reservations = reservations;
        this.rooms = rooms;
        this.reservationView = reservationView;
        this.idempotency = idempotency;
        this.guard = new IdempotencyGuard(idempotency, payments);
        this.pendingPaymentGuard = pendingPaymentGuard;
        this.clock = clock;
        this.json = json;
    }

    @Override
    @Transactional
    public Result checkIn(UUID reservationId, UUID roomId, String idempotencyKey) {
        Instant now = clock.now();
        var decision = guard.beginCheckIn(idempotencyKey, reservationId, roomId, now);
        if (decision.isReplay()) {
            return readResponse(decision.existingRecord().getResponseBodyJson());
        }

        // Thứ tự khóa thống nhất với hms-domain (cancel/reschedule) và ReservationLifecycleService (BR-91, BR-92):
        // khóa đơn trước (findByIdForUpdate), kiểm tra giao dịch tiền dở dang (OPEN-49), rồi mới đọc và ghi phòng/đơn.
        Reservation reservation = reservations.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        pendingPaymentGuard.ensureNone(reservationId);

        ZoneId zone = clock.getBusinessZone();
        UUID selectedRoomId = roomId == null ? reservation.getAssignedRoomId() : roomId;
        if (selectedRoomId == null) {
            reservation.validateCheckInWindow(now, zone, cancellationPolicy);
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Chọn phòng để nhận phòng");
        }
        Room room = rooms.findById(selectedRoomId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng"));

        // Một lần thử thất bại chưa đổi trạng thái. Khi thử lại, kiểm cửa sổ theo đồng hồ hiện tại.
        reservation.checkInTo(room, now, zone, cancellationPolicy);
        rooms.saveWithVersion(room);
        reservations.saveWithVersion(reservation);

        Result result = reservationView.findById(reservationId).map(CheckInAppService::toResult).orElseThrow();
        idempotency.saveCompletedResponse(idempotencyKey, 200, writeResponse(result));
        return result;
    }

    private static Result toResult(com.team12.hms.domain.reservation.Reservation r) {
        return new Result(r.getId(), r.getReservationCode(), r.getBookingType(), r.getGuestName(), r.getGuestPhone(),
                r.getGuestEmail(), r.getRoomTypeId(), r.getRoomTypeName(), r.getRoomId(), r.getRoomNumber(),
                r.getCheckInDate(), r.getCheckOutDate(), r.getStatus(), r.getTotalPrice(), r.getDepositRequired(),
                r.getDepositPaid());
    }

    private String writeResponse(Result response) {
        try {
            return json.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không thể lưu phản hồi check-in", e);
        }
    }

    private Result readResponse(String response) {
        try {
            return json.readValue(response, Result.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không thể đọc phản hồi check-in đã lưu", e);
        }
    }
}
