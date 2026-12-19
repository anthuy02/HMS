package com.team12.hms.infrastructure.persistence.adapter;

import com.hms.domain.model.ChargeLineType;
import com.hms.domain.model.ServiceCatalogItem;
import com.hms.domain.model.ServiceCategory;
import com.hms.domain.model.ServiceChargeLine;
import com.team12.hms.application.port.out.ServiceChargePort;
import com.team12.hms.infrastructure.persistence.entity.ServiceChargeLineEntity;
import com.team12.hms.infrastructure.persistence.repository.ServiceCatalogItemRepository;
import com.team12.hms.infrastructure.persistence.repository.ServiceChargeLineRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public class ServiceChargePersistenceAdapter implements ServiceChargePort {
    private final ServiceCatalogItemRepository catalogRepository;
    private final ServiceChargeLineRepository chargeRepository;

    public ServiceChargePersistenceAdapter(ServiceCatalogItemRepository catalogRepository,
                                            ServiceChargeLineRepository chargeRepository) {
        this.catalogRepository = catalogRepository;
        this.chargeRepository = chargeRepository;
    }

    @Override
    public Optional<ServiceCatalogItem> findCatalogItem(String code) {
        return catalogRepository.findById(code).map(item -> ServiceCatalogItem.create(
                item.getCode(), item.getName(), ServiceCategory.valueOf(item.getCategory()),
                item.getUnitPrice(), item.isActive()));
    }

    @Override
    public List<ServiceChargeLine> findByReservationId(UUID reservationId) {
        return chargeRepository.findByReservationId(reservationId).stream()
                .map(line -> ServiceChargeLine.create(
                        line.getChargeLineId(), line.getReservationId(), line.getCreatedByUserId(),
                        ChargeLineType.valueOf(line.getServiceType()), line.getItemCode(), line.getQuantity(),
                        line.getUnitPriceSnapshot(), line.getDamageNote()))
                .toList();
    }

    @Override
    public void save(ServiceChargeLine line) {
        var entity = new ServiceChargeLineEntity();
        entity.setChargeLineId(line.getId());
        entity.setReservationId(line.getReservationId());
        entity.setCreatedByUserId(line.getCreatedByUserId());
        entity.setServiceType(line.getServiceType().name());
        entity.setItemCode(line.getItemCode());
        entity.setQuantity((short) line.getQuantity());
        entity.setUnitPriceSnapshot(line.getUnitPriceSnapshot());
        entity.setDamageNote(line.getDamageNote());
        chargeRepository.save(entity);
    }
}
