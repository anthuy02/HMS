package com.hms.domain.model;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ForbiddenException;
import com.hms.domain.exception.IllegalStateTransitionException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CleaningTaskTest {

    private static final Instant CREATED_AT =
        ZonedDateTime.of(2026, 10, 15, 12, 0, 0, 0, BusinessZone.ZONE).toInstant();
    private static final Instant COMPLETED_AT =
        ZonedDateTime.of(2026, 10, 15, 12, 45, 0, 0, BusinessZone.ZONE).toInstant();
    private static final UUID DEFAULT_HK = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static CleaningTask taskInStatus(CleaningTaskStatus status) {
        CleaningTask task = CleaningTask.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CREATED_AT);
        if (status == CleaningTaskStatus.IN_PROGRESS) {
            task.claimAndStart(DEFAULT_HK);
        } else if (status == CleaningTaskStatus.DONE) {
            task.claimAndStart(DEFAULT_HK);
            task.complete(DEFAULT_HK, COMPLETED_AT);
        } else if (status == CleaningTaskStatus.CANCELLED) {
            task.cancel();
        }
        return task;
    }

    @Test
    @DisplayName("BR-112 (OPEN-43): Đủ các chuyển trạng thái hợp lệ và bất hợp lệ qua claimAndStart, complete, cancel")
    void lifecycleTransitions_validAndInvalidThroughBusinessMethods() {
        // 4 ô hợp lệ của BR-112
        CleaningTask t1 = taskInStatus(CleaningTaskStatus.PENDING);
        t1.claimAndStart(DEFAULT_HK);
        assertEquals(CleaningTaskStatus.IN_PROGRESS, t1.getStatus());
        assertEquals(DEFAULT_HK, t1.getAssignedHousekeeperId());
        assertNull(t1.getCompletedAt());

        CleaningTask t2 = taskInStatus(CleaningTaskStatus.PENDING);
        t2.cancel();
        assertEquals(CleaningTaskStatus.CANCELLED, t2.getStatus());
        assertNull(t2.getCompletedAt());

        CleaningTask t3 = taskInStatus(CleaningTaskStatus.IN_PROGRESS);
        t3.complete(DEFAULT_HK, COMPLETED_AT);
        assertEquals(CleaningTaskStatus.DONE, t3.getStatus());
        assertEquals(COMPLETED_AT, t3.getCompletedAt());

        CleaningTask t4 = taskInStatus(CleaningTaskStatus.IN_PROGRESS);
        t4.cancel();
        assertEquals(CleaningTaskStatus.CANCELLED, t4.getStatus());
        assertNull(t4.getCompletedAt());

        // Các ô bất hợp lệ (không nhảy bước, không lùi, DONE và CANCELLED là trạng thái cuối)
        CleaningTask pending = taskInStatus(CleaningTaskStatus.PENDING);
        IllegalStateTransitionException exPendingToDone = assertThrows(IllegalStateTransitionException.class,
            () -> pending.complete(DEFAULT_HK, COMPLETED_AT));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exPendingToDone.getErrorCode());
        assertEquals(CleaningTaskStatus.PENDING, pending.getStatus());
        assertNull(pending.getCompletedAt());

        CleaningTask inProgress = taskInStatus(CleaningTaskStatus.IN_PROGRESS);
        IllegalStateTransitionException exInProgressToInProgress = assertThrows(IllegalStateTransitionException.class,
            () -> inProgress.claimAndStart(DEFAULT_HK));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exInProgressToInProgress.getErrorCode());
        assertEquals(CleaningTaskStatus.IN_PROGRESS, inProgress.getStatus());

        CleaningTask done = taskInStatus(CleaningTaskStatus.DONE);
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, assertThrows(IllegalStateTransitionException.class,
            () -> done.claimAndStart(DEFAULT_HK)).getErrorCode());
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, assertThrows(IllegalStateTransitionException.class,
            () -> done.complete(DEFAULT_HK, COMPLETED_AT.plusSeconds(60))).getErrorCode());
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, assertThrows(IllegalStateTransitionException.class,
            done::cancel).getErrorCode());
        assertEquals(CleaningTaskStatus.DONE, done.getStatus());
        assertEquals(COMPLETED_AT, done.getCompletedAt());

        CleaningTask cancelled = taskInStatus(CleaningTaskStatus.CANCELLED);
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, assertThrows(IllegalStateTransitionException.class,
            () -> cancelled.claimAndStart(DEFAULT_HK)).getErrorCode());
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, assertThrows(IllegalStateTransitionException.class,
            () -> cancelled.complete(DEFAULT_HK, COMPLETED_AT)).getErrorCode());
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, assertThrows(IllegalStateTransitionException.class,
            cancelled::cancel).getErrorCode());
        assertEquals(CleaningTaskStatus.CANCELLED, cancelled.getStatus());
        assertNull(cancelled.getCompletedAt());
    }

    @Test
    @DisplayName("BR-113: assignTo cho phép khi PENDING hoặc IN_PROGRESS; từ chối 409 khi DONE hoặc CANCELLED")
    void assignTo_boundaries() {
        UUID hk1 = UUID.randomUUID();
        UUID hk2 = UUID.randomUUID();

        CleaningTask task = taskInStatus(CleaningTaskStatus.PENDING);
        task.assignTo(hk1);
        assertEquals(hk1, task.getAssignedHousekeeperId());

        // Giao lại khi IN_PROGRESS
        task.claimAndStart(hk1);
        task.assignTo(hk2);
        assertEquals(hk2, task.getAssignedHousekeeperId());

        // DONE và CANCELLED bị từ chối
        CleaningTask doneTask = taskInStatus(CleaningTaskStatus.DONE);
        IllegalStateTransitionException exDone = assertThrows(IllegalStateTransitionException.class,
            () -> doneTask.assignTo(hk1));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exDone.getErrorCode());

        CleaningTask cancelledTask = taskInStatus(CleaningTaskStatus.CANCELLED);
        IllegalStateTransitionException exCancel = assertThrows(IllegalStateTransitionException.class,
            () -> cancelledTask.assignTo(hk1));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exCancel.getErrorCode());
    }

    @Test
    @DisplayName("BR-112, BR-113: claimAndStart cho nhiệm vụ chưa giao, giao chính mình và giao người khác (403)")
    void claimAndStart_boundaries() {
        UUID hk1 = UUID.randomUUID();
        UUID hk2 = UUID.randomUUID();

        // Nhận nhiệm vụ chưa giao
        CleaningTask unassigned = taskInStatus(CleaningTaskStatus.PENDING);
        unassigned.claimAndStart(hk1);
        assertEquals(CleaningTaskStatus.IN_PROGRESS, unassigned.getStatus());
        assertEquals(hk1, unassigned.getAssignedHousekeeperId());

        // Bắt đầu nhiệm vụ đã giao cho chính mình ở PENDING
        CleaningTask selfAssigned = taskInStatus(CleaningTaskStatus.PENDING);
        selfAssigned.assignTo(hk1);
        selfAssigned.claimAndStart(hk1);
        assertEquals(CleaningTaskStatus.IN_PROGRESS, selfAssigned.getStatus());
        assertEquals(hk1, selfAssigned.getAssignedHousekeeperId());

        // Nhận nhiệm vụ đã giao cho người khác -> ForbiddenException 403, giữ nguyên trạng thái & người được giao
        CleaningTask otherAssigned = taskInStatus(CleaningTaskStatus.PENDING);
        otherAssigned.assignTo(hk1);
        ForbiddenException ex = assertThrows(ForbiddenException.class, () -> otherAssigned.claimAndStart(hk2));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, ex.getErrorCode());
        assertEquals(CleaningTaskStatus.PENDING, otherAssigned.getStatus());
        assertEquals(hk1, otherAssigned.getAssignedHousekeeperId());
    }

    @Test
    @DisplayName("BR-112, BR-113 (P4-P02, PR5-V2-02): complete với completedAt, null, sai người (403), từ PENDING (409) và lần 2 (409)")
    void complete_boundaries() {
        UUID hk1 = UUID.randomUUID();
        UUID hk2 = UUID.randomUUID();

        // Nhiệm vụ PENDING của hk1, gọi complete(hk1, COMPLETED_AT) -> không nhảy bước PENDING -> DONE (409), completedAt vẫn null
        CleaningTask pendingTask = taskInStatus(CleaningTaskStatus.PENDING);
        pendingTask.assignTo(hk1);
        IllegalStateTransitionException exJump = assertThrows(IllegalStateTransitionException.class,
            () -> pendingTask.complete(hk1, COMPLETED_AT));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exJump.getErrorCode());
        assertEquals(CleaningTaskStatus.PENDING, pendingTask.getStatus());
        assertNull(pendingTask.getCompletedAt());

        // Bắt đầu bằng claimAndStart(hk1) -> IN_PROGRESS
        pendingTask.claimAndStart(hk1);
        assertEquals(CleaningTaskStatus.IN_PROGRESS, pendingTask.getStatus());

        // complete(hk1, null) -> NullPointerException, trạng thái & completedAt giữ nguyên
        assertThrows(NullPointerException.class, () -> pendingTask.complete(hk1, null));
        assertEquals(CleaningTaskStatus.IN_PROGRESS, pendingTask.getStatus());
        assertNull(pendingTask.getCompletedAt());

        // Nhiệm vụ IN_PROGRESS của hk1, gọi complete(hk2, COMPLETED_AT) -> ForbiddenException (403), vẫn IN_PROGRESS, completedAt vẫn null
        ForbiddenException exOther = assertThrows(ForbiddenException.class, () -> pendingTask.complete(hk2, COMPLETED_AT));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exOther.getErrorCode());
        assertEquals(CleaningTaskStatus.IN_PROGRESS, pendingTask.getStatus());
        assertNull(pendingTask.getCompletedAt());

        // Nhiệm vụ IN_PROGRESS của hk1, gọi complete(hk1, COMPLETED_AT) -> DONE, completedAt đúng giá trị truyền vào
        pendingTask.complete(hk1, COMPLETED_AT);
        assertEquals(CleaningTaskStatus.DONE, pendingTask.getStatus());
        assertEquals(COMPLETED_AT, pendingTask.getCompletedAt());

        // Nhiệm vụ DONE của hk1, gọi complete(hk1, ...) lần 2 -> IllegalStateTransitionException (409), completedAt giữ nguyên
        IllegalStateTransitionException exTwice = assertThrows(IllegalStateTransitionException.class,
            () -> pendingTask.complete(hk1, COMPLETED_AT.plusSeconds(120)));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exTwice.getErrorCode());
        assertEquals(COMPLETED_AT, pendingTask.getCompletedAt());
    }

    @Test
    @DisplayName("BR-112, BR-113 (PR5-V2-02, OPEN-43): reconstitute kiểm bất biến ck_task_completed_at và ck_task_assignee")
    void reconstitute_enforcesDbInvariants() {
        UUID id = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID resId = UUID.randomUUID();
        UUID hk = UUID.randomUUID();

        // 2 tổ hợp hợp lệ của ck_task_completed_at:
        // (1) DONE + completedAt != null + assignee != null
        CleaningTask validDone = CleaningTask.reconstitute(id, roomId, resId, hk, CleaningTaskStatus.DONE, CREATED_AT, COMPLETED_AT, 2L);
        assertEquals(CleaningTaskStatus.DONE, validDone.getStatus());
        assertEquals(COMPLETED_AT, validDone.getCompletedAt());
        assertEquals(hk, validDone.getAssignedHousekeeperId());

        // (2) khác DONE + completedAt == null (PENDING, IN_PROGRESS có assignee, CANCELLED)
        CleaningTask validPending = CleaningTask.reconstitute(id, roomId, resId, null, CleaningTaskStatus.PENDING, CREATED_AT, null, 0L);
        assertEquals(CleaningTaskStatus.PENDING, validPending.getStatus());
        assertNull(validPending.getCompletedAt());

        CleaningTask validInProgress = CleaningTask.reconstitute(id, roomId, resId, hk, CleaningTaskStatus.IN_PROGRESS, CREATED_AT, null, 1L);
        assertEquals(CleaningTaskStatus.IN_PROGRESS, validInProgress.getStatus());
        assertNull(validInProgress.getCompletedAt());

        CleaningTask validCancelled = CleaningTask.reconstitute(id, roomId, resId, null, CleaningTaskStatus.CANCELLED, CREATED_AT, null, 1L);
        assertEquals(CleaningTaskStatus.CANCELLED, validCancelled.getStatus());
        assertNull(validCancelled.getCompletedAt());

        // 2 tổ hợp bị từ chối của ck_task_completed_at:
        // (3) DONE mà completedAt == null -> IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () ->
            CleaningTask.reconstitute(id, roomId, resId, hk, CleaningTaskStatus.DONE, CREATED_AT, null, 2L));

        // (4) khác DONE mà completedAt != null -> IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () ->
            CleaningTask.reconstitute(id, roomId, resId, null, CleaningTaskStatus.PENDING, CREATED_AT, COMPLETED_AT, 0L));
        assertThrows(IllegalArgumentException.class, () ->
            CleaningTask.reconstitute(id, roomId, resId, hk, CleaningTaskStatus.IN_PROGRESS, CREATED_AT, COMPLETED_AT, 1L));
        assertThrows(IllegalArgumentException.class, () ->
            CleaningTask.reconstitute(id, roomId, resId, null, CleaningTaskStatus.CANCELLED, CREATED_AT, COMPLETED_AT, 1L));

        // Vi phạm ck_task_assignee: IN_PROGRESS hoặc DONE không có người được giao -> IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () ->
            CleaningTask.reconstitute(id, roomId, resId, null, CleaningTaskStatus.IN_PROGRESS, CREATED_AT, null, 1L));
        assertThrows(IllegalArgumentException.class, () ->
            CleaningTask.reconstitute(id, roomId, resId, null, CleaningTaskStatus.DONE, CREATED_AT, COMPLETED_AT, 2L));
    }
}
