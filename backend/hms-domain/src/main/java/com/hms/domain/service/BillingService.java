package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ServiceChargeLine;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

public class BillingService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);                               // BR-50

    private static final int HOURLY_BASE_HOURS = 3;                                                  // BR-04
    private static final BigDecimal HOURLY_BASE_RATE_PERCENT = BigDecimal.valueOf(30);               // BR-04
    private static final BigDecimal HOURLY_EXTRA_HOUR_RATE_PERCENT = BigDecimal.valueOf(10);         // BR-04

    private static final LocalTime STANDARD_CHECK_IN_TIME = LocalTime.of(14, 0);                     // BR-01, BR-10
    private static final LocalTime EARLY_CHECK_IN_TIER_30_TIME = LocalTime.of(12, 0);                // BR-10
    private static final LocalTime EARLY_CHECK_IN_TIER_50_TIME = LocalTime.of(6, 0);                 // BR-10

    private static final LocalTime STANDARD_CHECK_OUT_TIME = LocalTime.of(12, 0);                    // BR-01, BR-11
    private static final LocalTime LATE_CHECK_OUT_TIER_30_END_TIME = LocalTime.of(15, 0);            // BR-11
    private static final LocalTime LATE_CHECK_OUT_TIER_50_END_TIME = LocalTime.of(18, 0);            // BR-11

    private static final BigDecimal SURCHARGE_RATE_0_PERCENT = BigDecimal.ZERO;                      // BR-10, BR-11
    private static final BigDecimal SURCHARGE_RATE_30_PERCENT = BigDecimal.valueOf(30);              // BR-10, BR-11
    private static final BigDecimal SURCHARGE_RATE_50_PERCENT = BigDecimal.valueOf(50);              // BR-10, BR-11
    private static final BigDecimal SURCHARGE_RATE_100_PERCENT = BigDecimal.valueOf(100);            // BR-10, BR-11

    private static final int INCLUDED_ADULTS_PER_ROOM = 2;                                           // BR-30
    private static final BigDecimal EXTRA_ADULT_FEE_PER_NIGHT = BigDecimal.valueOf(200_000);         // BR-30
    private static final BigDecimal EXTRA_CHILD_6_TO_11_FEE_PER_NIGHT = BigDecimal.valueOf(100_000); // BR-31

    private static final BigDecimal HOLIDAY_SURCHARGE_RATE_PERCENT = BigDecimal.valueOf(20);         // BR-33

    private final DiscountSelector discountSelector;

    public BillingService() {
        this(new DiscountSelector());
    }

    public BillingService(DiscountSelector discountSelector) {
        this.discountSelector = Objects.requireNonNull(discountSelector, "DiscountSelector không được null");
    }

    @Requirement({"BR-02", "BR-04"})
    public BigDecimal calcRoomCharge(BookingType type, int nights, int hours, BigDecimal nightlyRate) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        Objects.requireNonNull(nightlyRate, "Giá đêm không được null");
        if (type == BookingType.NIGHTLY) {
            // BR-02, BR-50 bước 1: NIGHTLY roomCharge = số đêm * nightlyRate (số nguyên, không làm tròn)
            return nightlyRate.multiply(BigDecimal.valueOf(nights));
        } else {
            // BR-04, BR-50 bước 1: HOURLY roomCharge = R(nightlyRate * tỷ lệ BR-04)
            return calcHourlyCharge(hours, nightlyRate);
        }
    }

    @Requirement({"BR-04"})
    public BigDecimal calcHourlyCharge(int hours, BigDecimal nightlyRate) {
        Objects.requireNonNull(nightlyRate, "Giá đêm không được null");
        // OPEN-9, Q5: Giả định hours đã qua StayValidator.validateHourly (1..10), không kiểm tra lại miền 1..10
        BigDecimal ratePercent;
        if (hours <= HOURLY_BASE_HOURS) { // BR-04: mốc đóng (1 đến 3 giờ = 30%)
            ratePercent = HOURLY_BASE_RATE_PERCENT;
        } else { // BR-04: mốc mở (từ giờ thứ 4, mỗi giờ thêm +10%)
            int extraHours = hours - HOURLY_BASE_HOURS;
            ratePercent = HOURLY_BASE_RATE_PERCENT.add(
                HOURLY_EXTRA_HOUR_RATE_PERCENT.multiply(BigDecimal.valueOf(extraHours))
            );
        }
        // BR-04, BR-50 bước 1: Điểm làm tròn R cho HOURLY roomCharge
        return Money.round(nightlyRate.multiply(ratePercent).divide(HUNDRED));
    }

    @Requirement({"BR-20"})
    public BigDecimal calcDepositRequired(BigDecimal roomCharge, BigDecimal depositRatePercent) {
        Objects.requireNonNull(roomCharge, "Tiền phòng không được null");
        Objects.requireNonNull(depositRatePercent, "Tỷ lệ cọc không được null");
        // BR-20: Điểm làm tròn R cho depositRequired (áp dụng cả NIGHTLY và HOURLY)
        return Money.round(roomCharge.multiply(depositRatePercent).divide(HUNDRED));
    }

    @Requirement({"BR-04", "BR-10"})
    public BigDecimal calcEarlyCheckInSurcharge(
        BookingType type,
        LocalDate checkInDate,
        Instant actualCheckIn,
        ZoneId zone,
        BigDecimal nightlyRate
    ) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        Objects.requireNonNull(checkInDate, "Ngày nhận phòng không được null");
        Objects.requireNonNull(actualCheckIn, "Thời điểm nhận phòng thực tế không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        Objects.requireNonNull(nightlyRate, "Giá đêm không được null");

        if (type == BookingType.HOURLY) { // BR-04: Gói trọn HOURLY không áp phụ thu nhận phòng sớm BR-10
            return BigDecimal.ZERO;
        }

        // TODO(OPEN-16): So sánh thời điểm actualCheckIn với các mốc giờ trên ngày checkInDate theo múi giờ nghiệp vụ
        Instant cutoff14 = ZonedDateTime.of(checkInDate, STANDARD_CHECK_IN_TIME, zone).toInstant();
        Instant cutoff12 = ZonedDateTime.of(checkInDate, EARLY_CHECK_IN_TIER_30_TIME, zone).toInstant();
        Instant cutoff06 = ZonedDateTime.of(checkInDate, EARLY_CHECK_IN_TIER_50_TIME, zone).toInstant();

        BigDecimal ratePercent;
        if (!actualCheckIn.isBefore(cutoff14)) { // BR-10: mốc đóng (t >= 14:00 ngày checkIn -> 0%)
            ratePercent = SURCHARGE_RATE_0_PERCENT;
        } else if (!actualCheckIn.isBefore(cutoff12)) { // BR-10: mốc đóng dưới, mở trên (12:00 <= t < 14:00 -> 30%)
            ratePercent = SURCHARGE_RATE_30_PERCENT;
        } else if (!actualCheckIn.isBefore(cutoff06)) { // BR-10: mốc đóng dưới, mở trên (06:00 <= t < 12:00 -> 50%)
            ratePercent = SURCHARGE_RATE_50_PERCENT;
        } else { // BR-10: mốc mở (t < 06:00 -> 100%)
            ratePercent = SURCHARGE_RATE_100_PERCENT;
        }

        // BR-10, BR-50 bước 3: Điểm làm tròn R cho earlyCheckInSurcharge
        return Money.round(nightlyRate.multiply(ratePercent).divide(HUNDRED));
    }

    @Requirement({"BR-04", "BR-11"})
    public BigDecimal calcLateCheckOutSurcharge(
        BookingType type,
        LocalDate checkOutDate,
        Instant actualCheckOut,
        ZoneId zone,
        BigDecimal nightlyRate
    ) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        Objects.requireNonNull(checkOutDate, "Ngày trả phòng không được null");
        Objects.requireNonNull(actualCheckOut, "Thời điểm trả phòng thực tế không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");
        Objects.requireNonNull(nightlyRate, "Giá đêm không được null");

        // TODO(OPEN-2): Overstay HOURLY chưa có phụ thu; trả 0 cho HOURLY theo BR-04
        if (type == BookingType.HOURLY) {
            return BigDecimal.ZERO;
        }

        // TODO(OPEN-1), TODO(OPEN-17): So sánh với các mốc giờ trên ngày checkOutDate; quá 18:00 ngày cuối (kể cả qua ngày sau) áp 100% một lần
        Instant cutoff12 = ZonedDateTime.of(checkOutDate, STANDARD_CHECK_OUT_TIME, zone).toInstant();
        Instant cutoff15 = ZonedDateTime.of(checkOutDate, LATE_CHECK_OUT_TIER_30_END_TIME, zone).toInstant();
        Instant cutoff18 = ZonedDateTime.of(checkOutDate, LATE_CHECK_OUT_TIER_50_END_TIME, zone).toInstant();

        BigDecimal ratePercent;
        if (!actualCheckOut.isAfter(cutoff12)) { // BR-11: mốc đóng (t <= 12:00 ngày checkOut -> 0%)
            ratePercent = SURCHARGE_RATE_0_PERCENT;
        } else if (!actualCheckOut.isAfter(cutoff15)) { // BR-11: mốc mở dưới, đóng trên (12:00 < t <= 15:00 -> 30%)
            ratePercent = SURCHARGE_RATE_30_PERCENT;
        } else if (!actualCheckOut.isAfter(cutoff18)) { // BR-11: mốc mở dưới, đóng trên (15:00 < t <= 18:00 -> 50%)
            ratePercent = SURCHARGE_RATE_50_PERCENT;
        } else { // BR-11: mốc mở (t > 18:00 ngày checkOut -> 100%)
            ratePercent = SURCHARGE_RATE_100_PERCENT;
        }

        // BR-11, BR-50 bước 3: Điểm làm tròn R cho lateCheckOutSurcharge
        return Money.round(nightlyRate.multiply(ratePercent).divide(HUNDRED));
    }

    @Requirement({"BR-04", "BR-30"})
    public BigDecimal calcExtraAdultSurcharge(BookingType type, int adults, int nights) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        if (type == BookingType.HOURLY) { // BR-04: Gói trọn HOURLY không áp phụ thu người lớn BR-30
            return BigDecimal.ZERO;
        }
        if (adults <= INCLUDED_ADULTS_PER_ROOM) { // BR-30: mốc đóng (2 người lớn đã gồm trong giá)
            return BigDecimal.ZERO;
        }
        int extraAdults = adults - INCLUDED_ADULTS_PER_ROOM;
        // BR-30, BR-50 bước 3: Số nguyên, không làm tròn
        return EXTRA_ADULT_FEE_PER_NIGHT
            .multiply(BigDecimal.valueOf(extraAdults))
            .multiply(BigDecimal.valueOf(nights));
    }

    @Requirement({"BR-04", "BR-31"})
    public BigDecimal calcExtraChildSurcharge(BookingType type, int child6to11, int nights) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        if (type == BookingType.HOURLY) { // BR-04: Gói trọn HOURLY không áp phụ thu trẻ em BR-31
            return BigDecimal.ZERO;
        }
        // BR-31, BR-50 bước 3: Số nguyên, không làm tròn (child6to11 == 0 tự trả 0)
        return EXTRA_CHILD_6_TO_11_FEE_PER_NIGHT
            .multiply(BigDecimal.valueOf(child6to11))
            .multiply(BigDecimal.valueOf(nights));
    }

    @Requirement({"BR-04", "BR-33"})
    public BigDecimal calcHolidaySurcharge(BookingType type, int holidayNights, BigDecimal nightlyRate) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        Objects.requireNonNull(nightlyRate, "Giá đêm không được null");
        if (type == BookingType.HOURLY) { // BR-04: Gói trọn HOURLY không áp phụ thu ngày lễ BR-33
            return BigDecimal.ZERO;
        }
        // BR-33, BR-50 bước 2: Điểm làm tròn R cho holiday = R(số đêm lễ * nightlyRate * 20%)
        return Money.round(
            nightlyRate
                .multiply(BigDecimal.valueOf(holidayNights))
                .multiply(HOLIDAY_SURCHARGE_RATE_PERCENT)
                .divide(HUNDRED)
        );
    }

    @Requirement({"BR-50", "BR-51", "BR-52", "BR-53", "BR-55"})
    public InvoiceDraft calculateInvoice(
        Reservation res,
        List<ServiceChargeLine> services,
        Instant checkOutTime,
        ZoneId zone
    ) {
        Objects.requireNonNull(res, "Reservation không được null");
        Objects.requireNonNull(services, "Danh sách dịch vụ không được null");
        Objects.requireNonNull(checkOutTime, "Thời điểm trả phòng không được null");
        Objects.requireNonNull(zone, "Múi giờ không được null");

        BookingType type = res.getBookingType();
        PricingSnapshot snap = res.getSnapshot();
        BigDecimal nightlyRate = snap.nightlyRate();
        int nights = 0;
        int hours = 0;
        if (type == BookingType.NIGHTLY) {
            nights = (int) ChronoUnit.DAYS.between(res.getCheckInDate(), res.getCheckOutDate());
        } else {
            // HOURLY (BookingType chỉ có NIGHTLY, HOURLY)
            hours = res.getHourlyDurationHours();
        }
        int holidayNights = snap.holidayDatesInStay().size(); // D6, BR-55, TODO(OPEN-4): lấy từ snapshot

        // BR-50 bước 1: roomCharge = số đêm * nightlyRate (NIGHTLY) hoặc R(nightlyRate * tỷ lệ BR-04) (HOURLY)
        BigDecimal roomCharge = calcRoomCharge(type, nights, hours, nightlyRate);

        // BR-50 bước 2: holiday = R(số đêm lễ * nightlyRate * 20%)
        BigDecimal holiday = calcHolidaySurcharge(type, holidayNights, nightlyRate);

        // BR-50 bước 3: Phụ thu mỗi khoản một dòng riêng (early = R, late = R, extraAdult nguyên, extraChild nguyên)
        BigDecimal early = calcEarlyCheckInSurcharge(type, res.getCheckInDate(), res.getActualCheckInTime(), zone, nightlyRate);
        BigDecimal late = calcLateCheckOutSurcharge(type, res.getCheckOutDate(), checkOutTime, zone, nightlyRate);
        BigDecimal extraAdult = calcExtraAdultSurcharge(type, res.getAdultCount(), nights);
        BigDecimal extraChild = calcExtraChildSurcharge(type, res.getChild6To11Count(), nights);

        // BR-50 bước 4: discount = chọn theo BR-40 đến BR-43 (vipDiscount = R, voucherDiscount PERCENT = R)
        BigDecimal discount = discountSelector.selectBestDiscount(type, roomCharge, res.isVipGuest(), nights, holidayNights, snap, res.getCheckInDate());

        // BR-50 bước 5: serviceFeeBase = roomCharge - discount + holiday + early + late + extraAdult + extraChild (tổng nguyên, BR-53 không làm tròn)
        BigDecimal serviceFeeBase = roomCharge.subtract(discount).add(holiday).add(early).add(late).add(extraAdult).add(extraChild);

        // BR-50 bước 6: serviceFee = R(serviceFeeRatePercent * serviceFeeBase) (BR-51, BR-55)
        BigDecimal serviceFee = Money.round(serviceFeeBase.multiply(snap.serviceFeeRatePercent()).divide(HUNDRED));

        // BR-50 bước 7: services = tổng dòng minibar + giặt ủi + hư hao (số nguyên, BR-53 không làm tròn)
        BigDecimal extraServicesTotal = sumServiceCharges(services);

        // BR-50 bước 8: taxable = serviceFeeBase + serviceFee + services (tổng nguyên, BR-53 không làm tròn)
        BigDecimal taxable = serviceFeeBase.add(serviceFee).add(extraServicesTotal);

        // BR-50 bước 9: vat = R(vatRatePercent * taxable) (BR-52, BR-55)
        BigDecimal vat = Money.round(taxable.multiply(snap.vatRatePercent()).divide(HUNDRED));

        // BR-50 bước 10: total = taxable + vat (tổng nguyên, BR-53 không làm tròn)
        BigDecimal total = taxable.add(vat);

        // BR-50 bước 11: amountDue = total - depositPaid (hiệu nguyên, BR-53 không làm tròn)
        BigDecimal amountDue = total.subtract(res.getDepositPaid());

        return new InvoiceDraft(
            res.getId(),
            roomCharge,
            holiday,
            early,
            late,
            extraAdult,
            extraChild,
            discount,
            serviceFeeBase,
            serviceFee,
            extraServicesTotal,
            taxable,
            vat,
            total,
            res.getDepositPaid(),
            amountDue
        );
    }

    private BigDecimal sumServiceCharges(List<ServiceChargeLine> services) {
        BigDecimal sum = BigDecimal.ZERO;
        for (ServiceChargeLine line : services) {
            sum = sum.add(line.getLineTotal());
        }
        return sum;
    }
}
