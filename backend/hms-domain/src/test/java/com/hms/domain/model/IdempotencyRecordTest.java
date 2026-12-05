package com.hms.domain.model;

import com.hms.domain.common.BusinessZone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdempotencyRecordTest {

    private static Instant vn(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, BusinessZone.ZONE).toInstant();
    }

    @Test
    @DisplayName("BR-90 (OPEN-30): isExpired tính 24 giờ từ createdAt (mốc mở) tại +23:59:59, +24:00:00, +24:00:01")
    void isExpired_24HourBoundaryFromCreatedAt() {
        Instant lockedAt = vn(2026, 10, 15, 9, 55, 0);
        Instant createdAt = vn(2026, 10, 15, 10, 0, 0);

        IdempotencyRecord record = IdempotencyRecord.create(
            "idem-key-01", "hash-abc", 200, "{}", lockedAt, createdAt
        );

        assertFalse(record.isExpired(vn(2026, 10, 16, 9, 59, 59)));
        assertTrue(record.isExpired(vn(2026, 10, 16, 10, 0, 0)));
        assertTrue(record.isExpired(vn(2026, 10, 16, 10, 0, 1)));
    }
}
