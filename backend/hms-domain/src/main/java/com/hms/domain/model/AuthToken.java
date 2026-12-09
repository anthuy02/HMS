package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Token xác thực phiên đăng nhập (BR-72, BR-73).
 */
public final class AuthToken {
    private static final Duration TOKEN_TTL = Duration.ofMinutes(30); // BR-72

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

    @Requirement({"BR-72"})
    public static AuthToken create(String tokenValue, UUID userId, Role role, Instant issuedAt) {
        Objects.requireNonNull(tokenValue, "Giá trị token không được null");
        Objects.requireNonNull(userId, "Mã người dùng không được null");
        Objects.requireNonNull(role, "Vai trò không được null");
        Objects.requireNonNull(issuedAt, "Thời điểm cấp token không được null");
        // TODO(OPEN-29): Tự tính expiresAt = issuedAt + 30 phút trong domain theo BR-72
        return new AuthToken(tokenValue, userId, role, issuedAt, issuedAt.plus(TOKEN_TTL), false);
    }

    @Requirement({"BR-72", "BR-73"})
    public boolean isValid(Instant now) {
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        // BR-73: Đã thu hồi -> false; BR-72: mốc mở (hợp lệ khi now < expiresAt, hết hạn khi now >= expiresAt)
        return !this.revoked && now.isBefore(this.expiresAt);
    }

    @Requirement({"BR-73"})
    public void revoke() {
        // TODO(OPEN-29): Idempotent khi gọi thu hồi lần hai
        this.revoked = true;
    }

    public String getTokenValue() { return tokenValue; }
    public UUID getUserId() { return userId; }
    public Role getRole() { return role; }
    public Instant getIssuedAt() { return issuedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public boolean isRevoked() { return revoked; }
}
