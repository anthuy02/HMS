package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Set;

/**
 * BR-55: Chốt giá lúc đặt/đổi lịch.
 */
public record PricingSnapshot(
    BigDecimal nightlyRate,
    Set<MonthDay> holidayDatesInStay,
    String appliedVoucherCode,
    VoucherType voucherType,
    BigDecimal voucherValue,
    BigDecimal voucherMaxDiscount,
    Integer voucherMinNights,
    LocalDate voucherValidFrom,
    LocalDate voucherValidTo,
    BigDecimal depositRatePercent,
    BigDecimal serviceFeeRatePercent,
    BigDecimal vatRatePercent
) {
    @Requirement({"BR-55"})
    public PricingSnapshot {
        // BR-55, OPEN-4: Đóng băng tập hợp ngày lễ bằng Set.copyOf bảo vệ tính bất biến
        holidayDatesInStay = Set.copyOf(holidayDatesInStay);
    }
}
