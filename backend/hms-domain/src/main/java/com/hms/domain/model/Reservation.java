package com.hms.domain.model;

import com.hms.domain.common.TimeInterval;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Đơn đặt phòng khách sạn (Khung Entity cho Phase P1, hành vi chi tiết ở Phase P4).
 */
public final class Reservation {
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
    private final BigDecimal depositRequired;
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

    // Các phương thức chuyển trạng thái và vòng đời sẽ được cài đặt ở Phase P4
    public void transitionTo(ReservationStatus target) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void checkIn(UUID roomId, Instant now) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void checkOut(Instant now) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void cancel(Instant now) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void reschedule(LocalDate newIn, LocalDate newOut, PricingSnapshot newSnapshot) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void assignRoom(UUID roomId) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void unassignRoom() {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void markNoShow(Instant now) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void updateGuest(GuestInfo newGuest) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public TimeInterval getOccupancyInterval(ZoneId zone) {
        throw new UnsupportedOperationException("Phase P4");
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
