package com.hms.domain.exception;

/**
 * Ngoại lệ cấu hình tham số hệ thống sai miền giá trị (ánh xạ HTTP 400).
 */
public class InvalidConfigException extends DomainException {
    public InvalidConfigException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public InvalidConfigException(ErrorCode errorCode) {
        super(errorCode);
    }

    public InvalidConfigException(String message) {
        super(ErrorCode.INVALID_CONFIG, message);
    }

    public InvalidConfigException() {
        super(ErrorCode.INVALID_CONFIG);
    }
}
