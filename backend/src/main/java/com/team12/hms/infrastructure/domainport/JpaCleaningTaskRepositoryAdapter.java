package com.team12.hms.infrastructure.domainport;

import com.hms.domain.model.CleaningTask;
import com.hms.domain.port.CleaningTaskRepository;
import com.team12.hms.infrastructure.persistence.entity.CleaningTaskEntity;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import org.springframework.stereotype.Component;

@Component
public class JpaCleaningTaskRepositoryAdapter implements CleaningTaskRepository {
    private final com.team12.hms.infrastructure.persistence.repository.CleaningTaskRepository tasks;
    private final RoomRepository rooms;

    public JpaCleaningTaskRepositoryAdapter(
            com.team12.hms.infrastructure.persistence.repository.CleaningTaskRepository tasks,
            RoomRepository rooms) {
        this.tasks = tasks;
        this.rooms = rooms;
    }

    @Override
    public CleaningTask saveWithVersion(CleaningTask task) {
        CleaningTaskEntity entity = new CleaningTaskEntity();
        entity.setTaskId(task.getId());
        entity.setRoom(rooms.getReferenceById(task.getRoomId()));
        entity.setReservationId(task.getReservationId());
        entity.setStatus(task.getStatus().name());
        entity.setCreatedAt(task.getCreatedAt());
        tasks.saveAndFlush(entity);
        return task;
    }
}
