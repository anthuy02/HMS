package com.hms.domain.exception;

/**
 * Lớp ngoại lệ gốc cho toàn bộ miền nghiệp vụ HMS.
 */
public abstract class DomainException extends RuntimeException {
    private final ErrorCode errorCode;

    protected DomainException(ErrorCode errorCode, String message) {
        super(message != null ? message : (errorCode != null ? errorCode.getDefaultMessage() : ""));
        this.errorCode = errorCode;
    }

    protected DomainException(ErrorCode errorCode) {
        this(errorCode, errorCode != null ? errorCode.getDefaultMessage() : null);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
