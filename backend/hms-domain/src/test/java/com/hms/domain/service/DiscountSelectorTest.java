package com.hms.domain.service;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidVoucherException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.VoucherType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DiscountSelectorTest {

    private final DiscountSelector selector = new DiscountSelector();
    private final LocalDate validFrom = LocalDate.of(2026, 1, 1);
    private final LocalDate validTo = LocalDate.of(2026, 12, 31);
    private final LocalDate checkIn = LocalDate.of(2026, 10, 15);

    private PricingSnapshot noVoucherSnapshot() {
        return new PricingSnapshot(
            BigDecimal.valueOf(1_000_000),
            Set.of(),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
    }

    private PricingSnapshot voucherSnapshot(
        String code,
        VoucherType type,
        BigDecimal value,
        BigDecimal maxDiscount,
        int minNights
    ) {
        return new PricingSnapshot(
            BigDecimal.valueOf(1_000_000),
            Set.of(),
            code,
            type,
            value,
            maxDiscount,
            minNights,
            validFrom,
            validTo,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
    }

    private void assertVndEquals(long expected, BigDecimal actual) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(actual),
            () -> "Expected " + expected + " VND but was " + actual);
    }

    @Test
    @DisplayName("BR-41: Ưu đãi VIP theo biên số đêm (3 vs 4), khách thường, đêm lễ, HOURLY và làm tròn R (.5)")
    void vipDiscountBoundariesAndRounding() {
        PricingSnapshot noVoucher = noVoucherSnapshot();

        // VIP 3 đêm -> 0 (không thỏa > 3)
        assertVndEquals(0, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(3_000_000), true, 3, 0, noVoucher, checkIn
        ));
        // VIP 4 đêm, 0 đêm lễ -> 10% = 400.000
        assertVndEquals(400_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(4_000_000), true, 4, 0, noVoucher, checkIn
        ));
        // Khách thường 4 đêm -> 0
        assertVndEquals(0, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(4_000_000), false, 4, 0, noVoucher, checkIn
        ));
        // VIP 4 đêm có 1 đêm lễ -> 0
        assertVndEquals(0, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(4_000_000), true, 4, 1, noVoucher, checkIn
        ));
        // HOURLY gói trọn: dù isVip = true vẫn 0 (BR-04)
        assertVndEquals(0, selector.selectBestDiscount(
            BookingType.HOURLY, BigDecimal.valueOf(400_000), true, 0, 0, noVoucher, checkIn
        ));
        // BR-41, BR-50 bước 4: làm tròn R của VIP (5 * 1.000.001 = 5.000.005 * 10% = 500.000,5 -> 500.001)
        assertVndEquals(500_001, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(5_000_005), true, 5, 0, noVoucher, checkIn
        ));
    }

    @Test
    @DisplayName("BR-40, BR-43: Voucher PERCENT chạm trần, dưới trần, không trần và điểm làm tròn R (.5)")
    void percentVoucherCapAndRounding() {
        // PERCENT chạm trần maxDiscount (3.000.000 * 10% = 300.000 > 200.000 -> 200.000)
        PricingSnapshot sale10 = voucherSnapshot("SALE10", VoucherType.PERCENT, BigDecimal.TEN, BigDecimal.valueOf(200_000), 2);
        assertVndEquals(200_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(3_000_000), false, 3, 0, sale10, checkIn
        ));

        // PERCENT có trần nhưng dưới trần (1.500.000 * 10% = 150.000 <= 200.000 -> 150.000)
        assertVndEquals(150_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(1_500_000), false, 2, 0, sale10, checkIn
        ));

        // PERCENT không có trần (maxDiscount = null): 3.000.000 * 10% = 300.000
        PricingSnapshot noCap = voucherSnapshot("NOCAP10", VoucherType.PERCENT, BigDecimal.TEN, null, 1);
        assertVndEquals(300_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(3_000_000), false, 3, 0, noCap, checkIn
        ));

        // BR-40, BR-50 bước 4: R của PERCENT (1.000.005 * 10% = 100.000,5 -> 100.001)
        assertVndEquals(100_001, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(1_000_005), false, 1, 0, noCap, checkIn
        ));
    }

    @Test
    @DisplayName("BR-42: So sánh Voucher vs VIP (lớn hơn, nhỏ hơn, bằng nhau chọn VIP)")
    void compareVoucherAndVip() {
        // Voucher > VIP (500.000 > 400.000) -> chọn Voucher 500.000
        PricingSnapshot off500 = voucherSnapshot("OFF500K", VoucherType.FIXED, BigDecimal.valueOf(500_000), null, 1);
        assertVndEquals(500_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(4_000_000), true, 4, 0, off500, checkIn
        ));

        // Voucher < VIP (200.000 < 400.000) -> chọn VIP 400.000
        PricingSnapshot sale10 = voucherSnapshot("SALE10", VoucherType.PERCENT, BigDecimal.TEN, BigDecimal.valueOf(200_000), 2);
        assertVndEquals(400_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(4_000_000), true, 4, 0, sale10, checkIn
        ));

        // Voucher == VIP (400.000 == 400.000) -> chọn VIP 400.000
        PricingSnapshot off400 = voucherSnapshot("OFF400K", VoucherType.FIXED, BigDecimal.valueOf(400_000), null, 1);
        assertVndEquals(400_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(4_000_000), true, 4, 0, off400, checkIn
        ));
    }

    @Test
    @DisplayName("BR-43: Cắt trần không vượt roomCharge (FIXED > roomCharge và FIXED == roomCharge)")
    void capAtRoomCharge() {
        PricingSnapshot off1m = voucherSnapshot("OFF1M", VoucherType.FIXED, BigDecimal.valueOf(1_000_000), null, 1);

        // FIXED > roomCharge (1.000.000 > 600.000 -> 600.000)
        assertVndEquals(600_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(600_000), false, 1, 0, off1m, checkIn
        ));

        // FIXED == roomCharge (1.000.000 == 1.000.000 -> 1.000.000)
        assertVndEquals(1_000_000, selector.selectBestDiscount(
            BookingType.NIGHTLY, BigDecimal.valueOf(1_000_000), false, 1, 0, off1m, checkIn
        ));
    }

    @Test
    @DisplayName("BR-44: Snapshot chứa voucher sai cấu hình ném InvalidVoucherException(INVALID_VOUCHER)")
    void invalidSnapshotVoucher_throwsInvalidVoucherException() {
        PricingSnapshot badSnap = voucherSnapshot("BAD", VoucherType.FIXED, BigDecimal.ZERO, null, 1);
        InvalidVoucherException ex = assertThrows(InvalidVoucherException.class, () ->
            selector.selectBestDiscount(BookingType.NIGHTLY, BigDecimal.valueOf(1_000_000), false, 1, 0, badSnap, checkIn)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, ex.getErrorCode());
    }
}
