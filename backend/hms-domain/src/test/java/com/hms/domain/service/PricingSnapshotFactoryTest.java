package com.hms.domain.service;

import com.hms.domain.model.BookingType;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.SystemConfig;
import com.hms.domain.model.Voucher;
import com.hms.domain.model.VoucherType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PricingSnapshotFactoryTest {

    private final PricingSnapshotFactory factory = new PricingSnapshotFactory();
    private final Set<MonthDay> appendixHolidays = Set.of(
        MonthDay.of(1, 1),
        MonthDay.of(4, 30),
        MonthDay.of(5, 1),
        MonthDay.of(9, 2)
    );
    private final SystemConfig defaultConfig = SystemConfig.create(
        BigDecimal.valueOf(30),
        BigDecimal.valueOf(5),
        BigDecimal.valueOf(10),
        Instant.parse("2026-01-01T00:00:00Z")
    );

    @Test
    @DisplayName("BR-33, BR-55: NIGHTLY qua dịp 30/04 - 01/05 đóng băng đúng tập {30/04, 01/05} và voucher = null")
    void buildNightlyWithHolidaysAndNullVoucher() {
        PricingSnapshot snap = factory.build(
            BookingType.NIGHTLY,
            LocalDate.of(2026, 4, 29),
            LocalDate.of(2026, 5, 2),
            BigDecimal.valueOf(1_000_000),
            defaultConfig,
            appendixHolidays,
            null
        );

        assertEquals(0, BigDecimal.valueOf(1_000_000).compareTo(snap.nightlyRate()));
        assertEquals(Set.of(MonthDay.of(4, 30), MonthDay.of(5, 1)), snap.holidayDatesInStay());
        assertNull(snap.appliedVoucherCode());
        assertNull(snap.voucherType());
        assertNull(snap.voucherValue());
        assertNull(snap.voucherMaxDiscount());
        assertNull(snap.voucherMinNights());
        assertNull(snap.voucherValidFrom());
        assertNull(snap.voucherValidTo());
        assertEquals(0, BigDecimal.valueOf(30).compareTo(snap.depositRatePercent()));
        assertEquals(0, BigDecimal.valueOf(5).compareTo(snap.serviceFeeRatePercent()));
        assertEquals(0, BigDecimal.valueOf(10).compareTo(snap.vatRatePercent()));
    }

    @Test
    @DisplayName("BR-04, BR-55: HOURLY đúng ngày lễ 30/04 có holidayDatesInStay rỗng")
    void buildHourlyOnHoliday_emptyHolidaysInStay() {
        PricingSnapshot snap = factory.build(
            BookingType.HOURLY,
            LocalDate.of(2026, 4, 30),
            LocalDate.of(2026, 4, 30),
            BigDecimal.valueOf(800_000),
            defaultConfig,
            appendixHolidays,
            null
        );

        assertTrue(snap.holidayDatesInStay().isEmpty());
        assertNull(snap.appliedVoucherCode());
    }

    @Test
    @DisplayName("BR-55: build với voucher SALE10 sao chép đúng 7 trường voucher và 3 tỷ lệ từ SystemConfig")
    void buildWithSale10Voucher_copiesAllFields() {
        Voucher sale10 = Voucher.create(
            "SALE10",
            VoucherType.PERCENT,
            BigDecimal.valueOf(10),
            BigDecimal.valueOf(200_000),
            2,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 12, 31)
        );
        SystemConfig customConfig = SystemConfig.create(
            BigDecimal.valueOf(25),
            BigDecimal.valueOf(7),
            BigDecimal.valueOf(8),
            Instant.parse("2026-01-01T00:00:00Z")
        );

        PricingSnapshot snap = factory.build(
            BookingType.NIGHTLY,
            LocalDate.of(2026, 10, 15),
            LocalDate.of(2026, 10, 18),
            BigDecimal.valueOf(1_000_000),
            customConfig,
            appendixHolidays,
            sale10
        );

        assertTrue(snap.holidayDatesInStay().isEmpty());
        assertEquals("SALE10", snap.appliedVoucherCode());
        assertEquals(VoucherType.PERCENT, snap.voucherType());
        assertEquals(0, BigDecimal.valueOf(10).compareTo(snap.voucherValue()));
        assertEquals(0, BigDecimal.valueOf(200_000).compareTo(snap.voucherMaxDiscount()));
        assertEquals(2, snap.voucherMinNights());
        assertEquals(LocalDate.of(2026, 1, 1), snap.voucherValidFrom());
        assertEquals(LocalDate.of(2026, 12, 31), snap.voucherValidTo());
        assertEquals(0, BigDecimal.valueOf(25).compareTo(snap.depositRatePercent()));
        assertEquals(0, BigDecimal.valueOf(7).compareTo(snap.serviceFeeRatePercent()));
        assertEquals(0, BigDecimal.valueOf(8).compareTo(snap.vatRatePercent()));
    }
}
