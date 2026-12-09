package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * SRS 4.3 Table 6 – bảng {@code reservations}.
 * DATE, TIME là giờ địa phương Asia/Ho_Chi_Minh; TIMESTAMPTZ là mốc tuyệt đối (BR-06).
 */
@Entity
@Table(name = "reservations")
public class ReservationEntity {

    @Id
    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    /** NIGHTLY, HOURLY (ck_res_booking_type, BR-05). */
    @Column(name = "booking_type", nullable = false, length = 10)
    private String bookingType;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "room_type_id", nullable = false)
    private RoomTypeEntity roomType;

    /** BR-08, BR-81: phòng được gán (có thể chưa gán). */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "assigned_room_id")
    private RoomEntity assignedRoom;

    @Column(name = "created_by_user_id", nullable = false, updatable = false)
    private UUID createdByUserId;

    /** CONFIRMED, CHECKED_IN, CHECKED_OUT, CANCELLED, NO_SHOW (ck_res_status, BR-66). */
    @Column(name = "status", nullable = false, length = 20)
    private String status = "CONFIRMED";

    // Thông tin khách (BR-09, BR-27, BR-41)
    @Column(name = "guest_name", nullable = false, length = 100)
    private String guestName;

    @Column(name = "guest_phone", nullable = false, length = 11)
    private String guestPhone;

    @Column(name = "guest_email", length = 100)
    private String guestEmail;

    @Column(name = "vip_guest", nullable = false)
    private boolean vipGuest;

    // Số khách (BR-31, BR-32)
    @Column(name = "adult_count", nullable = false)
    private short adultCount;

    @Column(name = "child_6to11_count", nullable = false)
    private short child6to11Count;

    @Column(name = "child_under6_count", nullable = false)
    private short childUnder6Count;

    // Khoảng thuê (BR-03, BR-04)
    @Column(name = "check_in_date", nullable = false)
    private LocalDate checkInDate;

    @Column(name = "check_out_date", nullable = false)
    private LocalDate checkOutDate;

    @Column(name = "hourly_start_time")
    private LocalTime hourlyStartTime;

    @Column(name = "hourly_duration_hours")
    private Short hourlyDurationHours;

    // Cọc (BR-20, BR-26; OPEN-32: depositForfeited là cờ, số tiền mất = depositPaid)
    @Column(name = "deposit_required", nullable = false, precision = 15, scale = 0)
    private BigDecimal depositRequired;

    @Column(name = "deposit_paid", nullable = false, precision = 15, scale = 0)
    private BigDecimal depositPaid = BigDecimal.ZERO;

    @Column(name = "deposit_forfeited", nullable = false)
    private boolean depositForfeited;

    // Snapshot giá (BR-55)
    @Column(name = "snap_nightly_rate", nullable = false, precision = 15, scale = 0)
    private BigDecimal snapNightlyRate;

    @Column(name = "snap_voucher_code", length = 30)
    private String snapVoucherCode;

    @Column(name = "snap_voucher_type", length = 10)
    private String snapVoucherType;

    @Column(name = "snap_voucher_value", precision = 10, scale = 2)
    private BigDecimal snapVoucherValue;

    @Column(name = "snap_voucher_max_discount", precision = 15, scale = 0)
    private BigDecimal snapVoucherMaxDiscount;

    @Column(name = "snap_deposit_rate_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal snapDepositRatePercent;

    @Column(name = "snap_service_fee_rate_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal snapServiceFeeRatePercent;

    @Column(name = "snap_vat_rate_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal snapVatRatePercent;

    // Mốc thời gian (BR-10, BR-11, BR-24, BR-121, BR-122)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "no_show_at")
    private Instant noShowAt;

    @Column(name = "actual_check_in_time")
    private Instant actualCheckInTime;

    @Column(name = "actual_check_out_time")
    private Instant actualCheckOutTime;

    /** BR-92: khóa lạc quan. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /**
     * Ứng dụng nên tự đặt createdAt theo ClockProvider (BR-06). Đây chỉ là
     * lưới an toàn: Hibernate ghi NULL tường minh nên DEFAULT now() của cột không áp dụng.
     */
    @PrePersist
    void prePersist() {
        if (reservationId == null) reservationId = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
    }

    public ReservationEntity() {}

    public UUID getReservationId() { return reservationId; }
    public void setReservationId(UUID reservationId) { this.reservationId = reservationId; }
    public String getBookingType() { return bookingType; }
    public void setBookingType(String bookingType) { this.bookingType = bookingType; }
    public RoomTypeEntity getRoomType() { return roomType; }
    public void setRoomType(RoomTypeEntity roomType) { this.roomType = roomType; }
    public RoomEntity getAssignedRoom() { return assignedRoom; }
    public void setAssignedRoom(RoomEntity assignedRoom) { this.assignedRoom = assignedRoom; }
    public UUID getCreatedByUserId() { return createdByUserId; }
    public void setCreatedByUserId(UUID createdByUserId) { this.createdByUserId = createdByUserId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getGuestName() { return guestName; }
    public void setGuestName(String guestName) { this.guestName = guestName; }
    public String getGuestPhone() { return guestPhone; }
    public void setGuestPhone(String guestPhone) { this.guestPhone = guestPhone; }
    public String getGuestEmail() { return guestEmail; }
    public void setGuestEmail(String guestEmail) { this.guestEmail = guestEmail; }
    public boolean isVipGuest() { return vipGuest; }
    public void setVipGuest(boolean vipGuest) { this.vipGuest = vipGuest; }
    public short getAdultCount() { return adultCount; }
    public void setAdultCount(short adultCount) { this.adultCount = adultCount; }
    public short getChild6to11Count() { return child6to11Count; }
    public void setChild6to11Count(short child6to11Count) { this.child6to11Count = child6to11Count; }
    public short getChildUnder6Count() { return childUnder6Count; }
    public void setChildUnder6Count(short childUnder6Count) { this.childUnder6Count = childUnder6Count; }
    public LocalDate getCheckInDate() { return checkInDate; }
    public void setCheckInDate(LocalDate checkInDate) { this.checkInDate = checkInDate; }
    public LocalDate getCheckOutDate() { return checkOutDate; }
    public void setCheckOutDate(LocalDate checkOutDate) { this.checkOutDate = checkOutDate; }
    public LocalTime getHourlyStartTime() { return hourlyStartTime; }
    public void setHourlyStartTime(LocalTime hourlyStartTime) { this.hourlyStartTime = hourlyStartTime; }
    public Short getHourlyDurationHours() { return hourlyDurationHours; }
    public void setHourlyDurationHours(Short hourlyDurationHours) { this.hourlyDurationHours = hourlyDurationHours; }
    public BigDecimal getDepositRequired() { return depositRequired; }
    public void setDepositRequired(BigDecimal depositRequired) { this.depositRequired = depositRequired; }
    public BigDecimal getDepositPaid() { return depositPaid; }
    public void setDepositPaid(BigDecimal depositPaid) { this.depositPaid = depositPaid; }
    public boolean isDepositForfeited() { return depositForfeited; }
    public void setDepositForfeited(boolean depositForfeited) { this.depositForfeited = depositForfeited; }
    public BigDecimal getSnapNightlyRate() { return snapNightlyRate; }
    public void setSnapNightlyRate(BigDecimal snapNightlyRate) { this.snapNightlyRate = snapNightlyRate; }
    public String getSnapVoucherCode() { return snapVoucherCode; }
    public void setSnapVoucherCode(String snapVoucherCode) { this.snapVoucherCode = snapVoucherCode; }
    public String getSnapVoucherType() { return snapVoucherType; }
    public void setSnapVoucherType(String snapVoucherType) { this.snapVoucherType = snapVoucherType; }
    public BigDecimal getSnapVoucherValue() { return snapVoucherValue; }
    public void setSnapVoucherValue(BigDecimal snapVoucherValue) { this.snapVoucherValue = snapVoucherValue; }
    public BigDecimal getSnapVoucherMaxDiscount() { return snapVoucherMaxDiscount; }
    public void setSnapVoucherMaxDiscount(BigDecimal snapVoucherMaxDiscount) { this.snapVoucherMaxDiscount = snapVoucherMaxDiscount; }
    public BigDecimal getSnapDepositRatePercent() { return snapDepositRatePercent; }
    public void setSnapDepositRatePercent(BigDecimal v) { this.snapDepositRatePercent = v; }
    public BigDecimal getSnapServiceFeeRatePercent() { return snapServiceFeeRatePercent; }
    public void setSnapServiceFeeRatePercent(BigDecimal v) { this.snapServiceFeeRatePercent = v; }
    public BigDecimal getSnapVatRatePercent() { return snapVatRatePercent; }
    public void setSnapVatRatePercent(BigDecimal v) { this.snapVatRatePercent = v; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(Instant cancelledAt) { this.cancelledAt = cancelledAt; }
    public Instant getNoShowAt() { return noShowAt; }
    public void setNoShowAt(Instant noShowAt) { this.noShowAt = noShowAt; }
    public Instant getActualCheckInTime() { return actualCheckInTime; }
    public void setActualCheckInTime(Instant actualCheckInTime) { this.actualCheckInTime = actualCheckInTime; }
    public Instant getActualCheckOutTime() { return actualCheckOutTime; }
    public void setActualCheckOutTime(Instant actualCheckOutTime) { this.actualCheckOutTime = actualCheckOutTime; }
    public Long getVersion() { return version; }
}
