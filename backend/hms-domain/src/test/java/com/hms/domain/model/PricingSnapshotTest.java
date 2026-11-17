package com.hms.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.MonthDay;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PricingSnapshotTest {

    @Test
    @DisplayName("BR-55, OPEN-4: Set.copyOf bảo vệ tính bất biến của holidayDatesInStay")
    void holidayDatesInStay_immutabilityGuaranteed() {
        Set<MonthDay> originalHolidays = new HashSet<>();
        originalHolidays.add(MonthDay.of(1, 1));
        originalHolidays.add(MonthDay.of(4, 30));

        PricingSnapshot snapshot = new PricingSnapshot(
            BigDecimal.valueOf(1000000),
            originalHolidays,
            "SALE10",
            VoucherType.PERCENT,
            BigDecimal.valueOf(10),
            BigDecimal.valueOf(200000),
            2,
            null,
            null,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );

        // 1. Sửa Set gốc không làm đổi snapshot (Defensive Copy)
        originalHolidays.add(MonthDay.of(5, 1));
        assertEquals(2, snapshot.holidayDatesInStay().size());

        // 2. Thêm vào Set của snapshot phải ném UnsupportedOperationException (Unmodifiable Set)
        assertThrows(UnsupportedOperationException.class, () ->
            snapshot.holidayDatesInStay().add(MonthDay.of(9, 2))
        );
    }
}
