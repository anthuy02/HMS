package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * BR-44: Cấu hình voucher giảm giá.
 */
public final class Voucher {
    private static final int CODE_MAX_LENGTH = 30; // BR-44, OPEN-35

    private final String code;
    private final VoucherType type;
    private final BigDecimal value;
    private final BigDecimal maxDiscount;
    private final int minNights;
    private final LocalDate validFrom;
    private final LocalDate validTo;

    private Voucher(String code, VoucherType type, BigDecimal value, BigDecimal maxDiscount, int minNights, LocalDate validFrom, LocalDate validTo) {
        this.code = code;
        this.type = type;
        this.value = value;
        this.maxDiscount = maxDiscount;
        this.minNights = minNights;
        this.validFrom = validFrom;
        this.validTo = validTo;
    }

    @Requirement({"BR-44"})
    public static Voucher create(String code, VoucherType type, BigDecimal value, BigDecimal maxDiscount, int minNights, LocalDate validFrom, LocalDate validTo) {
        validateConfig(code, type, value, maxDiscount, minNights, validFrom, validTo);
        return new Voucher(code.trim(), type, value, maxDiscount, minNights, validFrom, validTo);
    }

    public static void validateConfig(String code, VoucherType type, BigDecimal value, BigDecimal maxDiscount, int minNights, LocalDate validFrom, LocalDate validTo) {
        Objects.requireNonNull(type, "Loại voucher không được null");
        // TODO(OPEN-35): Mã voucher sau khi trim phải khớp ^[A-Z0-9]{1,30}$, không tự đổi hoa thường
        if (code == null) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Mã voucher không được để trống");
        }
        String trimmedCode = code.trim();
        if (trimmedCode.isEmpty() || trimmedCode.length() > CODE_MAX_LENGTH || !isUppercaseAlphaNumeric(trimmedCode)) { // BR-44: mốc đóng [1, 30]
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Mã voucher phải dài từ 1 đến 30 ký tự chữ hoa A-Z hoặc chữ số 0-9");
        }
        if (minNights < 1) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Số đêm tối thiểu minNights phải >= 1");
        }
        if (validFrom.isAfter(validTo)) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "validFrom phải nhỏ hơn hoặc bằng validTo");
        }
        if (type == VoucherType.PERCENT) {
            if (value.compareTo(BigDecimal.ZERO) <= 0
                    || value.compareTo(BigDecimal.valueOf(100)) > 0
                    || !Money.hasAtMostDecimals(value, 2)) {
                throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Voucher PERCENT phải có 0 < value <= 100, tối đa 2 chữ số thập phân");
            }
            if (maxDiscount != null && (!Money.isWholeVnd(maxDiscount) || maxDiscount.compareTo(BigDecimal.ZERO) <= 0)) {
                throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "maxDiscount của voucher PERCENT phải là số nguyên VNĐ > 0");
            }
        } else {
            // FIXED (VoucherType chỉ có PERCENT, FIXED)
            if (!Money.isWholeVnd(value) || value.compareTo(BigDecimal.ZERO) <= 0) {
                throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Voucher FIXED phải có giá trị nguyên VNĐ > 0");
            }
            if (maxDiscount != null) { // BR-44: maxDiscount chỉ cho PERCENT
                throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Voucher FIXED không được cấu hình trần giảm giá maxDiscount");
            }
        }
    }

    private static boolean isUppercaseAlphaNumeric(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) { // BR-44: mốc đóng [A-Z], [0-9]
                return false;
            }
        }
        return true;
    }

    public String getCode() {
        return code;
    }

    public VoucherType getType() {
        return type;
    }

    public BigDecimal getValue() {
        return value;
    }

    public BigDecimal getMaxDiscount() {
        return maxDiscount;
    }

    public int getMinNights() {
        return minNights;
    }

    public LocalDate getValidFrom() {
        return validFrom;
    }

    public LocalDate getValidTo() {
        return validTo;
    }
}
