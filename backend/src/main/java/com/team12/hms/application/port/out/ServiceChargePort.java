package com.team12.hms.application.port.out;

import com.hms.domain.model.ServiceCatalogItem;
import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.port.ServiceChargeRepository;

import java.util.Optional;

public interface ServiceChargePort extends ServiceChargeRepository {
    Optional<ServiceCatalogItem> findCatalogItem(String code);
    void save(ServiceChargeLine line);
}
