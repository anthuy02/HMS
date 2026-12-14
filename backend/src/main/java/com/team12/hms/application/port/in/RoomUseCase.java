package com.team12.hms.application.port.in;

import com.hms.domain.model.Room;
import com.hms.domain.model.RoomType;
import com.team12.hms.domain.auth.Role;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface RoomUseCase {
    List<Room> getAllRooms();
    List<RoomType> getAllRoomTypes();
    Room createRoom(String roomNumber, UUID roomTypeId, boolean statusProvided);
    Room updateRoom(UUID roomId, String roomNumber, UUID roomTypeId, boolean statusProvided);
    void deleteRoom(UUID roomId);
    Room markOutOfService(UUID roomId, String reason);
    Room returnToService(UUID roomId);
    RoomType createRoomType(String name, BigDecimal maxCapacity, BigDecimal baseNightlyRate);
    RoomType updateRoomType(UUID roomTypeId, String name, BigDecimal maxCapacity, BigDecimal baseNightlyRate, Role actorRole);
    void deleteRoomType(UUID roomTypeId);
}
