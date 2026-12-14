package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface RoomTypeRepository extends JpaRepository<RoomTypeEntity, UUID> {

<<<<<<< HEAD
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select rt from RoomTypeEntity rt where rt.roomTypeId = :id")
    Optional<RoomTypeEntity> lockById(@Param("id") UUID id);

    @Query("select rt from RoomTypeEntity rt where lower(trim(rt.roomTypeName)) = lower(trim(:name))")
    Optional<RoomTypeEntity> findByTrimmedNameIgnoreCase(@Param("name") String name);
=======
    /** BR-92, BR-91: khóa bi quan theo loại phòng ({@code SELECT ... FOR UPDATE}) trước khi kiểm tồn. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM RoomTypeEntity t WHERE t.roomTypeId = :id")
    Optional<RoomTypeEntity> findByIdForUpdate(@Param("id") UUID id);
>>>>>>> 58e4312 (feat(f03): create reservation with availability check and deposit (BE-05))
}
