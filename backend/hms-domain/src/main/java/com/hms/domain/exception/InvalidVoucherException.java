package com.hms.domain.exception;

/**
 * Ngoại lệ voucher không hợp lệ hoặc không áp dụng được khi tính toán hóa đơn (HTTP 422).
 */
public class InvalidVoucherException extends ValidationException {
    public InvalidVoucherException(String message) {
        super(ErrorCode.INVALID_VOUCHER, message);
    }

    public InvalidVoucherException() {
        super(ErrorCode.INVALID_VOUCHER);
    }
}
