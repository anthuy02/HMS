package com.hms.domain.service;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PaymentPolicyTest {

    private final PaymentPolicy policy = new PaymentPolicy();

    private static void assertVndEquals(long expected, BigDecimal actual) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(actual),
            () -> "Expected " + expected + " VND but was " + actual);
    }

    @Test
    @DisplayName("BR-85 (OPEN-8): validateExactAmount biên amountDue - 1, amountDue, amountDue + 1, khác scale và amountDue <= 0")
    void validateExactAmount_boundaries() {
        BigDecimal dueA = BigDecimal.valueOf(3_247_000);

        // Thiếu 1 đ -> 422
        ValidationException exLess = assertThrows(ValidationException.class,
            () -> policy.validateExactAmount(dueA, BigDecimal.valueOf(3_246_999)));
        assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exLess.getErrorCode());

        // Đúng bằng -> đạt
        assertDoesNotThrow(() -> policy.validateExactAmount(dueA, BigDecimal.valueOf(3_247_000)));

        // Khác scale (3247000.00) -> compareTo == 0 -> đạt
        assertDoesNotThrow(() -> policy.validateExactAmount(dueA, new BigDecimal("3247000.00")));

        // Vượt 1 đ -> 422
        ValidationException exMore = assertThrows(ValidationException.class,
            () -> policy.validateExactAmount(dueA, BigDecimal.valueOf(3_247_001)));
        assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exMore.getErrorCode());

        // Ví dụ B (amountDue = 0) và Ví dụ C (amountDue = -300.000) -> bỏ qua kiểm tra
        assertDoesNotThrow(() -> policy.validateExactAmount(BigDecimal.ZERO, BigDecimal.valueOf(999)));
        assertDoesNotThrow(() -> policy.validateExactAmount(BigDecimal.valueOf(-300_000), null));
    }

    @Test
    @DisplayName("BR-85, OPEN-8: calcRefundOrCollect cho ví dụ A..E và precondition âm")
    void calcRefundOrCollect_examplesAndPreconditions() {
        // Ví dụ A..E
        assertVndEquals(3_247_000, policy.calcRefundOrCollect(BigDecimal.valueOf(900_000), BigDecimal.valueOf(4_147_000)));
        assertVndEquals(0, policy.calcRefundOrCollect(BigDecimal.valueOf(231_000), BigDecimal.valueOf(231_000)));
        assertVndEquals(-300_000, policy.calcRefundOrCollect(BigDecimal.valueOf(300_000), BigDecimal.ZERO));
        assertVndEquals(1_055_558, policy.calcRefundOrCollect(BigDecimal.valueOf(370_371), BigDecimal.valueOf(1_425_929)));
        assertVndEquals(342_000, policy.calcRefundOrCollect(BigDecimal.valueOf(120_000), BigDecimal.valueOf(462_000)));

        // P5-F03: Biên depositPaid = 0 (không cọc, thu đủ hoặc bằng 0)
        assertVndEquals(100_000, policy.calcRefundOrCollect(BigDecimal.ZERO, BigDecimal.valueOf(100_000)));
        assertVndEquals(0, policy.calcRefundOrCollect(BigDecimal.ZERO, BigDecimal.ZERO));

        // Precondition âm -> ValidationException(INVALID_PAYMENT_AMOUNT, 422)
        ValidationException exNegDep = assertThrows(ValidationException.class,
            () -> policy.calcRefundOrCollect(BigDecimal.valueOf(-1), BigDecimal.valueOf(100)));
        assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exNegDep.getErrorCode());

        ValidationException exNegTarget = assertThrows(ValidationException.class,
            () -> policy.calcRefundOrCollect(BigDecimal.valueOf(100), BigDecimal.valueOf(-1)));
        assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exNegTarget.getErrorCode());
    }
}
