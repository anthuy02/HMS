package com.hms.domain.model;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GuestInfoTest {

    @Test
    @DisplayName("BR-09: guestName rỗng, null, toàn khoảng trắng ném ValidationException")
    void guestName_blankOrNull_throwsException() {
        ValidationException ex1 = assertThrows(ValidationException.class, () -> new GuestInfo(null, "0912345678", null));
        assertEquals(ErrorCode.INVALID_GUEST_INFO, ex1.getErrorCode());

        assertThrows(ValidationException.class, () -> new GuestInfo("", "0912345678", null));
        assertThrows(ValidationException.class, () -> new GuestInfo("   ", "0912345678", null));
    }

    @Test
    @DisplayName("BR-09: guestName biên 1 ký tự và 100 ký tự hợp lệ; 101 ký tự bị từ chối")
    void guestName_boundaries() {
        assertDoesNotThrow(() -> new GuestInfo("A", "0912345678", null));
        assertDoesNotThrow(() -> new GuestInfo("a".repeat(100), "0912345678", null));

        assertThrows(ValidationException.class, () -> new GuestInfo("a".repeat(101), "0912345678", null));
        assertThrows(ValidationException.class, () -> new GuestInfo(" " + "a".repeat(101) + " ", "0912345678", null));
    }

    @Test
    @DisplayName("BR-09: guestPhone null ném ValidationException (không để lọt NPE)")
    void guestPhone_null_throwsValidationException() {
        ValidationException ex = assertThrows(ValidationException.class, () -> new GuestInfo("Nguyen Van A", null, null));
        assertEquals(ErrorCode.INVALID_GUEST_INFO, ex.getErrorCode());
    }

    @Test
    @DisplayName("BR-09: guestPhone biên 8, 9, 11, 12 chữ số, có chữ cái hoặc khoảng trắng")
    void guestPhone_boundaries() {
        // 8 chữ số -> lỗi
        assertThrows(ValidationException.class, () -> new GuestInfo("Nguyen Van A", "12345678", null));
        // 9 chữ số -> hợp lệ
        assertDoesNotThrow(() -> new GuestInfo("Nguyen Van A", "091234567", null));
        // 11 chữ số -> hợp lệ
        assertDoesNotThrow(() -> new GuestInfo("Nguyen Van A", "09123456789", null));
        // 12 chữ số -> lỗi
        assertThrows(ValidationException.class, () -> new GuestInfo("Nguyen Van A", "091234567890", null));

        // Có chữ cái
        assertThrows(ValidationException.class, () -> new GuestInfo("Nguyen Van A", "09123456a", null));
        // Có khoảng trắng
        assertThrows(ValidationException.class, () -> new GuestInfo("Nguyen Van A", "0912 34567", null));
    }

    @Test
    @DisplayName("BR-09 (PR5-V2-03, OPEN-42): guestEmail null, rỗng hoặc toàn ký tự trắng hợp lệ và chuẩn hóa về null; email thường giữ nguyên")
    void guestEmail_nullableAndBlankNormalizedToNull() {
        assertNull(new GuestInfo("Nguyen Van A", "0912345678", null).guestEmail());
        assertNull(new GuestInfo("Nguyen Van A", "0912345678", "").guestEmail());
        assertNull(new GuestInfo("Nguyen Van A", "0912345678", "   ").guestEmail());
        assertNull(new GuestInfo("Nguyen Van A", "0912345678", "\t").guestEmail());

        GuestInfo normal = new GuestInfo("Nguyen Van A", "0912345678", "a@b.com");
        assertEquals("a@b.com", normal.guestEmail());
    }

    @Test
    @DisplayName("BR-09 (PR5-V2-03): guestEmail sai định dạng hoặc chứa ký tự trắng (kể cả tab, newline, khoảng trắng hai đầu)")
    void guestEmail_invalidFormats_throwsException() {
        String[] invalidEmails = {
            "userdomain.com",
            "@domain.com",
            "user@",
            "user @domain.com",
            "a\tb@x.com",
            "a b@x.com",
            "a@b\n",
            " a@b.com",
            "a@b.com "
        };
        for (String invalid : invalidEmails) {
            ValidationException ex = assertThrows(ValidationException.class,
                () -> new GuestInfo("Nguyen Van A", "0912345678", invalid),
                () -> "Expected ValidationException for email: [" + invalid + "]");
            assertEquals(ErrorCode.INVALID_GUEST_INFO, ex.getErrorCode());
        }
    }

    @Test
    @DisplayName("BR-09 (PR5-V2-03): guestEmail biên 100 ký tự hợp lệ (giữ nguyên); 101 ký tự bị từ chối")
    void guestEmail_lengthBoundaries() {
        // Tạo email hợp lệ dài 100 ký tự: prefix + @ + domain.com
        String valid100 = "a".repeat(89) + "@domain.com"; // 89 + 1 + 10 = 100
        assertEquals(100, valid100.length());
        GuestInfo guest = assertDoesNotThrow(() -> new GuestInfo("Nguyen Van A", "0912345678", valid100));
        assertEquals(valid100, guest.guestEmail());

        String invalid101 = "a".repeat(90) + "@domain.com"; // 90 + 1 + 10 = 101
        assertEquals(101, invalid101.length());
        ValidationException ex = assertThrows(ValidationException.class,
            () -> new GuestInfo("Nguyen Van A", "0912345678", invalid101));
        assertEquals(ErrorCode.INVALID_GUEST_INFO, ex.getErrorCode());
    }

    @Test
    @DisplayName("BR-09 (P1-F08): guestName dài 100 ký tự sau trim hợp lệ và email nhiều ký tự @ bị từ chối")
    void guestInfo_backlogP1F08() {
        String padded100 = " " + "a".repeat(100) + " ";
        GuestInfo guest = assertDoesNotThrow(() -> new GuestInfo(padded100, "0912345678", null));
        assertEquals("a".repeat(100), guest.guestName());

        ValidationException exDoubleAt = assertThrows(ValidationException.class,
            () -> new GuestInfo("Nguyen Van A", "0912345678", "a@b@c.com"));
        assertEquals(ErrorCode.INVALID_GUEST_INFO, exDoubleAt.getErrorCode());
    }
}
