package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Pure Domain Service kiểm tra số tiền thanh toán một lần (BR-85)
 * và tính chênh lệch cọc thu/hoàn khi đổi lịch (OPEN-8, BR-85).
 */
public class PaymentPolicy {

    @Requirement({"BR-85"})
    public void validateExactAmount(BigDecimal amountDue, BigDecimal paymentAmount) {
        Objects.requireNonNull(amountDue, "Số dư cần trả không được null");
        // TODO(OPEN-8): Chỉ kiểm tra khi amountDue > 0; khi amountDue <= 0 thì bỏ qua kiểm tra
        if (amountDue.compareTo(BigDecimal.ZERO) <= 0) { // BR-85: mốc đóng (<= 0 không thu)
            return;
        }
        Objects.requireNonNull(paymentAmount, "Số tiền thanh toán không được null");
        if (paymentAmount.compareTo(amountDue) != 0) { // BR-85: so sánh bằng compareTo (bất kể scale)
            throw new ValidationException(ErrorCode.INVALID_PAYMENT_AMOUNT, "Số tiền thanh toán phải đúng bằng số dư cần trả");
        }
    }

    @Requirement({"BR-85"})
    public BigDecimal calcRefundOrCollect(BigDecimal depositPaid, BigDecimal targetAmount) {
        Objects.requireNonNull(depositPaid, "Tiền cọc đã thu không được null");
        Objects.requireNonNull(targetAmount, "Số tiền mục tiêu không được null");
        // TODO(OPEN-8): Precondition depositPaid >= 0 và targetAmount >= 0; không viết nhánh chặn trần hoàn tiền
        if (depositPaid.compareTo(BigDecimal.ZERO) < 0 || targetAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new ValidationException(ErrorCode.INVALID_PAYMENT_AMOUNT, "Tiền cọc đã thu và số tiền mục tiêu không được âm");
        }
        return targetAmount.subtract(depositPaid);
    }
}
