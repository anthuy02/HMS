package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.IllegalStateTransitionException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.service.CancellationPolicy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Đơn đặt phòng khách sạn (BR-01, BR-08, BR-21..25, BR-27, BR-37, BR-55, BR-60, BR-66, BR-80, BR-81, BR-83).
 */
public final class Reservation {
    private static final LocalTime STANDARD_CHECK_IN_TIME = LocalTime.of(14, 0);   // BR-01, BR-60
    private static final LocalTime STANDARD_CHECK_OUT_TIME = LocalTime.of(12, 0);  // BR-01, BR-60

    private final UUID id;
    private final BookingType bookingType;
    private final UUID roomTypeId;
    private UUID assignedRoomId;
    private final UUID createdByUserId;
    private ReservationStatus status;
    private GuestInfo guest;
    private final boolean vipGuest;
    private final int adultCount;
    private final int child6To11Count;
    private final int childUnder6Count;
    private LocalDate checkInDate;
    private LocalDate checkOutDate;
    private final LocalTime hourlyStartTime;
    private final Integer hourlyDurationHours;
    private BigDecimal depositRequired;
    private BigDecimal depositPaid;
    private boolean depositForfeited;
    private PricingSnapshot snapshot;
    private final Instant createdAt;
    private Instant cancelledAt;
    private Instant noShowAt;
    private Instant actualCheckInTime;
    private Instant actualCheckOutTime;
    private long version;

    private Reservation(
        UUID id, BookingType bookingType, UUID roomTypeId, UUID assignedRoomId, UUID createdByUserId,
        ReservationStatus status, GuestInfo guest, boolean vipGuest, int adultCount, int child6To11Count,
        int childUnder6Count, LocalDate checkInDate, LocalDate checkOutDate, LocalTime hourlyStartTime,
        Integer hourlyDurationHours, BigDecimal depositRequired, BigDecimal depositPaid, boolean depositForfeited,
        PricingSnapshot snapshot, Instant createdAt, Instant cancelledAt, Instant noShowAt,
        Instant actualCheckInTime, Instant actualCheckOutTime, long version
    ) {
        this.id = id;
        this.bookingType = bookingType;
        this.roomTypeId = roomTypeId;
        this.assignedRoomId = assignedRoomId;
        this.createdByUserId = createdByUserId;
        this.status = status;
        this.guest = guest;
        this.vipGuest = vipGuest;
        this.adultCount = adultCount;
        this.child6To11Count = child6To11Count;
        this.childUnder6Count = childUnder6Count;
        this.checkInDate = checkInDate;
        this.checkOutDate = checkOutDate;
        this.hourlyStartTime = hourlyStartTime;
        this.hourlyDurationHours = hourlyDurationHours;
        this.depositRequired = depositRequired;
        this.depositPaid = depositPaid;
        this.depositForfeited = depositForfeited;
        this.snapshot = snapshot;
        this.createdAt = createdAt;
        this.cancelledAt = cancelledAt;
        this.noShowAt = noShowAt;
        this.actualCheckInTime = actualCheckInTime;
        this.actualCheckOutTime = actualCheckOutTime;
        this.version = version;
    }

    public static Reservation create(
        UUID id, BookingType bookingType, UUID roomTypeId, UUID createdByUserId,
        GuestInfo guest, boolean vipGuest, int adultCount, int child6To11Count,
        int childUnder6Count, LocalDate checkInDate, LocalDate checkOutDate,
        LocalTime hourlyStartTime, Integer hourlyDurationHours, BigDecimal depositRequired,
        PricingSnapshot snapshot, Instant createdAt
    ) {
        // TODO(OPEN-34): vipGuest là cờ do người tạo đơn nhập; không tra cứu từ nguồn khác
        return new Reservation(
            id, bookingType, roomTypeId, null, createdByUserId,
            ReservationStatus.CONFIRMED, guest, vipGuest, adultCount, child6To11Count,
            childUnder6Count, checkInDate, checkOutDate, hourlyStartTime,
            hourlyDurationHours, depositRequired, BigDecimal.ZERO, false,
            snapshot, createdAt, null, null, null, null, 0L
        );
    }

