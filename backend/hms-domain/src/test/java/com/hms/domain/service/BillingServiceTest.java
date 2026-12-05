package com.hms.domain.service;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.ChargeLineType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.model.VoucherType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BillingServiceTest {

    private static final ZoneId VN = BusinessZone.ZONE;

    private final BillingService billing = new BillingService();
    private final GuestInfo sampleGuest = new GuestInfo("Nguyen Van A", "0901234567", "a@example.com");

    private Instant vnTime(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, VN).toInstant();
    }

    private void assertVndEquals(long expected, BigDecimal actual, String field) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(actual),
            () -> field + ": expected " + expected + " VND but was " + actual);
    }

    private void assertDraftMatches(
        InvoiceDraft draft,
        UUID expectedReservationId,
        long roomCharge,
        long holidaySurcharge,
        long earlyCheckInSurcharge,
        long lateCheckOutSurcharge,
        long extraAdultSurcharge,
        long extraChildSurcharge,
        long discount,
        long serviceFeeBase,
        long serviceFee,
        long extraServicesTotal,
        long taxableAmount,
        long vatAmount,
        long totalAmount,
        long depositPaid,
        long amountDue
    ) {
        assertEquals(expectedReservationId, draft.reservationId());
        assertVndEquals(roomCharge, draft.roomCharge(), "roomCharge");
        assertVndEquals(holidaySurcharge, draft.holidaySurcharge(), "holidaySurcharge");
        assertVndEquals(earlyCheckInSurcharge, draft.earlyCheckInSurcharge(), "earlyCheckInSurcharge");
        assertVndEquals(lateCheckOutSurcharge, draft.lateCheckOutSurcharge(), "lateCheckOutSurcharge");
        assertVndEquals(extraAdultSurcharge, draft.extraAdultSurcharge(), "extraAdultSurcharge");
        assertVndEquals(extraChildSurcharge, draft.extraChildSurcharge(), "extraChildSurcharge");
        assertVndEquals(discount, draft.discount(), "discount");
        assertVndEquals(serviceFeeBase, draft.serviceFeeBase(), "serviceFeeBase");
        assertVndEquals(serviceFee, draft.serviceFee(), "serviceFee");
        assertVndEquals(extraServicesTotal, draft.extraServicesTotal(), "extraServicesTotal");
        assertVndEquals(taxableAmount, draft.taxableAmount(), "taxableAmount");
        assertVndEquals(vatAmount, draft.vatAmount(), "vatAmount");
        assertVndEquals(totalAmount, draft.totalAmount(), "totalAmount");
        assertVndEquals(depositPaid, draft.depositPaid(), "depositPaid");
        assertVndEquals(amountDue, draft.amountDue(), "amountDue");
    }

    private Reservation reconstituteNightly(
        UUID id,
        boolean vipGuest,
        int adults,
        int child6To11,
        LocalDate checkInDate,
        LocalDate checkOutDate,
        Instant actualCheckIn,
        long depositPaid,
        PricingSnapshot snapshot
    ) {
        return Reservation.reconstitute(
            id,
            BookingType.NIGHTLY,
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            ReservationStatus.CHECKED_IN,
            sampleGuest,
            vipGuest,
            adults,
            child6To11,
            0,
            checkInDate,
            checkOutDate,
            null,
            null,
            BigDecimal.valueOf(depositPaid),
            BigDecimal.valueOf(depositPaid),
            false,
            snapshot,
            vnTime(2026, 10, 1, 9, 0, 0),
            null,
            null,
            actualCheckIn,
            null,
            1L
        );
    }

    private Reservation reconstituteHourly(
        UUID id,
        LocalDate date,
        LocalTime startTime,
        int hours,
        Instant actualCheckIn,
        long depositPaid,
        PricingSnapshot snapshot
    ) {
        return Reservation.reconstitute(
            id,
            BookingType.HOURLY,
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            ReservationStatus.CHECKED_IN,
            sampleGuest,
            false,
            2,
            0,
            0,
            date,
            date,
            startTime,
            hours,
            BigDecimal.valueOf(depositPaid),
            BigDecimal.valueOf(depositPaid),
            false,
            snapshot,
            vnTime(2026, 10, 15, 9, 0, 0),
            null,
            null,
            actualCheckIn,
            null,
            1L
        );
    }

    @Test
    @DisplayName("BR-02: calcRoomCharge NIGHTLY biên 1 đêm và 30 đêm")
    void calcRoomCharge_nightlyBoundaries() {
        BigDecimal rate = BigDecimal.valueOf(1_000_000);
        assertVndEquals(1_000_000, billing.calcRoomCharge(BookingType.NIGHTLY, 1, 0, rate), "1 night");
        assertVndEquals(30_000_000, billing.calcRoomCharge(BookingType.NIGHTLY, 30, 0, rate), "30 nights");
    }

    @ParameterizedTest(name = "BR-04 (Q5): {0} giờ với giá đêm 1.000.000 -> {1} đ")
    @CsvSource({
        "1, 300000",
        "2, 300000",
        "3, 300000",
        "4, 400000",
        "5, 500000",
        "6, 600000",
        "7, 700000",
        "8, 800000",
        "9, 900000",
        "10, 1000000"
    })
    void calcHourlyCharge_allTenHours(int hours, long expected) {
        assertVndEquals(expected, billing.calcHourlyCharge(hours, BigDecimal.valueOf(1_000_000)), hours + "h");
    }

    @Test
    @DisplayName("BR-04: calcHourlyCharge biên 1, 3, 4, 10 giờ (800.000) và làm tròn R (.5)")
    void calcHourlyCharge_boundariesAndRounding() {
        BigDecimal rate800k = BigDecimal.valueOf(800_000);
        assertVndEquals(240_000, billing.calcRoomCharge(BookingType.HOURLY, 0, 1, rate800k), "1h");
        assertVndEquals(240_000, billing.calcRoomCharge(BookingType.HOURLY, 0, 3, rate800k), "3h");
        assertVndEquals(320_000, billing.calcRoomCharge(BookingType.HOURLY, 0, 4, rate800k), "4h");
        assertVndEquals(800_000, billing.calcRoomCharge(BookingType.HOURLY, 0, 10, rate800k), "10h");

        // Làm tròn R: 1.000.005 * 30% = 300.001,5 -> 300.002
        assertVndEquals(300_002, billing.calcHourlyCharge(1, BigDecimal.valueOf(1_000_005)), "rounding .5");
    }

    @Test
    @DisplayName("BR-10 (Q1 / OPEN-16): Phụ thu check-in sớm đủ 6 mốc biên, HOURLY = 0 và D2 sáng hôm sau = 0")
    void calcEarlyCheckInSurcharge_boundaries() {
        LocalDate checkInDate = LocalDate.of(2026, 10, 15);
        BigDecimal rate = BigDecimal.valueOf(1_000_000);

        assertVndEquals(1_000_000, billing.calcEarlyCheckInSurcharge(BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 15, 5, 59, 59), VN, rate), "05:59:59");
        assertVndEquals(500_000, billing.calcEarlyCheckInSurcharge(BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 15, 6, 0, 0), VN, rate), "06:00:00");
        assertVndEquals(500_000, billing.calcEarlyCheckInSurcharge(BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 15, 11, 59, 59), VN, rate), "11:59:59");
        assertVndEquals(300_000, billing.calcEarlyCheckInSurcharge(BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 15, 12, 0, 0), VN, rate), "12:00:00");
        assertVndEquals(300_000, billing.calcEarlyCheckInSurcharge(BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 15, 13, 59, 59), VN, rate), "13:59:59");
        assertVndEquals(0, billing.calcEarlyCheckInSurcharge(BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 15, 14, 0, 0), VN, rate), "14:00:00");

        // HOURLY gói trọn -> 0
        assertVndEquals(0, billing.calcEarlyCheckInSurcharge(BookingType.HOURLY, checkInDate, vnTime(2026, 10, 15, 8, 0, 0), VN, rate), "HOURLY");
        // D2 (BR-80): check-in lúc 11:00 sáng hôm sau (checkInDate + 1) -> 0%
        assertVndEquals(0, billing.calcEarlyCheckInSurcharge(BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 16, 11, 0, 0), VN, rate), "D2 next day 11:00");
    }

    @Test
    @DisplayName("BR-11 (Q2 / OPEN-17): Phụ thu check-out trễ đủ 6 mốc biên, HOURLY = 0, D3 sớm 1 ngày = 0 và qua ngày sau = 100%")
    void calcLateCheckOutSurcharge_boundaries() {
        LocalDate checkOutDate = LocalDate.of(2026, 10, 18);
        BigDecimal rate = BigDecimal.valueOf(1_000_000);

        assertVndEquals(0, billing.calcLateCheckOutSurcharge(BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 18, 12, 0, 0), VN, rate), "12:00:00");
        assertVndEquals(300_000, billing.calcLateCheckOutSurcharge(BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 18, 12, 0, 1), VN, rate), "12:00:01");
        assertVndEquals(300_000, billing.calcLateCheckOutSurcharge(BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 18, 15, 0, 0), VN, rate), "15:00:00");
        assertVndEquals(500_000, billing.calcLateCheckOutSurcharge(BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 18, 15, 0, 1), VN, rate), "15:00:01");
        assertVndEquals(500_000, billing.calcLateCheckOutSurcharge(BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 18, 18, 0, 0), VN, rate), "18:00:00");
        assertVndEquals(1_000_000, billing.calcLateCheckOutSurcharge(BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 18, 18, 0, 1), VN, rate), "18:00:01");

        // HOURLY (OPEN-2) -> 0
        assertVndEquals(0, billing.calcLateCheckOutSurcharge(BookingType.HOURLY, checkOutDate, vnTime(2026, 10, 18, 19, 0, 0), VN, rate), "HOURLY");
        // D3: trả phòng sớm 1 ngày lúc 15:00 -> 0
        assertVndEquals(0, billing.calcLateCheckOutSurcharge(BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 17, 15, 0, 0), VN, rate), "D3 early day");
        // D3: trả phòng qua ngày hôm sau lúc 10:00 -> 100% một lần
        assertVndEquals(1_000_000, billing.calcLateCheckOutSurcharge(BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 19, 10, 0, 0), VN, rate), "D3 next day");
    }

    @Test
    @DisplayName("BR-20: calcDepositRequired làm tròn .5 HALF_UP và áp dụng cho HOURLY")
    void calcDepositRequired_roundingAndHourly() {
        assertVndEquals(300_002, billing.calcDepositRequired(BigDecimal.valueOf(1_000_005), BigDecimal.valueOf(30)), "rounding .5");
        assertVndEquals(120_000, billing.calcDepositRequired(BigDecimal.valueOf(400_000), BigDecimal.valueOf(30)), "hourly 5h");
    }

    @Test
    @DisplayName("BR-30, BR-31, BR-33: Phụ thu người lớn, trẻ em 6-11 và đêm ngày lễ (NIGHTLY & HOURLY)")
    void extraPersonAndHolidaySurcharges() {
        // BR-30: 2, 3, 4 người lớn; HOURLY = 0
        assertVndEquals(0, billing.calcExtraAdultSurcharge(BookingType.NIGHTLY, 2, 3), "2 adults");
        assertVndEquals(600_000, billing.calcExtraAdultSurcharge(BookingType.NIGHTLY, 3, 3), "3 adults");
        assertVndEquals(1_200_000, billing.calcExtraAdultSurcharge(BookingType.NIGHTLY, 4, 3), "4 adults");
        assertVndEquals(0, billing.calcExtraAdultSurcharge(BookingType.HOURLY, 3, 1), "HOURLY adults");

        // BR-31: 0, 1 trẻ 6-11; HOURLY = 0
        assertVndEquals(0, billing.calcExtraChildSurcharge(BookingType.NIGHTLY, 0, 3), "0 child");
        assertVndEquals(300_000, billing.calcExtraChildSurcharge(BookingType.NIGHTLY, 1, 3), "1 child");
        assertVndEquals(0, billing.calcExtraChildSurcharge(BookingType.HOURLY, 1, 1), "HOURLY child");

        // BR-33: 0, 1, 3 đêm lễ; HOURLY = 0
        BigDecimal rate = BigDecimal.valueOf(1_000_000);
        assertVndEquals(0, billing.calcHolidaySurcharge(BookingType.NIGHTLY, 0, rate), "0 holiday");
        assertVndEquals(200_000, billing.calcHolidaySurcharge(BookingType.NIGHTLY, 1, rate), "1 holiday");
        assertVndEquals(600_000, billing.calcHolidaySurcharge(BookingType.NIGHTLY, 3, rate), "3 holidays");
        assertVndEquals(0, billing.calcHolidaySurcharge(BookingType.HOURLY, 1, rate), "HOURLY holiday");
    }

    @Test
    @DisplayName("BR-50 bước 2, 3, BR-53 (P3-F01): Điểm làm tròn R một lần (HALF_UP, scale 0) của early, late và holiday")
    void roundingPoints_earlyLateHoliday() {
        LocalDate checkInDate = LocalDate.of(2026, 10, 15);
        LocalDate checkOutDate = LocalDate.of(2026, 10, 18);
        BigDecimal rate5 = BigDecimal.valueOf(1_000_005);

        // Ca 1: early bậc 30% -> 1.000.005 * 30% = 300.001,5 -> 300.002
        BigDecimal early30 = billing.calcEarlyCheckInSurcharge(
            BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 15, 12, 0, 0), VN, rate5
        );
        assertVndEquals(300_002, early30, "early 30% rounding .5");
        assertEquals(0, early30.scale(), "early 30% scale");

        // Ca 2: early bậc 50% -> 1.000.005 * 50% = 500.002,5 -> 500.003
        BigDecimal early50 = billing.calcEarlyCheckInSurcharge(
            BookingType.NIGHTLY, checkInDate, vnTime(2026, 10, 15, 6, 0, 0), VN, rate5
        );
        assertVndEquals(500_003, early50, "early 50% rounding .5");
        assertEquals(0, early50.scale(), "early 50% scale");

        // Ca 3: late bậc 30% -> 1.000.005 * 30% = 300.001,5 -> 300.002
        BigDecimal late30 = billing.calcLateCheckOutSurcharge(
            BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 18, 12, 0, 1), VN, rate5
        );
        assertVndEquals(300_002, late30, "late 30% rounding .5");
        assertEquals(0, late30.scale(), "late 30% scale");

        // Ca 4: late bậc 50% -> 1.000.005 * 50% = 500.002,5 -> 500.003
        BigDecimal late50 = billing.calcLateCheckOutSurcharge(
            BookingType.NIGHTLY, checkOutDate, vnTime(2026, 10, 18, 15, 0, 1), VN, rate5
        );
        assertVndEquals(500_003, late50, "late 50% rounding .5");
        assertEquals(0, late50.scale(), "late 50% scale");

        // Ca 5: holiday 3 đêm * 1.000.003 * 20% = 600.001,8 -> 600.002 (làm tròn 1 lần trên tổng, không phải 600.003)
        BigDecimal holiday3 = billing.calcHolidaySurcharge(BookingType.NIGHTLY, 3, BigDecimal.valueOf(1_000_003));
        assertVndEquals(600_002, holiday3, "holiday 3 nights rounding .8");
        assertEquals(0, holiday3.scale(), "holiday 3 nights scale");

        // Ca 6: holiday 1 đêm * 1.000.001 * 20% = 200.000,2 -> 200.000 (scale 0)
        BigDecimal holiday1 = billing.calcHolidaySurcharge(BookingType.NIGHTLY, 1, BigDecimal.valueOf(1_000_001));
        assertVndEquals(200_000, holiday1, "holiday 1 night rounding .2");
        assertEquals(0, holiday1.scale(), "holiday 1 night scale");
    }

    @Test
    @DisplayName("BR-50: Ví dụ A (amountDue > 0, SALE10, late 30%, 1 trẻ 8 tuổi, minibar + giặt ủi)")
    void calculateInvoice_exampleA() {
        UUID resId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(1_000_000),
            Set.of(),
            "SALE10",
            VoucherType.PERCENT,
            BigDecimal.valueOf(10),
            BigDecimal.valueOf(200_000),
            2,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 12, 31),
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Reservation res = reconstituteNightly(
            resId, false, 2, 1,
            LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 18),
            vnTime(2026, 10, 15, 14, 0, 0), 900_000, snap
        );
        List<ServiceChargeLine> services = List.of(
            ServiceChargeLine.create(UUID.randomUUID(), resId, actorId, ChargeLineType.MINIBAR, "MB05", 2, BigDecimal.valueOf(50_000), null),
            ServiceChargeLine.create(UUID.randomUUID(), resId, actorId, ChargeLineType.LAUNDRY, "LD01", 4, BigDecimal.valueOf(25_000), null)
        );

        InvoiceDraft draft = billing.calculateInvoice(res, services, vnTime(2026, 10, 18, 14, 0, 0), VN);
        assertDraftMatches(
            draft, resId,
            3_000_000, 0, 0, 300_000, 0, 300_000,
            200_000, 3_400_000, 170_000, 200_000, 3_770_000,
            377_000, 4_147_000, 900_000, 3_247_000
        );
    }

    @Test
    @DisplayName("BR-50: Ví dụ B (amountDue = 0, voucher FIXED 570.000)")
    void calculateInvoice_exampleB() {
        UUID resId = UUID.randomUUID();
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(770_000),
            Set.of(),
            "OFF570K",
            VoucherType.FIXED,
            BigDecimal.valueOf(570_000),
            null,
            1,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 12, 31),
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Reservation res = reconstituteNightly(
            resId, false, 2, 0,
            LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 16),
            vnTime(2026, 10, 15, 14, 0, 0), 231_000, snap
        );

        InvoiceDraft draft = billing.calculateInvoice(res, List.of(), vnTime(2026, 10, 16, 12, 0, 0), VN);
        assertDraftMatches(
            draft, resId,
            770_000, 0, 0, 0, 0, 0,
            570_000, 200_000, 10_000, 0, 210_000,
            21_000, 231_000, 231_000, 0
        );
    }

    @Test
    @DisplayName("BR-50: Ví dụ C (amountDue < 0, hoàn 300.000, voucher FIXED 1.000.000 bằng roomCharge)")
    void calculateInvoice_exampleC() {
        UUID resId = UUID.randomUUID();
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(1_000_000),
            Set.of(),
            "OFF1000K",
            VoucherType.FIXED,
            BigDecimal.valueOf(1_000_000),
            null,
            1,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 12, 31),
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Reservation res = reconstituteNightly(
            resId, false, 2, 0,
            LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 16),
            vnTime(2026, 10, 15, 14, 0, 0), 300_000, snap
        );

        InvoiceDraft draft = billing.calculateInvoice(res, List.of(), vnTime(2026, 10, 16, 12, 0, 0), VN);
        assertDraftMatches(
            draft, resId,
            1_000_000, 0, 0, 0, 0, 0,
            1_000_000, 0, 0, 0, 0,
            0, 0, 300_000, -300_000
        );
    }

    @Test
    @DisplayName("BR-50, BR-51, BR-53: Ví dụ D (làm tròn từng dòng cho total 1.425.929, không phải 1.425.928)")
    void calculateInvoice_exampleD() {
        UUID resId = UUID.randomUUID();
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(1_234_570),
            Set.of(),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Reservation res = reconstituteNightly(
            resId, false, 2, 0,
            LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 16),
            vnTime(2026, 10, 15, 14, 0, 0), 370_371, snap
        );

        InvoiceDraft draft = billing.calculateInvoice(res, List.of(), vnTime(2026, 10, 16, 12, 0, 0), VN);
        assertDraftMatches(
            draft, resId,
            1_234_570, 0, 0, 0, 0, 0,
            0, 1_234_570, 61_729, 0, 1_296_299,
            129_630, 1_425_929, 370_371, 1_055_558
        );
    }

    @Test
    @DisplayName("BR-50, BR-04: Ví dụ E (HOURLY 5 giờ = 50% giá đêm 800.000)")
    void calculateInvoice_exampleE() {
        UUID resId = UUID.randomUUID();
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(800_000),
            Set.of(),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Reservation res = reconstituteHourly(
            resId,
            LocalDate.of(2026, 10, 15),
            LocalTime.of(10, 0),
            5,
            vnTime(2026, 10, 15, 10, 0, 0),
            120_000,
            snap
        );

        InvoiceDraft draft = billing.calculateInvoice(res, List.of(), vnTime(2026, 10, 15, 15, 0, 0), VN);
        assertDraftMatches(
            draft, resId,
            400_000, 0, 0, 0, 0, 0,
            0, 400_000, 20_000, 0, 420_000,
            42_000, 462_000, 120_000, 342_000
        );
    }

    @Test
    @DisplayName("BR-50 (P3-P02): Hóa đơn F1 (4 đêm, VIP 10%, 3 người lớn, check-in sớm 12:30)")
    void calculateInvoice_exampleF1() {
        UUID resId = UUID.randomUUID();
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(1_000_000),
            Set.of(),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Reservation res = reconstituteNightly(
            resId, true, 3, 0,
            LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 19),
            vnTime(2026, 10, 15, 12, 30, 0), 1_200_000, snap
        );

        InvoiceDraft draft = billing.calculateInvoice(res, List.of(), vnTime(2026, 10, 19, 12, 0, 0), VN);
        assertDraftMatches(
            draft, resId,
            4_000_000, 0, 300_000, 0, 800_000, 0,
            400_000, 4_700_000, 235_000, 0, 4_935_000,
            493_500, 5_428_500, 1_200_000, 4_228_500
        );
    }

    @Test
    @DisplayName("BR-50 (P3-P02): Hóa đơn F2 (3 đêm có 2 đêm lễ 30/04 & 01/05, loại SALE10, check-in 05:00, dòng DAMAGE 150.000)")
    void calculateInvoice_exampleF2() {
        UUID resId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(1_000_000),
            Set.of(MonthDay.of(4, 30), MonthDay.of(5, 1)),
            "SALE10",
            VoucherType.PERCENT,
            BigDecimal.valueOf(10),
            BigDecimal.valueOf(200_000),
            2,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 12, 31),
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Reservation res = reconstituteNightly(
            resId, false, 2, 0,
            LocalDate.of(2026, 4, 29), LocalDate.of(2026, 5, 2),
            vnTime(2026, 4, 29, 5, 0, 0), 900_000, snap
        );
        List<ServiceChargeLine> services = List.of(
            ServiceChargeLine.create(UUID.randomUUID(), resId, actorId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(150_000), "Vỡ bình hoa")
        );

        InvoiceDraft draft = billing.calculateInvoice(res, services, vnTime(2026, 5, 2, 12, 0, 0), VN);
        assertDraftMatches(
            draft, resId,
            3_000_000, 400_000, 1_000_000, 0, 0, 0,
            0, 4_400_000, 220_000, 150_000, 4_770_000,
            477_000, 5_247_000, 900_000, 4_347_000
        );
    }

    @Test
    @DisplayName("BR-52 (P3-P08): taxable tận cùng bằng 5 (1.000.005) qua calculateInvoice làm tròn VAT HALF_UP lên 100.001")
    void calculateInvoice_br52VatHalfUpRounding() {
        UUID resId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(950_000),
            Set.of(),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Reservation res = reconstituteNightly(
            resId, false, 2, 0,
            LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 16),
            vnTime(2026, 10, 15, 14, 0, 0), 285_000, snap
        );
        List<ServiceChargeLine> services = List.of(
            ServiceChargeLine.create(UUID.randomUUID(), resId, actorId, ChargeLineType.DAMAGE, null, 1, BigDecimal.valueOf(2_505), "Phí hư hao nhỏ")
        );

        InvoiceDraft draft = billing.calculateInvoice(res, services, vnTime(2026, 10, 16, 12, 0, 0), VN);
        assertDraftMatches(
            draft, resId,
            950_000, 0, 0, 0, 0, 0,
            0, 950_000, 47_500, 2_505, 1_000_005,
            100_001, 1_100_006, 285_000, 815_006
        );
    }
}
