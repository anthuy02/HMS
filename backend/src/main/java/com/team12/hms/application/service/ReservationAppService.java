package com.team12.hms.application.service;

import com.hms.application.CreateReservationCmd;
import com.hms.application.RescheduleCmd;
import com.hms.application.ReservationService;
import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.hms.domain.service.BillingService;
import com.hms.domain.service.RoomAvailabilityChecker;
import com.team12.hms.application.port.in.CreateReservationCommand;
import com.team12.hms.application.port.in.ReservationDetail;
import com.team12.hms.application.port.in.ReservationUseCase;
import com.team12.hms.application.port.out.IdempotentResponseMetaPort;
import com.team12.hms.application.port.out.ReservationPort;
import com.team12.hms.application.port.out.RoomPort;
import com.team12.hms.domain.common.ClockProvider;
import com.team12.hms.domain.reservation.Reservation;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class ReservationAppService implements ReservationUseCase {

    private final ReservationPort reservationPort;
    private final RoomPort roomPort;
    private final ClockProvider clockProvider;
    private final ReservationService reservationService;
    private final com.hms.domain.port.RoomTypeRepository domainRoomTypes;
    private final com.hms.domain.port.RoomRepository domainRooms;
    private final com.hms.domain.port.ReservationRepository domainReservations;
    private final com.hms.domain.port.PaymentTransactionRepository domainPayments;
    private final IdempotentResponseMetaPort responseMeta;
    private final ReservationCreateGate createGate;
    private final com.team12.hms.infrastructure.domainport.ReservationTxRunner transactionRunner;
    private final ReservationLifecycleService lifecycleService;
    private final RoomAvailabilityChecker availabilityChecker = new RoomAvailabilityChecker();
    private final BillingService billingService = new BillingService();

    public ReservationAppService(ReservationPort reservationPort,
                                 RoomPort roomPort,
                                 ClockProvider clockProvider,
                                 ReservationService reservationService,
                                 com.hms.domain.port.RoomTypeRepository domainRoomTypes,
                                 com.hms.domain.port.RoomRepository domainRooms,
                                 com.hms.domain.port.ReservationRepository domainReservations,
                                 com.hms.domain.port.PaymentTransactionRepository domainPayments,
                                 IdempotentResponseMetaPort responseMeta,
                                 ReservationCreateGate createGate,
                                 com.team12.hms.infrastructure.domainport.ReservationTxRunner transactionRunner,
                                 ReservationLifecycleService lifecycleService) {
        this.transactionRunner = transactionRunner;
        this.createGate = createGate;
        this.responseMeta = responseMeta;
        this.domainRoomTypes = domainRoomTypes;
        this.domainRooms = domainRooms;
        this.domainReservations = domainReservations;
        this.domainPayments = domainPayments;
        this.reservationPort = reservationPort;
        this.roomPort = roomPort;
        this.clockProvider = clockProvider;
        this.reservationService = reservationService;
        this.lifecycleService = lifecycleService;
    }

    @Override
    public List<Reservation> getAllReservations() {
        return reservationPort.findAll();
    }

    @Override
    public Optional<Reservation> getById(UUID id) {
        return reservationPort.findById(id);
    }

    /**
     * BR-60, BR-61, BR-63: số suất còn lại của một loại phòng trên khoảng [checkIn 14:00, checkOut 12:00).
     * Nhu cầu là số phòng bị chiếm đồng thời lớn nhất tại bất kỳ thời điểm nào trong khoảng, không phải tổng
     * số đơn giao khoảng: hai đơn 10-11 và 12-13 nối tiếp nhau chỉ chiếm 1 phòng tại mọi thời điểm.
     */
    @Override
    public Map<String, Object> checkAvailability(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut) {
        if (roomTypeId == null) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA, "Thiếu mã loại phòng");
        }
        if (checkIn == null || checkOut == null || !checkOut.isAfter(checkIn)) {
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES,
                    "Cần ngày nhận phòng và ngày trả phòng sau ngày nhận phòng");
        }
        domainRoomTypes.findById(roomTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng"));

        ZoneId zone = BusinessZone.ZONE;
        TimeInterval requested = com.hms.domain.model.Reservation.occupancyIntervalOf(
                BookingType.NIGHTLY, checkIn, checkOut, null, null, zone);
        int supply = domainRooms.countActiveSupplyByType(roomTypeId);
        List<TimeInterval> occupied = new ArrayList<>();
        for (com.hms.domain.model.Reservation r : domainReservations.findActiveByRoomTypeInPeriod(roomTypeId, requested)) {
            occupied.add(r.getOccupancyInterval(zone));
        }
        int available = Math.max(0, availabilityChecker.countAvailable(supply, occupied, requested));
        int peakOccupied = Math.min(supply, supply - available);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("roomTypeId", roomTypeId.toString());
        result.put("checkIn", checkIn.toString());
        result.put("checkOut", checkOut.toString());
        result.put("totalRooms", (long) supply);
        result.put("bookedRooms", (long) peakOccupied);
        result.put("availableCount", (long) available);
        result.put("status", available > 0 ? "AVAILABLE" : "FULL");
        return result;
    }

    /**
     * UC-07: tạo đơn đặt phòng. Không gắn {@code @Transactional} ở đây: {@link ReservationService} tự quản lý
     * các giao dịch (checkAndLock, giao dịch ngoài giữ khóa loại phòng, giao dịch lồng thu cọc) theo BR-91.
     */
    @Override
    public ReservationDetail createReservation(CreateReservationCommand c, UUID actorId, String idempotencyKey) {
        Objects.requireNonNull(c, "Lệnh tạo đơn không được null");
        Objects.requireNonNull(actorId, "Mã người thực hiện không được null");

        // BR-09: GuestInfo tự chuẩn hóa (trim tên, email rỗng -> null) và ném 422 INVALID_GUEST_INFO.
        GuestInfo guest = new GuestInfo(c.guestName(), c.guestPhone(), c.guestEmail());
        if (c.roomTypeId() == null) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA, "Thiếu mã loại phòng");
        }
        if (c.bookingType() == null) {
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Thiếu loại đặt phòng (NIGHTLY hoặc HOURLY)");
        }
        if (c.checkInDate() == null) {
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Thiếu ngày nhận phòng");
        }
        final LocalDate checkOut;
        final LocalTime hourlyStart;
        final int hourlyHours;
        if (c.bookingType() == BookingType.NIGHTLY) {
            if (c.checkOutDate() == null) {
                throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Thiếu ngày trả phòng");
            }
            checkOut = c.checkOutDate();
            hourlyStart = null;
            hourlyHours = 0;
        } else {
            // BR-04: thuê giờ trong cùng một ngày.
            if (c.checkOutDate() != null && !c.checkOutDate().equals(c.checkInDate())) {
                throw new ValidationException(ErrorCode.INVALID_STAY_DATES,
                        "Đơn theo giờ phải có ngày trả phòng trùng ngày nhận phòng");
            }
            if (c.hourlyStartTime() == null || c.hourlyDurationHours() == null) {
                throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Thiếu giờ bắt đầu hoặc số giờ thuê");
            }
            checkOut = c.checkInDate();
            hourlyStart = c.hourlyStartTime();
            hourlyHours = c.hourlyDurationHours();
        }
        List<LocalDate> births = c.childBirthDates() == null ? List.of() : c.childBirthDates();
        if (births.stream().anyMatch(Objects::isNull)) {
            throw new ValidationException(ErrorCode.INVALID_GUEST_INFO, "Ngày sinh trẻ em không hợp lệ");
        }

        CreateReservationCmd cmd = new CreateReservationCmd(
                c.bookingType(), c.roomTypeId(), guest, Boolean.TRUE.equals(c.vipGuest()),
                c.adultCount() == null ? 1 : c.adultCount(), List.copyOf(births),
                c.checkInDate(), checkOut, hourlyStart, hourlyHours, c.voucherCode());

        return createGate.run(() -> {
            com.hms.domain.model.Reservation created = transactionRunner.runCreate(
                    () -> reservationService.create(cmd, actorId, idempotencyKey));

            // BR-90: Đọc tên hạng phòng đã chốt sau khi commit. Giữ cổng đến hết truy vấn này để
            // lượt tạo đơn kế tiếp không lấy cả hai kết nối khi lượt hiện tại đang dựng phản hồi.
            String roomTypeName = responseMeta.frozenRoomTypeName(idempotencyKey)
                    .or(() -> roomPort.findRoomTypeById(created.getRoomTypeId())
                            .map(com.team12.hms.domain.room.RoomType::getName))
                    .orElse(null);
            int nights = created.getBookingType() == BookingType.NIGHTLY
                    ? (int) ChronoUnit.DAYS.between(created.getCheckInDate(), created.getCheckOutDate()) : 0;
            int hours = created.getHourlyDurationHours() == null ? 0 : created.getHourlyDurationHours();
            BigDecimal roomCharge = billingService.calcRoomCharge(
                    created.getBookingType(), nights, hours, created.getSnapshot().nightlyRate());
            return new ReservationDetail(created, roomTypeName, roomCharge);
        });
    }

    @Override
    public CancelResult cancelReservation(UUID id, UUID actorId, String idempotencyKey) {
        Objects.requireNonNull(id, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(actorId, "Mã người thực hiện không được null");
        return createGate.run(() -> {
            com.hms.domain.model.Reservation cancelled = transactionRunner.runCreate(
                    () -> reservationService.cancel(id, actorId, idempotencyKey));
            BigDecimal refundAmount = domainPayments.findByKey(idempotencyKey)
                    .filter(tx -> tx.getType() == TransactionType.DEPOSIT_REFUND
                            && tx.getStatus() == TransactionStatus.SUCCEEDED)
                    .map(PaymentTransaction::getAmount)
                    .orElse(BigDecimal.ZERO);
            return new CancelResult(
                    cancelled.getId(),
                    cancelled.getStatus().name(),
                    refundAmount,
                    cancelled.getDepositPaid(),
                    cancelled.isDepositForfeited(),
                    cancelled.getCancelledAt());
        });
    }

    @Override
    public ReservationView rescheduleReservation(UUID id, RescheduleCmd command, UUID actorId, String idempotencyKey) {
        Objects.requireNonNull(id, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(command, "Lệnh đổi lịch không được null");
        Objects.requireNonNull(actorId, "Mã người thực hiện không được null");
        return createGate.run(() -> {
            com.hms.domain.model.Reservation rescheduled = transactionRunner.runCreate(
                    () -> reservationService.reschedule(id, command, actorId, idempotencyKey));
            String roomTypeName = responseMeta.frozenRoomTypeName(idempotencyKey)
                    .or(() -> roomPort.findRoomTypeById(rescheduled.getRoomTypeId())
                            .map(com.team12.hms.domain.room.RoomType::getName))
                    .orElse(null);
            int nights = rescheduled.getBookingType() == BookingType.NIGHTLY
                    ? (int) ChronoUnit.DAYS.between(rescheduled.getCheckInDate(), rescheduled.getCheckOutDate()) : 0;
            BigDecimal roomCharge = billingService.calcRoomCharge(
                    rescheduled.getBookingType(), nights, 0, rescheduled.getSnapshot().nightlyRate());
            return new ReservationView(rescheduled, roomTypeName, null, roomCharge);
        });
    }

    @Override
    public ReservationView updateGuest(UUID id, GuestInfo guestInfo) {
        return lifecycleService.updateGuest(id, guestInfo);
    }

    @Override
    public ReservationView preAssignRoom(UUID id, UUID roomId) {
        return lifecycleService.preAssignRoom(id, roomId);
    }

    @Override
    public ReservationView unassignRoom(UUID id) {
        return lifecycleService.unassignRoom(id);
    }
}
