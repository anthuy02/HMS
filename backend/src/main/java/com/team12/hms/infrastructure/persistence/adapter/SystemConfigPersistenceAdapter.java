package com.team12.hms.infrastructure.persistence.adapter;

import com.team12.hms.application.port.out.SystemConfigPort;
import com.team12.hms.domain.config.SystemConfig;
import com.team12.hms.infrastructure.persistence.entity.SystemConfigEntity;
import com.team12.hms.infrastructure.persistence.repository.SystemConfigRepository;
import org.springframework.stereotype.Component;

/** Bảng một dòng system_config (id = 1); seed V2 đã tạo dòng này (BR-88). */
@Component
public class SystemConfigPersistenceAdapter implements SystemConfigPort {

    private final SystemConfigRepository systemConfigRepository;

    public SystemConfigPersistenceAdapter(SystemConfigRepository systemConfigRepository) {
        this.systemConfigRepository = systemConfigRepository;
    }

    @Override
    public SystemConfig getConfig() {
        return toDomain(load());
    }

    @Override
    public SystemConfig saveConfig(SystemConfig config) {
        SystemConfigEntity entity = load();
        entity.setDepositRatePercent(config.depositRatePercent());
        entity.setServiceFeeRatePercent(config.serviceFeeRatePercent());
        entity.setVatRatePercent(config.vatRatePercent());
        return toDomain(systemConfigRepository.save(entity));
    }

    private SystemConfigEntity load() {
        return systemConfigRepository.findById(SystemConfigEntity.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("system_config row id=1 is missing (seed V2)"));
    }

    private static SystemConfig toDomain(SystemConfigEntity e) {
        return new SystemConfig(e.getDepositRatePercent(), e.getServiceFeeRatePercent(), e.getVatRatePercent());
    }
}
