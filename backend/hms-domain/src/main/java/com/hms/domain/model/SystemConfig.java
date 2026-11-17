package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * BR-88: Tham số hệ thống.
 */
public final class SystemConfig {
    private final BigDecimal depositRatePercent;
    private final BigDecimal serviceFeeRatePercent;
    private final BigDecimal vatRatePercent;
    private final Instant updatedAt;

    private SystemConfig(BigDecimal depositRatePercent, BigDecimal serviceFeeRatePercent, BigDecimal vatRatePercent, Instant updatedAt) {
        this.depositRatePercent = depositRatePercent;
        this.serviceFeeRatePercent = serviceFeeRatePercent;
        this.vatRatePercent = vatRatePercent;
        this.updatedAt = updatedAt;
    }

    @Requirement({"BR-88"})
    public static SystemConfig create(BigDecimal depositRatePercent, BigDecimal serviceFeeRatePercent, BigDecimal vatRatePercent, Instant updatedAt) {
        validateBounds(depositRatePercent, serviceFeeRatePercent, vatRatePercent);
        return new SystemConfig(depositRatePercent, serviceFeeRatePercent, vatRatePercent, updatedAt);
    }

    private static void validateBounds(BigDecimal depositRatePercent, BigDecimal serviceFeeRatePercent, BigDecimal vatRatePercent) {
        // Tỷ lệ cọc mặc định 30% (0 < x <= 100)
        if (depositRatePercent.compareTo(BigDecimal.ZERO) <= 0
                || depositRatePercent.compareTo(BigDecimal.valueOf(100)) > 0
                || !Money.hasAtMostDecimals(depositRatePercent, 2)) {
            throw new ValidationException(ErrorCode.INVALID_SYSTEM_CONFIG_PARAM, "Tỷ lệ cọc phải từ 0 (mở) đến 100% (đóng), tối đa 2 chữ số thập phân");
        }

        // Phí dịch vụ mặc định 5% (0 <= x <= 20)
        if (serviceFeeRatePercent.compareTo(BigDecimal.ZERO) < 0
                || serviceFeeRatePercent.compareTo(BigDecimal.valueOf(20)) > 0
                || !Money.hasAtMostDecimals(serviceFeeRatePercent, 2)) {
            throw new ValidationException(ErrorCode.INVALID_SYSTEM_CONFIG_PARAM, "Phí dịch vụ phải từ 0 đến 20%, tối đa 2 chữ số thập phân");
        }

        // VAT mặc định 10% (0 <= x <= 20)
        if (vatRatePercent.compareTo(BigDecimal.ZERO) < 0
                || vatRatePercent.compareTo(BigDecimal.valueOf(20)) > 0
                || !Money.hasAtMostDecimals(vatRatePercent, 2)) {
            throw new ValidationException(ErrorCode.INVALID_SYSTEM_CONFIG_PARAM, "VAT phải từ 0 đến 20%, tối đa 2 chữ số thập phân");
        }
    }

    public BigDecimal getDepositRatePercent() {
        return depositRatePercent;
    }

    public BigDecimal getServiceFeeRatePercent() {
        return serviceFeeRatePercent;
    }

    public BigDecimal getVatRatePercent() {
        return vatRatePercent;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
