package com.hms.domain.service;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.TimeInterval;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomAvailabilityCheckerTest {

    private static final ZoneId ZONE = BusinessZone.ZONE;
    private final RoomAvailabilityChecker checker = new RoomAvailabilityChecker();

    private static Instant vn(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZONE).toInstant();
    }

    private static TimeInterval nightly(int inDay, int outDay) {
        return new TimeInterval(vn(2026, 10, inDay, 14, 0), vn(2026, 10, outDay, 12, 0));
    }

    private static TimeInterval hourly(int day, int startHour, int endHour) {
        return new TimeInterval(vn(2026, 10, day, startHour, 0), vn(2026, 10, day, endHour, 0));
    }

    @Test
    @DisplayName("BR-61: Ví dụ 2 phòng A đêm 10-11, B đêm 12-13; yêu cầu đêm 11-12 và 10-13 đều còn phòng (không cộng tổng)")
    void isAvailable_sweepLineDoesNotSumNonConcurrentOverlaps() {
        List<TimeInterval> existing = List.of(nightly(10, 11), nightly(12, 13));

        // Ví dụ BR-61: yêu cầu đêm 11-12 không giao A hay B -> còn phòng
        assertTrue(checker.isAvailable(2, existing, nightly(11, 12)));

        // Yêu cầu đêm 10-13 giao cả A và B, nhưng A và B không chồng nhau -> maxDemand = 1, 1 + 1 <= 2 -> còn phòng
        assertTrue(checker.isAvailable(2, existing, nightly(10, 13)));

        // Khi thêm đơn C đêm 10-12 (chồng với A trên đêm 10-11) -> maxDemand = 2, 2 + 1 > 2 -> hết phòng
        List<TimeInterval> withOverlap = List.of(nightly(10, 11), nightly(12, 13), nightly(10, 12));
        assertFalse(checker.isAvailable(2, withOverlap, nightly(10, 13)));
    }

    @Test
    @DisplayName("BR-61: Biên nguồn cung 0, 1, N và cắt khoảng giao nằm cả hai phía")
    void isAvailable_supplyBoundariesAndClipping() {
        // Nguồn cung 0 -> luôn false
        assertFalse(checker.isAvailable(0, List.of(), nightly(10, 11)));

        // Nguồn cung 1: rỗng -> true; có 1 đơn trùng -> false
        assertTrue(checker.isAvailable(1, List.of(), nightly(10, 11)));
        assertFalse(checker.isAvailable(1, List.of(nightly(10, 11)), nightly(10, 11)));

        // Nguồn cung 3: 2 đơn chồng -> true; 3 đơn chồng -> false
        List<TimeInterval> twoBookings = List.of(nightly(9, 12), nightly(10, 11));
        assertTrue(checker.isAvailable(3, twoBookings, nightly(10, 11)));
        List<TimeInterval> threeBookings = List.of(nightly(9, 12), nightly(10, 11), nightly(10, 13));
        assertFalse(checker.isAvailable(3, threeBookings, nightly(10, 11)));
    }

    @Test
    @DisplayName("BR-60, BR-61 (P4-P04): supply = 1 với hai đơn đêm kề nhau 10-11 và 11-12; HOURLY 12-14 còn phòng, 11-13 hết phòng")
    void isAvailable_hourlyBetweenAdjacentNightlyBookings() {
        List<TimeInterval> existing = List.of(nightly(10, 11), nightly(11, 12));

        // HOURLY 11/10 12:00-14:00 nằm đúng khe giữa trả 12:00 và nhận 14:00 -> true
        assertTrue(checker.isAvailable(1, existing, hourly(11, 12, 14)));

        // HOURLY 11/10 11:00-13:00 xung đột với đơn đêm 10-11 -> false
        assertFalse(checker.isAvailable(1, existing, hourly(11, 11, 13)));
    }

    @Test
    @DisplayName("BR-63: Đơn CANCELLED/NO_SHOW/CHECKED_OUT đã được tầng trên lọc khỏi existingOccupied -> phòng cuối trống")
    void isAvailable_afterInactiveReservationsFilteredOut() {
        assertTrue(checker.isAvailable(1, List.of(), nightly(10, 11)));
    }

    @Test
    @DisplayName("BR-69: canReduceSupply với phòng cuối còn đơn tương lai, không còn đơn, và nhiều đơn tương lai")
    void canReduceSupply_boundaries() {
        // Phòng cuối còn đơn tương lai -> newSupply = 0 -> false
        assertFalse(checker.canReduceSupply(0, List.of(nightly(10, 11))));

        // Phòng cuối không còn đơn tương lai -> newSupply = 0 -> true
        assertTrue(checker.canReduceSupply(0, List.of()));

        // Nhiều đơn tương lai nối tiếp không chồng -> maxDemand = 1 <= 1 -> true
        assertTrue(checker.canReduceSupply(1, List.of(nightly(10, 11), nightly(12, 13))));

        // 2 đơn tương lai chồng nhau đêm 11-12 -> maxDemand = 2 > 1 -> false
        assertFalse(checker.canReduceSupply(1, List.of(nightly(10, 12), nightly(11, 13))));
    }

    @Test
    @DisplayName("BR-61, BR-69 (PG-F04): maxConcurrentDemand không bị ghi đè bởi điểm xét sau có nhu cầu thấp hơn")
    void maxConcurrentDemand_doesNotOverwritePeakWithLowerLaterCount() {
        List<TimeInterval> peakFirstThenLower = List.of(nightly(10, 11), nightly(10, 11), nightly(12, 13));

        // BR-61: 2 phòng, đỉnh đêm 10-11 là 2 đơn, đêm 12-13 là 1 đơn -> yêu cầu đêm 10-13 hết phòng (false)
        assertFalse(checker.isAvailable(2, peakFirstThenLower, nightly(10, 13)));

        // BR-69: newSupply = 1 < đỉnh 2 đơn -> không được giảm nguồn cung (false)
        assertFalse(checker.canReduceSupply(1, peakFirstThenLower));
    }

    @Test
    @DisplayName("BR-61 (P7-F01): countAvailable trả giá trị âm khi nhu cầu vượt nguồn cung; isAvailable trả false")
    void countAvailable_returnsNegativeWhenDemandExceedsSupply() {
        List<TimeInterval> threeBookings = List.of(nightly(10, 11), nightly(10, 11), nightly(10, 11));

        assertEquals(-1, checker.countAvailable(2, threeBookings, nightly(10, 11)));
        assertFalse(checker.isAvailable(2, threeBookings, nightly(10, 11)));
    }
}
