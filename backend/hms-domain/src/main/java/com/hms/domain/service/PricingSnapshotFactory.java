package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.SystemConfig;
import com.hms.domain.model.Voucher;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Objects;
import java.util.Set;

public class PricingSnapshotFactory {

    private final HolidayCalendar holidayCalendar;

    public PricingSnapshotFactory() {
        this(new HolidayCalendar());
    }

    public PricingSnapshotFactory(HolidayCalendar holidayCalendar) {
        this.holidayCalendar = Objects.requireNonNull(holidayCalendar, "HolidayCalendar không được null");
    }

    @Requirement({"BR-33", "BR-55"})
    public PricingSnapshot build(
        BookingType type,
        LocalDate checkIn,
        LocalDate checkOut,
        BigDecimal nightlyRate,
        SystemConfig config,
        Set<MonthDay> holidays,
        Voucher voucher
    ) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        Objects.requireNonNull(nightlyRate, "Giá đêm không được null");
        Objects.requireNonNull(config, "SystemConfig không được null");
        Objects.requireNonNull(holidays, "Danh sách ngày lễ không được null");

        Set<MonthDay> holidaysInStay;
        if (type == BookingType.NIGHTLY) {
            holidaysInStay = holidayCalendar.holidayDatesInStay(checkIn, checkOut, holidays);
        } else {
            holidaysInStay = Set.of();
        }

        if (voucher != null) {
            return new PricingSnapshot(
                nightlyRate,
                holidaysInStay,
                voucher.getCode(),
                voucher.getType(),
                voucher.getValue(),
                voucher.getMaxDiscount(),
                voucher.getMinNights(),
                voucher.getValidFrom(),
                voucher.getValidTo(),
                config.getDepositRatePercent(),
                config.getServiceFeeRatePercent(),
                config.getVatRatePercent()
            );
        } else {
            return new PricingSnapshot(
                nightlyRate,
                holidaysInStay,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                config.getDepositRatePercent(),
                config.getServiceFeeRatePercent(),
                config.getVatRatePercent()
            );
        }
    }
}
