package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.port.ReservationRepository;
import com.hms.domain.port.RoomRepository;
import com.hms.domain.service.BillingService;
import com.team12.hms.application.port.in.ReservationUseCase;
import com.team12.hms.application.port.out.RoomPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Thao tác vòng đời đơn đặt phòng dùng domain chuẩn hms-domain: sửa thông tin khách (BR-27)
 * và gán / bỏ gán phòng trước (BR-08, BR-65, BR-92).
 */
@Service
public class ReservationLifecycleService {

    private final ReservationRepository domainReservations;
    private final RoomRepository domainRooms;
    private final RoomPort roomPort;
    private final BillingService billingService = new BillingService();

    public ReservationLifecycleService(ReservationRepository domainReservations,
                                       RoomRepository domainRooms,
                                       RoomPort roomPort) {
        this.domainReservations = domainReservations;
        this.domainRooms = domainRooms;
        this.roomPort = roomPort;
    }

    /** BR-27, BR-09, BR-92: sửa thông tin khách của đơn CONFIRMED hoặc CHECKED_IN, lưu theo version. */
    @Transactional
    public ReservationUseCase.ReservationView updateGuest(UUID reservationId, GuestInfo guestInfo) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(guestInfo, "Thông tin khách không được null");

        Reservation res = domainReservations.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        res.updateGuest(guestInfo);
        Reservation saved = domainReservations.saveWithVersion(res);
        String roomNumber = saved.getAssignedRoomId() == null ? null
                : domainRooms.findById(saved.getAssignedRoomId()).map(Room::getRoomNumber).orElse(null);
        return toView(saved, roomNumber);
    }

    /**
     * BR-08, BR-65, BR-92: gán trước phòng AVAILABLE cùng loại cho đơn CONFIRMED.
     * Thứ tự ghi khóa: rooms trước, reservations sau (đồng nhất với CheckInAppService và ReservationService).
     */
    @Transactional
    public ReservationUseCase.ReservationView preAssignRoom(UUID reservationId, UUID roomId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(roomId, "Mã phòng không được null");

        Reservation res = domainReservations.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        Room room = domainRooms.findById(roomId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng"));

        res.assignRoom(roomId);
        if (room.isDeleted()
                || !room.getRoomTypeId().equals(res.getRoomTypeId())
                || room.getStatus() != RoomStatus.AVAILABLE) {
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                    "Phòng khác loại, đã xóa mềm hoặc không ở trạng thái AVAILABLE");
        }
        room.transitionTo(RoomStatus.RESERVED, null);

        Room savedRoom = domainRooms.saveWithVersion(room);
        Reservation savedRes = domainReservations.saveWithVersion(res);
        return toView(savedRes, savedRoom.getRoomNumber());
    }

    /**
     * BR-08, BR-65, BR-92: bỏ gán phòng trước của đơn CONFIRMED, trả phòng RESERVED về AVAILABLE.
     * Thứ tự ghi khóa: rooms trước, reservations sau.
     */
    @Transactional
    public ReservationUseCase.ReservationView unassignRoom(UUID reservationId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");

        Reservation res = domainReservations.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        UUID oldRoomId = res.getAssignedRoomId();
        res.unassignRoom();

        Room room = domainRooms.findById(oldRoomId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đã gán"));
        room.transitionTo(RoomStatus.AVAILABLE, null);

        domainRooms.saveWithVersion(room);
        Reservation savedRes = domainReservations.saveWithVersion(res);
        return toView(savedRes, null);
    }

    ReservationUseCase.ReservationView toView(Reservation res, String roomNumber) {
        String roomTypeName = roomPort.findRoomTypeById(res.getRoomTypeId())
                .map(com.team12.hms.domain.room.RoomType::getName)
                .orElse(null);
        int nights = res.getBookingType() == BookingType.NIGHTLY
                ? (int) ChronoUnit.DAYS.between(res.getCheckInDate(), res.getCheckOutDate()) : 0;
        int hours = res.getHourlyDurationHours() == null ? 0 : res.getHourlyDurationHours();
        BigDecimal roomCharge = billingService.calcRoomCharge(
                res.getBookingType(), nights, hours, res.getSnapshot().nightlyRate());
        return new ReservationUseCase.ReservationView(res, roomTypeName, roomNumber, roomCharge);
    }
}