    public static Reservation reconstitute(
        UUID id, BookingType bookingType, UUID roomTypeId, UUID assignedRoomId, UUID createdByUserId,
        ReservationStatus status, GuestInfo guest, boolean vipGuest, int adultCount, int child6To11Count,
        int childUnder6Count, LocalDate checkInDate, LocalDate checkOutDate, LocalTime hourlyStartTime,
        Integer hourlyDurationHours, BigDecimal depositRequired, BigDecimal depositPaid, boolean depositForfeited,
        PricingSnapshot snapshot, Instant createdAt, Instant cancelledAt, Instant noShowAt,
        Instant actualCheckInTime, Instant actualCheckOutTime, long version
    ) {
        return new Reservation(
            id, bookingType, roomTypeId, assignedRoomId, createdByUserId,
            status, guest, vipGuest, adultCount, child6To11Count,
            childUnder6Count, checkInDate, checkOutDate, hourlyStartTime,
            hourlyDurationHours, depositRequired, depositPaid, depositForfeited,
            snapshot, createdAt, cancelledAt, noShowAt,
            actualCheckInTime, actualCheckOutTime, version
        );
    }

    // TODO(OPEN-22): validateTransition là private để mọi chuyển trạng thái nghiệp vụ bắt buộc đi qua hàm kiểm đủ BR
    private void validateTransition(ReservationStatus target) {
        if (this.status == ReservationStatus.CONFIRMED) {
            if (target == ReservationStatus.CHECKED_IN) {
                // BR-66, BR-80: CONFIRMED -> CHECKED_IN
                return;
            } else if (target == ReservationStatus.CANCELLED) {
                // BR-66, BR-21, BR-23: CONFIRMED -> CANCELLED
                return;
            } else if (target == ReservationStatus.NO_SHOW) {
                // BR-66, BR-24: CONFIRMED -> NO_SHOW
                return;
            }
        } else if (this.status == ReservationStatus.CHECKED_IN) {
            if (target == ReservationStatus.CHECKED_OUT) {
                // BR-66, BR-83: CHECKED_IN -> CHECKED_OUT
                return;
            }
        }
        // BR-66: Mọi chuyển trạng thái khác (gồm 3 trạng thái cuối CHECKED_OUT, CANCELLED, NO_SHOW) bị từ chối
        throw new IllegalStateTransitionException(
            "Không thể chuyển trạng thái đơn đặt phòng từ " + this.status + " sang " + target
        );
    }

