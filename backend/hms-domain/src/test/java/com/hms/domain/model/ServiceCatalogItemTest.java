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

    @Test
    @DisplayName("BR-110 (P1-F10): code chữ thường hợp lệ; ký tự giữa các dải ASCII và > 'z' bị từ chối")
    void code_lowercaseAndAsciiGaps() {
        assertDoesNotThrow(() ->
            ServiceCatalogItem.create("mb01", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );

        ValidationException exBracket = assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("[01", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exBracket.getErrorCode());

        ValidationException exColon = assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("10:1", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exColon.getErrorCode());

        ValidationException exTilde = assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("mb~", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exTilde.getErrorCode());
    }

    @Test
    @DisplayName("BR-110 (P6, OPEN-36): code null, name null, category null bị từ chối; MINIBAR và LAUNDRY hợp lệ")
    void nullChecksAndCategories() {
        ValidationException exCodeNull = assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create(null, "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exCodeNull.getErrorCode());

        ValidationException exNameNull = assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("MB01", null, ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exNameNull.getErrorCode());

        ValidationException exCategoryNull = assertThrows(ValidationException.class, () ->
            ServiceCatalogItem.create("MB01", "Nước suối", null, BigDecimal.valueOf(15000), true)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exCategoryNull.getErrorCode());

        ServiceCatalogItem minibar = ServiceCatalogItem.create("MB01", "Nước suối", ServiceCategory.MINIBAR, BigDecimal.valueOf(15000), true);
        assertEquals(ServiceCategory.MINIBAR, minibar.getCategory());

        ServiceCatalogItem laundry = ServiceCatalogItem.create("LD01", "Giặt ủi áo sơ mi", ServiceCategory.LAUNDRY, BigDecimal.valueOf(25000), true);
        assertEquals(ServiceCategory.LAUNDRY, laundry.getCategory());
    }
}
