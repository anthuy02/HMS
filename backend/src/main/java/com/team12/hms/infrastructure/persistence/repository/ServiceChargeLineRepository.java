package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.ServiceChargeLineEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ServiceChargeLineRepository extends JpaRepository<ServiceChargeLineEntity, UUID> {
    List<ServiceChargeLineEntity> findByReservationId(UUID reservationId);
}
