package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

/**
 * BR-09: Thông tin khách hàng.
 */
public record GuestInfo(String guestName, String guestPhone, String guestEmail) {

    @Requirement({"BR-09"})
    public GuestInfo {
        // Validate guestName: bắt buộc, 1 đến 100 ký tự sau khi cắt khoảng trắng
        if (guestName == null || guestName.trim().isEmpty() || guestName.trim().length() > 100) {
            throw new ValidationException(ErrorCode.INVALID_GUEST_INFO, "Tên khách hàng không hợp lệ (1-100 ký tự)");
        }
        guestName = guestName.trim();

        // Validate guestPhone: bắt buộc, 9 đến 11 chữ số, không khoảng trắng, không dấu
        if (guestPhone == null || guestPhone.length() < 9 || guestPhone.length() > 11 || !isAllDigits(guestPhone)) {
            throw new ValidationException(ErrorCode.INVALID_GUEST_INFO, "Số điện thoại khách không hợp lệ (9-11 chữ số)");
        }

        // Validate guestEmail: không bắt buộc; nếu có thì đúng dạng tên@miền và dài tối đa 100 ký tự
        // TODO(OPEN-42): Chuẩn hóa email rỗng hoặc toàn ký tự trắng về null; không tự trim email có giá trị
        if (guestEmail == null || guestEmail.isBlank()) {
            guestEmail = null;
        } else if (guestEmail.length() > 100 || !isValidEmail(guestEmail)) { // BR-09: mốc đóng (length <= 100)
            throw new ValidationException(ErrorCode.INVALID_GUEST_INFO, "Email khách không hợp lệ (dạng tên@miền, tối đa 100 ký tự)");
        }
    }

    private static boolean isAllDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidEmail(String email) {
        for (int i = 0; i < email.length(); i++) {
            if (Character.isWhitespace(email.charAt(i))) {
                return false;
            }
        }
        int atIndex = email.indexOf('@');
        if (atIndex <= 0 || atIndex != email.lastIndexOf('@') || atIndex == email.length() - 1) {
            return false;
        }
        return true;
    }
}
