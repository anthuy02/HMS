package com.hms.domain.model;

import com.hms.domain.common.BusinessZone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthTokenTest {

    private static Instant vn(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, BusinessZone.ZONE).toInstant();
    }

    @Test
    @DisplayName("BR-72: Token hiệu lực 30 phút (mốc mở) tại 29:59, 29:59.999, 30:00, 30:01")
    void isValid_expirationBoundaries() {
        Instant issuedAt = vn(2026, 10, 15, 10, 0, 0);
        Instant expiresAt = vn(2026, 10, 15, 10, 30, 0);

        AuthToken token = AuthToken.create("tok-123", UUID.randomUUID(), Role.RECEPTIONIST, issuedAt);
        assertEquals(expiresAt, token.getExpiresAt());
        assertFalse(token.isRevoked());

        assertTrue(token.isValid(issuedAt.plus(Duration.ofMinutes(29).plusSeconds(59))));
        assertTrue(token.isValid(issuedAt.plus(Duration.ofMinutes(29).plusSeconds(59).plusMillis(999))));
        assertFalse(token.isValid(expiresAt));
        assertFalse(token.isValid(expiresAt.plusSeconds(1)));
    }

    @Test
    @DisplayName("BR-73: Thu hồi token làm isValid = false ngay lập tức; revoke gọi lần hai idempotent")
    void revoke_invalidatesAndIsIdempotent() {
        Instant issuedAt = vn(2026, 10, 15, 10, 0, 0);
        Instant validTime = vn(2026, 10, 15, 10, 10, 0);

        AuthToken token = AuthToken.create("tok-456", UUID.randomUUID(), Role.MANAGER, issuedAt);
        assertTrue(token.isValid(validTime));

        token.revoke();
        assertTrue(token.isRevoked());
        assertFalse(token.isValid(validTime));

        // Gọi revoke lần 2 -> idempotent, không ném lỗi
        token.revoke();
        assertTrue(token.isRevoked());
        assertFalse(token.isValid(validTime));
    }
}
