package com.team12.hms.infrastructure.domainport;

import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.port.RoomRepository;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class JpaRoomRepositoryAdapter implements RoomRepository {
    private static final String OUT_OF_SERVICE = "OUT_OF_SERVICE";
    private final com.team12.hms.infrastructure.persistence.repository.RoomRepository jpa;

    public JpaRoomRepositoryAdapter(com.team12.hms.infrastructure.persistence.repository.RoomRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Optional<Room> findById(UUID id) {
        return jpa.findById(id).map(JpaRoomRepositoryAdapter::toDomain);
    }

    /** BR-61, OPEN-33: phòng chưa xóa mềm và không OUT_OF_SERVICE. */
    @Override
    public int countActiveSupplyByType(UUID roomTypeId) {
        return (int) jpa.countByRoomType_RoomTypeIdAndDeletedFalseAndStatusNot(roomTypeId, OUT_OF_SERVICE);
    }

    @Override
    public Room saveWithVersion(Room room) {
        RoomEntity e = jpa.findById(room.getId())
                .orElseThrow(() -> new ObjectOptimisticLockingFailureException(RoomEntity.class, room.getId()));
        if (e.getVersion() != room.getVersion()) {
            throw new ObjectOptimisticLockingFailureException(RoomEntity.class, room.getId());
        }
        e.setStatus(room.getStatus().name());
        e.setMaintenanceReason(room.getMaintenanceReason());
        return toDomain(jpa.saveAndFlush(e));
    }

    private static Room toDomain(RoomEntity e) {
        return Room.reconstitute(e.getRoomId(), e.getRoomNumber(), e.getRoomType().getRoomTypeId(),
                RoomStatus.valueOf(e.getStatus()), e.getMaintenanceReason(), e.isEverUsed(), e.isDeleted(),
                e.getVersion());
    }
}
