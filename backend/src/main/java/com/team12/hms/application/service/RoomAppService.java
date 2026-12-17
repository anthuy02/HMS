package com.team12.hms.application.service;

import com.hms.domain.common.Money;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ForbiddenException;
import com.hms.domain.exception.IllegalStateTransitionException;
import com.hms.domain.exception.RoomNotAvailableException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.CleaningTask;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.model.RoomType;
import com.hms.domain.service.RoomAvailabilityChecker;
import com.team12.hms.application.port.in.RoomUseCase;
import com.team12.hms.application.port.out.RoomManagementPort;
import com.team12.hms.application.port.out.RoomManagementPort.ActiveReservationDemand;
import com.team12.hms.domain.auth.Role;
import com.team12.hms.domain.common.ClockProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class RoomAppService implements RoomUseCase {

    private static final int ROOM_TYPE_NAME_MAX_LENGTH = 50;
    private static final BigDecimal MAX_INT = BigDecimal.valueOf(Integer.MAX_VALUE);
    private static final BigDecimal MIN_INT = BigDecimal.valueOf(Integer.MIN_VALUE);

    private final RoomManagementPort roomPort;
    private final ClockProvider clockProvider;
    private final RoomAvailabilityChecker availabilityChecker = new RoomAvailabilityChecker();

    public RoomAppService(RoomManagementPort roomPort, ClockProvider clockProvider) {
        this.roomPort = roomPort;
        this.clockProvider = clockProvider;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Room> getAllRooms() {
        return roomPort.findAllActiveRooms();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RoomType> getAllRoomTypes() {
        return roomPort.findAllRoomTypes();
    }

    @Override
    @Transactional
    public Room createRoom(String roomNumber, UUID roomTypeId, boolean statusProvided) {
        if (statusProvided) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Không được truyền trường status khi tạo phòng.");
        }
        if (roomTypeId == null) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Loại phòng không được để trống.");
        }
        Room candidate = Room.create(UUID.randomUUID(), roomNumber, roomTypeId);

        roomPort.lockRoomTypeById(roomTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));

        if (roomPort.findActiveRoomByNumberIgnoreCase(candidate.getRoomNumber()).isPresent()) {
            throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Số phòng đã tồn tại.");
        }
        return roomPort.saveRoom(candidate);
    }

    @Override
    @Transactional
    public Room updateRoom(UUID roomId, String roomNumber, UUID roomTypeId, boolean statusProvided) {
        if (statusProvided) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Không được truyền trường status khi cập nhật phòng.");
        }
        if (roomTypeId == null) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Loại phòng không được để trống.");
        }
        String validatedNumber = Room.create(roomId, roomNumber, roomTypeId).getRoomNumber();

        UUID currentTypeId = roomPort.findActiveRoomTypeIdByRoomId(roomId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng."));

        boolean changingType = !currentTypeId.equals(roomTypeId);
        if (changingType) {
            lockRoomTypesInOrder(currentTypeId, roomTypeId);
        } else {
            roomPort.lockRoomTypeById(currentTypeId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));
        }

        Room existing = loadAndVerifyActiveRoom(roomId, currentTypeId);

        roomPort.findActiveRoomByNumberIgnoreCase(validatedNumber)
                .filter(other -> !other.getId().equals(roomId))
                .ifPresent(other -> {
                    throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Số phòng đã tồn tại.");
                });

        if (changingType) {
            if (existing.getStatus() != RoomStatus.AVAILABLE) {
                throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                        "Chỉ được đổi loại khi phòng đang ở trạng thái AVAILABLE.");
            }
            if (roomPort.existsActiveReservationByAssignedRoomId(roomId)) {
                throw new ConflictException(ErrorCode.ACTIVE_RESERVATIONS_EXIST,
                        "Không thể đổi loại phòng đang được gán cho đơn đặt phòng hiệu lực.");
            }
            ensureCanReduceSupply(currentTypeId);
        }

        Room updated = Room.reconstitute(
                existing.getId(),
                validatedNumber,
                roomTypeId,
                existing.getStatus(),
                existing.getMaintenanceReason(),
                existing.isEverUsed(),
                existing.isDeleted(),
                existing.getVersion()
        );
        return roomPort.saveRoom(updated);
    }

    @Override
    @Transactional
    public void deleteRoom(UUID roomId) {
        UUID roomTypeId = roomPort.findActiveRoomTypeIdByRoomId(roomId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng."));

        roomPort.lockRoomTypeById(roomTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));

        Room existing = loadAndVerifyActiveRoom(roomId, roomTypeId);

        if (existing.getStatus() != RoomStatus.AVAILABLE) {
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                    "Chỉ được xóa phòng đang ở trạng thái AVAILABLE.");
        }
        if (roomPort.existsActiveReservationByAssignedRoomId(roomId)) {
            throw new ConflictException(ErrorCode.ACTIVE_RESERVATIONS_EXIST,
                    "Không thể xóa phòng đang được gán cho đơn đặt phòng hiệu lực.");
        }
        if (existing.isEverUsed()) {
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                    "Phòng đã từng gắn với đơn đặt phòng nên không thể xóa.");
        }
        ensureCanReduceSupply(roomTypeId);

        Room softDeleted = Room.reconstitute(
                existing.getId(),
                existing.getRoomNumber(),
                existing.getRoomTypeId(),
                existing.getStatus(),
                existing.getMaintenanceReason(),
                existing.isEverUsed(),
                true,
                existing.getVersion()
        );
        roomPort.saveRoom(softDeleted);
    }

    @Override
    @Transactional
    public Room markOutOfService(UUID roomId, String reason) {
        UUID roomTypeId = roomPort.findActiveRoomTypeIdByRoomId(roomId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng."));

        roomPort.lockRoomTypeById(roomTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));

        Room room = loadAndVerifyActiveRoom(roomId, roomTypeId);
        RoomStatus previousStatus = room.getStatus();

        room.transitionTo(RoomStatus.OUT_OF_SERVICE, reason);
        ensureCanReduceSupply(roomTypeId);

        Room saved = roomPort.saveRoom(room);

        if (previousStatus == RoomStatus.CLEANING) {
            List<CleaningTask> openTasks = roomPort.findOpenCleaningTasksByRoomId(roomId);
            for (CleaningTask task : openTasks) {
                task.cancel();
                roomPort.saveCleaningTask(task);
            }
        }
        return saved;
    }

    @Override
    @Transactional
    public Room returnToService(UUID roomId) {
        UUID roomTypeId = roomPort.findActiveRoomTypeIdByRoomId(roomId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng."));

        roomPort.lockRoomTypeById(roomTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));

        Room room = loadAndVerifyActiveRoom(roomId, roomTypeId);
        if (room.getStatus() != RoomStatus.OUT_OF_SERVICE) {
            throw new IllegalStateTransitionException(
                    "Chỉ phòng đang ở trạng thái OUT_OF_SERVICE mới được đưa trở lại hoạt động.");
        }
        room.transitionTo(RoomStatus.AVAILABLE, null);
        return roomPort.saveRoom(room);
    }

    @Override
    @Transactional
    public RoomType createRoomType(String name, BigDecimal maxCapacity, BigDecimal baseNightlyRate) {
        RoomType candidate = validateAndBuildRoomType(UUID.randomUUID(), name, maxCapacity, baseNightlyRate);

        if (roomPort.findRoomTypeByTrimmedNameIgnoreCase(candidate.getName()).isPresent()) {
            throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Tên loại phòng đã tồn tại.");
        }
        return roomPort.saveRoomType(candidate);
    }

    @Override
    @Transactional
    public RoomType updateRoomType(
            UUID roomTypeId,
            String name,
            BigDecimal maxCapacity,
            BigDecimal baseNightlyRate,
            Role actorRole
    ) {
        RoomType existing = roomPort.lockRoomTypeById(roomTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));

        if (actorRole == Role.ADMIN && baseNightlyRate != null
                && baseNightlyRate.compareTo(existing.getNightlyRate()) != 0) {
            throw new ForbiddenException("Chỉ MANAGER mới được thay đổi đơn giá loại phòng.");
        }

        RoomType updated = validateAndBuildRoomType(roomTypeId, name, maxCapacity, baseNightlyRate);

        roomPort.findRoomTypeByTrimmedNameIgnoreCase(updated.getName())
                .filter(other -> !other.getId().equals(roomTypeId))
                .ifPresent(other -> {
                    throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Tên loại phòng đã tồn tại.");
                });

        if (updated.getMaxCapacity() < existing.getMaxCapacity()) {
            List<ActiveReservationDemand> activeReservations = roomPort.findActiveReservationsByRoomTypeId(roomTypeId);
            for (ActiveReservationDemand res : activeReservations) {
                int countedGuests = res.adultCount() + res.child6To11Count();
                if (countedGuests > updated.getMaxCapacity()) {
                    throw new ConflictException(ErrorCode.ACTIVE_RESERVATIONS_EXIST,
                            "Không thể giảm sức chứa vì còn đơn đặt phòng có số khách vượt sức chứa mới.");
                }
            }
        }

        return roomPort.saveRoomType(updated);
    }

    @Override
    @Transactional
    public void deleteRoomType(UUID roomTypeId) {
        roomPort.lockRoomTypeById(roomTypeId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));

        if (roomPort.countActiveRoomsByTypeId(roomTypeId) > 0) {
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                    "Không thể xóa loại phòng vì vẫn còn phòng thuộc loại này.");
        }
        if (roomPort.existsAnyReservationByRoomTypeId(roomTypeId)) {
            throw new ConflictException(ErrorCode.ACTIVE_RESERVATIONS_EXIST,
                    "Không thể xóa loại phòng vì đã có đơn đặt phòng tham chiếu.");
        }

        roomPort.hardDeleteSoftDeletedRoomsByTypeId(roomTypeId);
        roomPort.deleteRoomTypeById(roomTypeId);
    }

    private void ensureCanReduceSupply(UUID roomTypeId) {
        int activeSupply = Math.toIntExact(roomPort.countActiveSupplyByTypeId(roomTypeId));
        Instant now = clockProvider.now();
        List<ActiveReservationDemand> activeReservations = roomPort.findActiveReservationsByRoomTypeId(roomTypeId);
        List<TimeInterval> futureOccupied = new ArrayList<>();
        for (ActiveReservationDemand res : activeReservations) {
            TimeInterval interval = Reservation.occupancyIntervalOf(
                    res.bookingType(),
                    res.checkInDate(),
                    res.checkOutDate(),
                    res.hourlyStartTime(),
                    res.hourlyDurationHours(),
                    ClockProvider.ZONE_VN
            );
            if (!interval.end().isAfter(now)) {
                continue;
            }
            Instant clippedStart = interval.start().isBefore(now) ? now : interval.start();
            futureOccupied.add(new TimeInterval(clippedStart, interval.end()));
        }
        if (!availabilityChecker.canReduceSupply(activeSupply - 1, futureOccupied)) {
            throw new RoomNotAvailableException(
                    "Không thể giảm nguồn cung loại phòng vì không đủ phòng đáp ứng các đơn đặt hiện có.");
        }
    }

    private void lockRoomTypesInOrder(UUID firstTypeId, UUID secondTypeId) {
        UUID low = firstTypeId.compareTo(secondTypeId) < 0 ? firstTypeId : secondTypeId;
        UUID high = low.equals(firstTypeId) ? secondTypeId : firstTypeId;
        roomPort.lockRoomTypeById(low)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));
        roomPort.lockRoomTypeById(high)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng."));
    }

    private Room loadAndVerifyActiveRoom(UUID roomId, UUID expectedRoomTypeId) {
        Room room = roomPort.findActiveRoomById(roomId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng."));
        if (!room.getRoomTypeId().equals(expectedRoomTypeId)) {
            throw new ConflictException(ErrorCode.CONCURRENT_CONFLICT,
                    "Loại phòng của phòng này vừa bị thay đổi bởi giao dịch khác. Vui lòng thử lại.");
        }
        return room;
    }

    private RoomType validateAndBuildRoomType(UUID id, String name, BigDecimal maxCapacity, BigDecimal baseNightlyRate) {
        if (name == null || name.trim().isEmpty() || name.trim().length() > ROOM_TYPE_NAME_MAX_LENGTH) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA,
                    "Tên loại phòng phải từ 1 đến 50 ký tự sau khi cắt khoảng trắng.");
        }
        if (maxCapacity == null || !Money.isWholeVnd(maxCapacity)
                || maxCapacity.compareTo(MIN_INT) < 0 || maxCapacity.compareTo(MAX_INT) > 0) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA,
                    "Sức chứa tối đa maxCapacity phải là số nguyên từ 1 đến 6 người.");
        }
        if (baseNightlyRate == null) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA,
                    "Giá đêm baseNightlyRate không được để trống.");
        }
        int capacityInt = maxCapacity.intValueExact();
        RoomType created = RoomType.create(id, name, baseNightlyRate, capacityInt);
        return RoomType.create(
                created.getId(),
                created.getName(),
                Money.round(created.getNightlyRate()),
                created.getMaxCapacity()
        );
    }
}
