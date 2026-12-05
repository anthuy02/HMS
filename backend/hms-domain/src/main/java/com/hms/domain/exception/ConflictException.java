package com.hms.domain.exception;

/**
 * Ngoại lệ xung đột trạng thái / dữ liệu đồng thời (ánh xạ HTTP 409).
 */
public class ConflictException extends DomainException {
    public ConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public ConflictException(ErrorCode errorCode) {
        super(errorCode);
    }

    public ConflictException(String message) {
        super(ErrorCode.CONCURRENT_CONFLICT, message);
    }
}
