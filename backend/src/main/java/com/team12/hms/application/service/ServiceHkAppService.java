package com.team12.hms.application.service;

import com.team12.hms.application.port.in.ServiceHkUseCase;
import com.team12.hms.application.port.out.CleaningTaskPort;
import com.team12.hms.application.port.out.RoomPort;
import com.team12.hms.domain.auth.Role;
import com.team12.hms.domain.auth.User;
import com.team12.hms.domain.common.ClockProvider;
import com.team12.hms.domain.common.DomainExceptions.IllegalStateTransitionException;
import com.team12.hms.domain.housekeeping.CleaningTask;
import com.team12.hms.domain.room.Room;
import com.team12.hms.domain.room.RoomStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class ServiceHkAppService implements ServiceHkUseCase {

    private final CleaningTaskPort cleaningTaskPort;
    private final RoomPort roomPort;
    private final ClockProvider clockProvider;

    public ServiceHkAppService(CleaningTaskPort cleaningTaskPort,
                               RoomPort roomPort,
                               ClockProvider clockProvider) {
        this.cleaningTaskPort = cleaningTaskPort;
        this.roomPort = roomPort;
        this.clockProvider = clockProvider;
    }

    @Override
    public List<CleaningTask> getTasks(User actor) {
        List<CleaningTask> tasks = cleaningTaskPort.findAll();
        if (actor.getRole() != Role.HOUSEKEEPER) return tasks;
        return tasks.stream()
                .filter(task -> actor.getId().equals(task.getHousekeeperId())
                        || ("PENDING".equals(task.getStatus()) && task.getHousekeeperId() == null))
                .toList();
    }

    @Override
    @Transactional
    public CleaningTask updateTaskStatus(UUID taskId, String newStatus, User actor) {
        if (actor.getRole() != Role.HOUSEKEEPER) {
            throw new AccessDeniedException("Chỉ nhân viên buồng phòng mới được cập nhật nhiệm vụ.");
        }
        CleaningTask task = cleaningTaskPort.findById(taskId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy nhiệm vụ dọn phòng."));
        UUID assignee = task.getHousekeeperId();
        if (assignee != null && !assignee.equals(actor.getId())) {
            throw new IllegalStateTransitionException("Nhiệm vụ đã được giao cho nhân viên khác.");
        }

        String currentStatus = task.getStatus();

        // BR-112: PENDING -> IN_PROGRESS -> DONE
        if ("IN_PROGRESS".equalsIgnoreCase(newStatus)) {
            if (!"PENDING".equalsIgnoreCase(currentStatus)) {
                throw new IllegalStateTransitionException("[BR-112] Chỉ chuyển sang IN_PROGRESS từ PENDING.");
            }
            task.setHousekeeperId(actor.getId());
            task.setHousekeeperName(actor.getDisplayName());
            task.setStatus("IN_PROGRESS");
        } else if ("DONE".equalsIgnoreCase(newStatus)) {
            if (!"IN_PROGRESS".equalsIgnoreCase(currentStatus) || !Objects.equals(assignee, actor.getId())) {
                throw new IllegalStateTransitionException("[BR-112] Chỉ nhân viên đang dọn mới được hoàn thành nhiệm vụ.");
            }
            Room room = roomPort.findRoomById(task.getRoomId())
                    .filter(candidate -> candidate.getStatus() == RoomStatus.CLEANING)
                    .orElseThrow(() -> new IllegalStateTransitionException("Phòng không còn ở trạng thái chờ dọn."));
            task.setStatus("DONE");
            task.setCompletedAt(clockProvider.now());
            room.returnToAvailable();
            roomPort.saveRoom(room);
        } else {
            throw new IllegalArgumentException("Chỉ hỗ trợ bắt đầu hoặc hoàn tất dọn phòng.");
        }

        return cleaningTaskPort.save(task);
    }
}
