package com.team12.hms.application.service;

import com.team12.hms.application.port.out.CleaningTaskPort;
import com.team12.hms.application.port.out.RoomPort;
import com.team12.hms.application.port.out.UserPort;
import com.team12.hms.domain.auth.Role;
import com.team12.hms.domain.auth.User;
import com.team12.hms.domain.common.DomainExceptions.IllegalStateTransitionException;
import com.team12.hms.domain.housekeeping.CleaningTask;
import com.team12.hms.domain.room.Room;
import com.team12.hms.domain.room.RoomStatus;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServiceHkAppServiceTest {
    private final Instant now = Instant.parse("2026-12-09T07:15:00Z");
    private final CleaningTaskPort taskPort = mock(CleaningTaskPort.class);
    private final RoomPort roomPort = mock(RoomPort.class);
    private final UserPort userPort = mock(UserPort.class);
    private final ServiceHkAppService service = new ServiceHkAppService(taskPort, roomPort, userPort, () -> now);
    private final User housekeeper = new User(UUID.randomUUID(), "hk1", null, "Housekeeper 1", Role.HOUSEKEEPER);
    private final User colleague = new User(UUID.randomUUID(), "hk2", null, "Housekeeper 2", Role.HOUSEKEEPER);
    private final User manager = new User(UUID.randomUUID(), "manager", null, "Manager", Role.MANAGER);

    @Test
    void startingTaskUsesProfileNameOrFallsBackToUsername() {
        assertStartedTaskName(housekeeper, "Housekeeper 1");
        assertStartedTaskName(new User(UUID.randomUUID(), "hk_no_name", null, null, Role.HOUSEKEEPER), "hk_no_name");
    }

    private void assertStartedTaskName(User actor, String expectedName) {
        CleaningTask pending = task("PENDING", null);
        when(taskPort.findById(pending.getId())).thenReturn(Optional.of(pending));
        when(taskPort.save(pending)).thenReturn(pending);
        assertEquals(expectedName, service.updateTaskStatus(pending.getId(), "IN_PROGRESS", actor).getHousekeeperName());
    }

    @Test
    void housekeeperCanOnlySeeOwnWorkAndUnassignedPendingTasks() {
        CleaningTask mine = task("IN_PROGRESS", housekeeper.getId());
        CleaningTask unassigned = task("PENDING", null);
        CleaningTask other = task("PENDING", colleague.getId());
        when(taskPort.findAll()).thenReturn(List.of(mine, unassigned, other));

        assertEquals(List.of(mine, unassigned), service.getTasks(housekeeper));
        assertEquals(List.of(mine, unassigned, other), service.getTasks(manager));
    }

    @Test
    void claimingAssignsAuthenticatedHousekeeperAndOnlyTheyCanComplete() {
        CleaningTask pending = task("PENDING", null);
        Room room = new Room(pending.getRoomId(), "202", 2, UUID.randomUUID());
        room.setStatus(RoomStatus.CLEANING);
        when(taskPort.findById(pending.getId())).thenReturn(Optional.of(pending));
        when(taskPort.save(pending)).thenReturn(pending);
        when(roomPort.findRoomById(room.getId())).thenReturn(Optional.of(room));

        assertThrows(AccessDeniedException.class,
                () -> service.updateTaskStatus(pending.getId(), "IN_PROGRESS", manager));
        assertThrows(IllegalStateTransitionException.class,
                () -> service.updateTaskStatus(pending.getId(), "DONE", housekeeper));
        assertEquals("IN_PROGRESS", service.updateTaskStatus(pending.getId(), "IN_PROGRESS", housekeeper).getStatus());
        assertEquals(housekeeper.getId(), pending.getHousekeeperId());
        assertThrows(AccessDeniedException.class,
                () -> service.updateTaskStatus(pending.getId(), "DONE", colleague));
        assertEquals(RoomStatus.CLEANING, room.getStatus());
        assertEquals("DONE", service.updateTaskStatus(pending.getId(), "DONE", housekeeper).getStatus());
        assertEquals(now, pending.getCompletedAt());
        assertEquals(RoomStatus.AVAILABLE, room.getStatus());
        verify(roomPort).saveRoom(room);
    }

    private static CleaningTask task(String status, UUID assignee) {
        CleaningTask task = new CleaningTask();
        task.setId(UUID.randomUUID());
        task.setRoomId(UUID.randomUUID());
        task.setStatus(status);
        task.setHousekeeperId(assignee);
        return task;
    }
}
