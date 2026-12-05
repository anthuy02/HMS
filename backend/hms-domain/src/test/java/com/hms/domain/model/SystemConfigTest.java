package com.hms.domain.model;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SystemConfigTest {

    private final Instant now = Instant.parse("2026-11-15T00:00:00Z");

    @Test
    @DisplayName("BR-88: Cấu hình mặc định (30%, 5%, 10%) hợp lệ")
    void defaultValues_valid() {
        assertDoesNotThrow(() ->
            SystemConfig.create(BigDecimal.valueOf(30), BigDecimal.valueOf(5), BigDecimal.valueOf(10), now)
        );
    }

    @Test
    @DisplayName("BR-88: depositRate biên 0 (mở) bị từ chối; 0.01 và 100 hợp lệ; 100.01 bị từ chối; 3 số lẻ bị từ chối")
    void depositRate_boundaries() {
        // Biên 0 (mốc mở) -> ném lỗi
        ValidationException ex0 = assertThrows(ValidationException.class, () ->
            SystemConfig.create(BigDecimal.ZERO, BigDecimal.valueOf(5), BigDecimal.valueOf(10), now)
        );
        assertEquals(ErrorCode.INVALID_SYSTEM_CONFIG_PARAM, ex0.getErrorCode());

        // Biên 0.01 -> hợp lệ
        assertDoesNotThrow(() ->
            SystemConfig.create(new BigDecimal("0.01"), BigDecimal.valueOf(5), BigDecimal.valueOf(10), now)
        );

        // Biên 100 -> hợp lệ
        assertDoesNotThrow(() ->
            SystemConfig.create(BigDecimal.valueOf(100), BigDecimal.valueOf(5), BigDecimal.valueOf(10), now)
        );

        // Biên 100.01 -> ném lỗi
        assertThrows(ValidationException.class, () ->
            SystemConfig.create(new BigDecimal("100.01"), BigDecimal.valueOf(5), BigDecimal.valueOf(10), now)
        );

        // 3 chữ số thập phân -> ném lỗi
        assertThrows(ValidationException.class, () ->
            SystemConfig.create(new BigDecimal("30.125"), BigDecimal.valueOf(5), BigDecimal.valueOf(10), now)
        );
    }

    @Test
    @DisplayName("BR-88: serviceFeeRate biên -0.01, 20.01, 3 chữ số thập phân bị từ chối; 0, 5.25, 20 hợp lệ")
    void serviceFeeRate_boundaries() {
        assertThrows(ValidationException.class, () ->
            SystemConfig.create(BigDecimal.valueOf(30), new BigDecimal("-0.01"), BigDecimal.valueOf(10), now)
        );

        assertDoesNotThrow(() ->
            SystemConfig.create(BigDecimal.valueOf(30), BigDecimal.ZERO, BigDecimal.valueOf(10), now)
        );

        assertDoesNotThrow(() ->
            SystemConfig.create(BigDecimal.valueOf(30), new BigDecimal("5.25"), BigDecimal.valueOf(10), now)
        );

        assertDoesNotThrow(() ->
            SystemConfig.create(BigDecimal.valueOf(30), BigDecimal.valueOf(20), BigDecimal.valueOf(10), now)
        );

        assertThrows(ValidationException.class, () ->
            SystemConfig.create(BigDecimal.valueOf(30), new BigDecimal("20.01"), BigDecimal.valueOf(10), now)
        );

        ValidationException ex3Dec = assertThrows(ValidationException.class, () ->
            SystemConfig.create(BigDecimal.valueOf(30), new BigDecimal("5.125"), BigDecimal.valueOf(10), now)
        );
        assertEquals(ErrorCode.INVALID_SYSTEM_CONFIG_PARAM, ex3Dec.getErrorCode());
    }

    @Test
    @DisplayName("BR-88: vatRate biên -0.01, 20.01, 3 chữ số thập phân bị từ chối; 0 và 20 hợp lệ")
    void vatRate_boundaries() {
        assertThrows(ValidationException.class, () ->
            SystemConfig.create(BigDecimal.valueOf(30), BigDecimal.valueOf(5), new BigDecimal("-0.01"), now)
        );

        assertDoesNotThrow(() ->
            SystemConfig.create(BigDecimal.valueOf(30), BigDecimal.valueOf(5), BigDecimal.ZERO, now)
        );

        assertDoesNotThrow(() ->
            SystemConfig.create(BigDecimal.valueOf(30), BigDecimal.valueOf(5), BigDecimal.valueOf(20), now)
        );

        assertThrows(ValidationException.class, () ->
            SystemConfig.create(BigDecimal.valueOf(30), BigDecimal.valueOf(5), new BigDecimal("20.01"), now)
        );

        ValidationException ex3Dec = assertThrows(ValidationException.class, () ->
            SystemConfig.create(BigDecimal.valueOf(30), BigDecimal.valueOf(5), new BigDecimal("10.125"), now)
        );
        assertEquals(ErrorCode.INVALID_SYSTEM_CONFIG_PARAM, ex3Dec.getErrorCode());
    }
}
