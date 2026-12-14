package com.team12.hms.application.port.out;

import com.hms.domain.model.BookingType;
import com.hms.domain.model.CleaningTask;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomType;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cổng lưu trữ chuyên biệt cho luồng quản lý phòng, loại phòng và bảo trì (F02),
 * làm việc trực tiếp với mô hình chuẩn trong {@code com.hms.domain.model}.
 */
public interface RoomManagementPort {

    record ActiveReservationDemand(
            BookingType bookingType,
            LocalDate checkInDate,
            LocalDate checkOutDate,
            LocalTime hourlyStartTime,
            Integer hourlyDurationHours,
            int adultCount,
            int child6To11Count,
            UUID assignedRoomId
    ) {}

    List<Room> findAllActiveRooms();

    Optional<UUID> findActiveRoomTypeIdByRoomId(UUID roomId);

    Optional<Room> findActiveRoomById(UUID roomId);

    Optional<Room> findActiveRoomByNumberIgnoreCase(String roomNumber);

    Room saveRoom(Room room);

    long countActiveRoomsByTypeId(UUID roomTypeId);

    long countActiveSupplyByTypeId(UUID roomTypeId);

    void hardDeleteSoftDeletedRoomsByTypeId(UUID roomTypeId);

    List<RoomType> findAllRoomTypes();

    Optional<RoomType> lockRoomTypeById(UUID roomTypeId);

    Optional<RoomType> findRoomTypeByTrimmedNameIgnoreCase(String name);

    RoomType saveRoomType(RoomType roomType);

    void deleteRoomTypeById(UUID roomTypeId);

    List<ActiveReservationDemand> findActiveReservationsByRoomTypeId(UUID roomTypeId);

    boolean existsAnyReservationByRoomTypeId(UUID roomTypeId);

    boolean existsActiveReservationByAssignedRoomId(UUID roomId);

    List<CleaningTask> findOpenCleaningTasksByRoomId(UUID roomId);

    CleaningTask saveCleaningTask(CleaningTask task);
}
