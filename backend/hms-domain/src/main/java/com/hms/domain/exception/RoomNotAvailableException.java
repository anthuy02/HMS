package com.hms.domain.exception;

/**
 * Ngoại lệ hết phòng khả dụng cho loại phòng và khoảng thời gian yêu cầu (HTTP 409).
 */
public class RoomNotAvailableException extends ConflictException {
    public RoomNotAvailableException(String message) {
        super(ErrorCode.ROOM_NOT_AVAILABLE, message);
    }

    public RoomNotAvailableException() {
        super(ErrorCode.ROOM_NOT_AVAILABLE);
    }
}
