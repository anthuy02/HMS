package com.hms.domain.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * Test double cung cấp thời gian cố định phục vụ kiểm thử.
 * Được đặt trong src/test để tránh đưa trạng thái khả biến (setNow) vào mã nguồn chính.
 */
public final class FixedClockProvider implements ClockProvider {
    private Instant fixedInstant;
    private final ZoneId zone;

    public FixedClockProvider(Instant fixedInstant) {
        this(fixedInstant, BusinessZone.ZONE);
    }

    public FixedClockProvider(Instant fixedInstant, ZoneId zone) {
        this.fixedInstant = Objects.requireNonNull(fixedInstant, "fixedInstant must not be null");
        this.zone = Objects.requireNonNull(zone, "zone must not be null");
    }

    public void setNow(Instant instant) {
        this.fixedInstant = Objects.requireNonNull(instant, "instant must not be null");
    }

    @Override
    public Instant now() {
        return this.fixedInstant;
    }

    @Override
    public LocalDate today() {
        return LocalDate.ofInstant(this.fixedInstant, this.zone);
    }

    @Override
    public ZoneId getBusinessZone() {
        return this.zone;
    }
}
