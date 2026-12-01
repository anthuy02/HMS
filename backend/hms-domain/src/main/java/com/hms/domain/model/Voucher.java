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
        if (code == null || code.trim().isEmpty()) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Mã voucher không được để trống");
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
