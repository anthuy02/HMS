package com.hms.application.fake;

import com.hms.domain.model.SystemConfig;
import com.hms.domain.port.SystemConfigRepository;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Fake SystemConfigRepository với cấu hình mặc định BR-88 (cọc 30%, phí dịch vụ 5%, VAT 10%).
 */
public final class InMemorySystemConfigRepository implements SystemConfigRepository, Snapshotable {

    private SystemConfig config = SystemConfig.create(
        BigDecimal.valueOf(30),
        BigDecimal.valueOf(5),
        BigDecimal.valueOf(10),
        Instant.parse("2026-01-01T00:00:00Z")
    );

    private long mutationCount = 0L;

    public void setConfig(SystemConfig config) {
        this.config = config;
        mutationCount++;
    }

    @Override
    public long getMutationCount() {
        return mutationCount;
    }

    @Override
    public SystemConfig get() {
        return config;
    }

    @Override
    public Object takeSnapshot() {
        return config;
    }

    @Override
    public void restoreSnapshot(Object snapshot) {
        this.config = (SystemConfig) snapshot;
    }
}
