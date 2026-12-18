package com.team12.hms.application.service;

import com.hms.domain.model.SystemConfig;
import com.team12.hms.application.port.in.SystemConfigUseCase;
import com.team12.hms.application.port.out.SystemConfigPort;
import com.team12.hms.domain.common.ClockProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class SystemConfigAppService implements SystemConfigUseCase {

    private final SystemConfigPort systemConfigPort;
    private final ClockProvider clockProvider;

    public SystemConfigAppService(SystemConfigPort systemConfigPort, ClockProvider clockProvider) {
        this.systemConfigPort = systemConfigPort;
        this.clockProvider = clockProvider;
    }

    @Override
    @Transactional(readOnly = true)
    public SystemConfig getConfig() {
        return systemConfigPort.getConfig();
    }

    @Override
    @Transactional
    public SystemConfig updateConfig(BigDecimal depositRatePercent,
                                     BigDecimal serviceFeeRatePercent,
                                     BigDecimal vatRatePercent) {
        SystemConfig current = systemConfigPort.getConfigForUpdate();
        BigDecimal mergedDeposit = depositRatePercent != null ? depositRatePercent : current.getDepositRatePercent();
        BigDecimal mergedServiceFee = serviceFeeRatePercent != null ? serviceFeeRatePercent : current.getServiceFeeRatePercent();
        BigDecimal mergedVat = vatRatePercent != null ? vatRatePercent : current.getVatRatePercent();

        SystemConfig updated = SystemConfig.create(mergedDeposit, mergedServiceFee, mergedVat, clockProvider.now());
        return systemConfigPort.saveConfig(updated);
    }
}
