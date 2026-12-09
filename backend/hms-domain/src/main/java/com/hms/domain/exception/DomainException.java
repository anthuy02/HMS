package com.hms.domain.exception;

import java.util.Objects;

/**
 * Lớp ngoại lệ gốc cho toàn bộ miền nghiệp vụ HMS.
 */
public abstract class DomainException extends RuntimeException {
    private final ErrorCode errorCode;

    protected DomainException(ErrorCode errorCode, String message) {
        super(Objects.requireNonNull(message, "Thông điệp lỗi không được null"));
        this.errorCode = Objects.requireNonNull(errorCode, "ErrorCode không được null");
    }

    protected DomainException(ErrorCode errorCode) {
        this(errorCode, Objects.requireNonNull(errorCode, "ErrorCode không được null").getDefaultMessage());
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
