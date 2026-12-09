package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RoomRepository extends JpaRepository<RoomEntity, UUID> {
    /** BR-100: số phòng duy nhất không phân biệt hoa thường trong các phòng chưa xóa (ux_room_number_ci). */
    Optional<RoomEntity> findByRoomNumberIgnoreCaseAndDeletedFalse(String roomNumber);
    List<RoomEntity> findByDeletedFalse();
    long countByStatusAndDeletedFalse(String status);
    long countByRoomType_RoomTypeIdAndDeletedFalseAndStatusNot(UUID roomTypeId, String status);
}
