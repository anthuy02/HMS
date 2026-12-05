package com.hms.domain.model;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.IllegalStateTransitionException;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomTest {

    private final UUID roomTypeId = UUID.randomUUID();

    @Test
    @DisplayName("BR-100: roomNumber rỗng, null, > 10 ký tự hoặc chứa ký tự đặc biệt bị từ chối")
    void roomNumber_invalid_throwsException() {
        ValidationException ex = assertThrows(ValidationException.class, () ->
            Room.create(UUID.randomUUID(), null, roomTypeId)
        );
        assertEquals(ErrorCode.INVALID_ROOM_DATA, ex.getErrorCode());

        assertThrows(ValidationException.class, () -> Room.create(UUID.randomUUID(), "", roomTypeId));
        assertThrows(ValidationException.class, () -> Room.create(UUID.randomUUID(), "A".repeat(11), roomTypeId));
        assertThrows(ValidationException.class, () -> Room.create(UUID.randomUUID(), "101@", roomTypeId));
        assertThrows(ValidationException.class, () -> Room.create(UUID.randomUUID(), "101 2", roomTypeId));
    }

    @Test
    @DisplayName("BR-100: roomNumber biên 1 ký tự, 10 ký tự chữ và số hợp lệ")
    void roomNumber_boundaries() {
        assertDoesNotThrow(() -> Room.create(UUID.randomUUID(), "1", roomTypeId));
        assertDoesNotThrow(() -> Room.create(UUID.randomUUID(), "101", roomTypeId));
        assertDoesNotThrow(() -> Room.create(UUID.randomUUID(), "A101BC2026", roomTypeId));
    }

    @Test
    @DisplayName("BR-100: Phòng mới tạo luôn có trạng thái AVAILABLE, everUsed = false, deleted = false")
    void initialState_isAvailable() {
        Room room = Room.create(UUID.randomUUID(), "101", roomTypeId);
        assertEquals(RoomStatus.AVAILABLE, room.getStatus());
        assertFalse(room.isEverUsed());
        assertFalse(room.isDeleted());
    }

    @Test
    @DisplayName("BR-100 (P1-F10): roomNumber chữ thường hợp lệ; ký tự giữa các dải ASCII và > 'z' bị từ chối")
    void roomNumber_lowercaseAndAsciiGaps() {
        assertDoesNotThrow(() -> Room.create(UUID.randomUUID(), "a101", roomTypeId));

        ValidationException exBracket = assertThrows(ValidationException.class,
            () -> Room.create(UUID.randomUUID(), "[01", roomTypeId));
        assertEquals(ErrorCode.INVALID_ROOM_DATA, exBracket.getErrorCode());

        ValidationException exColon = assertThrows(ValidationException.class,
            () -> Room.create(UUID.randomUUID(), "10:1", roomTypeId));
        assertEquals(ErrorCode.INVALID_ROOM_DATA, exColon.getErrorCode());

        ValidationException exTilde = assertThrows(ValidationException.class,
            () -> Room.create(UUID.randomUUID(), "101~", roomTypeId));
        assertEquals(ErrorCode.INVALID_ROOM_DATA, exTilde.getErrorCode());
    }

    private Room roomInStatus(RoomStatus status) {
        Room room = Room.create(UUID.randomUUID(), "101", roomTypeId);
        if (status == RoomStatus.RESERVED) {
            room.transitionTo(RoomStatus.RESERVED, null);
        } else if (status == RoomStatus.OCCUPIED) {
            room.transitionTo(RoomStatus.OCCUPIED, null);
        } else if (status == RoomStatus.CLEANING) {
            room.transitionTo(RoomStatus.OCCUPIED, null);
            room.transitionTo(RoomStatus.CLEANING, null);
        } else if (status == RoomStatus.OUT_OF_SERVICE) {
            room.transitionTo(RoomStatus.OUT_OF_SERVICE, "Bảo trì định kỳ");
        }
        return room;
    }

    @Test
    @DisplayName("BR-65, BR-69, BR-81, BR-83: Đủ 25 ô ma trận chuyển trạng thái phòng (9 ô hợp lệ, 16 ô bất hợp lệ)")
    void transitionTo_all25Cells() {
        // 9 ô hợp lệ
        Room r1 = roomInStatus(RoomStatus.AVAILABLE);
        r1.transitionTo(RoomStatus.RESERVED, null);
        assertEquals(RoomStatus.RESERVED, r1.getStatus());
        assertTrue(r1.isEverUsed());

        Room r2 = roomInStatus(RoomStatus.AVAILABLE);
        r2.transitionTo(RoomStatus.OCCUPIED, null);
        assertEquals(RoomStatus.OCCUPIED, r2.getStatus());
        assertTrue(r2.isEverUsed());

        Room r3 = roomInStatus(RoomStatus.AVAILABLE);
        r3.transitionTo(RoomStatus.OUT_OF_SERVICE, "Sửa điều hòa");
        assertEquals(RoomStatus.OUT_OF_SERVICE, r3.getStatus());
        assertEquals("Sửa điều hòa", r3.getMaintenanceReason());

        Room r4 = roomInStatus(RoomStatus.RESERVED);
        r4.transitionTo(RoomStatus.AVAILABLE, null);
        assertEquals(RoomStatus.AVAILABLE, r4.getStatus());

        Room r5 = roomInStatus(RoomStatus.RESERVED);
        r5.transitionTo(RoomStatus.OCCUPIED, null);
        assertEquals(RoomStatus.OCCUPIED, r5.getStatus());
        assertTrue(r5.isEverUsed());

        Room r6 = roomInStatus(RoomStatus.OCCUPIED);
        r6.transitionTo(RoomStatus.CLEANING, null);
        assertEquals(RoomStatus.CLEANING, r6.getStatus());

        Room r7 = roomInStatus(RoomStatus.CLEANING);
        r7.transitionTo(RoomStatus.AVAILABLE, null);
        assertEquals(RoomStatus.AVAILABLE, r7.getStatus());

        Room r8 = roomInStatus(RoomStatus.CLEANING);
        r8.transitionTo(RoomStatus.OUT_OF_SERVICE, "Thay ống nước");
        assertEquals(RoomStatus.OUT_OF_SERVICE, r8.getStatus());
        assertEquals("Thay ống nước", r8.getMaintenanceReason());

        Room r9 = roomInStatus(RoomStatus.OUT_OF_SERVICE);
        r9.transitionTo(RoomStatus.AVAILABLE, null);
        assertEquals(RoomStatus.AVAILABLE, r9.getStatus());
        assertNull(r9.getMaintenanceReason());

        // 16 ô bất hợp lệ (11 ô Không + 5 ô đường chéo)
        RoomStatus[][] invalidPairs = {
            {RoomStatus.AVAILABLE, RoomStatus.AVAILABLE},
            {RoomStatus.AVAILABLE, RoomStatus.CLEANING},
            {RoomStatus.RESERVED, RoomStatus.RESERVED},
            {RoomStatus.RESERVED, RoomStatus.CLEANING},
            {RoomStatus.RESERVED, RoomStatus.OUT_OF_SERVICE},
            {RoomStatus.OCCUPIED, RoomStatus.AVAILABLE},
            {RoomStatus.OCCUPIED, RoomStatus.RESERVED},
            {RoomStatus.OCCUPIED, RoomStatus.OCCUPIED},
            {RoomStatus.OCCUPIED, RoomStatus.OUT_OF_SERVICE},
            {RoomStatus.CLEANING, RoomStatus.RESERVED},
            {RoomStatus.CLEANING, RoomStatus.OCCUPIED},
            {RoomStatus.CLEANING, RoomStatus.CLEANING},
            {RoomStatus.OUT_OF_SERVICE, RoomStatus.RESERVED},
            {RoomStatus.OUT_OF_SERVICE, RoomStatus.OCCUPIED},
            {RoomStatus.OUT_OF_SERVICE, RoomStatus.CLEANING},
            {RoomStatus.OUT_OF_SERVICE, RoomStatus.OUT_OF_SERVICE}
        };

        for (RoomStatus[] pair : invalidPairs) {
            Room room = roomInStatus(pair[0]);
            boolean everUsedBefore = room.isEverUsed();
            String reasonBefore = room.getMaintenanceReason();
            IllegalStateTransitionException ex = assertThrows(IllegalStateTransitionException.class,
                () -> room.transitionTo(pair[1], "Lý do hợp lệ"),
                () -> "Expected failure for " + pair[0] + " -> " + pair[1]);
            assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, ex.getErrorCode());
            assertEquals(pair[0], room.getStatus());
            assertEquals(everUsedBefore, room.isEverUsed());
            assertEquals(reasonBefore, room.getMaintenanceReason());
        }
    }

    @Test
    @DisplayName("BR-65, BR-104 (P4-P04): Lý do bảo trì biên null, rỗng, khoảng trắng, 200 ký tự (sau trim), 201 ký tự và CLEANING giữ nguyên khi lỗi")
    void transitionToOutOfService_maintenanceReasonBoundaries() {
        Room rNull = roomInStatus(RoomStatus.AVAILABLE);
        ValidationException exNull = assertThrows(ValidationException.class,
            () -> rNull.transitionTo(RoomStatus.OUT_OF_SERVICE, null));
        assertEquals(ErrorCode.INVALID_ROOM_DATA, exNull.getErrorCode());
        assertEquals(RoomStatus.AVAILABLE, rNull.getStatus());

        Room rEmpty = roomInStatus(RoomStatus.AVAILABLE);
        ValidationException exEmpty = assertThrows(ValidationException.class,
            () -> rEmpty.transitionTo(RoomStatus.OUT_OF_SERVICE, ""));
        assertEquals(ErrorCode.INVALID_ROOM_DATA, exEmpty.getErrorCode());

        // P4-P04: phòng CLEANING, transitionTo(OUT_OF_SERVICE, "   ") -> 422, status vẫn CLEANING, maintenanceReason không đổi
        Room rCleaning = roomInStatus(RoomStatus.CLEANING);
        ValidationException exBlank = assertThrows(ValidationException.class,
            () -> rCleaning.transitionTo(RoomStatus.OUT_OF_SERVICE, "   "));
        assertEquals(ErrorCode.INVALID_ROOM_DATA, exBlank.getErrorCode());
        assertEquals(RoomStatus.CLEANING, rCleaning.getStatus());
        assertNull(rCleaning.getMaintenanceReason());

        Room rTooLong = roomInStatus(RoomStatus.AVAILABLE);
        ValidationException ex201 = assertThrows(ValidationException.class,
            () -> rTooLong.transitionTo(RoomStatus.OUT_OF_SERVICE, "a".repeat(201)));
        assertEquals(ErrorCode.INVALID_ROOM_DATA, ex201.getErrorCode());

        Room rMax200 = roomInStatus(RoomStatus.AVAILABLE);
        rMax200.transitionTo(RoomStatus.OUT_OF_SERVICE, " " + "a".repeat(200) + " ");
        assertEquals(RoomStatus.OUT_OF_SERVICE, rMax200.getStatus());
        assertEquals("a".repeat(200), rMax200.getMaintenanceReason());
    }

    @Test
    @DisplayName("BR-102 (P4-P01): AVAILABLE -> RESERVED -> AVAILABLE thì isEverUsed() vẫn true")
    void everUsed_persistsAfterUnassign() {
        Room room = Room.create(UUID.randomUUID(), "101", roomTypeId);
        assertFalse(room.isEverUsed());
        room.transitionTo(RoomStatus.RESERVED, null);
        assertTrue(room.isEverUsed());
        room.transitionTo(RoomStatus.AVAILABLE, null);
        assertEquals(RoomStatus.AVAILABLE, room.getStatus());
        assertTrue(room.isEverUsed());
    }
}
