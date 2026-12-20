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
    private final PendingPaymentGuard pendingPaymentGuard;
    private final BillingService billingService = new BillingService();

    public ReservationLifecycleService(ReservationRepository domainReservations,
                                       RoomRepository domainRooms,
                                       RoomPort roomPort,
                                       PendingPaymentGuard pendingPaymentGuard) {
        this.domainReservations = domainReservations;
        this.domainRooms = domainRooms;
        this.roomPort = roomPort;
        this.pendingPaymentGuard = pendingPaymentGuard;
    }

    /**
     * BR-27, BR-09, BR-91, BR-92: sửa thông tin khách của đơn CONFIRMED hoặc CHECKED_IN.
     * Đọc bản ghi trước rồi khóa đơn ({@code findByIdForUpdate}) để vừa bảo đảm thứ tự khóa đơn trước,
     * chặn khi có giao dịch tiền dở dang (OPEN-49), vừa phát hiện xung đột version giữa hai lần sửa đồng thời.
     */
    @Transactional
    public ReservationUseCase.ReservationView updateGuest(UUID reservationId, GuestInfo guestInfo) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(guestInfo, "Thông tin khách không được null");

        Reservation beforeLock = domainReservations.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        Reservation res = domainReservations.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        if (res.getVersion() != beforeLock.getVersion()) {
            throw new ConflictException(ErrorCode.CONCURRENT_CONFLICT,
                    "Đơn đặt phòng vừa được cập nhật đồng thời; vui lòng tải lại và thử lại");
        }
        pendingPaymentGuard.ensureNone(reservationId);

        res.updateGuest(guestInfo);
        Reservation saved = domainReservations.saveWithVersion(res);
        String roomNumber = saved.getAssignedRoomId() == null ? null
                : domainRooms.findById(saved.getAssignedRoomId()).map(Room::getRoomNumber).orElse(null);
        return toView(saved, roomNumber);
    }

    /**
     * BR-08, BR-65, BR-91, BR-92: gán trước phòng AVAILABLE cùng loại cho đơn CONFIRMED.
     * Thứ tự khóa thống nhất với hms-domain (cancel/reschedule): khóa đơn trước (findByIdForUpdate),
     * kiểm tra giao dịch tiền dở dang (OPEN-49), rồi mới đọc và cập nhật phòng sau.
     */
    @Transactional
    public ReservationUseCase.ReservationView preAssignRoom(UUID reservationId, UUID roomId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(roomId, "Mã phòng không được null");

        Reservation res = domainReservations.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        pendingPaymentGuard.ensureNone(reservationId);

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
     * BR-08, BR-65, BR-91, BR-92: bỏ gán phòng trước của đơn CONFIRMED, trả phòng RESERVED về AVAILABLE.
     * Thứ tự khóa thống nhất với hms-domain (cancel/reschedule): khóa đơn trước (findByIdForUpdate),
     * kiểm tra giao dịch tiền dở dang (OPEN-49), rồi mới đọc và cập nhật phòng sau.
     */
    @Transactional
    public ReservationUseCase.ReservationView unassignRoom(UUID reservationId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");

        Reservation res = domainReservations.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        pendingPaymentGuard.ensureNone(reservationId);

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
