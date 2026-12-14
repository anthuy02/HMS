package com.team12.hms.application.service;

import com.hms.application.CreateReservationCmd;
import com.hms.application.ReservationService;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.service.BillingService;
import com.team12.hms.application.port.in.CreateReservationCommand;
import com.team12.hms.application.port.in.ReservationDetail;
import com.team12.hms.application.port.in.ReservationUseCase;
import com.team12.hms.application.port.out.ReservationPort;
import com.team12.hms.application.port.out.RoomPort;
import com.team12.hms.domain.common.ClockProvider;
import com.team12.hms.domain.reservation.CancellationPolicy;
import com.team12.hms.domain.reservation.Reservation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class ReservationAppService implements ReservationUseCase {

    private final ReservationPort reservationPort;
    private final RoomPort roomPort;
    private final ClockProvider clockProvider;
    private final ReservationService reservationService;
    private final BillingService billingService = new BillingService();

    public ReservationAppService(ReservationPort reservationPort,
                                 RoomPort roomPort,
                                 ClockProvider clockProvider,
                                 ReservationService reservationService) {
        this.reservationPort = reservationPort;
        this.roomPort = roomPort;
        this.clockProvider = clockProvider;
        this.reservationService = reservationService;
    }

    @Override
    public List<Reservation> getAllReservations() {
        return reservationPort.findAll();
    }

    @Override
    public Optional<Reservation> getById(UUID id) {
        return reservationPort.findById(id);
    }

    @Override
    public Map<String, Object> checkAvailability(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut) {
        final LocalDate effCheckIn = checkIn != null ? checkIn : clockProvider.today();
        final LocalDate effCheckOut = checkOut != null ? checkOut : effCheckIn.plusDays(1);

        long totalEligibleRooms;
        long bookedRooms;

        if (roomTypeId != null) {
            totalEligibleRooms = roomPort.countAvailableRoomsByTypeId(roomTypeId);
            bookedRooms = reservationPort.countOverlappingReservations(roomTypeId, effCheckIn, effCheckOut);
        } else {
            totalEligibleRooms = roomPort.findAllRooms().stream()
                    .filter(r -> !"OUT_OF_SERVICE".equalsIgnoreCase(r.getStatus().name()))
                    .count();
            bookedRooms = reservationPort.findAll().stream()
                    .filter(r -> ("CONFIRMED".equals(r.getStatus()) || "CHECKED_IN".equals(r.getStatus()))
                            && r.getCheckInDate().isBefore(effCheckOut)
                            && r.getCheckOutDate().isAfter(effCheckIn))
                    .count();
        }

        long availableCount = Math.max(0, totalEligibleRooms - bookedRooms);
        return Map.of(
            "roomTypeId", roomTypeId != null ? roomTypeId.toString() : "ALL",
            "checkInDate", effCheckIn.toString(),
            "checkOutDate", effCheckOut.toString(),
            "totalRooms", totalEligibleRooms,
            "bookedRooms", bookedRooms,
            "availableCount", availableCount,
            "status", availableCount > 0 ? "AVAILABLE" : "FULL"
        );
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

        com.hms.domain.model.Reservation created = reservationService.create(cmd, actorId, idempotencyKey);

        String roomTypeName = roomPort.findRoomTypeById(created.getRoomTypeId())
                .map(com.team12.hms.domain.room.RoomType::getName).orElse(null);
        int nights = created.getBookingType() == BookingType.NIGHTLY
                ? (int) ChronoUnit.DAYS.between(created.getCheckInDate(), created.getCheckOutDate()) : 0;
        int hours = created.getHourlyDurationHours() == null ? 0 : created.getHourlyDurationHours();
        BigDecimal roomCharge = billingService.calcRoomCharge(
                created.getBookingType(), nights, hours, created.getSnapshot().nightlyRate());
        return new ReservationDetail(created, roomTypeName, roomCharge);
    }

    @Override
    @Transactional
    public Map<String, Object> cancelReservation(UUID id) {
        Reservation res = reservationPort.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn đặt phòng."));

        if ("CANCELLED".equals(res.getStatus())) {
            throw new IllegalStateException("Đơn đặt phòng này đã được hủy trước đó.");
        }

        // BR-21, BR-22: Tính toán chính xác thời gian còn lại H đến giờ nhận phòng (14:00 ngày check-in, múi giờ VN)
        ZonedDateTime checkInStandardTime = res.getCheckInDate().atTime(14, 0).atZone(ClockProvider.ZONE_VN);
        ZonedDateTime nowZoned = clockProvider.nowZoned();

        long secondsDiff = Duration.between(nowZoned, checkInStandardTime).getSeconds();
        double hoursRemaining = Math.max(0.0, (double) secondsDiff / 3600.0);

        var refundCalc = CancellationPolicy.calculateRefund(res.getDepositPaid(), hoursRemaining);

        res.setStatus("CANCELLED");
        res.setDepositForfeited(refundCalc.forfeitedAmount());
        reservationPort.save(res);

        return Map.of(
            "reservationId", res.getId(),
            "status", "CANCELLED",
            "hoursRemaining", Math.round(hoursRemaining * 100.0) / 100.0,
            "refundPercent", refundCalc.refundPercentage(),
            "refundAmount", refundCalc.refundAmount(),
            "forfeitedAmount", refundCalc.forfeitedAmount()
        );
    }
}