    @Requirement({"BR-65", "BR-81"})
    public void checkInTo(Room room, Instant now, ZoneId zone, CancellationPolicy policy) {
        if (room.isDeleted() || !room.getRoomTypeId().equals(roomTypeId)) {
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                "Phòng đã bị xóa hoặc không cùng loại phòng với đơn đặt");
        }
        if (room.getStatus() == RoomStatus.RESERVED && !room.getId().equals(assignedRoomId)) {
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                "Phòng đang được giữ trước cho đơn đặt phòng khác");
        }
        checkIn(room.getId(), now, zone, policy);
        room.transitionTo(RoomStatus.OCCUPIED, null);
    }

    @Requirement({"BR-24", "BR-66", "BR-80", "BR-81"})
    public void checkIn(UUID roomId, Instant now, ZoneId zone, CancellationPolicy policy) {
        Objects.requireNonNull(roomId, "Mã phòng không được null");
        validateCheckInWindow(now, zone, policy);
        // BR-81: Đơn đã gán trước chỉ được check-in vào chính phòng đó.
        if (this.assignedRoomId != null && !this.assignedRoomId.equals(roomId)) {
            throw new ConflictException(
                ErrorCode.INVALID_OPERATION_STATE,
                "Đơn đã gán trước phòng khác; phải bỏ gán trước khi check-in phòng này"
            );
        }
        this.status = ReservationStatus.CHECKED_IN;
        this.assignedRoomId = roomId;
        this.actualCheckInTime = now;
    }

    public void validateCheckInWindow(Instant now, ZoneId zone, CancellationPolicy policy) {
        Objects.requireNonNull(now, "Thời điểm check-in không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        Objects.requireNonNull(policy, "CancellationPolicy không được null");

        validateTransition(ReservationStatus.CHECKED_IN);
        if (!policy.isEligibleForCheckIn(this, now, zone)) {
            throw new IllegalStateTransitionException("Thời điểm hiện tại ngoài cửa sổ check-in hợp lệ");
        }
    }

    @Requirement({"BR-66", "BR-83"})
    public void checkOut(Instant now) {
        Objects.requireNonNull(now, "Thời điểm check-out không được null");
        validateTransition(ReservationStatus.CHECKED_OUT);
        this.status = ReservationStatus.CHECKED_OUT;
        this.actualCheckOutTime = now;
    }

    public BigDecimal previewCancelRefund(Instant now, ZoneId zone, CancellationPolicy policy) {
        Objects.requireNonNull(now, "Thời điểm hủy không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        Objects.requireNonNull(policy, "CancellationPolicy không được null");

        // Bước 1: Chỉ đơn CONFIRMED mới hủy được (BR-23, BR-66)
        validateTransition(ReservationStatus.CANCELLED);
        // Bước 2: Đã tới hoặc quá mốc no-show thì từ chối hủy (BR-24, TODO(OPEN-19), TODO(OPEN-20))
        if (policy.isEligibleForNoShow(this, now, zone)) {
            throw new IllegalStateTransitionException("Đơn đã quá mốc no-show, không thể hủy");
        }
        Duration remaining = policy.calculateRemainingTimeUntilCheckIn(this, now, zone);
        return policy.calcRefund(this.depositPaid, remaining);
    }

    @Requirement({"BR-08", "BR-21", "BR-22", "BR-23", "BR-24", "BR-66"})
    public BigDecimal cancel(Instant now, ZoneId zone, CancellationPolicy policy) {
        BigDecimal refundAmount = previewCancelRefund(now, zone, policy);
        // TODO(OPEN-37): depositForfeited tính trên depositPaid trước khi hoàn (OPEN-32, PG-F01)
        this.depositForfeited = refundAmount.compareTo(this.depositPaid) < 0; // BR-21: mốc mở
        this.status = ReservationStatus.CANCELLED;
        this.cancelledAt = now;
        this.assignedRoomId = null; // BR-08: Bỏ gán phòng khi hủy
        return refundAmount;
    }

    @Requirement({"BR-08", "BR-24", "BR-66"})
    public void markNoShow(Instant now, ZoneId zone, CancellationPolicy policy) {
        Objects.requireNonNull(now, "Thời điểm đánh dấu no-show không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        Objects.requireNonNull(policy, "CancellationPolicy không được null");

        validateTransition(ReservationStatus.NO_SHOW);
        // BR-24, TODO(OPEN-19), TODO(OPEN-20): Chỉ đánh dấu NO_SHOW khi now >= mốc no-show
        if (!policy.isEligibleForNoShow(this, now, zone)) {
            throw new IllegalStateTransitionException("Chưa tới mốc no-show để chuyển trạng thái");
        }
        this.status = ReservationStatus.NO_SHOW;
        this.noShowAt = now;
        this.depositForfeited = true; // BR-24: mất 100% cọc
        this.assignedRoomId = null;   // BR-08, BR-24: bỏ gán phòng
    }

    public void validateCanReschedule(Instant now, ZoneId zone, CancellationPolicy policy) {
        Objects.requireNonNull(now, "Thời điểm đổi lịch không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        Objects.requireNonNull(policy, "CancellationPolicy không được null");

        if (this.status != ReservationStatus.CONFIRMED) { // BR-25: chỉ đơn CONFIRMED được đổi lịch
            throw new IllegalStateTransitionException("Chỉ đơn ở trạng thái CONFIRMED mới được đổi lịch");
        }
        // BR-25, TODO(OPEN-19), TODO(OPEN-20): chỉ đơn NIGHTLY và H >= 24 giờ
        if (!policy.isEligibleForReschedule(this, now, zone)) {
            throw new ValidationException(
                ErrorCode.INVALID_STAY_DATES,
                "Đơn không đủ điều kiện đổi lịch (chỉ đơn NIGHTLY và còn >= 24 giờ trước 14:00 ngày nhận phòng)"
            );
        }
    }

    @Requirement({"BR-08", "BR-25", "BR-55"})
    public void reschedule(
        LocalDate newIn,
        LocalDate newOut,
        PricingSnapshot newSnapshot,
        BigDecimal newDepositRequired,
        Instant now,
        ZoneId zone,
        CancellationPolicy policy
    ) {
        Objects.requireNonNull(newIn, "Ngày nhận phòng mới không được null");
        Objects.requireNonNull(newOut, "Ngày trả phòng mới không được null");
        Objects.requireNonNull(newSnapshot, "PricingSnapshot mới không được null");
        Objects.requireNonNull(newDepositRequired, "Tiền cọc yêu cầu mới không được null");

        validateCanReschedule(now, zone, policy);

        this.checkInDate = newIn;
        this.checkOutDate = newOut;
        this.snapshot = newSnapshot;           // BR-55: chốt lại snapshot giá mới
        this.depositRequired = newDepositRequired;
        this.assignedRoomId = null;            // BR-08, BR-25: bỏ gán phòng khi đổi lịch
    }

    @Requirement({"BR-26"})
    public void recordDepositCharge(BigDecimal amount) {
        // TODO(OPEN-37): depositPaid chỉ đổi qua recordDepositCharge và recordDepositRefund
        Objects.requireNonNull(amount, "Số tiền thu cọc không được null");
        if (!Money.isWholeVnd(amount) || amount.compareTo(BigDecimal.ZERO) <= 0) { // BR-26: mốc mở (amount > 0)
            throw new ValidationException(
                ErrorCode.INVALID_PAYMENT_AMOUNT,
                "Số tiền thu cọc phải là số nguyên VNĐ lớn hơn 0"
            );
        }
        if (this.status != ReservationStatus.CONFIRMED) {
            throw new ConflictException(
                ErrorCode.INVALID_OPERATION_STATE,
                "Chỉ được ghi nhận thu cọc khi đơn ở trạng thái CONFIRMED"
            );
        }
        this.depositPaid = this.depositPaid.add(amount);
    }

    @Requirement({"BR-26"})
    public void recordDepositRefund(BigDecimal amount) {
        // TODO(OPEN-37): hoàn cọc chỉ khi CONFIRMED hoặc CANCELLED, không vượt depositPaid
        Objects.requireNonNull(amount, "Số tiền hoàn cọc không được null");
        if (!Money.isWholeVnd(amount) || amount.compareTo(BigDecimal.ZERO) <= 0) { // BR-26: mốc mở (amount > 0)
            throw new ValidationException(
                ErrorCode.INVALID_PAYMENT_AMOUNT,
                "Số tiền hoàn cọc phải là số nguyên VNĐ lớn hơn 0"
            );
        }
        if (this.status != ReservationStatus.CONFIRMED && this.status != ReservationStatus.CANCELLED) {
            throw new ConflictException(
                ErrorCode.INVALID_OPERATION_STATE,
                "Chỉ được ghi nhận hoàn cọc khi đơn ở trạng thái CONFIRMED hoặc CANCELLED"
            );
        }
        if (amount.compareTo(this.depositPaid) > 0) { // BR-26, BR-85: mốc đóng (amount <= depositPaid)
            throw new ValidationException(
                ErrorCode.INVALID_PAYMENT_AMOUNT,
                "Số tiền hoàn cọc không được vượt quá tiền cọc đã thu"
            );
        }
        this.depositPaid = this.depositPaid.subtract(amount);
    }

    @Requirement({"BR-08"})
    public void assignRoom(UUID roomId) {
        Objects.requireNonNull(roomId, "Mã phòng không được null");
        if (this.status != ReservationStatus.CONFIRMED) {
            throw new IllegalStateTransitionException("Chỉ được gán trước phòng cho đơn ở trạng thái CONFIRMED");
        }
        if (this.assignedRoomId != null) { // TODO(OPEN-19)
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE, "Đơn đã được gán phòng; phải bỏ gán trước khi đổi phòng");
        }
        this.assignedRoomId = roomId;
    }

    @Requirement({"BR-08"})
    public void unassignRoom() {
        if (this.status != ReservationStatus.CONFIRMED) {
            throw new IllegalStateTransitionException("Chỉ được bỏ gán phòng cho đơn ở trạng thái CONFIRMED");
        }
        if (this.assignedRoomId == null) { // TODO(OPEN-19)
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE, "Đơn chưa được gán phòng");
        }
        this.assignedRoomId = null;
    }

    @Requirement({"BR-27"})
    public void updateGuest(GuestInfo newGuest) {
        Objects.requireNonNull(newGuest, "Thông tin khách mới không được null");
        if (this.status != ReservationStatus.CONFIRMED && this.status != ReservationStatus.CHECKED_IN) { // TODO(OPEN-19)
            throw new ConflictException(
                ErrorCode.INVALID_OPERATION_STATE,
                "Chỉ được cập nhật thông tin khách khi đơn ở trạng thái CONFIRMED hoặc CHECKED_IN"
            );
        }
        this.guest = newGuest;
    }

    @Requirement({"BR-37"})
    public void ensureCanAddService() {
        if (this.status != ReservationStatus.CHECKED_IN) { // TODO(OPEN-19)
            throw new ConflictException(
                ErrorCode.INVALID_OPERATION_STATE,
                "Chỉ được thêm dịch vụ khi đơn đang ở trạng thái CHECKED_IN"
            );
        }
    }

    @Requirement({"BR-01", "BR-60"})
    public static TimeInterval occupancyIntervalOf(
        BookingType bookingType,
        LocalDate checkInDate,
        LocalDate checkOutDate,
        LocalTime hourlyStartTime,
        Integer hourlyDurationHours,
        ZoneId zone
    ) {
        Objects.requireNonNull(bookingType, "Loại đặt phòng không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        if (bookingType == BookingType.NIGHTLY) {
            Instant start = ZonedDateTime.of(checkInDate, STANDARD_CHECK_IN_TIME, zone).toInstant();
            Instant end = ZonedDateTime.of(checkOutDate, STANDARD_CHECK_OUT_TIME, zone).toInstant();
            return new TimeInterval(start, end);
        } else {
            // HOURLY (BookingType chỉ có NIGHTLY, HOURLY)
            Instant start = ZonedDateTime.of(checkInDate, hourlyStartTime, zone).toInstant();
            Instant end = start.plus(Duration.ofHours(hourlyDurationHours));
            return new TimeInterval(start, end);
        }
    }

    @Requirement({"BR-01", "BR-60"})
    public TimeInterval getOccupancyInterval(ZoneId zone) {
        return occupancyIntervalOf(
            this.bookingType,
            this.checkInDate,
            this.checkOutDate,
            this.hourlyStartTime,
            this.hourlyDurationHours,
            zone
        );
    }

    public UUID getId() { return id; }
    public BookingType getBookingType() { return bookingType; }
    public UUID getRoomTypeId() { return roomTypeId; }
    public UUID getAssignedRoomId() { return assignedRoomId; }
    public UUID getCreatedByUserId() { return createdByUserId; }
    public ReservationStatus getStatus() { return status; }
    public GuestInfo getGuest() { return guest; }
    public boolean isVipGuest() { return vipGuest; }
    public int getAdultCount() { return adultCount; }
    public int getChild6To11Count() { return child6To11Count; }
    public int getChildUnder6Count() { return childUnder6Count; }
    public LocalDate getCheckInDate() { return checkInDate; }
    public LocalDate getCheckOutDate() { return checkOutDate; }
    public LocalTime getHourlyStartTime() { return hourlyStartTime; }
    public Integer getHourlyDurationHours() { return hourlyDurationHours; }
    public BigDecimal getDepositRequired() { return depositRequired; }
    public BigDecimal getDepositPaid() { return depositPaid; }
    public boolean isDepositForfeited() { return depositForfeited; }
    public PricingSnapshot getSnapshot() { return snapshot; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getCancelledAt() { return cancelledAt; }
    public Instant getNoShowAt() { return noShowAt; }
    public Instant getActualCheckInTime() { return actualCheckInTime; }
    public Instant getActualCheckOutTime() { return actualCheckOutTime; }
    public long getVersion() { return version; }
}
