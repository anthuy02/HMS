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

class ServiceChargeLineTest {

    private final UUID resId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @Test
    @DisplayName("BR-34, BR-35: MINIBAR/LAUNDRY quantity biên 0, 100 bị từ chối; 1, 99 hợp lệ")
    void minibarLaundry_quantityBoundaries() {
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB01", 0, BigDecimal.valueOf(15000), null)
        );
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB01", 100, BigDecimal.valueOf(15000), null)
        );

        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB01", 1, BigDecimal.valueOf(15000), null)
        );
        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB01", 99, BigDecimal.valueOf(15000), null)
        );

        ValidationException exL0 = assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.LAUNDRY, "LD01", 0, BigDecimal.valueOf(30000), null)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exL0.getErrorCode());

        ValidationException exL100 = assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.LAUNDRY, "LD01", 100, BigDecimal.valueOf(30000), null)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exL100.getErrorCode());

        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.LAUNDRY, "LD01", 1, BigDecimal.valueOf(30000), null)
        );
        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.LAUNDRY, "LD01", 99, BigDecimal.valueOf(30000), null)
        );
    }

    @Test
    @DisplayName("BR-34, BR-35: MINIBAR/LAUNDRY itemCode null hoặc rỗng bị từ chối")
    void minibarLaundry_itemCodeBlankOrNull_rejected() {
        ValidationException exNull = assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, null, 1, BigDecimal.valueOf(15000), null)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exNull.getErrorCode());

        ValidationException exBlank = assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "   ", 1, BigDecimal.valueOf(15000), null)
        );
        assertEquals(ErrorCode.INVALID_SERVICE_CHARGE, exBlank.getErrorCode());
    }

    @Test
    @DisplayName("BR-34, BR-35: MINIBAR/LAUNDRY unitPrice biên 0, âm, số lẻ bị từ chối; nguyên > 0 hợp lệ")
    void minibarLaundry_unitPriceBoundaries() {
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB01", 1, BigDecimal.ZERO, null)
        );
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB01", 1, BigDecimal.valueOf(-1), null)
        );
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB01", 1, new BigDecimal("15000.5"), null)
        );

        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB01", 1, BigDecimal.valueOf(15000), null)
        );
    }

    @Test
    @DisplayName("BR-36: DAMAGE quantity khác 1 bị từ chối; quantity == 1 hợp lệ")
    void damage_quantityMustBeOne() {
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 2, BigDecimal.valueOf(100000), "Vỡ ly")
        );
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 0, BigDecimal.valueOf(100000), "Vỡ ly")
        );

        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(100000), "Vỡ ly")
        );
    }

    @Test
    @DisplayName("BR-36: DAMAGE unitPrice biên 0, 50.000.001, số lẻ bị từ chối; 1 và 50.000.000 hợp lệ")
    void damage_unitPriceBoundaries() {
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.ZERO, "Vỡ ly")
        );
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(50000001), "Vỡ ly")
        );
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, new BigDecimal("100000.5"), "Vỡ ly")
        );

        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.ONE, "Vỡ ly")
        );
        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(50000000), "Vỡ ly")
        );
    }

    @Test
    @DisplayName("BR-36: DAMAGE damageNote rỗng, null, > 200 ký tự bị từ chối; 1 và 200 ký tự hợp lệ")
    void damage_noteBoundaries() {
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(100000), null)
        );
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(100000), "   ")
        );
        assertThrows(ValidationException.class, () ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(100000), "a".repeat(201))
        );

        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(100000), "A")
        );
        assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(100000), "a".repeat(200))
        );

        // P1-F09 (BR-36): Ghi chú có khoảng trắng hai đầu nhưng sau khi cắt đúng 200 ký tự -> hợp lệ và được trim
        String expected200 = "a".repeat(200);
        ServiceChargeLine trimmedLine = assertDoesNotThrow(() ->
            ServiceChargeLine.create(UUID.randomUUID(), resId, userId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(100000), " " + expected200 + " ")
        );
        assertEquals(expected200, trimmedLine.getDamageNote());
    }

    @Test
    @DisplayName("getLineTotal tính đúng tích của quantity và unitPriceSnapshot")
    void getLineTotal_calculatesCorrectly() {
        ServiceChargeLine line = ServiceChargeLine.create(
            UUID.randomUUID(), resId, userId, ChargeLineType.MINIBAR, "MB05", 2, BigDecimal.valueOf(50000), null
        );
        assertEquals(0, BigDecimal.valueOf(100000).compareTo(line.getLineTotal()));
    }
}
