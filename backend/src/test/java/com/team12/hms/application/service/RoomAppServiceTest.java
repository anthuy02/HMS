package com.team12.hms.application.service;

import com.hms.domain.exception.ValidationException;
import com.team12.hms.application.port.out.RoomManagementPort;
import com.team12.hms.domain.common.ClockProvider;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class RoomAppServiceTest {
    // BR-65, BR-100: trạng thái phòng không sửa trực tiếp qua PUT /rooms/{id},
    // kể cả CLEANING (chỉ check-out mới đưa phòng sang CLEANING, BR-83).
    @Test
    void cannotSetStatusDirectlyThroughRoomManagement() {
        RoomManagementPort rooms = mock(RoomManagementPort.class);
        RoomAppService service = new RoomAppService(rooms, mock(ClockProvider.class));

        assertThrows(ValidationException.class,
                () -> service.updateRoom(UUID.randomUUID(), "101", UUID.randomUUID(), true));
        verifyNoInteractions(rooms);
    }
}
