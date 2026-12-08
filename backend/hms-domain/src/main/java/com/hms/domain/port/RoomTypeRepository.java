package com.hms.domain.port;

import com.hms.domain.model.RoomType;

import java.util.Optional;
import java.util.UUID;

/**
 * Port lưu trữ loại phòng và khóa bi quan theo loại phòng (Hình 2b, BR-25, BR-61, BR-92).
 */
public interface RoomTypeRepository {
    Optional<RoomType> findById(UUID id);

    /**
     * Tải loại phòng kèm khóa bi quan (SELECT FOR UPDATE ở Bước 6; mô phỏng ở P7).
     */
    Optional<RoomType> findByIdForUpdate(UUID id);
}
