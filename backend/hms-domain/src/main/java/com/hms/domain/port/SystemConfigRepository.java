package com.hms.domain.port;

import com.hms.domain.model.SystemConfig;

/**
 * Port đọc cấu hình tham số hệ thống hiện hành (Hình 2b, BR-20, BR-51, BR-52, BR-55).
 */
public interface SystemConfigRepository {
    SystemConfig get();
}
