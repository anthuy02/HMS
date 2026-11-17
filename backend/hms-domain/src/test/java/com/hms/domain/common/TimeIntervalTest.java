package com.hms.domain.common;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeIntervalTest {

    @Test
    @DisplayName("Khởi tạo TimeInterval: start < end hợp lệ")
    void constructor_validInterval() {
        Instant t1 = Instant.parse("2026-11-15T12:00:00Z");
        Instant t2 = Instant.parse("2026-11-15T14:00:00Z");
        assertDoesNotThrow(() -> new TimeInterval(t1, t2));
    }

    @Test
    @DisplayName("Khởi tạo TimeInterval: start >= end ném ValidationException (INVALID_STAY_DATES)")
    void constructor_invalidInterval_throwsException() {
        Instant t1 = Instant.parse("2026-11-15T14:00:00Z");
        Instant t2 = Instant.parse("2026-11-15T12:00:00Z");

        ValidationException exEqual = assertThrows(ValidationException.class, () -> new TimeInterval(t1, t1));
        assertEquals(ErrorCode.INVALID_STAY_DATES, exEqual.getErrorCode());

        ValidationException exGreater = assertThrows(ValidationException.class, () -> new TimeInterval(t1, t2));
        assertEquals(ErrorCode.INVALID_STAY_DATES, exGreater.getErrorCode());
    }

    @Test
    @DisplayName("BR-60: overlaps kiểm tra giao khoảng thời gian theo mốc mở")
    void overlaps_openIntervalSemantics() {
        // Khoảng A: [12:00, 14:00)
        Instant t12 = Instant.parse("2026-11-15T12:00:00Z");
        Instant t14 = Instant.parse("2026-11-15T14:00:00Z");
        TimeInterval intervalA = new TimeInterval(t12, t14);

        // Kề nhau: B [14:00, 16:00) -> không xung đột
        Instant t16 = Instant.parse("2026-11-15T16:00:00Z");
        TimeInterval intervalB = new TimeInterval(t14, t16);
        assertFalse(intervalA.overlaps(intervalB));
        assertFalse(intervalB.overlaps(intervalA));

        // Kề nhau: C [10:00, 12:00) -> không xung đột
        Instant t10 = Instant.parse("2026-11-15T10:00:00Z");
        TimeInterval intervalC = new TimeInterval(t10, t12);
        assertFalse(intervalA.overlaps(intervalC));
        assertFalse(intervalC.overlaps(intervalA));

        // Giao nhau một phần: D [11:00, 13:00) -> xung đột
        Instant t11 = Instant.parse("2026-11-15T11:00:00Z");
        Instant t13 = Instant.parse("2026-11-15T13:00:00Z");
        TimeInterval intervalD = new TimeInterval(t11, t13);
        assertTrue(intervalA.overlaps(intervalD));
        assertTrue(intervalD.overlaps(intervalA));

        // Nằm trọn bên trong: E [12:30, 13:30) -> xung đột
        Instant t12_30 = Instant.parse("2026-11-15T12:30:00Z");
        Instant t13_30 = Instant.parse("2026-11-15T13:30:00Z");
        TimeInterval intervalE = new TimeInterval(t12_30, t13_30);
        assertTrue(intervalA.overlaps(intervalE));
        assertTrue(intervalE.overlaps(intervalA));
    }
}
