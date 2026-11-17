package com.hms.domain.exception;

/**
 * Ngoại lệ không đủ quyền thực hiện hành động (ánh xạ HTTP 403).
 */
public class ForbiddenException extends DomainException {
    public ForbiddenException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public ForbiddenException(ErrorCode errorCode) {
        super(errorCode);
    }

    public ForbiddenException(String message) {
        super(ErrorCode.FORBIDDEN_ACTION, message);
    }

    public ForbiddenException() {
        super(ErrorCode.FORBIDDEN_ACTION);
    }
}
