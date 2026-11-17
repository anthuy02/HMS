package com.hms.domain.model;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
}
