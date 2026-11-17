package com.hms.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Người dùng hệ thống (Khung Entity cho Phase P1, hành vi chi tiết ở Phase P5).
 */
public final class User {
    private final UUID id;
    private final String username;
    private String passwordHash;
    private Role role;
    private boolean active;
    private int failedLoginAttempts;
    private Instant lockedUntil;
    private long version;

    private User(UUID id, String username, String passwordHash, Role role, boolean active, int failedLoginAttempts, Instant lockedUntil, long version) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
        this.active = active;
        this.failedLoginAttempts = failedLoginAttempts;
        this.lockedUntil = lockedUntil;
        this.version = version;
    }

    public static User create(UUID id, String username, String passwordHash, Role role) {
        return new User(id, username, passwordHash, role, true, 0, null, 0L);
    }

    public boolean isLocked(Instant now) {
        throw new UnsupportedOperationException("Phase P5");
    }

    public void recordFailedAttempt(Instant now) {
        throw new UnsupportedOperationException("Phase P5");
    }

    public void resetFailedAttempts() {
        throw new UnsupportedOperationException("Phase P5");
    }

    public static void validateUsername(String username) {
        throw new UnsupportedOperationException("Phase P5");
    }

    public static void validatePasswordNFC(String rawPassword) {
        throw new UnsupportedOperationException("Phase P5");
    }

    public UUID getId() { return id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public Role getRole() { return role; }
    public boolean isActive() { return active; }
    public int getFailedLoginAttempts() { return failedLoginAttempts; }
    public Instant getLockedUntil() { return lockedUntil; }
    public long getVersion() { return version; }
}
