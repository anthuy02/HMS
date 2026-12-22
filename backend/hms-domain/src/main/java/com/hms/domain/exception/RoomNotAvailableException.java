package com.hms.domain.exception;

/**
 * Ngoại lệ hết phòng khả dụng cho loại phòng và khoảng thời gian yêu cầu (HTTP 409).
 */
public class RoomNotAvailableException extends ConflictException {
    private final boolean noDepositAttempted;

    public RoomNotAvailableException(String message) {
        this(message, false);
    }

    public RoomNotAvailableException(String message, boolean noDepositAttempted) {
        super(ErrorCode.ROOM_NOT_AVAILABLE, message);
        this.noDepositAttempted = noDepositAttempted;
    }

    public RoomNotAvailableException() {
        this(ErrorCode.ROOM_NOT_AVAILABLE.getDefaultMessage());
    }

    public boolean isNoDepositAttempted() {
        return noDepositAttempted;
    }
}
