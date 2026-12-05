package com.hms.domain.exception;

/**
 * Ngoại lệ xác thực dữ liệu nghiệp vụ (ánh xạ HTTP 422).
 */
public class ValidationException extends DomainException {
    public ValidationException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public ValidationException(ErrorCode errorCode) {
        super(errorCode);
    }

    public ValidationException(String message) {
        super(ErrorCode.INVALID_GUEST_INFO, message);
    }
}
