package com.hms.domain.service;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.BookingType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapacityValidatorTest {

    private final CapacityValidator validator = new CapacityValidator();
    private final LocalDate checkIn = LocalDate.of(2026, 10, 15);

    @Test
    @DisplayName("BR-31, OPEN-14: calculateChildAge tại biên 6 tuổi, 5 tuổi, 12 tuổi, 11 tuổi, 0 tuổi và ngày sinh sau checkIn")
    void calculateChildAge_boundaries() {
        // 1. Sinh đúng 6 năm trước checkInDate -> 6 tuổi
        assertEquals(6, validator.calculateChildAge(LocalDate.of(2020, 10, 15), checkIn));

        // 2. Sinh sau mốc 6 năm 1 ngày -> 5 tuổi
        assertEquals(5, validator.calculateChildAge(LocalDate.of(2020, 10, 16), checkIn));

        // 3. Sinh đúng 12 năm trước checkInDate -> 12 tuổi
        assertEquals(12, validator.calculateChildAge(LocalDate.of(2014, 10, 15), checkIn));

        // 4. Sinh sau mốc 12 năm 1 ngày -> 11 tuổi
        assertEquals(11, validator.calculateChildAge(LocalDate.of(2014, 10, 16), checkIn));

        // Sinh đúng ngày checkInDate -> 0 tuổi
        assertEquals(0, validator.calculateChildAge(checkIn, checkIn));

        // 5. OPEN-14: birthDate sau checkInDate -> ném ValidationException(INVALID_GUEST_INFO)
        ValidationException ex = assertThrows(ValidationException.class, () ->
            validator.calculateChildAge(LocalDate.of(2026, 10, 16), checkIn)
        );
        assertEquals(ErrorCode.INVALID_GUEST_INFO, ex.getErrorCode());
    }

    @Test
    @DisplayName("validateCapacity: BookingType null ném NullPointerException")
    void validateCapacity_nullType_throwsNpe() {
        assertThrows(NullPointerException.class, () ->
            validator.validateCapacity(null, 1, 0, 0, 2)
        );
    }

    @Test
    @DisplayName("BR-32: validateCapacity điều kiện chung adults >= 1 và childUnder6 <= 2")
    void validateCapacity_commonAdultAndUnder6Boundaries() {
        // 6. adults = 0 (kể cả khi có 2 trẻ 6-11) -> lỗi CAPACITY_EXCEEDED cho cả NIGHTLY và HOURLY
        ValidationException exNightlyZeroAdult = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.NIGHTLY, 0, 2, 0, 2)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exNightlyZeroAdult.getErrorCode());

        ValidationException exHourlyZeroAdult = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.HOURLY, 0, 2, 0, 2)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exHourlyZeroAdult.getErrorCode());

        // adults = 1 -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateCapacity(BookingType.NIGHTLY, 1, 0, 0, 2)
        );

        // 7. childUnder6 = 2 -> hợp lệ; childUnder6 = 3 -> lỗi CAPACITY_EXCEEDED
        assertDoesNotThrow(() ->
            validator.validateCapacity(BookingType.NIGHTLY, 1, 0, 2, 2)
        );
        ValidationException exUnder6 = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.NIGHTLY, 1, 0, 3, 2)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exUnder6.getErrorCode());
    }

    @Test
    @DisplayName("BR-32 (PR5-V2-04): số trẻ âm child6to11 < 0 hoặc childUnder6 < 0 bị từ chối trước khi cộng sức chứa")
    void validateCapacity_negativeChildCounts_throwsCapacityExceeded() {
        // Biên child6to11: -1 (từ chối), 0 (hợp lệ)
        ValidationException exNeg6to11 = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.NIGHTLY, 1, -1, 0, 2)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exNeg6to11.getErrorCode());
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.NIGHTLY, 1, 0, 0, 2));

        // Biên childUnder6: -1 (từ chối), 0 và 2 (hợp lệ)
        ValidationException exNegUnder6 = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.NIGHTLY, 1, 0, -1, 2)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exNegUnder6.getErrorCode());
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.NIGHTLY, 1, 0, 0, 2));
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.NIGHTLY, 1, 0, 2, 2));

        // Ca tái hiện của nhóm trưởng: NIGHTLY, adults = 3, child6to11 = -1, childUnder6 = -1, roomMaxCap = 2
        ValidationException exRepro = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.NIGHTLY, 3, -1, -1, 2)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exRepro.getErrorCode());
    }

    @Test
    @DisplayName("BR-32: validateCapacity cho NIGHTLY theo loại phòng STANDARD (2), DELUXE (3), SUITE (4)")
    void validateCapacity_nightlyByRoomTypeBoundaries() {
        // 8. STANDARD (roomMaxCap = 2): 2 khách chính (2 người lớn hoặc 1 người lớn + 1 trẻ 6-11) hợp lệ; 3 khách lỗi
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.NIGHTLY, 2, 0, 2, 2));
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.NIGHTLY, 1, 1, 2, 2));
        ValidationException exStandard = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.NIGHTLY, 2, 1, 0, 2)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exStandard.getErrorCode());

        // 9. DELUXE (roomMaxCap = 3): 3 khách chính hợp lệ; 4 khách chính lỗi
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.NIGHTLY, 2, 1, 0, 3));
        ValidationException exDeluxe = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.NIGHTLY, 3, 1, 0, 3)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exDeluxe.getErrorCode());

        // 10. SUITE (roomMaxCap = 4): 4 khách chính hợp lệ; 5 khách chính lỗi
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.NIGHTLY, 3, 1, 0, 4));
        ValidationException exSuite = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.NIGHTLY, 4, 1, 0, 4)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exSuite.getErrorCode());
    }

    @Test
    @DisplayName("BR-32: validateCapacity cho HOURLY trần 2 khách và trần roomMaxCap")
    void validateCapacity_hourlyBoundaries() {
        // 11. HOURLY trên phòng DELUXE (roomMaxCap = 3): 2 khách chính hợp lệ; 3 khách chính bị chặn bởi trần HOURLY = 2
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.HOURLY, 2, 0, 2, 3));
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.HOURLY, 1, 1, 2, 3));
        ValidationException exHourlyCap = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.HOURLY, 2, 1, 0, 3)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exHourlyCap.getErrorCode());

        // 12. HOURLY trên loại phòng có roomMaxCap = 1: 1 khách hợp lệ; 2 khách vượt roomMaxCap = 1 -> lỗi CAPACITY_EXCEEDED
        assertDoesNotThrow(() -> validator.validateCapacity(BookingType.HOURLY, 1, 0, 0, 1));
        ValidationException exHourlyRoomMax = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.HOURLY, 2, 0, 0, 1)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exHourlyRoomMax.getErrorCode());

        // P2-F03 (BR-32): HOURLY với childUnder6 = 3 (> 2) -> lỗi CAPACITY_EXCEEDED
        ValidationException exHourlyUnder6 = assertThrows(ValidationException.class, () ->
            validator.validateCapacity(BookingType.HOURLY, 1, 0, 3, 3)
        );
        assertEquals(ErrorCode.CAPACITY_EXCEEDED, exHourlyUnder6.getErrorCode());
    }

    @Test
    @DisplayName("BR-103: canReduceCapacity biên giảm sức chứa khi có đơn vượt, bằng hoặc danh sách rỗng")
    void canReduceCapacity_boundaries() {
        // 13. Giảm DELUXE từ 3 xuống 2 khi có đơn 3 khách -> false
        assertFalse(validator.canReduceCapacity(2, List.of(2, 3)));

        // 14. Biên guestCount == newMaxCap: chỉ có đơn 2 khách khi giảm xuống 2 -> true
        assertTrue(validator.canReduceCapacity(2, List.of(1, 2)));

        // 15. Danh sách đơn đang hoạt động rỗng -> true
        assertTrue(validator.canReduceCapacity(2, List.of()));
    }
}
