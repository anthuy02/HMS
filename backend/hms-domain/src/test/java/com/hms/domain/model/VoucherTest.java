package com.hms.domain.model;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VoucherTest {

    private final LocalDate d1 = LocalDate.of(2026, 1, 1);
    private final LocalDate d2 = LocalDate.of(2026, 12, 31);

    @Test
    @DisplayName("BR-44: code rỗng hoặc null ném InvalidConfigException (HTTP 400)")
    void code_blankOrNull_throwsException() {
        InvalidConfigException ex = assertThrows(InvalidConfigException.class, () ->
            Voucher.create(null, VoucherType.PERCENT, BigDecimal.valueOf(10), null, 1, d1, d2)
        );
        assertEquals(ErrorCode.INVALID_CONFIG, ex.getErrorCode());

        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("   ", VoucherType.PERCENT, BigDecimal.valueOf(10), null, 1, d1, d2)
        );
    }

    @Test
    @DisplayName("BR-44: minNights < 1 bị từ chối; minNights >= 1 hợp lệ")
    void minNights_boundaries() {
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("SALE10", VoucherType.PERCENT, BigDecimal.valueOf(10), null, 0, d1, d2)
        );

        assertDoesNotThrow(() ->
            Voucher.create("SALE10", VoucherType.PERCENT, BigDecimal.valueOf(10), null, 1, d1, d2)
        );
    }

    @Test
    @DisplayName("BR-44: validFrom > validTo bị từ chối; validFrom == validTo hợp lệ")
    void validDates_boundaries() {
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("SALE10", VoucherType.PERCENT, BigDecimal.valueOf(10), null, 1, d2, d1)
        );

        assertDoesNotThrow(() ->
            Voucher.create("SALE10", VoucherType.PERCENT, BigDecimal.valueOf(10), null, 1, d1, d1)
        );
    }

    @Test
    @DisplayName("BR-44: Voucher PERCENT: value biên 0, 0.01, 100, 100.01; maxDiscount trần")
    void voucherPercent_boundaries() {
        // value = 0 -> lỗi
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("SALE", VoucherType.PERCENT, BigDecimal.ZERO, null, 1, d1, d2)
        );
        // value = 0.01 -> hợp lệ
        assertDoesNotThrow(() ->
            Voucher.create("SALE", VoucherType.PERCENT, new BigDecimal("0.01"), null, 1, d1, d2)
        );
        // value = 100 -> hợp lệ
        assertDoesNotThrow(() ->
            Voucher.create("SALE", VoucherType.PERCENT, BigDecimal.valueOf(100), null, 1, d1, d2)
        );
        // value = 100.01 -> lỗi
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("SALE", VoucherType.PERCENT, new BigDecimal("100.01"), null, 1, d1, d2)
        );
        // value 3 số lẻ -> lỗi
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("SALE", VoucherType.PERCENT, new BigDecimal("10.555"), null, 1, d1, d2)
        );

        // maxDiscount = null (không trần) -> hợp lệ
        assertDoesNotThrow(() ->
            Voucher.create("SALE", VoucherType.PERCENT, BigDecimal.valueOf(10), null, 1, d1, d2)
        );
        // maxDiscount = 200.000 nguyên > 0 -> hợp lệ
        assertDoesNotThrow(() ->
            Voucher.create("SALE", VoucherType.PERCENT, BigDecimal.valueOf(10), BigDecimal.valueOf(200000), 1, d1, d2)
        );
        // maxDiscount = 0, âm, có số lẻ -> lỗi
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("SALE", VoucherType.PERCENT, BigDecimal.valueOf(10), BigDecimal.ZERO, 1, d1, d2)
        );
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("SALE", VoucherType.PERCENT, BigDecimal.valueOf(10), BigDecimal.valueOf(-1), 1, d1, d2)
        );
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("SALE", VoucherType.PERCENT, BigDecimal.valueOf(10), new BigDecimal("200000.5"), 1, d1, d2)
        );
    }

    @Test
    @DisplayName("BR-44: Voucher FIXED: value biên 0, âm, có số lẻ, nguyên > 0")
    void voucherFixed_boundaries() {
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("OFF300", VoucherType.FIXED, BigDecimal.ZERO, null, 1, d1, d2)
        );
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("OFF300", VoucherType.FIXED, BigDecimal.valueOf(-1), null, 1, d1, d2)
        );
        assertThrows(InvalidConfigException.class, () ->
            Voucher.create("OFF300", VoucherType.FIXED, new BigDecimal("300000.5"), null, 1, d1, d2)
        );

        assertDoesNotThrow(() ->
            Voucher.create("OFF300", VoucherType.FIXED, BigDecimal.valueOf(300000), null, 1, d1, d2)
        );

        // BR-44 (Q4): Voucher FIXED không được có maxDiscount
        InvalidConfigException exFixedMax = assertThrows(InvalidConfigException.class, () ->
            Voucher.create("OFF300", VoucherType.FIXED, BigDecimal.valueOf(300000), BigDecimal.valueOf(100000), 1, d1, d2)
        );
        assertEquals(ErrorCode.INVALID_CONFIG, exFixedMax.getErrorCode());
    }
}
