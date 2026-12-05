package com.hms.domain.exception;

/**
 * Ngoại lệ chuyển đổi trạng thái không hợp lệ của phòng, đơn đặt, nhiệm vụ dọn phòng (HTTP 409).
 */
public class IllegalStateTransitionException extends ConflictException {
    public IllegalStateTransitionException(String message) {
        super(ErrorCode.ILLEGAL_STATE_TRANSITION, message);
    }

    public IllegalStateTransitionException() {
        super(ErrorCode.ILLEGAL_STATE_TRANSITION);
    }
}
