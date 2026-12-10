package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * SRS 4.3 Table 3 – bảng {@code auth_tokens}.
 * CSDL bắt buộc expires_at = issued_at + 30 phút (ck_token_ttl, BR-72).
 */
@Entity
@Table(name = "auth_tokens")
public class AuthTokenEntity {

    @Id
    @Column(name = "token_value", nullable = false, updatable = false, length = 128)
    private String tokenValue;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "role_snapshot", nullable = false, length = 20)
    private String roleSnapshot;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Đăng xuất, vô hiệu hóa tài khoản, đổi vai trò (BR-73, BR-93). */
    @Column(name = "revoked", nullable = false)
    private boolean revoked;

    public AuthTokenEntity() {}

    public AuthTokenEntity(String tokenValue, UUID userId, String roleSnapshot, Instant issuedAt, Instant expiresAt) {
        this.tokenValue = tokenValue;
        this.userId = userId;
        this.roleSnapshot = roleSnapshot;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
    }

    public String getTokenValue() { return tokenValue; }
    public void setTokenValue(String tokenValue) { this.tokenValue = tokenValue; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getRoleSnapshot() { return roleSnapshot; }
    public void setRoleSnapshot(String roleSnapshot) { this.roleSnapshot = roleSnapshot; }
    public Instant getIssuedAt() { return issuedAt; }
    public void setIssuedAt(Instant issuedAt) { this.issuedAt = issuedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public boolean isRevoked() { return revoked; }
    public void setRevoked(boolean revoked) { this.revoked = revoked; }
}
