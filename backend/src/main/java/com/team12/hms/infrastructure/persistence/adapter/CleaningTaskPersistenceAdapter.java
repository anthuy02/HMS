package com.team12.hms.infrastructure.persistence.adapter;

import com.team12.hms.application.port.out.CleaningTaskPort;
import com.team12.hms.domain.housekeeping.CleaningTask;
import com.team12.hms.infrastructure.persistence.entity.CleaningTaskEntity;
import com.team12.hms.infrastructure.persistence.repository.CleaningTaskRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Bảng cleaning_tasks v2 (SRS Table 13); v2 không lưu ghi chú (notes) và họ tên nhân viên. */
@Component
public class CleaningTaskPersistenceAdapter implements CleaningTaskPort {

    private final CleaningTaskRepository cleaningTaskRepository;
    private final RoomRepository roomRepository;
    private final UserRepository userRepository;

    public CleaningTaskPersistenceAdapter(CleaningTaskRepository cleaningTaskRepository,
                                         RoomRepository roomRepository,
                                         UserRepository userRepository) {
        this.cleaningTaskRepository = cleaningTaskRepository;
        this.roomRepository = roomRepository;
        this.userRepository = userRepository;
    }

    @Override
    public List<CleaningTask> findAll() {
        return cleaningTaskRepository.findAll().stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public Optional<CleaningTask> findById(UUID id) {
        return cleaningTaskRepository.findById(id).map(this::toDomain);
    }

    @Override
    public CleaningTask save(CleaningTask task) {
        CleaningTaskEntity saved = cleaningTaskRepository.save(toEntity(task));
        return toDomain(saved);
    }

    private CleaningTask toDomain(CleaningTaskEntity e) {
        if (e == null) return null;
        CleaningTask d = new CleaningTask();
        d.setId(e.getTaskId());
        d.setReservationId(e.getReservationId());
        if (e.getRoom() != null) {
            d.setRoomId(e.getRoom().getRoomId());
            d.setRoomNumber(e.getRoom().getRoomNumber());
            if (e.getRoom().getRoomType() != null) {
                d.setRoomType(e.getRoom().getRoomType().getRoomTypeName().toUpperCase(Locale.ROOT));
            }
        }
        if (e.getAssignedHousekeeper() != null) {
            var assignee = e.getAssignedHousekeeper();
            d.setHousekeeperId(assignee.getUserId());
            String fullName = assignee.getFullName();
            d.setHousekeeperName(fullName == null || fullName.isBlank() ? assignee.getUsername() : fullName);
        }
        d.setStatus(e.getStatus());
        d.setCreatedAt(e.getCreatedAt());
        d.setCompletedAt(e.getCompletedAt());
        return d;
    }

    private CleaningTaskEntity toEntity(CleaningTask d) {
        if (d == null) return null;
        CleaningTaskEntity e = (d.getId() != null)
                ? cleaningTaskRepository.findById(d.getId()).orElseGet(CleaningTaskEntity::new)
                : new CleaningTaskEntity();
        if (d.getId() != null) e.setTaskId(d.getId());
        e.setReservationId(d.getReservationId());
        if (d.getRoomId() != null) {
            e.setRoom(roomRepository.findById(d.getRoomId()).orElse(null));
        }
        e.setAssignedHousekeeper(d.getHousekeeperId() != null
                ? userRepository.findById(d.getHousekeeperId()).orElse(null) : null);
        e.setStatus(d.getStatus());
        if (d.getCreatedAt() != null) e.setCreatedAt(d.getCreatedAt());
        e.setCompletedAt(d.getCompletedAt());
        return e;
    }
}
