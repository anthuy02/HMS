package com.hms.domain.model;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.MonthDay;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HolidayTest {

    @Test
    @DisplayName("BR-89: Ngày 29/02 bị từ chối ném ValidationException (HTTP 422)")
    void leapDay_rejected() {
        ValidationException ex = assertThrows(ValidationException.class, () ->
            Holiday.of(2, 29, "Ngày nhuận")
        );
        assertEquals(ErrorCode.INVALID_HOLIDAY_DATE, ex.getErrorCode());
    }

    @Test
    @DisplayName("BR-89: Ngày không tồn tại (31/04, tháng 0, tháng 13) bị từ chối ném ValidationException")
    void invalidCalendarDates_rejected() {
        assertThrows(ValidationException.class, () -> Holiday.of(4, 31, "31 tháng 4"));
        assertThrows(ValidationException.class, () -> Holiday.of(0, 1, "Tháng 0"));
        assertThrows(ValidationException.class, () -> Holiday.of(13, 1, "Tháng 13"));
    }

    @Test
    @DisplayName("BR-89: Các ngày lễ dương lịch cố định hợp lệ và name được giữ nguyên")
    void validHolidays_createdSuccessfully() {
        Holiday h1 = assertDoesNotThrow(() -> Holiday.of(1, 1, "Tết Dương lịch"));
        assertEquals(MonthDay.of(1, 1), h1.getMonthDay());
        assertEquals("Tết Dương lịch", h1.getName());

        assertDoesNotThrow(() -> Holiday.of(4, 30, "Ngày Giải phóng"));
        assertDoesNotThrow(() -> Holiday.of(5, 1, "Quốc tế Lao động"));
        assertDoesNotThrow(() -> Holiday.of(9, 2, "Quốc khánh"));
    }
}
