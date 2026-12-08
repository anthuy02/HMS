package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ForbiddenException;
import com.hms.domain.exception.IllegalStateTransitionException;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Nhiệm vụ dọn phòng (BR-112, BR-113).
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

    public static CleaningTask reconstitute(
        UUID id,
        UUID roomId,
        UUID reservationId,
        UUID assignedHousekeeperId,
        CleaningTaskStatus status,
        Instant createdAt,
        Instant completedAt,
        long version
    ) {
        // TODO(OPEN-43): kiểm bất biến ck_task_completed_at và ck_task_assignee khi dựng lại từ CSDL
        if (status == CleaningTaskStatus.DONE && completedAt == null) {
            throw new IllegalArgumentException("Nhiệm vụ DONE bắt buộc có thời điểm hoàn tất");
        }
        if (status != CleaningTaskStatus.DONE && completedAt != null) {
            throw new IllegalArgumentException("Chỉ nhiệm vụ DONE mới được có thời điểm hoàn tất");
        }
        if ((status == CleaningTaskStatus.IN_PROGRESS || status == CleaningTaskStatus.DONE) && assignedHousekeeperId == null) {
            throw new IllegalArgumentException("Nhiệm vụ IN_PROGRESS hoặc DONE bắt buộc có nhân viên được giao");
        }
        return new CleaningTask(id, roomId, reservationId, assignedHousekeeperId, status, createdAt, completedAt, version);
    }

    /**
     * Chuyển trạng thái nhiệm vụ dọn phòng theo vòng đời BR-112.
     * Lưu ý (BR-112, BR-65): Khi nhiệm vụ chuyển sang DONE, việc chuyển phòng
     * từ CLEANING sang AVAILABLE trong cùng giao dịch thuộc trách nhiệm tầng
     * Application Service (Phase P7 - CleaningTaskService).
     */
    // TODO(OPEN-43): transitionTo là private để mọi chuyển trạng thái nghiệp vụ đi qua claimAndStart, complete, cancel
    private void transitionTo(CleaningTaskStatus target) {
        if (this.status == CleaningTaskStatus.PENDING) {
            if (target == CleaningTaskStatus.IN_PROGRESS) {
                // BR-112: PENDING -> IN_PROGRESS
                this.status = CleaningTaskStatus.IN_PROGRESS;
                return;
            } else if (target == CleaningTaskStatus.CANCELLED) {
                // BR-112, BR-69: PENDING -> CANCELLED (khi phòng sang OUT_OF_SERVICE)
                this.status = CleaningTaskStatus.CANCELLED;
                return;
            }
        } else if (this.status == CleaningTaskStatus.IN_PROGRESS) {
            if (target == CleaningTaskStatus.DONE) {
                // BR-112: IN_PROGRESS -> DONE
                this.status = CleaningTaskStatus.DONE;
                return;
            } else if (target == CleaningTaskStatus.CANCELLED) {
                // BR-112, BR-69: IN_PROGRESS -> CANCELLED (khi phòng sang OUT_OF_SERVICE)
                this.status = CleaningTaskStatus.CANCELLED;
                return;
            }
        }
        // BR-112: DONE và CANCELLED là trạng thái cuối; không nhảy bước, không lùi
        throw new IllegalStateTransitionException(
            "Không thể chuyển trạng thái nhiệm vụ dọn phòng từ " + this.status + " sang " + target
        );
    }

    @Requirement({"BR-113"})
    public void assignTo(UUID housekeeperId) {
        Objects.requireNonNull(housekeeperId, "Mã nhân viên dọn phòng không được null");
        if (this.status != CleaningTaskStatus.PENDING && this.status != CleaningTaskStatus.IN_PROGRESS) {
            throw new IllegalStateTransitionException("Chỉ được giao nhiệm vụ khi đang PENDING hoặc IN_PROGRESS");
        }
        this.assignedHousekeeperId = housekeeperId;
    }

    @Requirement({"BR-112", "BR-113"})
    public void claimAndStart(UUID housekeeperId) {
        Objects.requireNonNull(housekeeperId, "Mã nhân viên dọn phòng không được null");
        ensureOperableBy(housekeeperId);
        transitionTo(CleaningTaskStatus.IN_PROGRESS);
        this.assignedHousekeeperId = housekeeperId;
    }

    /**
     * Nhân viên dọn phòng được giao hoàn tất nhiệm vụ (IN_PROGRESS -> DONE).
     * Lưu ý (BR-112, BR-65): Việc chuyển phòng từ CLEANING sang AVAILABLE trong cùng
     * giao dịch là trách nhiệm của tầng Application Service (Phase P7 - CleaningTaskService).
     */
    @Requirement({"BR-112", "BR-113"})
    public void complete(UUID housekeeperId, Instant completedAt) {
        // TODO(OPEN-43): complete nhận completedAt để bảo đảm bất biến ck_task_completed_at
        Objects.requireNonNull(housekeeperId, "Mã nhân viên dọn phòng không được null");
        Objects.requireNonNull(completedAt, "Thời điểm hoàn tất không được null");
        ensureOperableBy(housekeeperId);
        transitionTo(CleaningTaskStatus.DONE);
        this.completedAt = completedAt;
    }

    /**
     * Hủy nhiệm vụ dọn phòng khi phòng chuyển sang OUT_OF_SERVICE (BR-69, BR-112).
     */
    @Requirement({"BR-112"})
    public void cancel() {
        transitionTo(CleaningTaskStatus.CANCELLED);
    }

    private void ensureOperableBy(UUID housekeeperId) {
        // BR-113: Nơi duy nhất kiểm tra quyền thao tác nhiệm vụ của người được giao (403)
        if (this.assignedHousekeeperId != null && !this.assignedHousekeeperId.equals(housekeeperId)) {
            throw new ForbiddenException("Không thể thao tác nhiệm vụ dọn phòng đã giao cho nhân viên khác");
        }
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
