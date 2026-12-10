package com.team12.hms.infrastructure.persistence.adapter;

import com.team12.hms.application.port.out.RoomPort;
import com.team12.hms.domain.room.Room;
import com.team12.hms.domain.room.RoomStatus;
import com.team12.hms.domain.room.RoomType;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Bảng rooms v2 (SRS Table 5) không có cột floor: domain cũ nhận floor = 0.
 * ever_used do CSDL quản lý (BR-102) nên adapter không ghi.
 */
@Component
public class RoomPersistenceAdapter implements RoomPort {

    private static final int NO_FLOOR = 0;

    private final RoomRepository roomRepository;
    private final RoomTypeRepository roomTypeRepository;

    public RoomPersistenceAdapter(RoomRepository roomRepository, RoomTypeRepository roomTypeRepository) {
        this.roomRepository = roomRepository;
        this.roomTypeRepository = roomTypeRepository;
    }

    @Override
    public List<Room> findAllRooms() {
        return roomRepository.findByDeletedFalse().stream().map(this::toDomainRoom).collect(Collectors.toList());
    }

    @Override
    public Optional<Room> findRoomById(UUID id) {
        return roomRepository.findById(id).map(this::toDomainRoom);
    }

    @Override
    public Optional<Room> findRoomByNumber(String roomNumber) {
        return roomRepository.findByRoomNumberIgnoreCaseAndDeletedFalse(roomNumber).map(this::toDomainRoom);
    }

    @Override
    public Room saveRoom(Room room) {
        RoomEntity saved = roomRepository.save(toEntityRoom(room));
        return toDomainRoom(saved);
    }

    @Override
    public List<RoomType> findAllRoomTypes() {
        return roomTypeRepository.findAll().stream().map(this::toDomainRoomType).collect(Collectors.toList());
    }

    @Override
    public Optional<RoomType> findRoomTypeById(UUID id) {
        return roomTypeRepository.findById(id).map(this::toDomainRoomType);
    }

    @Override
    public RoomType saveRoomType(RoomType roomType) {
        RoomTypeEntity saved = roomTypeRepository.save(toEntityRoomType(roomType));
        return toDomainRoomType(saved);
    }

    @Override
    public long countAvailableRoomsByTypeId(UUID roomTypeId) {
        return roomRepository.countByRoomType_RoomTypeIdAndDeletedFalseAndStatusNot(roomTypeId, "OUT_OF_SERVICE");
    }

    @Override
    public long countRoomsByStatus(String status) {
        return roomRepository.countByStatusAndDeletedFalse(status);
    }

    private Room toDomainRoom(RoomEntity e) {
        if (e == null) return null;
        UUID typeId = e.getRoomType() != null ? e.getRoomType().getRoomTypeId() : null;
        Room r = new Room(e.getRoomId(), e.getRoomNumber(), NO_FLOOR, typeId);
        r.setStatus(RoomStatus.valueOf(e.getStatus()));
        r.setMaintenanceReason(e.getMaintenanceReason());
        r.setDeleted(e.isDeleted());
        return r;
    }

    private RoomEntity toEntityRoom(Room d) {
        if (d == null) return null;
        RoomEntity e = (d.getId() != null)
                ? roomRepository.findById(d.getId()).orElseGet(RoomEntity::new)
                : new RoomEntity();
        if (d.getId() != null) e.setRoomId(d.getId());
        e.setRoomNumber(d.getRoomNumber());
        if (d.getRoomTypeId() != null) {
            e.setRoomType(roomTypeRepository.findById(d.getRoomTypeId()).orElse(null));
        }
        if (d.getStatus() != null) e.setStatus(d.getStatus().name());
        e.setMaintenanceReason(d.getMaintenanceReason());
        e.setDeleted(d.isDeleted());
        return e;
    }

    private RoomType toDomainRoomType(RoomTypeEntity e) {
        if (e == null) return null;
        return new RoomType(e.getRoomTypeId(), e.getRoomTypeName(), e.getMaxCapacity(), e.getBaseNightlyRate());
    }

    private RoomTypeEntity toEntityRoomType(RoomType d) {
        if (d == null) return null;
        RoomTypeEntity e = (d.getId() != null)
                ? roomTypeRepository.findById(d.getId()).orElseGet(RoomTypeEntity::new)
                : new RoomTypeEntity();
        if (d.getId() != null) e.setRoomTypeId(d.getId());
        e.setRoomTypeName(d.getName());
        e.setMaxCapacity((short) d.getMaxCapacity());
        e.setBaseNightlyRate(d.getBaseNightlyRate());
        return e;
    }
}
