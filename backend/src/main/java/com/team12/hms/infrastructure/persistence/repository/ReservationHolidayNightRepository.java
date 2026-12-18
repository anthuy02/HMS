package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.ReservationHolidayNightEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.team12.hms.infrastructure.persistence.entity.ReservationHolidayNightId;

@Repository
public interface ReservationHolidayNightRepository extends JpaRepository<ReservationHolidayNightEntity, ReservationHolidayNightId> {
    java.util.List<ReservationHolidayNightEntity> findByReservationId(java.util.UUID reservationId);
}
