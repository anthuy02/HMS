package com.team12.hms.application.port.out;

import com.hms.domain.model.SystemConfig;

public interface SystemConfigPort {
    SystemConfig getConfig();
    SystemConfig getConfigForUpdate();
    SystemConfig saveConfig(SystemConfig config);
}
