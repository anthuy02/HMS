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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoucherValidatorTest {

    private final VoucherValidator validator = new VoucherValidator();
    private final LocalDate validFrom = LocalDate.of(2026, 1, 1);
    private final LocalDate validTo = LocalDate.of(2026, 12, 31);

    private PricingSnapshot snapshotWithVoucher(
        String code,
        VoucherType type,
        BigDecimal value,
        BigDecimal maxDiscount,
        Integer minNights,
        LocalDate from,
        LocalDate to
    ) {
        return new PricingSnapshot(
            BigDecimal.valueOf(1_000_000),
            Set.of(),
            code,
            type,
            value,
            maxDiscount,
            minNights,
            from,
            to,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
    }

    private PricingSnapshot validSale10Snapshot() {
        return snapshotWithVoucher(
            "SALE10",
            VoucherType.PERCENT,
            BigDecimal.valueOf(10),
            BigDecimal.valueOf(200_000),
            2,
            validFrom,
            validTo
        );
    }

    @Test
    @DisplayName("BR-40: Đơn không gắn voucher (appliedVoucherCode = null) trả về false")
    void noVoucherAttached_returnsFalse() {
        PricingSnapshot snap = snapshotWithVoucher(null, null, null, null, null, null, null);
        assertFalse(validator.isApplicable(snap, BookingType.NIGHTLY, LocalDate.of(2026, 6, 1), 3, 0));
    }

    @Test
    @DisplayName("BR-40: Biên ngày hiệu lực validFrom - 1, validFrom, validTo, validTo + 1")
    void validDateBoundaries() {
        PricingSnapshot snap = validSale10Snapshot();
        assertFalse(validator.isApplicable(snap, BookingType.NIGHTLY, LocalDate.of(2025, 12, 31), 2, 0));
        assertTrue(validator.isApplicable(snap, BookingType.NIGHTLY, LocalDate.of(2026, 1, 1), 2, 0));
        assertTrue(validator.isApplicable(snap, BookingType.NIGHTLY, LocalDate.of(2026, 12, 31), 2, 0));
        assertFalse(validator.isApplicable(snap, BookingType.NIGHTLY, LocalDate.of(2027, 1, 1), 2, 0));
    }

    @Test
    @DisplayName("BR-40: Biên số đêm tối thiểu minNights - 1, minNights và đêm lễ")
    void minNightsAndHolidayBoundaries() {
        PricingSnapshot snap = validSale10Snapshot();
        assertFalse(validator.isApplicable(snap, BookingType.NIGHTLY, LocalDate.of(2026, 6, 1), 1, 0));
        assertTrue(validator.isApplicable(snap, BookingType.NIGHTLY, LocalDate.of(2026, 6, 1), 2, 0));
        assertFalse(validator.isApplicable(snap, BookingType.NIGHTLY, LocalDate.of(2026, 4, 30), 2, 1));
    }

    @Test
    @DisplayName("BR-04, BR-40: Đơn HOURLY gắn voucher hợp lệ trả về false")
    void hourlyWithValidVoucher_returnsFalse() {
        PricingSnapshot snap = validSale10Snapshot();
        assertFalse(validator.isApplicable(snap, BookingType.HOURLY, LocalDate.of(2026, 6, 1), 2, 0));
    }

    @Test
    @DisplayName("BR-44 (snapshot): appliedVoucherCode != null nhưng thiếu lần lượt từng trường bắt buộc -> InvalidVoucherException(INVALID_VOUCHER)")
    void snapshotMissingRequiredVoucherFields_throwsInvalidVoucherException() {
        LocalDate checkIn = LocalDate.of(2026, 6, 1);

        PricingSnapshot missingType = snapshotWithVoucher("SALE10", null, BigDecimal.TEN, null, 2, validFrom, validTo);
        InvalidVoucherException exType = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(missingType, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, exType.getErrorCode());

        PricingSnapshot missingValue = snapshotWithVoucher("SALE10", VoucherType.PERCENT, null, null, 2, validFrom, validTo);
        InvalidVoucherException exValue = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(missingValue, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, exValue.getErrorCode());

        PricingSnapshot missingMinNights = snapshotWithVoucher("SALE10", VoucherType.PERCENT, BigDecimal.TEN, null, null, validFrom, validTo);
        InvalidVoucherException exMinNights = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(missingMinNights, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, exMinNights.getErrorCode());

        PricingSnapshot missingValidFrom = snapshotWithVoucher("SALE10", VoucherType.PERCENT, BigDecimal.TEN, null, 2, null, validTo);
        InvalidVoucherException exValidFrom = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(missingValidFrom, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, exValidFrom.getErrorCode());

        PricingSnapshot missingValidTo = snapshotWithVoucher("SALE10", VoucherType.PERCENT, BigDecimal.TEN, null, 2, validFrom, null);
        InvalidVoucherException exValidTo = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(missingValidTo, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, exValidTo.getErrorCode());
    }

    @Test
    @DisplayName("BR-44 (snapshot): Dữ liệu voucher sai miền giá trị (PERCENT 100.01, FIXED 0, minNights 0, validFrom > validTo, FIXED có maxDiscount) -> InvalidVoucherException")
    void snapshotInvalidVoucherValues_throwsInvalidVoucherException() {
        LocalDate checkIn = LocalDate.of(2026, 6, 1);

        PricingSnapshot percentOver100 = snapshotWithVoucher("BAD1", VoucherType.PERCENT, new BigDecimal("100.01"), null, 1, validFrom, validTo);
        InvalidVoucherException ex1 = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(percentOver100, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, ex1.getErrorCode());

        PricingSnapshot fixedZero = snapshotWithVoucher("BAD2", VoucherType.FIXED, BigDecimal.ZERO, null, 1, validFrom, validTo);
        InvalidVoucherException ex2 = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(fixedZero, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, ex2.getErrorCode());

        PricingSnapshot minNightsZero = snapshotWithVoucher("BAD3", VoucherType.FIXED, BigDecimal.valueOf(100_000), null, 0, validFrom, validTo);
        InvalidVoucherException ex3 = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(minNightsZero, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, ex3.getErrorCode());

        PricingSnapshot invertedDates = snapshotWithVoucher("BAD4", VoucherType.FIXED, BigDecimal.valueOf(100_000), null, 1, validTo, validFrom);
        InvalidVoucherException ex4 = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(invertedDates, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, ex4.getErrorCode());

        PricingSnapshot fixedWithMaxDiscount = snapshotWithVoucher("BAD5", VoucherType.FIXED, BigDecimal.valueOf(300_000), BigDecimal.valueOf(100_000), 1, validFrom, validTo);
        InvalidVoucherException ex5 = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(fixedWithMaxDiscount, BookingType.NIGHTLY, checkIn, 2, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, ex5.getErrorCode());
    }

    @Test
    @DisplayName("BR-44 (snapshot): Đơn HOURLY mang snapshot voucher sai vẫn ném InvalidVoucherException(INVALID_VOUCHER)")
    void hourlyWithInvalidSnapshotVoucher_throwsInvalidVoucherException() {
        PricingSnapshot badHourly = snapshotWithVoucher("BAD", VoucherType.FIXED, BigDecimal.ZERO, null, 1, validFrom, validTo);
        InvalidVoucherException ex = assertThrows(InvalidVoucherException.class, () ->
            validator.isApplicable(badHourly, BookingType.HOURLY, LocalDate.of(2026, 6, 1), 0, 0)
        );
        assertEquals(ErrorCode.INVALID_VOUCHER, ex.getErrorCode());
    }
}
