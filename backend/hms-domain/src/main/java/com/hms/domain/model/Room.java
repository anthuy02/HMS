package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.util.UUID;

/**
 * BR-100: Phòng khách sạn.
 */
public final class Room {
    private final UUID id;
    private final String roomNumber;
    private final UUID roomTypeId;
    private RoomStatus status;
    private String maintenanceReason;
    private boolean everUsed;
    private boolean deleted;
    private long version;

    private Room(UUID id, String roomNumber, UUID roomTypeId, RoomStatus status, String maintenanceReason, boolean everUsed, boolean deleted, long version) {
        this.id = id;
        this.roomNumber = roomNumber;
        this.roomTypeId = roomTypeId;
        this.status = status;
        this.maintenanceReason = maintenanceReason;
        this.everUsed = everUsed;
        this.deleted = deleted;
        this.version = version;
    }

    @Requirement({"BR-100"})
    public static Room create(UUID id, String roomNumber, UUID roomTypeId) {
        validateRoomNumber(roomNumber);
        return new Room(id, roomNumber, roomTypeId, RoomStatus.AVAILABLE, null, false, false, 0L);
    }

    private static void validateRoomNumber(String roomNumber) {
        if (roomNumber == null || roomNumber.length() < 1 || roomNumber.length() > 10 || !isAlphaNumeric(roomNumber)) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Số phòng phải từ 1 đến 10 ký tự chữ và số");
        }
    }

    private static boolean isAlphaNumeric(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) {
                return false;
            }
        }
        return true;
    }

    public void transitionTo(RoomStatus target, String reason) {
        // TODO: Cài đặt chi tiết ma trận 25 ô chuyển trạng thái ở Phase P4
        throw new UnsupportedOperationException("Chuyển trạng thái phòng sẽ được cài đặt ở Phase P4");
    }

    public UUID getId() {
        return id;
    }

    public String getRoomNumber() {
        return roomNumber;
    }

    public UUID getRoomTypeId() {
        return roomTypeId;
    }

    public RoomStatus getStatus() {
        return status;
    }

    public String getMaintenanceReason() {
        return maintenanceReason;
    }

    public boolean isEverUsed() {
        return everUsed;
    }

    public boolean isDeleted() {
        return deleted;
    }

    public long getVersion() {
        return version;
    }
}
