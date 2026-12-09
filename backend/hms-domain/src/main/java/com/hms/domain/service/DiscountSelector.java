package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.VoucherType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

public class DiscountSelector {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);                  // BR-40, BR-41
    private static final int VIP_MIN_NIGHTS_EXCLUSIVE = 3;                              // BR-41
    private static final BigDecimal VIP_DISCOUNT_RATE_PERCENT = BigDecimal.valueOf(10); // BR-41

    private final VoucherValidator voucherValidator;

    public DiscountSelector() {
        this(new VoucherValidator());
    }

    public DiscountSelector(VoucherValidator voucherValidator) {
        this.voucherValidator = Objects.requireNonNull(voucherValidator, "VoucherValidator không được null");
    }

    @Requirement({"BR-04", "BR-40", "BR-41", "BR-42", "BR-43"})
    public BigDecimal selectBestDiscount(
        BookingType type,
        BigDecimal roomCharge,
        boolean isVip,
        int nights,
        int holidayNights,
        PricingSnapshot snap,
        LocalDate checkIn
    ) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        Objects.requireNonNull(roomCharge, "Tiền phòng không được null");
        Objects.requireNonNull(snap, "PricingSnapshot không được null");
        Objects.requireNonNull(checkIn, "Ngày nhận phòng không được null");

        // TODO(OPEN-18): Chữ ký 7 tham số nhận thêm LocalDate checkIn để kiểm tra điều kiện BR-40 qua VoucherValidator
        // 1. Tính giảm giá từ Voucher (BR-40, OPEN-10: ủy quyền kiểm tra điều kiện cho VoucherValidator)
        BigDecimal voucherDiscount = BigDecimal.ZERO;
        if (voucherValidator.isApplicable(snap, type, checkIn, nights, holidayNights)) {
            if (snap.voucherType() == VoucherType.PERCENT) {
                // BR-40, BR-50 bước 4: voucherDiscount = R(roomCharge * phần trăm)
                voucherDiscount = Money.round(roomCharge.multiply(snap.voucherValue()).divide(HUNDRED));
                if (snap.voucherMaxDiscount() != null && voucherDiscount.compareTo(snap.voucherMaxDiscount()) > 0) { // BR-40: mốc đóng (cắt trần maxDiscount)
                    voucherDiscount = snap.voucherMaxDiscount();
                }
            } else {
                // FIXED: giá trị cố định (số nguyên VNĐ)
                voucherDiscount = snap.voucherValue();
            }
        }

        // 2. Tính ưu đãi VIP (BR-41, OPEN-10: NIGHTLY, isVip, nights > 3, holidayNights == 0)
        BigDecimal vipDiscount = BigDecimal.ZERO;
        if (type == BookingType.NIGHTLY
                && isVip
                && nights > VIP_MIN_NIGHTS_EXCLUSIVE // BR-41: mốc mở (số đêm > 3)
                && holidayNights == 0) {             // BR-41: mốc đóng (0 đêm ngày lễ)
            // BR-41, BR-50 bước 4: vipDiscount = R(10% * roomCharge)
            vipDiscount = Money.round(roomCharge.multiply(VIP_DISCOUNT_RATE_PERCENT).divide(HUNDRED));
        }

        // 3. Chọn đúng một ưu đãi lớn hơn; bằng nhau lấy ưu đãi VIP (BR-42)
        BigDecimal selectedDiscount;
        if (vipDiscount.compareTo(voucherDiscount) >= 0) { // BR-42: mốc đóng (vipDiscount >= voucherDiscount chọn VIP)
            selectedDiscount = vipDiscount;
        } else {
            selectedDiscount = voucherDiscount;
        }

        // 4. Giảm giá không vượt quá roomCharge (BR-43: discount = min(selectedDiscount, roomCharge))
        if (selectedDiscount.compareTo(roomCharge) > 0) { // BR-43: mốc đóng (cắt trần <= roomCharge)
            return roomCharge;
        }
        return selectedDiscount;
    }
}
