package com.team12.hms.infrastructure.persistence.adapter;

import com.hms.domain.model.BookingType;
import com.hms.domain.model.CleaningTask;
import com.hms.domain.model.CleaningTaskStatus;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.model.RoomType;
import com.team12.hms.application.port.out.RoomManagementPort;
import com.team12.hms.infrastructure.persistence.entity.CleaningTaskEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.repository.CleaningTaskRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public class RoomManagementPersistenceAdapter implements RoomManagementPort {

    private static final List<String> ACTIVE_RESERVATION_STATUSES = List.of("CONFIRMED", "CHECKED_IN");
    private static final List<String> OPEN_CLEANING_STATUSES = List.of("PENDING", "IN_PROGRESS");

    private final RoomRepository roomRepository;
    private final RoomTypeRepository roomTypeRepository;
    private final ReservationRepository reservationRepository;
    private final CleaningTaskRepository cleaningTaskRepository;
    private final EntityManager entityManager;
    private final com.team12.hms.infrastructure.persistence.LockTimeoutSupport lockTimeout;

    public RoomManagementPersistenceAdapter(
            RoomRepository roomRepository,
            RoomTypeRepository roomTypeRepository,
            ReservationRepository reservationRepository,
            CleaningTaskRepository cleaningTaskRepository,
            EntityManager entityManager,
            com.team12.hms.infrastructure.persistence.LockTimeoutSupport lockTimeout
    ) {
        this.lockTimeout = lockTimeout;
        this.roomRepository = roomRepository;
        this.roomTypeRepository = roomTypeRepository;
        this.reservationRepository = reservationRepository;
        this.cleaningTaskRepository = cleaningTaskRepository;
        this.entityManager = entityManager;
    }

    @Override
    public List<Room> findAllActiveRooms() {
        return roomRepository.findByDeletedFalse().stream()
                .map(this::toDomainRoom)
                .toList();
    }

    @Override
    public Optional<UUID> findActiveRoomTypeIdByRoomId(UUID roomId) {
        return roomRepository.findActiveRoomTypeIdByRoomId(roomId);
    }

    @Override
    public Optional<Room> findActiveRoomById(UUID roomId) {
        Optional<RoomEntity> found = roomRepository.findByRoomIdAndDeletedFalse(roomId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        RoomEntity entity = found.get();
        entityManager.refresh(entity);
        if (entity.isDeleted()) {
            return Optional.empty();
        }
        return Optional.of(toDomainRoom(entity));
    }

    @Override
    public Optional<Room> findActiveRoomByNumberIgnoreCase(String roomNumber) {
        return roomRepository.findByRoomNumberIgnoreCaseAndDeletedFalse(roomNumber)
                .map(this::toDomainRoom);
    }

    @Override
    public Room saveRoom(Room room) {
        RoomEntity entity = roomRepository.findById(room.getId())
                .orElseGet(() -> {
                    RoomEntity created = new RoomEntity();
                    created.setRoomId(room.getId());
                    return created;
                });
        entity.setRoomNumber(room.getRoomNumber());
        entity.setRoomType(roomTypeRepository.getReferenceById(room.getRoomTypeId()));
        entity.setStatus(room.getStatus().name());
        entity.setMaintenanceReason(room.getMaintenanceReason());
        entity.setDeleted(room.isDeleted());
        RoomEntity saved = roomRepository.saveAndFlush(entity);
        return toDomainRoom(saved);
    }

    @Override
    public long countActiveRoomsByTypeId(UUID roomTypeId) {
        return roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(roomTypeId);
    }

    @Override
    public long countActiveSupplyByTypeId(UUID roomTypeId) {
        return roomRepository.countByRoomType_RoomTypeIdAndDeletedFalseAndStatusNot(roomTypeId, "OUT_OF_SERVICE");
    }

    @Override
    public void hardDeleteSoftDeletedRoomsByTypeId(UUID roomTypeId) {
        List<RoomEntity> softDeleted = roomRepository.findByRoomType_RoomTypeIdAndDeletedTrue(roomTypeId);
        if (!softDeleted.isEmpty()) {
            roomRepository.deleteAll(softDeleted);
            roomRepository.flush();
        }
    }

    @Override
    public List<RoomType> findAllRoomTypes() {
        return roomTypeRepository.findAll().stream()
                .map(this::toDomainRoomType)
                .toList();
    }

    @Override
    public Optional<RoomType> lockRoomTypeById(UUID roomTypeId) {
        lockTimeout.apply(entityManager);
        return roomTypeRepository.lockById(roomTypeId)
                .map(this::toDomainRoomType);
    }

    @Override
    public Optional<RoomType> findRoomTypeByTrimmedNameIgnoreCase(String name) {
        return roomTypeRepository.findByTrimmedNameIgnoreCase(name)
                .map(this::toDomainRoomType);
    }

    @Override
    public RoomType saveRoomType(RoomType roomType) {
        RoomTypeEntity entity = roomTypeRepository.findById(roomType.getId())
                .orElseGet(() -> {
                    RoomTypeEntity created = new RoomTypeEntity();
                    created.setRoomTypeId(roomType.getId());
                    return created;
                });
        entity.setRoomTypeName(roomType.getName());
        entity.setMaxCapacity((short) roomType.getMaxCapacity());
        entity.setBaseNightlyRate(roomType.getNightlyRate());
        RoomTypeEntity saved = roomTypeRepository.saveAndFlush(entity);
        return toDomainRoomType(saved);
    }

    @Override
    public void deleteRoomTypeById(UUID roomTypeId) {
        roomTypeRepository.deleteById(roomTypeId);
        roomTypeRepository.flush();
    }

    @Override
    public List<ActiveReservationDemand> findActiveReservationsByRoomTypeId(UUID roomTypeId) {
        return reservationRepository.findByRoomType_RoomTypeIdAndStatusIn(roomTypeId, ACTIVE_RESERVATION_STATUSES)
                .stream()
                .map(this::toDemand)
                .toList();
    }

    @Override
    public boolean existsAnyReservationByRoomTypeId(UUID roomTypeId) {
        return reservationRepository.existsByRoomType_RoomTypeId(roomTypeId);
    }

    @Override
    public boolean existsActiveReservationByAssignedRoomId(UUID roomId) {
        return reservationRepository.existsByAssignedRoom_RoomIdAndStatusIn(roomId, ACTIVE_RESERVATION_STATUSES);
    }

    @Override
    public List<CleaningTask> findOpenCleaningTasksByRoomId(UUID roomId) {
        return cleaningTaskRepository.findByRoom_RoomIdAndStatusIn(roomId, OPEN_CLEANING_STATUSES)
                .stream()
                .map(this::toDomainCleaningTask)
                .toList();
    }

    @Override
    public CleaningTask saveCleaningTask(CleaningTask task) {
        CleaningTaskEntity entity = cleaningTaskRepository.findById(task.getId())
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy nhiệm vụ dọn phòng để cập nhật: " + task.getId()));
        entity.setStatus(task.getStatus().name());
        entity.setCompletedAt(task.getCompletedAt());
        CleaningTaskEntity saved = cleaningTaskRepository.saveAndFlush(entity);
        return toDomainCleaningTask(saved);
    }

    private Room toDomainRoom(RoomEntity e) {
        return Room.reconstitute(
                e.getRoomId(),
                e.getRoomNumber(),
                e.getRoomType().getRoomTypeId(),
                RoomStatus.valueOf(e.getStatus()),
                e.getMaintenanceReason(),
                e.isEverUsed(),
                e.isDeleted(),
                e.getVersion() != null ? e.getVersion() : 0L
        );
    }

    private RoomType toDomainRoomType(RoomTypeEntity e) {
        return RoomType.create(
                e.getRoomTypeId(),
                e.getRoomTypeName(),
                e.getBaseNightlyRate(),
                e.getMaxCapacity()
        );
    }

    private ActiveReservationDemand toDemand(ReservationEntity e) {
        return new ActiveReservationDemand(
                BookingType.valueOf(e.getBookingType()),
                e.getCheckInDate(),
                e.getCheckOutDate(),
                e.getHourlyStartTime(),
                e.getHourlyDurationHours() != null ? e.getHourlyDurationHours().intValue() : null,
                e.getAdultCount(),
                e.getChild6to11Count()
        );
    }

    private CleaningTask toDomainCleaningTask(CleaningTaskEntity e) {
        return CleaningTask.reconstitute(
                e.getTaskId(),
                e.getRoom().getRoomId(),
                e.getReservationId(),
                e.getAssignedHousekeeper() != null ? e.getAssignedHousekeeper().getUserId() : null,
                CleaningTaskStatus.valueOf(e.getStatus()),
                e.getCreatedAt(),
                e.getCompletedAt(),
                e.getVersion() != null ? e.getVersion() : 0L
        );
    }
}
