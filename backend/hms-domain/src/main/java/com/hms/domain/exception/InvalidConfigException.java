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
}
