package com.hms.infra.time;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.ClockProvider;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Hiện thực ClockProvider đọc đồng hồ hệ thống thật.
 * Nằm trong com.hms.infra.time (ngoài com.hms.domain) để giữ tầng domain thuần khiết tuyệt đối.
 */
public final class SystemClockProvider implements ClockProvider {
    @Override
    public Instant now() {
        return Instant.now();
    }

    @Override
    public LocalDate today() {
        return LocalDate.now(BusinessZone.ZONE);
    }

    @Override
    public ZoneId getBusinessZone() {
        return BusinessZone.ZONE;
    }
}
