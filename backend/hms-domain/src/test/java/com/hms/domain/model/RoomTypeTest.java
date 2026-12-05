package com.hms.domain.model;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RoomTypeTest {

    @Test
    @DisplayName("BR-101: name rỗng hoặc null ném ValidationException (HTTP 422)")
    void name_blankOrNull_throwsException() {
        ValidationException ex = assertThrows(ValidationException.class, () ->
            RoomType.create(UUID.randomUUID(), null, BigDecimal.valueOf(1000000), 2)
        );
        assertEquals(ErrorCode.INVALID_ROOM_TYPE_DATA, ex.getErrorCode());

        assertThrows(ValidationException.class, () ->
            RoomType.create(UUID.randomUUID(), "   ", BigDecimal.valueOf(1000000), 2)
        );
    }

    @Test
    @DisplayName("BR-101: maxCapacity biên 0, 7 bị từ chối; 1 và 6 hợp lệ")
    void maxCapacity_boundaries() {
        assertThrows(ValidationException.class, () ->
            RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.valueOf(1000000), 0)
        );
        assertThrows(ValidationException.class, () ->
            RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.valueOf(1000000), 7)
        );

        assertDoesNotThrow(() ->
            RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.valueOf(1000000), 1)
        );
        assertDoesNotThrow(() ->
            RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.valueOf(1000000), 6)
        );
    }

    @Test
    @DisplayName("BR-101: nightlyRate biên 0, 100.000.001, có số lẻ bị từ chối; 1 và 100.000.000 hợp lệ")
    void nightlyRate_boundaries() {
        assertThrows(ValidationException.class, () ->
            RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.ZERO, 2)
        );
        assertThrows(ValidationException.class, () ->
            RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.valueOf(100000001), 2)
        );
        assertThrows(ValidationException.class, () ->
            RoomType.create(UUID.randomUUID(), "DELUXE", new BigDecimal("1000000.5"), 2)
        );

        assertDoesNotThrow(() ->
            RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.ONE, 2)
        );
        assertDoesNotThrow(() ->
            RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.valueOf(100000000), 2)
        );
    }
}
