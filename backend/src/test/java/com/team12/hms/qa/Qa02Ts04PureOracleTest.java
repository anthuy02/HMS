package com.team12.hms.qa;

import com.hms.domain.model.BookingType;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.VoucherType;
import com.hms.domain.service.BillingService;
import com.hms.domain.service.DiscountSelector;
import com.hms.domain.service.HolidayCalendar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA-02 (vòng sửa 1, QA02-F01): sáu ca lớp thuần chạy đúng cặp input/expected của RTM.
 * Expected chép từ cột {@code expected} của {@code e2e-tests/qa/RTM.csv}; dữ liệu nền từ Phụ lục BR v1.2
 * (STANDARD 600.000, DELUXE 1.000.000; SALE10 PERCENT 10% trần 200.000, minNights 2;
 * OFF300K FIXED 300.000, minNights 1; ngày lễ 01/01, 30/04, 01/05, 02/09).
 * Không tự tính lại số tiền bằng lớp của SUT: lớp SUT chỉ là đối tượng được kiểm.
 */
class Qa02Ts04PureOracleTest {

    private static final Set<MonthDay> BR_HOLIDAYS = Set.of(
            MonthDay.of(1, 1), MonthDay.of(4, 30), MonthDay.of(5, 1), MonthDay.of(9, 2));
    /** Ngày nhận phòng không có đêm lễ, nằm trong hiệu lực SALE10/OFF300K (01/01/2026–31/12/2026). */
    private static final LocalDate PLAIN_CHECK_IN = LocalDate.of(2026, 6, 10);

    private final BillingService billing = new BillingService();
    private final DiscountSelector selector = new DiscountSelector();
    private final HolidayCalendar calendar = new HolidayCalendar();

    @ParameterizedTest(name = "TS04-BR04-04: giá {0}, {1} giờ -> {2}")
    @DisplayName("TS04-BR04-04 (BR-04): tiền phòng HOURLY theo RTM")
    @CsvSource({
            "800000, 1, 240000",
            "800000, 3, 240000",
            "800000, 4, 320000",
            "800000, 10, 800000",
            "1234565, 1, 370370"
    })
    void ts04_br04_04_hourlyRoomChargeRtmPairs(long rate, int hours, long expected) {
        assertThat(billing.calcRoomCharge(BookingType.HOURLY, 0, hours, BigDecimal.valueOf(rate)))
                .isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @ParameterizedTest(name = "TS04-BR30-01: SUITE 2 đêm, {0} người lớn -> {1}")
    @DisplayName("TS04-BR30-01 (BR-30): phụ thu người lớn thêm, SUITE NIGHTLY 2 đêm")
    @CsvSource({
            "2, 0",
            "3, 400000",
            "4, 800000"
    })
    void ts04_br30_01_extraAdultRtmPairs(int adults, long expected) {
        assertThat(billing.calcExtraAdultSurcharge(BookingType.NIGHTLY, adults, 2))
                .isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @ParameterizedTest(name = "TS04-BR33-01: STANDARD 2 đêm, check-in {0} -> {1}")
    @DisplayName("TS04-BR33-01 (BR-33): phụ thu ngày lễ STANDARD 600.000, 2 đêm")
    @CsvSource({
            "2026-04-28, 0",
            "2026-04-29, 120000",
            "2026-04-30, 240000",
            "2026-12-31, 120000"
    })
    void ts04_br33_01_holidaySurchargeRtmPairs(LocalDate checkIn, long expected) {
        int holidayNights = calendar.countHolidayNights(checkIn, checkIn.plusDays(2), BR_HOLIDAYS);
        assertThat(billing.calcHolidaySurcharge(BookingType.NIGHTLY, holidayNights, BigDecimal.valueOf(600_000)))
                .isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @ParameterizedTest(name = "TS04-BR40-03: giá {0}, {1} đêm, SALE10 -> {2}")
    @DisplayName("TS04-BR40-03 (BR-40): SALE10 trần 200.000 trên STANDARD 2 đêm và DELUXE 3 đêm")
    @CsvSource({
            "600000, 2, 120000",
            "1000000, 3, 200000"
    })
    void ts04_br40_03_sale10CapRtmPairs(long rate, int nights, long expected) {
        BigDecimal roomCharge = BigDecimal.valueOf(rate * nights);
        assertThat(selector.selectBestDiscount(BookingType.NIGHTLY, roomCharge, false, nights, 0, sale10(), PLAIN_CHECK_IN))
                .isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @ParameterizedTest(name = "TS04-BR41-01: VIP={0}, {1} đêm, {2} đêm lễ -> {3}")
    @DisplayName("TS04-BR41-01 (BR-41): ưu đãi VIP trên STANDARD 600.000")
    @CsvSource({
            "true, 3, 0, 0",
            "true, 4, 0, 240000",
            "false, 4, 0, 0",
            "true, 4, 1, 0"
    })
    void ts04_br41_01_vipDiscountRtmPairs(boolean vip, int nights, int holidayNights, long expected) {
        BigDecimal roomCharge = BigDecimal.valueOf(600_000L * nights);
        assertThat(selector.selectBestDiscount(BookingType.NIGHTLY, roomCharge, vip, nights, holidayNights, noVoucher(), PLAIN_CHECK_IN))
                .isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @ParameterizedTest(name = "TS04-BR42-01: VIP, {0} đêm + {1} -> {2}")
    @DisplayName("TS04-BR42-01 (BR-42): VIP STANDARD so với voucher, không cộng dồn")
    @CsvSource({
            "4, SALE10, 240000",
            "4, OFF300K, 300000",
            "5, OFF300K, 300000"
    })
    void ts04_br42_01_vipVersusVoucherRtmPairs(int nights, String voucher, long expected) {
        BigDecimal roomCharge = BigDecimal.valueOf(600_000L * nights);
        PricingSnapshot snap = "SALE10".equals(voucher) ? sale10() : off300k();
        assertThat(selector.selectBestDiscount(BookingType.NIGHTLY, roomCharge, true, nights, 0, snap, PLAIN_CHECK_IN))
                .isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    private static PricingSnapshot sale10() {
        return voucher("SALE10", VoucherType.PERCENT, BigDecimal.TEN, BigDecimal.valueOf(200_000), 2);
    }

    private static PricingSnapshot off300k() {
        return voucher("OFF300K", VoucherType.FIXED, BigDecimal.valueOf(300_000), null, 1);
    }

    private static PricingSnapshot voucher(String code, VoucherType type, BigDecimal value, BigDecimal maxDiscount, int minNights) {
        return new PricingSnapshot(
                BigDecimal.valueOf(600_000), Set.of(),
                code, type, value, maxDiscount, minNights,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
                BigDecimal.valueOf(30), BigDecimal.valueOf(5), BigDecimal.valueOf(10));
    }

    private static PricingSnapshot noVoucher() {
        return new PricingSnapshot(
                BigDecimal.valueOf(600_000), Set.of(),
                null, null, null, null, null, null, null,
                BigDecimal.valueOf(30), BigDecimal.valueOf(5), BigDecimal.valueOf(10));
    }
}
