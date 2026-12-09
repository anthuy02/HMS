package com.hms.domain.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoneyHelperTest {

    @Test
    @DisplayName("isWholeVnd: Trả về true khi là số nguyên VNĐ (kể cả có đuôi .00)")
    void isWholeVnd_trueForWholeAmounts() {
        assertTrue(Money.isWholeVnd(BigDecimal.ZERO));
        assertTrue(Money.isWholeVnd(BigDecimal.ONE));
        assertTrue(Money.isWholeVnd(BigDecimal.valueOf(15000)));
        assertTrue(Money.isWholeVnd(new BigDecimal("1000000.00")));
        assertTrue(Money.isWholeVnd(new BigDecimal("50000000.000")));
    }

    @Test
    @DisplayName("isWholeVnd: Trả về false khi có phần thập phân khác 0")
    void isWholeVnd_falseForFractionalAmounts() {
        assertFalse(Money.isWholeVnd(new BigDecimal("15000.5")));
        assertFalse(Money.isWholeVnd(new BigDecimal("0.01")));
        assertFalse(Money.isWholeVnd(new BigDecimal("100.0001")));
    }

    @Test
    @DisplayName("hasAtMostDecimals: Kiểm tra số chữ số thập phân tối đa")
    void hasAtMostDecimals_correctlyValidatesScale() {
        // Ngưỡng 2 chữ số thập phân
        assertTrue(Money.hasAtMostDecimals(BigDecimal.ZERO, 2));
        assertTrue(Money.hasAtMostDecimals(BigDecimal.valueOf(30), 2));
        assertTrue(Money.hasAtMostDecimals(new BigDecimal("30.5"), 2));
        assertTrue(Money.hasAtMostDecimals(new BigDecimal("30.25"), 2));
        assertTrue(Money.hasAtMostDecimals(new BigDecimal("30.2500"), 2)); // stripTrailingZeros -> 2

        assertFalse(Money.hasAtMostDecimals(new BigDecimal("30.125"), 2));
        assertFalse(Money.hasAtMostDecimals(new BigDecimal("0.001"), 2));
        assertFalse(Money.hasAtMostDecimals(new BigDecimal("100.001"), 2));
    }
}
