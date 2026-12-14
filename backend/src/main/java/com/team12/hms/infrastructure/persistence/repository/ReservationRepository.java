package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface ReservationRepository extends JpaRepository<ReservationEntity, UUID> {
    List<ReservationEntity> findByCheckInDate(LocalDate date);
    List<ReservationEntity> findByCheckOutDate(LocalDate date);
    long countByStatus(String status);

    @Query("SELECT COUNT(r) FROM ReservationEntity r WHERE r.roomType.roomTypeId = :roomTypeId"
            + " AND r.status IN ('CONFIRMED', 'CHECKED_IN')"
            + " AND r.checkInDate < :checkOut AND r.checkOutDate > :checkIn")
    long countOverlappingReservations(@Param("roomTypeId") UUID roomTypeId,
                                      @Param("checkIn") LocalDate checkIn,
                                      @Param("checkOut") LocalDate checkOut);

    List<ReservationEntity> findByRoomType_RoomTypeIdAndStatusIn(UUID roomTypeId, List<String> statuses);
    boolean existsByRoomType_RoomTypeId(UUID roomTypeId);
    boolean existsByAssignedRoom_RoomIdAndStatusIn(UUID roomId, List<String> statuses);
    /** BR-91, BR-92: khóa bi quan đơn đặt phòng. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ReservationEntity r WHERE r.reservationId = :id")
    java.util.Optional<ReservationEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * BR-61, BR-63: đơn đang chiếm phòng (CONFIRMED / CHECKED_IN) của một loại phòng có ngày thuê
     * nằm trong cửa sổ [fromDate, toDate]. Việc giao khoảng giờ chính xác do adapter lọc tiếp.
     */
    @Query("SELECT r FROM ReservationEntity r WHERE r.roomType.roomTypeId = :roomTypeId"
            + " AND r.status IN ('CONFIRMED', 'CHECKED_IN')"
            + " AND r.checkInDate <= :toDate AND r.checkOutDate >= :fromDate")
    List<ReservationEntity> findActiveByRoomTypeAndDateWindow(@Param("roomTypeId") UUID roomTypeId,
                                                              @Param("fromDate") LocalDate fromDate,
                                                              @Param("toDate") LocalDate toDate);
}
