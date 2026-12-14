package com.team12.hms.infrastructure.domainport;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.ClockProvider;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Cầu nối {@link ClockProvider} của hms-domain sang đồng hồ duy nhất của backend (BR-06):
 * mọi mốc "bây giờ" đều đi qua {@code com.team12.hms.domain.common.ClockProvider}.
 */
@Component
public class DomainClockAdapter implements ClockProvider {
    private final com.team12.hms.domain.common.ClockProvider delegate;

    public DomainClockAdapter(com.team12.hms.domain.common.ClockProvider delegate) {
        this.delegate = delegate;
    }

    @Override
    public Instant now() {
        return delegate.now();
    }

    @Override
    public LocalDate today() {
        return delegate.now().atZone(BusinessZone.ZONE).toLocalDate();
    }

    @Override
    public ZoneId getBusinessZone() {
        return BusinessZone.ZONE;
    }
}
