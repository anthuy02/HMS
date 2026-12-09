package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** SRS 4.3 Table 13 – bảng {@code cleaning_tasks} (BR-111 đến BR-114). */
@Entity
@Table(name = "cleaning_tasks")
public class CleaningTaskEntity {

    @Id
    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private RoomEntity room;

    /** BR-111: UNIQUE, một lần check-out sinh đúng một nhiệm vụ. */
    @Column(name = "reservation_id", nullable = false)
    private UUID reservationId;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "assigned_housekeeper_id")
    private UserEntity assignedHousekeeper;

    /** PENDING, IN_PROGRESS, DONE, CANCELLED (ck_task_status, BR-112). */
    @Column(name = "status", nullable = false, length = 20)
    private String status = "PENDING";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    /** BR-114: hai người nhận cùng nhiệm vụ, chỉ một người thắng. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @PrePersist
    void prePersist() {
        if (taskId == null) taskId = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
    }

    public CleaningTaskEntity() {}

    public UUID getTaskId() { return taskId; }
    public void setTaskId(UUID taskId) { this.taskId = taskId; }
    public RoomEntity getRoom() { return room; }
    public void setRoom(RoomEntity room) { this.room = room; }
    public UUID getReservationId() { return reservationId; }
    public void setReservationId(UUID reservationId) { this.reservationId = reservationId; }
    public UserEntity getAssignedHousekeeper() { return assignedHousekeeper; }
    public void setAssignedHousekeeper(UserEntity assignedHousekeeper) { this.assignedHousekeeper = assignedHousekeeper; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public Long getVersion() { return version; }
}
