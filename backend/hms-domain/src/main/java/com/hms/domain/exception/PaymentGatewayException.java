package com.hms.domain.exception;

/**
 * Ngoại lệ khi giao dịch qua cổng thanh toán trả kết quả thất bại (HTTP 502, OPEN-38).
 */
public class PaymentGatewayException extends DomainException {
    // TODO(OPEN-38): Lỗi cổng thanh toán kế thừa trực tiếp DomainException, không thuộc nhánh 4xx
    public PaymentGatewayException(String message) {
        super(ErrorCode.PAYMENT_GATEWAY_FAILED, message);
    }
}
