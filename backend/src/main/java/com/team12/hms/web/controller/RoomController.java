package com.team12.hms.web.controller;

import com.hms.domain.model.Room;
import com.hms.domain.model.RoomType;
import com.team12.hms.application.port.in.RoomUseCase;
import com.team12.hms.domain.auth.User;
import com.team12.hms.web.dto.RoomDtos;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
public class RoomController {

    private static final int NO_FLOOR = 0;

    private final RoomUseCase roomUseCase;

    public RoomController(RoomUseCase roomUseCase) {
        this.roomUseCase = roomUseCase;
    }

    @GetMapping("/rooms")
    public ResponseEntity<List<RoomDtos.RoomDto>> getRooms() {
        List<RoomDtos.RoomDto> dtoList = roomUseCase.getAllRooms().stream()
                .map(this::toDtoRoom)
                .toList();
        return ResponseEntity.ok(dtoList);
    }

    @PostMapping("/rooms")
    public ResponseEntity<RoomDtos.RoomDto> createRoom(@RequestBody RoomDtos.RoomUpsertRequest req) {
        Room created = roomUseCase.createRoom(req.getRoomNumber(), req.getRoomTypeId(), req.isStatusProvided());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDtoRoom(created));
    }

    @PutMapping("/rooms/{id}")
    public ResponseEntity<RoomDtos.RoomDto> updateRoom(
            @PathVariable UUID id,
            @RequestBody RoomDtos.RoomUpsertRequest req
    ) {
        Room updated = roomUseCase.updateRoom(id, req.getRoomNumber(), req.getRoomTypeId(), req.isStatusProvided());
        return ResponseEntity.ok(toDtoRoom(updated));
    }

    @DeleteMapping("/rooms/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRoom(@PathVariable UUID id) {
        roomUseCase.deleteRoom(id);
    }

    @PostMapping("/rooms/{id}/out-of-service")
    public ResponseEntity<RoomDtos.RoomDto> markOutOfService(
            @PathVariable UUID id,
            @RequestBody RoomDtos.OutOfServiceRequest req
    ) {
        Room updated = roomUseCase.markOutOfService(id, req.reason());
        return ResponseEntity.ok(toDtoRoom(updated));
    }

    @PostMapping("/rooms/{id}/return-to-service")
    public ResponseEntity<RoomDtos.RoomDto> returnToService(@PathVariable UUID id) {
        Room updated = roomUseCase.returnToService(id);
        return ResponseEntity.ok(toDtoRoom(updated));
    }

    @GetMapping("/room-types")
    public ResponseEntity<List<RoomDtos.RoomTypeDto>> getRoomTypes() {
        List<RoomDtos.RoomTypeDto> dtoList = roomUseCase.getAllRoomTypes().stream()
                .map(this::toDtoRoomType)
                .toList();
        return ResponseEntity.ok(dtoList);
    }

    @PostMapping("/room-types")
    public ResponseEntity<RoomDtos.RoomTypeDto> createRoomType(@RequestBody RoomDtos.RoomTypeUpsertRequest req) {
        RoomType created = roomUseCase.createRoomType(req.name(), req.maxCapacity(), req.baseNightlyRate());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDtoRoomType(created));
    }

    @PutMapping("/room-types/{id}")
    public ResponseEntity<RoomDtos.RoomTypeDto> updateRoomType(
            @PathVariable UUID id,
            @RequestBody RoomDtos.RoomTypeUpsertRequest req,
            @AuthenticationPrincipal User actor
    ) {
        RoomType updated = roomUseCase.updateRoomType(
                id, req.name(), req.maxCapacity(), req.baseNightlyRate(), actor.getRole());
        return ResponseEntity.ok(toDtoRoomType(updated));
    }

    @DeleteMapping("/room-types/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRoomType(@PathVariable UUID id) {
        roomUseCase.deleteRoomType(id);
    }

    private RoomDtos.RoomDto toDtoRoom(Room r) {
        return new RoomDtos.RoomDto(
                r.getId(),
                r.getRoomNumber(),
                NO_FLOOR,
                r.getRoomTypeId(),
                r.getStatus() != null ? r.getStatus().name() : "AVAILABLE",
                r.getMaintenanceReason()
        );
    }

    private RoomDtos.RoomTypeDto toDtoRoomType(RoomType rt) {
        return new RoomDtos.RoomTypeDto(
                rt.getId(),
                rt.getName(),
                rt.getMaxCapacity(),
                rt.getNightlyRate()
        );
    }
}
