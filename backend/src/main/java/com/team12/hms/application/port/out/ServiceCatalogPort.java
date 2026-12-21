package com.team12.hms.application.port.out;

import com.hms.domain.model.ServiceCatalogItem;

import java.util.List;
import java.util.Optional;

public interface ServiceCatalogPort {
    List<ServiceCatalogItem> findAllOrdered();
    Optional<ServiceCatalogItem> findByCode(String code);
    Optional<ServiceCatalogItem> findByCodeForUpdate(String code);
    boolean existsByCodeIgnoreCase(String code);
    ServiceCatalogItem create(ServiceCatalogItem item);
    ServiceCatalogItem update(ServiceCatalogItem item);
}
