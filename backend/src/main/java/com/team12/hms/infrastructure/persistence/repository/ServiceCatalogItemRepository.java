package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.ServiceCatalogItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ServiceCatalogItemRepository extends JpaRepository<ServiceCatalogItemEntity, String> {

    List<ServiceCatalogItemEntity> findAllByOrderByCodeAsc();

    boolean existsByCodeIgnoreCase(String code);
}
