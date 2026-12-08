package com.hms.domain.port;

import com.hms.domain.model.Room;

import java.util.Optional;
import java.util.UUID;

/**
 * Port lưu trữ phòng khách sạn (Hình 2b, BR-61, OPEN-33).
 */
public interface RoomRepository {
    Optional<Room> findById(UUID id);

    /**
     * Đếm nguồn cung khả dụng của một loại phòng.
     * Hợp đồng (BR-61, OPEN-33): chỉ đếm các phòng thuộc {@code roomTypeId}, chưa xóa mềm ({@code !isDeleted()}),
     * và không ở trạng thái {@code OUT_OF_SERVICE}.
     */
    int countActiveSupplyByType(UUID roomTypeId);

    Room saveWithVersion(Room room);
}
