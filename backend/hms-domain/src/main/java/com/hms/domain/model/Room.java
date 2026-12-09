package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.IllegalStateTransitionException;
import com.hms.domain.exception.ValidationException;

import java.util.Objects;
import java.util.UUID;

/**
 * BR-100: Phòng khách sạn.
 */
public final class Room {
    private static final int MAINTENANCE_REASON_MAX_LENGTH = 200; // BR-104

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

    public static Room reconstitute(
        UUID id,
        String roomNumber,
        UUID roomTypeId,
        RoomStatus status,
        String maintenanceReason,
        boolean everUsed,
        boolean deleted,
        long version
    ) {
        return new Room(id, roomNumber, roomTypeId, status, maintenanceReason, everUsed, deleted, version);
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

    @Requirement({"BR-65", "BR-69", "BR-81", "BR-83", "BR-104"})
    public void transitionTo(RoomStatus target, String reason) {
        Objects.requireNonNull(target, "Trạng thái đích không được null");
        if (this.status == RoomStatus.AVAILABLE) {
            if (target == RoomStatus.RESERVED) {
                // BR-65: AVAILABLE -> RESERVED (gán trước)
                this.status = RoomStatus.RESERVED;
                this.everUsed = true; // BR-102: đánh dấu phòng đã gắn với đơn (không tắt lại)
                return;
            } else if (target == RoomStatus.OCCUPIED) {
                // BR-65, BR-81, TODO(OPEN-21): AVAILABLE -> OCCUPIED (check-in không gán trước)
                this.status = RoomStatus.OCCUPIED;
                this.everUsed = true; // BR-102: đánh dấu phòng đã gắn với đơn (không tắt lại)
                return;
            } else if (target == RoomStatus.OUT_OF_SERVICE) {
                // BR-65, BR-69, BR-104: AVAILABLE -> OUT_OF_SERVICE (bảo trì)
                this.maintenanceReason = validateMaintenanceReason(reason);
                this.status = RoomStatus.OUT_OF_SERVICE;
                return;
            }
        } else if (this.status == RoomStatus.RESERVED) {
            if (target == RoomStatus.AVAILABLE) {
                // BR-65, BR-08: RESERVED -> AVAILABLE (hủy, no-show, đổi lịch, bỏ gán)
                this.status = RoomStatus.AVAILABLE;
                return;
            } else if (target == RoomStatus.OCCUPIED) {
                // BR-65, BR-81: RESERVED -> OCCUPIED (check-in)
                this.status = RoomStatus.OCCUPIED;
                this.everUsed = true; // BR-102: đánh dấu phòng đã gắn với đơn (không tắt lại)
                return;
            }
        } else if (this.status == RoomStatus.OCCUPIED) {
            if (target == RoomStatus.CLEANING) {
                // BR-65, BR-83: OCCUPIED -> CLEANING (check-out)
                this.status = RoomStatus.CLEANING;
                return;
            }
        } else if (this.status == RoomStatus.CLEANING) {
            if (target == RoomStatus.AVAILABLE) {
                // BR-65, BR-112: CLEANING -> AVAILABLE (dọn xong)
                this.status = RoomStatus.AVAILABLE;
                return;
            } else if (target == RoomStatus.OUT_OF_SERVICE) {
                // BR-65, BR-69, BR-104: CLEANING -> OUT_OF_SERVICE (bảo trì)
                this.maintenanceReason = validateMaintenanceReason(reason);
                this.status = RoomStatus.OUT_OF_SERVICE;
                return;
            }
        } else {
            // OUT_OF_SERVICE (RoomStatus chỉ có 5 giá trị)
            if (target == RoomStatus.AVAILABLE) {
                // BR-65, BR-104: OUT_OF_SERVICE -> AVAILABLE (khôi phục sau bảo trì)
                this.maintenanceReason = null;
                this.status = RoomStatus.AVAILABLE;
                return;
            }
        }
        // BR-65: Mọi ô Không và 5 ô đường chéo đều ném IllegalStateTransitionException
        throw new IllegalStateTransitionException(
            "Không thể chuyển trạng thái phòng từ " + this.status + " sang " + target
        );
    }

    private static String validateMaintenanceReason(String reason) {
        // BR-104: Lý do bảo trì bắt buộc dài 1 đến 200 ký tự sau khi cắt khoảng trắng hai đầu
        if (reason == null || reason.trim().isEmpty() || reason.trim().length() > MAINTENANCE_REASON_MAX_LENGTH) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Lý do bảo trì phải dài từ 1 đến 200 ký tự");
        }
        return reason.trim();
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
