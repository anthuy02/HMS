package com.hms.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Token xác thực phiên đăng nhập (Khung Entity cho Phase P1, hành vi chi tiết ở Phase P5).
 */
public final class AuthToken {
    private final String tokenValue;
    private final UUID userId;
    private final Role role;
    private final Instant issuedAt;
    private final Instant expiresAt;
    private boolean revoked;

    private AuthToken(String tokenValue, UUID userId, Role role, Instant issuedAt, Instant expiresAt, boolean revoked) {
        this.tokenValue = tokenValue;
        this.userId = userId;
        this.role = role;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.revoked = revoked;
    }

    public static AuthToken create(String tokenValue, UUID userId, Role role, Instant issuedAt, Instant expiresAt) {
        return new AuthToken(tokenValue, userId, role, issuedAt, expiresAt, false);
    }

    public boolean isValid(Instant now) {
        throw new UnsupportedOperationException("Phase P5");
    }

    public void revoke() {
        throw new UnsupportedOperationException("Phase P5");
    }

    public String getTokenValue() { return tokenValue; }
    public UUID getUserId() { return userId; }
    public Role getRole() { return role; }
    public Instant getIssuedAt() { return issuedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public boolean isRevoked() { return revoked; }
}
