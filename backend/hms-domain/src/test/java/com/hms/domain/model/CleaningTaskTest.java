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
import static org.junit.jupiter.api.Assertions.assertThrows;

class CleaningTaskTest {

    private static final Instant CREATED_AT =
        ZonedDateTime.of(2026, 10, 15, 12, 0, 0, 0, BusinessZone.ZONE).toInstant();

    private static CleaningTask taskInStatus(CleaningTaskStatus status) {
        CleaningTask task = CleaningTask.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CREATED_AT);
        if (status == CleaningTaskStatus.IN_PROGRESS) {
            task.transitionTo(CleaningTaskStatus.IN_PROGRESS);
        } else if (status == CleaningTaskStatus.DONE) {
            task.transitionTo(CleaningTaskStatus.IN_PROGRESS);
            task.transitionTo(CleaningTaskStatus.DONE);
        } else if (status == CleaningTaskStatus.CANCELLED) {
            task.transitionTo(CleaningTaskStatus.CANCELLED);
        }
        return task;
    }

    @Test
    @DisplayName("BR-112: Đủ 16 ô ma trận vòng đời CleaningTask (4 ô hợp lệ, 12 ô bất hợp lệ)")
    void transitionTo_all16Cells() {
        // 4 ô hợp lệ
        CleaningTask t1 = taskInStatus(CleaningTaskStatus.PENDING);
        t1.transitionTo(CleaningTaskStatus.IN_PROGRESS);
        assertEquals(CleaningTaskStatus.IN_PROGRESS, t1.getStatus());

        CleaningTask t2 = taskInStatus(CleaningTaskStatus.PENDING);
        t2.transitionTo(CleaningTaskStatus.CANCELLED);
        assertEquals(CleaningTaskStatus.CANCELLED, t2.getStatus());

        CleaningTask t3 = taskInStatus(CleaningTaskStatus.IN_PROGRESS);
        t3.transitionTo(CleaningTaskStatus.DONE);
        assertEquals(CleaningTaskStatus.DONE, t3.getStatus());

        CleaningTask t4 = taskInStatus(CleaningTaskStatus.IN_PROGRESS);
        t4.transitionTo(CleaningTaskStatus.CANCELLED);
        assertEquals(CleaningTaskStatus.CANCELLED, t4.getStatus());

        // 12 ô bất hợp lệ
        CleaningTaskStatus[][] invalidPairs = {
            {CleaningTaskStatus.PENDING, CleaningTaskStatus.PENDING},
            {CleaningTaskStatus.PENDING, CleaningTaskStatus.DONE},
            {CleaningTaskStatus.IN_PROGRESS, CleaningTaskStatus.PENDING},
            {CleaningTaskStatus.IN_PROGRESS, CleaningTaskStatus.IN_PROGRESS},
            {CleaningTaskStatus.DONE, CleaningTaskStatus.PENDING},
            {CleaningTaskStatus.DONE, CleaningTaskStatus.IN_PROGRESS},
            {CleaningTaskStatus.DONE, CleaningTaskStatus.DONE},
            {CleaningTaskStatus.DONE, CleaningTaskStatus.CANCELLED},
            {CleaningTaskStatus.CANCELLED, CleaningTaskStatus.PENDING},
            {CleaningTaskStatus.CANCELLED, CleaningTaskStatus.IN_PROGRESS},
            {CleaningTaskStatus.CANCELLED, CleaningTaskStatus.DONE},
            {CleaningTaskStatus.CANCELLED, CleaningTaskStatus.CANCELLED}
        };

        for (CleaningTaskStatus[] pair : invalidPairs) {
            CleaningTask task = taskInStatus(pair[0]);
            IllegalStateTransitionException ex = assertThrows(IllegalStateTransitionException.class,
                () -> task.transitionTo(pair[1]),
                () -> "Expected failure for " + pair[0] + " -> " + pair[1]);
            assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, ex.getErrorCode());
            assertEquals(pair[0], task.getStatus());
        }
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
        task.transitionTo(CleaningTaskStatus.IN_PROGRESS);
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
    @DisplayName("BR-112, BR-113 (P4-P02): complete bởi người khác (403), đúng người (DONE), từ PENDING (409), và lần 2 (409)")
    void complete_boundaries() {
        UUID hk1 = UUID.randomUUID();
        UUID hk2 = UUID.randomUUID();

        // Nhiệm vụ PENDING của hk1, gọi complete(hk1) -> không nhảy bước PENDING -> DONE (409)
        CleaningTask pendingTask = taskInStatus(CleaningTaskStatus.PENDING);
        pendingTask.assignTo(hk1);
        IllegalStateTransitionException exJump = assertThrows(IllegalStateTransitionException.class,
            () -> pendingTask.complete(hk1));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exJump.getErrorCode());
        assertEquals(CleaningTaskStatus.PENDING, pendingTask.getStatus());

        // Bắt đầu bằng claimAndStart(hk1) -> IN_PROGRESS
        pendingTask.claimAndStart(hk1);
        assertEquals(CleaningTaskStatus.IN_PROGRESS, pendingTask.getStatus());

        // Nhiệm vụ IN_PROGRESS của hk1, gọi complete(hk2) -> ForbiddenException (403), vẫn IN_PROGRESS
        ForbiddenException exOther = assertThrows(ForbiddenException.class, () -> pendingTask.complete(hk2));
        assertEquals(ErrorCode.FORBIDDEN_ACTION, exOther.getErrorCode());
        assertEquals(CleaningTaskStatus.IN_PROGRESS, pendingTask.getStatus());

        // Nhiệm vụ IN_PROGRESS của hk1, gọi complete(hk1) -> DONE
        pendingTask.complete(hk1);
        assertEquals(CleaningTaskStatus.DONE, pendingTask.getStatus());

        // Nhiệm vụ DONE của hk1, gọi complete(hk1) lần 2 -> IllegalStateTransitionException (409)
        IllegalStateTransitionException exTwice = assertThrows(IllegalStateTransitionException.class,
            () -> pendingTask.complete(hk1));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exTwice.getErrorCode());
    }
}
