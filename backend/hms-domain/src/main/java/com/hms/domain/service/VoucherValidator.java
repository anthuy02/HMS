package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.exception.InvalidVoucherException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Voucher;

import java.time.LocalDate;
import java.util.Objects;

public class VoucherValidator {

    @Requirement({"BR-04", "BR-40", "BR-44"})
    public boolean isApplicable(PricingSnapshot snap, BookingType type, LocalDate checkIn, int nights, int holidayNights) {
        Objects.requireNonNull(snap, "PricingSnapshot không được null");
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        Objects.requireNonNull(checkIn, "Ngày nhận phòng không được null");

        if (snap.appliedVoucherCode() == null) { // BR-40: Đơn không gắn voucher
            return false;
        }

        // BR-44, OPEN-6: Kiểm tra dữ liệu voucher trong snapshot trước khi xét loại đơn (HOURLY mang voucher sai vẫn ném InvalidVoucherException)
        validateSnapshotVoucher(snap);

        if (type != BookingType.NIGHTLY) { // BR-04, BR-40: Voucher chỉ áp cho đơn NIGHTLY
            return false;
        }
        if (checkIn.isBefore(snap.voucherValidFrom())) { // BR-40: mốc đóng (validFrom <= checkIn)
            return false;
        }
        if (checkIn.isAfter(snap.voucherValidTo())) { // BR-40: mốc đóng (checkIn <= validTo)
            return false;
        }
        if (nights < snap.voucherMinNights()) { // BR-40: mốc đóng (nights >= minNights)
            return false;
        }
        // BR-40, OPEN-10: Kỳ lưu trú không có đêm ngày lễ (holidayNights == 0)
        return holidayNights == 0; // BR-40: mốc đóng (holidayNights == 0)
    }

    private void validateSnapshotVoucher(PricingSnapshot snap) {
        // TODO(OPEN-6): Dữ liệu voucher sai trong snapshot khi tính hóa đơn ném InvalidVoucherException (HTTP 422)
        if (snap.voucherType() == null
                || snap.voucherValue() == null
                || snap.voucherMinNights() == null
                || snap.voucherValidFrom() == null
                || snap.voucherValidTo() == null) {
            throw new InvalidVoucherException("Dữ liệu voucher trong snapshot bị thiếu trường bắt buộc");
        }
        try {
            Voucher.validateConfig(
                snap.appliedVoucherCode(),
                snap.voucherType(),
                snap.voucherValue(),
                snap.voucherMaxDiscount(),
                snap.voucherMinNights(),
                snap.voucherValidFrom(),
                snap.voucherValidTo()
            );
        } catch (InvalidConfigException ex) {
            throw new InvalidVoucherException(ex.getMessage());
        }
    }
}
