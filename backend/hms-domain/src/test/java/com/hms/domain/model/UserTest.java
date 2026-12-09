package com.hms.domain.model;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserTest {

    private static Instant vn(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, BusinessZone.ZONE).toInstant();
    }

    private static User newUser() {
        return User.create(UUID.randomUUID(), "letan01", "hashed", Role.RECEPTIONIST);
    }

    @Test
    @DisplayName("BR-70: Mật khẩu biên 7, 8, 64, 65 code point sau NFC, NFD tổ hợp, emoji ngoài BMP, khoảng trắng, chuỗi rất dài, null")
    void validatePasswordNFC_boundaries() {
        // ASCII biên 7, 8, 64, 65
        ValidationException ex7 = assertThrows(ValidationException.class, () -> User.validatePasswordNFC("a".repeat(7)));
        assertEquals(ErrorCode.INVALID_USER_DATA, ex7.getErrorCode());
        assertDoesNotThrow(() -> User.validatePasswordNFC("a".repeat(8)));
        assertDoesNotThrow(() -> User.validatePasswordNFC("a".repeat(64)));
        ValidationException ex65 = assertThrows(ValidationException.class, () -> User.validatePasswordNFC("a".repeat(65)));
        assertEquals(ErrorCode.INVALID_USER_DATA, ex65.getErrorCode());

        // NFD "e" + U+0301 (2 char -> 1 code point "é" U+00E9 sau NFC) ở biên 7, 8, 64, 65
        String eAcuteNfd = "e\u0301";
        ValidationException exNfd7 = assertThrows(ValidationException.class, () -> User.validatePasswordNFC(eAcuteNfd.repeat(7)));
        assertEquals(ErrorCode.INVALID_USER_DATA, exNfd7.getErrorCode());
        assertDoesNotThrow(() -> User.validatePasswordNFC(eAcuteNfd.repeat(8)));
        assertDoesNotThrow(() -> User.validatePasswordNFC(eAcuteNfd.repeat(64)));
        ValidationException exNfd65 = assertThrows(ValidationException.class, () -> User.validatePasswordNFC(eAcuteNfd.repeat(65)));
        assertEquals(ErrorCode.INVALID_USER_DATA, exNfd65.getErrorCode());

        // Ký tự ngoài BMP (emoji, 2 UTF-16 char = 1 code point) ở biên 7, 8, 64, 65
        String emoji = "\uD83D\uDE00";
        ValidationException exEmoji7 = assertThrows(ValidationException.class, () -> User.validatePasswordNFC(emoji.repeat(7)));
        assertEquals(ErrorCode.INVALID_USER_DATA, exEmoji7.getErrorCode());
        assertDoesNotThrow(() -> User.validatePasswordNFC(emoji.repeat(8)));
        assertDoesNotThrow(() -> User.validatePasswordNFC(emoji.repeat(64)));
        ValidationException exEmoji65 = assertThrows(ValidationException.class, () -> User.validatePasswordNFC(emoji.repeat(65)));
        assertEquals(ErrorCode.INVALID_USER_DATA, exEmoji65.getErrorCode());

        // Không trim: khoảng trắng đầu/cuối tính là ký tự
        assertDoesNotThrow(() -> User.validatePasswordNFC(" " + "a".repeat(6) + " "));
        ValidationException exSpace65 = assertThrows(ValidationException.class,
            () -> User.validatePasswordNFC(" " + "a".repeat(63) + " "));
        assertEquals(ErrorCode.INVALID_USER_DATA, exSpace65.getErrorCode());

        // Chuỗi rất dài và null
        ValidationException exLong = assertThrows(ValidationException.class, () -> User.validatePasswordNFC("a".repeat(10_000)));
        assertEquals(ErrorCode.INVALID_USER_DATA, exLong.getErrorCode());
        ValidationException exNull = assertThrows(ValidationException.class, () -> User.validatePasswordNFC(null));
        assertEquals(ErrorCode.INVALID_USER_DATA, exNull.getErrorCode());
    }

    @Test
    @DisplayName("BR-71 (P5-P05): Vòng đời khóa 5 lần sai / 15 phút, mốc mở đến mili-giây, sai trong lúc khóa và reset sau hết khóa")
    void lockLifecycle_boundaries() {
        Instant t = vn(2026, 10, 15, 10, 0, 0);
        Instant expectedLockEnd = vn(2026, 10, 15, 10, 15, 0);

        // 4 lần sai -> chưa khóa
        User u1 = newUser();
        assertFalse(u1.isLocked(t));
        for (int i = 0; i < 4; i++) {
            u1.recordFailedAttempt(t);
        }
        assertFalse(u1.isLocked(t));
        assertEquals(4, u1.getFailedLoginAttempts());
        assertNull(u1.getLockedUntil());

        // Đúng sau 4 lần sai -> bộ đếm về 0
        u1.resetFailedAttempts();
        assertEquals(0, u1.getFailedLoginAttempts());
        assertNull(u1.getLockedUntil());

        // Lần sai thứ 5 lúc T -> lockedUntil = T + 15:00
        User u2 = newUser();
        for (int i = 0; i < 5; i++) {
            u2.recordFailedAttempt(t);
        }
        assertEquals(5, u2.getFailedLoginAttempts());
        assertEquals(expectedLockEnd, u2.getLockedUntil());

        // Kiểm isLocked tại T + 14:59, T + 14:59.999, T + 15:00:00, T + 15:00:01
        assertTrue(u2.isLocked(t.plus(Duration.ofMinutes(14).plusSeconds(59))));
        assertTrue(u2.isLocked(t.plus(Duration.ofMinutes(14).plusSeconds(59).plusMillis(999))));
        assertFalse(u2.isLocked(expectedLockEnd));
        assertFalse(u2.isLocked(expectedLockEnd.plusSeconds(1)));

        // Trong lúc khóa (T + 05:00): sai thêm không đổi lockedUntil và không tăng bộ đếm (OPEN-27)
        u2.recordFailedAttempt(t.plus(Duration.ofMinutes(5)));
        assertEquals(expectedLockEnd, u2.getLockedUntil());
        assertEquals(5, u2.getFailedLoginAttempts());

        // Sau khi hết khóa (T + 15:00:00): sai tiếp -> bộ đếm về 1, lockedUntil = null
        u2.recordFailedAttempt(expectedLockEnd);
        assertEquals(1, u2.getFailedLoginAttempts());
        assertNull(u2.getLockedUntil());

        // P5-P05: sai 5 lần (lần 5 lúc T); tại T + 15:00:00 isLocked = false; gọi resetFailedAttempts() -> 0 và null
        User u3 = newUser();
        for (int i = 0; i < 5; i++) {
            u3.recordFailedAttempt(t);
        }
        assertFalse(u3.isLocked(expectedLockEnd));
        u3.resetFailedAttempts();
        assertEquals(0, u3.getFailedLoginAttempts());
        assertNull(u3.getLockedUntil());
    }

    @Test
    @DisplayName("BR-93: Username biên 3, 4, 30, 31 ký tự, chữ/số/./_, ký tự cấm, chữ có dấu Unicode, null")
    void validateUsername_boundaries() {
        assertDoesNotThrow(() -> User.validateUsername("abcd"));
        assertDoesNotThrow(() -> User.validateUsername("a".repeat(30)));
        assertDoesNotThrow(() -> User.validateUsername("User_01.ok"));

        String[] invalids = {
            null, "abc", "a".repeat(31),
            "user-1", "user 1", "user@1", "user:1", "user[1", "user~1", "đạt01"
        };
        for (String bad : invalids) {
            ValidationException ex = assertThrows(ValidationException.class,
                () -> User.validateUsername(bad),
                () -> "Expected invalid username: " + bad);
            assertEquals(ErrorCode.INVALID_USER_DATA, ex.getErrorCode());
        }
    }
}
