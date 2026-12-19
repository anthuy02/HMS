package com.team12.hms.infrastructure.domainport;

import com.hms.domain.model.ChargeLineType;
import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.port.ServiceChargeRepository;
import com.team12.hms.infrastructure.persistence.entity.ServiceChargeLineEntity;
import com.team12.hms.infrastructure.persistence.repository.ServiceChargeLineRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Adapter đọc {@code service_charge_lines} sang {@link ServiceChargeLine} của hms-domain (BR-50, BR-55, BR-87).
 * Chỉ đọc; việc ghi vẫn đi qua {@code ServiceChargePersistenceAdapter} của BE-11.
 */
@Component
@Primary
public class JpaServiceChargeRepositoryAdapter implements ServiceChargeRepository {

    private final ServiceChargeLineRepository jpa;

    public JpaServiceChargeRepositoryAdapter(ServiceChargeLineRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<ServiceChargeLine> findByReservationId(UUID reservationId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        return jpa.findByReservationId(reservationId).stream()
                .map(JpaServiceChargeRepositoryAdapter::toDomain)
                .toList();
    }

    private static ServiceChargeLine toDomain(ServiceChargeLineEntity e) {
        return ServiceChargeLine.create(
                e.getChargeLineId(),
                e.getReservationId(),
                e.getCreatedByUserId(),
                ChargeLineType.valueOf(e.getServiceType()),
                e.getItemCode(),
                e.getQuantity(),
                e.getUnitPriceSnapshot(),
                e.getDamageNote()
        );
    }
}
