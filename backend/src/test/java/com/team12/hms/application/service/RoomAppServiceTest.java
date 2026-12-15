package com.team12.hms.application.service;

import com.team12.hms.application.port.out.RoomPort;
import com.team12.hms.domain.common.DomainExceptions.IllegalStateTransitionException;
import com.team12.hms.domain.room.Room;
import com.team12.hms.domain.room.RoomStatus;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class RoomAppServiceTest {
    @ParameterizedTest
    @EnumSource(RoomStatus.class)
    void cannotSetCleaningDirectlyThroughRoomManagement(RoomStatus initialStatus) {
        RoomPort rooms = mock(RoomPort.class);
        Room room = new Room(UUID.randomUUID(), "101", 1, UUID.randomUUID());
        room.setStatus(initialStatus);
        when(rooms.findRoomById(room.getId())).thenReturn(Optional.of(room));

        assertThrows(IllegalStateTransitionException.class,
                () -> new RoomAppService(rooms).updateRoomStatus(room.getId(), "CLEANING", null));
        assertEquals(initialStatus, room.getStatus());
        verify(rooms, never()).saveRoom(any());
    }
}
