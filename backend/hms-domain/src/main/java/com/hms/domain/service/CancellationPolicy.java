package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.Reservation;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * Pure Domain Service xử lý mốc no-show, thời gian còn lại H, cửa sổ check-in/đổi lịch
 * và chính sách hoàn cọc theo BR-01, BR-21, BR-22, BR-24, BR-25, BR-80.
 */
public class CancellationPolicy {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);                  // BR-21
    private static final Duration REFUND_FULL_MIN_HOURS = Duration.ofHours(24);         // BR-21
    private static final Duration REFUND_HALF_MIN_HOURS = Duration.ofHours(12);         // BR-21
    private static final BigDecimal REFUND_HALF_RATE_PERCENT = BigDecimal.valueOf(50);  // BR-21
    private static final LocalTime NIGHTLY_NO_SHOW_TIME = LocalTime.of(12, 0);          // BR-24
    private static final long NIGHTLY_NO_SHOW_DAY_OFFSET = 1L;                          // BR-24
    private static final Duration HOURLY_NO_SHOW_GRACE = Duration.ofHours(1);           // BR-24, BR-80
    private static final Duration RESCHEDULE_MIN_HOURS = Duration.ofHours(24);          // BR-25

    @Requirement({"BR-24"})
    public Instant noShowDeadline(Reservation res, ZoneId zone) {
        Objects.requireNonNull(res, "Đơn đặt phòng không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        if (res.getBookingType() == BookingType.NIGHTLY) {
            return ZonedDateTime.of(
                res.getCheckInDate().plusDays(NIGHTLY_NO_SHOW_DAY_OFFSET),
                NIGHTLY_NO_SHOW_TIME,
                zone
            ).toInstant();
        } else {
            // HOURLY (BookingType chỉ có NIGHTLY, HOURLY)
            return res.getOccupancyInterval(zone).start().plus(HOURLY_NO_SHOW_GRACE);
        }
    }

    @Requirement({"BR-01"})
    public Duration calculateRemainingTimeUntilCheckIn(Reservation res, Instant now, ZoneId zone) {
        Objects.requireNonNull(res, "Đơn đặt phòng không được null");
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        // BR-01: NIGHTLY tính đến 14:00 ngày check-in, HOURLY tính đến giờ bắt đầu (độ phân giải đầy đủ của Duration)
        Instant checkInTarget = res.getOccupancyInterval(zone).start();
        return Duration.between(now, checkInTarget);
    }

    @Requirement({"BR-24", "BR-80"})
    public boolean isEligibleForCheckIn(Reservation res, Instant now, ZoneId zone) {
        Objects.requireNonNull(res, "Đơn đặt phòng không được null");
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        Instant windowStart;
        if (res.getBookingType() == BookingType.NIGHTLY) {
            // BR-80: NIGHTLY từ 00:00:00 ngày checkIn
            windowStart = ZonedDateTime.of(res.getCheckInDate(), LocalTime.MIDNIGHT, zone).toInstant();
        } else {
            // BR-80: HOURLY từ đúng giờ bắt đầu
            windowStart = res.getOccupancyInterval(zone).start();
        }
        Instant deadline = noShowDeadline(res, zone);
        // BR-80: mốc đầu đóng (now >= windowStart); BR-24, BR-80: mốc cuối mở (now < deadline)
        return !now.isBefore(windowStart) && now.isBefore(deadline);
    }

    @Requirement({"BR-25"})
    public boolean isEligibleForReschedule(Reservation res, Instant now, ZoneId zone) {
        Objects.requireNonNull(res, "Đơn đặt phòng không được null");
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        if (res.getBookingType() != BookingType.NIGHTLY) { // BR-25: chỉ đơn NIGHTLY được đổi lịch
            return false;
        }
        Duration remaining = calculateRemainingTimeUntilCheckIn(res, now, zone);
        return remaining.compareTo(RESCHEDULE_MIN_HOURS) >= 0; // BR-25: mốc đóng (H >= 24 giờ)
    }

    @Requirement({"BR-21", "BR-22"})
    public BigDecimal calcRefund(BigDecimal depositPaid, Duration remainingTime) {
        Objects.requireNonNull(depositPaid, "Tiền cọc đã thu không được null");
        Objects.requireNonNull(remainingTime, "Thời gian còn lại H không được null");
        if (remainingTime.compareTo(REFUND_FULL_MIN_HOURS) >= 0) { // BR-21: mốc đóng (H >= 24 giờ -> hoàn 100%)
            return depositPaid;
        } else if (remainingTime.compareTo(REFUND_HALF_MIN_HOURS) >= 0) { // BR-21: mốc đóng dưới, mở trên (12 <= H < 24 -> hoàn 50% HALF_UP)
            return Money.round(depositPaid.multiply(REFUND_HALF_RATE_PERCENT).divide(HUNDRED));
        } else { // BR-21, BR-22: H < 12 giờ (kể cả H <= 0) -> hoàn 0%
            return BigDecimal.ZERO;
        }
    }

    @Requirement({"BR-24"})
    public boolean isEligibleForNoShow(Reservation res, Instant now, ZoneId zone) {
        Objects.requireNonNull(res, "Đơn đặt phòng không được null");
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        Instant deadline = noShowDeadline(res, zone);
        return !now.isBefore(deadline); // BR-24: mốc mở — now >= mốc thì đủ điều kiện NO_SHOW (ưu tiên tại đúng mốc)
    }
}
