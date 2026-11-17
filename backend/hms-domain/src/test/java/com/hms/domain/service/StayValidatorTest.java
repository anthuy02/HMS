package com.hms.domain.service;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StayValidatorTest {

    private final StayValidator validator = new StayValidator();
    private final ZoneId zone = BusinessZone.ZONE;
    // Mặc định now = 10:00:00 ngày 15/10/2026 theo giờ Việt Nam (UTC+7)
    private final Instant defaultNow = ZonedDateTime.of(
        LocalDate.of(2026, 10, 15),
        LocalTime.of(10, 0, 0),
        zone
    ).toInstant();
    private final LocalDate today = LocalDate.of(2026, 10, 15);

    @Test
    @DisplayName("BR-62, BR-07: NIGHTLY checkIn biên hôm qua, hôm nay (13:59:59, 14:00:00, 23:59:59), +365 và +366 ngày")
    void validateNightly_checkInDateBoundaries() {
        // 1. checkIn = hôm qua -> lỗi INVALID_STAY_DATES
        LocalDate yesterday = today.minusDays(1);
        ValidationException exPast = assertThrows(ValidationException.class, () ->
            validator.validateNightly(yesterday, today, defaultNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exPast.getErrorCode());

        // 2. checkIn = hôm nay tại 13:59:59, 14:00:00 và 23:59:59 giờ VN (BR-07) -> đều hợp lệ
        Instant now135959 = ZonedDateTime.of(today, LocalTime.of(13, 59, 59), zone).toInstant();
        Instant now140000 = ZonedDateTime.of(today, LocalTime.of(14, 0, 0), zone).toInstant();
        Instant now235959 = ZonedDateTime.of(today, LocalTime.of(23, 59, 59), zone).toInstant();
        assertDoesNotThrow(() -> validator.validateNightly(today, today.plusDays(1), now135959, zone));
        assertDoesNotThrow(() -> validator.validateNightly(today, today.plusDays(1), now140000, zone));
        assertDoesNotThrow(() -> validator.validateNightly(today, today.plusDays(1), now235959, zone));

        // 3. checkIn = today + 365 ngày -> hợp lệ
        LocalDate plus365 = today.plusDays(365);
        assertDoesNotThrow(() ->
            validator.validateNightly(plus365, plus365.plusDays(1), defaultNow, zone)
        );

        // 4. checkIn = today + 366 ngày -> lỗi INVALID_STAY_DATES
        LocalDate plus366 = today.plusDays(366);
        ValidationException exFuture = assertThrows(ValidationException.class, () ->
            validator.validateNightly(plus366, plus366.plusDays(1), defaultNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exFuture.getErrorCode());
    }

    @Test
    @DisplayName("BR-03, BR-05, BR-62: NIGHTLY số đêm biên âm, 0, 1, 30 và 31 đêm")
    void validateNightly_stayNightsBoundaries() {
        // 5. checkOut = checkIn (0 đêm) -> lỗi INVALID_STAY_DATES
        ValidationException exZero = assertThrows(ValidationException.class, () ->
            validator.validateNightly(today, today, defaultNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exZero.getErrorCode());

        // 6. checkOut = checkIn - 1 ngày (âm đêm) -> lỗi INVALID_STAY_DATES
        ValidationException exNegative = assertThrows(ValidationException.class, () ->
            validator.validateNightly(today, today.minusDays(1), defaultNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exNegative.getErrorCode());

        // 7. nights = 1 -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateNightly(today, today.plusDays(1), defaultNow, zone)
        );

        // 8. nights = 30 -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateNightly(today, today.plusDays(30), defaultNow, zone)
        );

        // 9. nights = 31 -> lỗi INVALID_STAY_DATES
        ValidationException exOverMax = assertThrows(ValidationException.class, () ->
            validator.validateNightly(today, today.plusDays(31), defaultNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exOverMax.getErrorCode());
    }

    @Test
    @DisplayName("BR-06: NIGHTLY biên múi giờ 16:59:59 UTC (23:59:59 VN) và 17:00:00 UTC (00:00:00 hôm sau VN)")
    void validateNightly_timezoneBoundary() {
        LocalDate oct15 = LocalDate.of(2026, 10, 15);
        LocalDate oct16 = LocalDate.of(2026, 10, 16);

        // 16:59:59 UTC = 23:59:59 ngày 15/10 giờ VN -> checkIn = 15/10 hợp lệ
        Instant utc165959 = Instant.parse("2026-10-15T16:59:59Z");
        assertDoesNotThrow(() ->
            validator.validateNightly(oct15, oct16, utc165959, zone)
        );

        // 17:00:00 UTC = 00:00:00 ngày 16/10 giờ VN -> checkIn = 15/10 bị từ chối
        Instant utc170000 = Instant.parse("2026-10-15T17:00:00Z");
        ValidationException ex = assertThrows(ValidationException.class, () ->
            validator.validateNightly(oct15, oct16, utc170000, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, ex.getErrorCode());
    }

    @Test
    @DisplayName("BR-04: HOURLY khung giờ bắt đầu biên 05:59, 06:00, 22:00, 22:01 và 22:00:01")
    void validateHourly_startTimeBoundaries() {
        Instant earlyNow = ZonedDateTime.of(today, LocalTime.of(5, 0, 0), zone).toInstant();

        // 11. startTime = 05:59 -> lỗi INVALID_STAY_DATES
        ValidationException exBeforeMin = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, LocalTime.of(5, 59), 1, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exBeforeMin.getErrorCode());

        // 12. startTime = 06:00 -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateHourly(today, LocalTime.of(6, 0), 1, earlyNow, zone)
        );

        // 13. startTime = 22:00 (hours = 2) -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateHourly(today, LocalTime.of(22, 0), 2, earlyNow, zone)
        );

        // 14. startTime = 22:01 -> lỗi INVALID_STAY_DATES
        ValidationException exAfterMax = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, LocalTime.of(22, 1), 1, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exAfterMax.getErrorCode());

        // 15. startTime = 22:00:01 -> lỗi INVALID_STAY_DATES
        ValidationException exAfterMaxSec = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, LocalTime.of(22, 0, 1), 1, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exAfterMaxSec.getErrorCode());
    }

    @Test
    @DisplayName("BR-04: HOURLY số giờ thuê biên 0, 1, 3, 4, 10 và 11 giờ")
    void validateHourly_hoursBoundaries() {
        Instant earlyNow = ZonedDateTime.of(today, LocalTime.of(6, 0, 0), zone).toInstant();
        LocalTime start0600 = LocalTime.of(6, 0);

        // 16. hours = 0 -> lỗi INVALID_STAY_DATES
        ValidationException exZero = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, start0600, 0, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exZero.getErrorCode());

        // 17. hours = 1, 3, 4, 10 -> hợp lệ
        assertDoesNotThrow(() -> validator.validateHourly(today, start0600, 1, earlyNow, zone));
        assertDoesNotThrow(() -> validator.validateHourly(today, start0600, 3, earlyNow, zone));
        assertDoesNotThrow(() -> validator.validateHourly(today, start0600, 4, earlyNow, zone));
        assertDoesNotThrow(() -> validator.validateHourly(today, start0600, 10, earlyNow, zone));

        // 18. hours = 11 -> lỗi INVALID_STAY_DATES
        ValidationException exEleven = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, start0600, 11, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exEleven.getErrorCode());
    }

    @Test
    @DisplayName("BR-04: HOURLY giờ kết thúc không vượt 24:00 (21:00+3h, 21:00+4h, 22:00+2h, 22:00+3h)")
    void validateHourly_endOfDayBoundaries() {
        Instant earlyNow = ZonedDateTime.of(today, LocalTime.of(6, 0, 0), zone).toInstant();

        // 19. 21:00 + 3 giờ = 24:00 -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateHourly(today, LocalTime.of(21, 0), 3, earlyNow, zone)
        );

        // 20. 21:00 + 4 giờ = 25:00 (> 24:00) -> lỗi INVALID_STAY_DATES
        ValidationException ex21Plus4 = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, LocalTime.of(21, 0), 4, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, ex21Plus4.getErrorCode());

        // 21. 22:00 + 2 giờ = 24:00 -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateHourly(today, LocalTime.of(22, 0), 2, earlyNow, zone)
        );

        // 22. 22:00 + 3 giờ = 25:00 (> 24:00) -> lỗi INVALID_STAY_DATES
        ValidationException ex22Plus3 = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, LocalTime.of(22, 0), 3, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, ex22Plus3.getErrorCode());

        // P2-F01 (BR-04, OPEN-15): biên giây và nano tại mốc kết thúc 24:00:00
        // 20:59:59 + 3 giờ = 23:59:59 -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateHourly(today, LocalTime.of(20, 59, 59), 3, earlyNow, zone)
        );

        // 21:00:01 + 3 giờ = 24:00:01 (> 24:00:00) -> lỗi INVALID_STAY_DATES
        ValidationException ex210001Plus3 = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, LocalTime.of(21, 0, 1), 3, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, ex210001Plus3.getErrorCode());

        // 14:00:00.000000001 + 10 giờ = 24:00:00.000000001 (> 24:00:00) -> lỗi INVALID_STAY_DATES
        ValidationException ex14NanoPlus10 = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, LocalTime.of(14, 0, 0, 1), 10, earlyNow, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, ex14NanoPlus10.getErrorCode());
    }

    @Test
    @DisplayName("BR-06, BR-07: HOURLY biên thời điểm bắt đầu == now, now - 1 giây và biên múi giờ 17:00:00 UTC")
    void validateHourly_nowAndTimezoneBoundaries() {
        LocalTime start1400 = LocalTime.of(14, 0);
        Instant exactStartInstant = ZonedDateTime.of(today, start1400, zone).toInstant();

        // 23. startInstant == now -> hợp lệ
        assertDoesNotThrow(() ->
            validator.validateHourly(today, start1400, 2, exactStartInstant, zone)
        );

        // 24. startInstant = now - 1 giây -> lỗi INVALID_STAY_DATES
        Instant oneSecAfterStart = exactStartInstant.plusSeconds(1);
        ValidationException exPastSec = assertThrows(ValidationException.class, () ->
            validator.validateHourly(today, start1400, 2, oneSecAfterStart, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exPastSec.getErrorCode());

        // 25. Biên múi giờ 17:00:00 UTC (tức 00:00:00 ngày 16/10 giờ VN):
        // Đặt date = 15/10, startTime = 22:00, hours = 1 -> startInstant là 22:00 15/10 VN (< now) -> bị từ chối
        Instant utc170000 = Instant.parse("2026-10-15T17:00:00Z");
        ValidationException exTz = assertThrows(ValidationException.class, () ->
            validator.validateHourly(LocalDate.of(2026, 10, 15), LocalTime.of(22, 0), 1, utc170000, zone)
        );
        assertEquals(ErrorCode.INVALID_STAY_DATES, exTz.getErrorCode());
    }
}
