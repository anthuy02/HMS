package com.team12.hms.application.port.in;

import com.hms.domain.model.SystemConfig;

import java.math.BigDecimal;

public interface SystemConfigUseCase {
    SystemConfig getConfig();
    SystemConfig updateConfig(BigDecimal depositRatePercent, BigDecimal serviceFeeRatePercent, BigDecimal vatRatePercent);
}
