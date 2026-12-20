package com.team12.hms.infrastructure.persistence.adapter;

import com.team12.hms.application.port.out.PendingCheckoutPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class PendingCheckoutPersistenceAdapter implements PendingCheckoutPort {
    private final JdbcTemplate jdbc;

    public PendingCheckoutPersistenceAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsForReservation(UUID reservationId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (
                    select 1 from idempotency_records
                    where response_status is null
                      and response_body_json ->> 'reservationId' = ?
                      and jsonb_exists(response_body_json, 'reservationVersion')
                      and jsonb_exists(response_body_json, 'amountDue')
                      and jsonb_exists(response_body_json, 'roomCharge')
                )
                """, Boolean.class, reservationId.toString()));
    }
}
