package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.SystemConfigEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

@Repository
public interface SystemConfigRepository extends JpaRepository<SystemConfigEntity, Short> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SystemConfigEntity s WHERE s.id = :id")
    Optional<SystemConfigEntity> findByIdForUpdate(@Param("id") Short id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE SystemConfigEntity s SET s.depositRatePercent = :deposit, s.serviceFeeRatePercent = :serviceFee, s.vatRatePercent = :vat, s.updatedAt = :updatedAt WHERE s.id = :id")
    int updateSingleton(@Param("id") Short id,
                        @Param("deposit") BigDecimal deposit,
                        @Param("serviceFee") BigDecimal serviceFee,
                        @Param("vat") BigDecimal vat,
                        @Param("updatedAt") Instant updatedAt);
}
