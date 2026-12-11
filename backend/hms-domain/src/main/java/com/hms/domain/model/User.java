package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Người dùng hệ thống (BR-70, BR-71, BR-93).
 */
public final class User {
    private static final int PASSWORD_MIN_CODE_POINTS = 8;                  // BR-70
    private static final int PASSWORD_MAX_CODE_POINTS = 64;                 // BR-70
    private static final int MAX_FAILED_LOGIN_ATTEMPTS = 5;                 // BR-71
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);   // BR-71
    private static final int USERNAME_MIN_LENGTH = 4;                       // BR-93
    private static final int USERNAME_MAX_LENGTH = 30;                      // BR-93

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

    public static User reconstitute(UUID id, String username, String passwordHash, Role role,
                                    boolean active, int failedLoginAttempts, Instant lockedUntil, long version) {
        return new User(id, username, passwordHash, role, active, failedLoginAttempts, lockedUntil, version);
    }

    @Requirement({"BR-71"})
    public boolean isLocked(Instant now) {
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        // BR-71: mốc mở — tài khoản bị khóa khi now < lockedUntil; đúng lúc lockedUntil là đã mở khóa
        return this.lockedUntil != null && now.isBefore(this.lockedUntil);
    }

    @Requirement({"BR-71"})
    public void recordFailedAttempt(Instant now) {
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        if (isLocked(now)) {
            // TODO(OPEN-27): Trong thời gian khóa, đăng nhập sai không tăng bộ đếm và không kéo dài lockedUntil
            return;
        }
        if (this.lockedUntil != null) {
            // BR-71: Khóa cũ đã hết hạn (now >= lockedUntil) -> bộ đếm về 0 trước khi ghi nhận lần sai mới (lần 1)
            this.failedLoginAttempts = 0;
            this.lockedUntil = null;
        }
        this.failedLoginAttempts++;
        if (this.failedLoginAttempts >= MAX_FAILED_LOGIN_ATTEMPTS) { // BR-71: mốc đóng (sai lần thứ 5 -> khóa 15 phút)
            this.lockedUntil = now.plus(LOCK_DURATION);
        }
    }

    @Requirement({"BR-71"})
    public void resetFailedAttempts() {
        this.failedLoginAttempts = 0;
        this.lockedUntil = null;
    }

    @Requirement({"BR-93"})
    public static void validateUsername(String username) {
        // TODO(OPEN-28): Username 4..30 ký tự ASCII [A-Za-z0-9._], không trim
        if (username == null || username.length() < USERNAME_MIN_LENGTH || username.length() > USERNAME_MAX_LENGTH) {
            throw new ValidationException(ErrorCode.INVALID_USER_DATA, "Username phải dài từ 4 đến 30 ký tự");
        }
        for (int i = 0; i < username.length(); i++) {
            char c = username.charAt(i);
            if (!isAllowedUsernameChar(c)) {
                throw new ValidationException(ErrorCode.INVALID_USER_DATA, "Username chỉ được gồm chữ cái ASCII, chữ số, dấu chấm và gạch dưới");
            }
        }
    }

    private static boolean isAllowedUsernameChar(char c) {
        return (c >= 'a' && c <= 'z')
            || (c >= 'A' && c <= 'Z')
            || (c >= '0' && c <= '9')
            || c == '.'
            || c == '_';
    }

    @Requirement({"BR-70"})
    public static void validatePasswordNFC(String rawPassword) {
        if (rawPassword == null) {
            throw new ValidationException(ErrorCode.INVALID_USER_DATA, "Mật khẩu không được null");
        }
        // BR-70: Chuẩn hóa NFC, không cắt khoảng trắng, đếm theo code point Unicode [8..64]
        String normalized = Normalizer.normalize(rawPassword, Normalizer.Form.NFC);
        int codePoints = normalized.codePointCount(0, normalized.length());
        if (codePoints < PASSWORD_MIN_CODE_POINTS || codePoints > PASSWORD_MAX_CODE_POINTS) { // BR-70: mốc đóng [8, 64]
            throw new ValidationException(ErrorCode.INVALID_USER_DATA, "Mật khẩu phải dài từ 8 đến 64 ký tự (code point sau NFC)");
        }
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
