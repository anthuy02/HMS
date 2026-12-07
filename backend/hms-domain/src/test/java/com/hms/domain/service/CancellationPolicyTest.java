package com.hms.domain.service;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CancellationPolicyTest {

    private static final ZoneId ZONE = BusinessZone.ZONE;
    private final CancellationPolicy policy = new CancellationPolicy();

    private static Instant vn(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, ZONE).toInstant();
    }

    private static void assertVndEquals(long expected, BigDecimal actual) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(actual),
            () -> "Expected " + expected + " VND but was " + actual);
    }

    private static PricingSnapshot dummySnapshot() {
        return new PricingSnapshot(
            BigDecimal.valueOf(1_000_000), Set.of(),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30), BigDecimal.valueOf(5), BigDecimal.valueOf(10)
        );
    }

    private static Reservation nightlyReservation(LocalDate checkIn, LocalDate checkOut) {
        return Reservation.reconstitute(
            UUID.randomUUID(), BookingType.NIGHTLY, UUID.randomUUID(), null, UUID.randomUUID(),
            ReservationStatus.CONFIRMED, new GuestInfo("Nguyen Van A", "0912345678", null),
            false, 2, 0, 0, checkIn, checkOut, null, null,
            BigDecimal.valueOf(300_000), BigDecimal.valueOf(300_000), false,
            dummySnapshot(), vn(2026, 10, 1, 10, 0, 0), null, null, null, null, 0L
        );
    }

    private static Reservation hourlyReservation(LocalDate date, LocalTime startTime, int hours) {
        return Reservation.reconstitute(
            UUID.randomUUID(), BookingType.HOURLY, UUID.randomUUID(), null, UUID.randomUUID(),
            ReservationStatus.CONFIRMED, new GuestInfo("Nguyen Van A", "0912345678", null),
            false, 2, 0, 0, date, date, startTime, hours,
            BigDecimal.valueOf(120_000), BigDecimal.valueOf(120_000), false,
            dummySnapshot(), vn(2026, 10, 1, 10, 0, 0), null, null, null, null, 0L
        );
    }

    @Test
    @DisplayName("BR-21, BR-22: Hoàn cọc 3 bậc H = 24:00:00, 23:59:59, 12:00:00, 11:59:59, 0, âm và làm tròn .5 HALF_UP")
    void calcRefund_allTiersAndRounding() {
        Reservation res = nightlyReservation(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 16));
        BigDecimal deposit = BigDecimal.valueOf(300_000);

        // H = 24:00:00 -> 100%
        Duration h24 = policy.calculateRemainingTimeUntilCheckIn(res, vn(2026, 10, 14, 14, 0, 0), ZONE);
        assertEquals(Duration.ofHours(24), h24);
        assertVndEquals(300_000, policy.calcRefund(deposit, h24));

        // H = 23:59:59 -> 50%
        Duration h235959 = policy.calculateRemainingTimeUntilCheckIn(res, vn(2026, 10, 14, 14, 0, 1), ZONE);
        assertEquals(Duration.ofHours(24).minusSeconds(1), h235959);
        assertVndEquals(150_000, policy.calcRefund(deposit, h235959));

        // H = 23:59:00 -> 50% (mục 5 kế hoạch tổng)
        Duration h2359 = policy.calculateRemainingTimeUntilCheckIn(res, vn(2026, 10, 14, 14, 1, 0), ZONE);
        assertEquals(Duration.ofHours(23).plusMinutes(59), h2359);
        assertVndEquals(150_000, policy.calcRefund(deposit, h2359));

        // H = 12:00:00 -> 50%
        Duration h12 = policy.calculateRemainingTimeUntilCheckIn(res, vn(2026, 10, 15, 2, 0, 0), ZONE);
        assertEquals(Duration.ofHours(12), h12);
        assertVndEquals(150_000, policy.calcRefund(deposit, h12));

        // H = 11:59:59 -> 0%
        Duration h115959 = policy.calculateRemainingTimeUntilCheckIn(res, vn(2026, 10, 15, 2, 0, 1), ZONE);
        assertVndEquals(0, policy.calcRefund(deposit, h115959));

        // H = 11:59:00 -> 0% (mục 5 kế hoạch tổng)
        Duration h1159 = policy.calculateRemainingTimeUntilCheckIn(res, vn(2026, 10, 15, 2, 1, 0), ZONE);
        assertEquals(Duration.ofHours(11).plusMinutes(59), h1159);
        assertVndEquals(0, policy.calcRefund(deposit, h1159));

        // H = 0:00:00 -> 0%
        Duration h0 = policy.calculateRemainingTimeUntilCheckIn(res, vn(2026, 10, 15, 14, 0, 0), ZONE);
        assertEquals(Duration.ZERO, h0);
        assertVndEquals(0, policy.calcRefund(deposit, h0));

        // H = -1:00:00 -> 0%
        Duration hNeg = policy.calculateRemainingTimeUntilCheckIn(res, vn(2026, 10, 15, 15, 0, 0), ZONE);
        assertEquals(Duration.ofHours(-1), hNeg);
        assertVndEquals(0, policy.calcRefund(deposit, hNeg));

        // Làm tròn .5 HALF_UP: 300.001 * 50% = 150.000,5 -> 150.001
        BigDecimal refundHalfOdd = policy.calcRefund(BigDecimal.valueOf(300_001), Duration.ofHours(12));
        assertVndEquals(150_001, refundHalfOdd);
        assertEquals(0, refundHalfOdd.scale());
    }

    @Test
    @DisplayName("BR-24: Mốc no-show NIGHTLY (12:00 ngày kế) và HOURLY (bắt đầu + 1 giờ)")
    void noShowDeadline_andEligibility_nightlyAndHourly() {
        Reservation nightly = nightlyReservation(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 16));
        assertEquals(vn(2026, 10, 16, 12, 0, 0), policy.noShowDeadline(nightly, ZONE));
        assertFalse(policy.isEligibleForNoShow(nightly, vn(2026, 10, 16, 11, 59, 59), ZONE));
        assertTrue(policy.isEligibleForNoShow(nightly, vn(2026, 10, 16, 12, 0, 0), ZONE));

        Reservation hourly = hourlyReservation(LocalDate.of(2026, 10, 15), LocalTime.of(10, 0), 3);
        assertEquals(vn(2026, 10, 15, 11, 0, 0), policy.noShowDeadline(hourly, ZONE));
        assertFalse(policy.isEligibleForNoShow(hourly, vn(2026, 10, 15, 10, 59, 59), ZONE));
        assertTrue(policy.isEligibleForNoShow(hourly, vn(2026, 10, 15, 11, 0, 0), ZONE));
    }

    @Test
    @DisplayName("BR-80: Cửa sổ check-in NIGHTLY (00:00:00 ngày checkIn đến < 12:00:00 ngày kế) và HOURLY ([bắt đầu, +1h))")
    void isEligibleForCheckIn_boundaries() {
        Reservation nightly = nightlyReservation(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 16));
        assertFalse(policy.isEligibleForCheckIn(nightly, vn(2026, 10, 14, 23, 59, 59), ZONE));
        assertTrue(policy.isEligibleForCheckIn(nightly, vn(2026, 10, 15, 0, 0, 0), ZONE));
        assertTrue(policy.isEligibleForCheckIn(nightly, vn(2026, 10, 15, 13, 59, 59), ZONE));
        assertTrue(policy.isEligibleForCheckIn(nightly, vn(2026, 10, 15, 14, 0, 0), ZONE));
        assertTrue(policy.isEligibleForCheckIn(nightly, vn(2026, 10, 16, 11, 59, 59), ZONE));
        assertFalse(policy.isEligibleForCheckIn(nightly, vn(2026, 10, 16, 12, 0, 0), ZONE));

        Reservation hourly = hourlyReservation(LocalDate.of(2026, 10, 15), LocalTime.of(10, 0), 2);
        assertFalse(policy.isEligibleForCheckIn(hourly, vn(2026, 10, 15, 9, 59, 59), ZONE));
        assertTrue(policy.isEligibleForCheckIn(hourly, vn(2026, 10, 15, 10, 0, 0), ZONE));
        assertTrue(policy.isEligibleForCheckIn(hourly, vn(2026, 10, 15, 10, 59, 59), ZONE));
        assertFalse(policy.isEligibleForCheckIn(hourly, vn(2026, 10, 15, 11, 0, 0), ZONE));
    }

    @Test
    @DisplayName("BR-25: Đổi lịch chỉ cho NIGHTLY với H >= 24 giờ; biên 24:00, 23:59:59, 23:59 và HOURLY")
    void isEligibleForReschedule_boundaries() {
        Reservation nightly = nightlyReservation(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 16));
        assertTrue(policy.isEligibleForReschedule(nightly, vn(2026, 10, 14, 14, 0, 0), ZONE));
        assertFalse(policy.isEligibleForReschedule(nightly, vn(2026, 10, 14, 14, 0, 1), ZONE));
        assertFalse(policy.isEligibleForReschedule(nightly, vn(2026, 10, 14, 14, 1, 0), ZONE));

        Reservation hourly = hourlyReservation(LocalDate.of(2026, 10, 15), LocalTime.of(10, 0), 2);
        assertFalse(policy.isEligibleForReschedule(hourly, vn(2026, 10, 13, 10, 0, 0), ZONE));
    }
}
