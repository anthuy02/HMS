package com.team12.hms.application.port.in;

import com.team12.hms.domain.auth.User;
import com.team12.hms.domain.housekeeping.CleaningTask;

import java.util.List;
import java.util.UUID;

public interface ServiceHkUseCase {
    List<CleaningTask> getTasks(User actor);
    List<User> getAvailableHousekeepers(User actor);
    CleaningTask assignTask(UUID taskId, UUID housekeeperId, User actor);
    CleaningTask updateTaskStatus(UUID taskId, String newStatus, User actor);
}
