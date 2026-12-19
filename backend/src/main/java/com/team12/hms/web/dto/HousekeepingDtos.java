package com.team12.hms.web.dto;

import java.time.Instant;
import java.util.UUID;

public class HousekeepingDtos {
    public record CleaningTaskDto(
            UUID id,
            UUID roomId,
            String roomNumber,
            String roomType,
            UUID reservationId,
            UUID housekeeperId,
            String housekeeperName,
            String status,
            String notes,
            Instant createdAt,
            Instant completedAt
    ) {}

    public record UpdateTaskStatusRequest(String status) {}

    public record AssignTaskRequest(UUID housekeeperId) {}

    public record HousekeeperDto(UUID id, String username, String displayName) {}
}
