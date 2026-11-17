package com.hms.domain.model;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ServiceCatalogItemTest {

    @Test
    @DisplayName("BR-110: code biên 1 ký tự, 11 ký tự, ký tự đặc biệt bị từ chối; 2 và 10 ký tự hợp lệ")
    void code_boundaries() {
        assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("A", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("ABCDEFGHIJK", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("MB#01", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );

        assertDoesNotThrow(() ->
            ServiceCatalogItem.create("MB", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertDoesNotThrow(() ->
            ServiceCatalogItem.create("MB01234567", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
    }

    @Test
    @DisplayName("BR-110: name rỗng hoặc > 100 ký tự bị từ chối; 1 và 100 ký tự hợp lệ")
    void name_boundaries() {
        assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("MB01", "   ", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("MB01", "a".repeat(101), ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );

        assertDoesNotThrow(() ->
            ServiceCatalogItem.create("MB01", "A", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertDoesNotThrow(() ->
            ServiceCatalogItem.create("MB01", "a".repeat(100), ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
    }

    @Test
    @DisplayName("BR-110: unitPrice biên 0, 5.000.001, có số lẻ bị từ chối; 1 và 5.000.000 hợp lệ")
    void unitPrice_boundaries() {
        ValidationException ex0 = assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("MB01", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.ZERO, true)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, ex0.getErrorCode());

        assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("MB01", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(5000001), true)
        );
        assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("MB01", "Nước suối", ServiceCategory.MINIBAR, new BigDecimal("15000.5"), true)
        );

        assertDoesNotThrow(() ->
            ServiceCatalogItem.create("MB01", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.ONE, true)
        );
        assertDoesNotThrow(() ->
            ServiceCatalogItem.create("MB01", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(5000000), true)
        );
    }
}
