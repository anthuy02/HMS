package com.hms.domain.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Port trừu tượng hóa việc đọc thời gian trong hệ thống.
 * Toàn bộ logic nghiệp vụ thuần trong com.hms.domain chỉ nhận thời gian qua tham số hoặc qua ClockProvider.
 */
public interface ClockProvider {
    Instant now();
    LocalDate today();
    ZoneId getBusinessZone();
}
