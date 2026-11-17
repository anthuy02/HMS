package com.hms.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Nhiệm vụ dọn phòng (Khung Entity cho Phase P1, hành vi chi tiết ở Phase P4).
 */
public final class CleaningTask {
    private final UUID id;
    private final UUID roomId;
    private final UUID reservationId;
    private UUID assignedHousekeeperId;
    private CleaningTaskStatus status;
    private final Instant createdAt;
    private Instant completedAt;
    private long version;

    private CleaningTask(UUID id, UUID roomId, UUID reservationId, UUID assignedHousekeeperId, CleaningTaskStatus status, Instant createdAt, Instant completedAt, long version) {
        this.id = id;
        this.roomId = roomId;
        this.reservationId = reservationId;
        this.assignedHousekeeperId = assignedHousekeeperId;
        this.status = status;
        this.createdAt = createdAt;
        this.completedAt = completedAt;
        this.version = version;
    }

    public static CleaningTask create(UUID id, UUID roomId, UUID reservationId, Instant createdAt) {
        return new CleaningTask(id, roomId, reservationId, null, CleaningTaskStatus.PENDING, createdAt, null, 0L);
    }

    public void transitionTo(CleaningTaskStatus target) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void assignTo(UUID housekeeperId) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public void claimAndStart(UUID housekeeperId) {
        throw new UnsupportedOperationException("Phase P4");
    }

    public UUID getId() { return id; }
    public UUID getRoomId() { return roomId; }
    public UUID getReservationId() { return reservationId; }
    public UUID getAssignedHousekeeperId() { return assignedHousekeeperId; }
    public CleaningTaskStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getCompletedAt() { return completedAt; }
    public long getVersion() { return version; }
}
