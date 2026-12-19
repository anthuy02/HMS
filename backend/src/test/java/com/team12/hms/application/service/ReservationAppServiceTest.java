package com.team12.hms.application.service;

import com.hms.domain.exception.DomainException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.team12.hms.application.port.in.CreateReservationCommand;
import com.team12.hms.application.port.in.ReservationDetail;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BE-05 / UC-07: tạo đơn, kiểm biên ngày giờ, khách, sức chứa, tiền cọc, tồn phòng, gateway, idempotency. */
class ReservationAppServiceTest {
    /** Ngày "hôm nay" theo giờ Việt Nam của {@link BookingFixture#DEFAULT_NOW}. */
    static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    BookingFixture f;

    @BeforeEach
    void setUp() {
        f = new BookingFixture();
    }

    // ------------------------------------------------------------------ helpers

    static String key() {
        return UUID.randomUUID().toString();
    }

    CreateReservationCommand nightly(UUID type, LocalDate in, LocalDate out) {
        return new CreateReservationCommand(type, BookingType.NIGHTLY, "Nguyen Van A", "0901234567", null,
                false, 1, null, in, out, null, null, null);
    }

    CreateReservationCommand nightlyWithVoucher(UUID type, LocalDate in, LocalDate out, boolean vip, String voucher) {
        return new CreateReservationCommand(type, BookingType.NIGHTLY, "Nguyen Van A", "0901234567", null,
                vip, 1, null, in, out, null, null, voucher);
    }

    CreateReservationCommand hourly(UUID type, LocalDate day, String start, Integer hours) {
        return new CreateReservationCommand(type, BookingType.HOURLY, "Nguyen Van A", "0901234567", null,
                false, 1, null, day, null, LocalTime.parse(start), hours, null);
    }

    int guestSeq;

    /** Mỗi lần gọi dùng một đêm khác nhau để các ca về khách không tranh phòng với nhau. */
    CreateReservationCommand guest(String name, String phone, String email) {
        LocalDate in = TODAY.plusDays(10L + 2 * guestSeq++);
        return new CreateReservationCommand(f.standardId, BookingType.NIGHTLY, name, phone, email,
                false, 1, null, in, in.plusDays(1), null, null, null);
    }

    CreateReservationCommand withGuests(UUID type, BookingType bt, int adults, List<LocalDate> births,
                                        LocalDate in) {
        if (bt == BookingType.HOURLY) {
            return new CreateReservationCommand(type, bt, "Nguyen Van A", "0901234567", null, false, adults,
                    births, in, null, LocalTime.of(8, 0), 2, null);
        }
        return new CreateReservationCommand(type, bt, "Nguyen Van A", "0901234567", null, false, adults,
                births, in, in.plusDays(1), null, null, null);
    }

    ReservationDetail book(CreateReservationCommand c) {
        return f.app.createReservation(c, f.actor, key());
    }

    static void rejects(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).getErrorCode()).isEqualTo(expected));
    }

    // ------------------------------------------------------------------ NIGHTLY: biên ngày (BR-03, BR-07, BR-62)

    @Nested
    class NightlyDateBoundaries {
        @ParameterizedTest(name = "{0} đêm -> {1}")
        @CsvSource({"0,false", "1,true", "30,true", "31,false"})
        void nightsMustBeBetween1And30(int nights, boolean ok) {
            CreateReservationCommand c = nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(5).plusDays(nights));
            if (ok) {
                assertThat(book(c).reservation().getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
            } else {
                rejects(() -> book(c), ErrorCode.INVALID_STAY_DATES);
                assertThat(f.reservations.all()).isEmpty();
            }
        }

        @Test
        void checkOutBeforeCheckInIsRejected() {
            rejects(() -> book(nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(4))), ErrorCode.INVALID_STAY_DATES);
        }

        @ParameterizedTest(name = "check-in hôm nay {0} ngày -> {1}")
        @CsvSource({"-1,false", "0,true", "365,true", "366,false"})
        void checkInWindowIsTodayThrough365DaysAhead(int offset, boolean ok) {
            CreateReservationCommand c = nightly(f.standardId, TODAY.plusDays(offset), TODAY.plusDays(offset + 1L));
            if (ok) {
                assertThat(book(c).reservation().getCheckInDate()).isEqualTo(TODAY.plusDays(offset));
            } else {
                rejects(() -> book(c), ErrorCode.INVALID_STAY_DATES);
            }
        }

        @Test
        void sameDayBookingIsValidAfterStandardCheckInTime() {
            f.setNow("2026-12-14T08:30:00Z"); // 15:30 giờ VN, sau mốc 14:00 (BR-07)
            ReservationDetail d = book(nightly(f.standardId, TODAY, TODAY.plusDays(1)));
            assertThat(d.reservation().getCheckInDate()).isEqualTo(TODAY);
        }

        @Test
        void businessDateFollowsVietnamZoneNotUtc() {
            f.setNow("2026-12-14T18:00:00Z"); // đã là 01:00 ngày 15/12 ở Việt Nam
            rejects(() -> book(nightly(f.standardId, LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 15))),
                    ErrorCode.INVALID_STAY_DATES);
            assertThat(book(nightly(f.standardId, LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 16)))
                    .reservation().getCheckInDate()).isEqualTo(LocalDate.of(2026, 12, 15));
        }

        @Test
        void missingFieldsAreValidationErrors() {
            rejects(() -> book(nightly(f.standardId, TODAY.plusDays(2), null)), ErrorCode.INVALID_STAY_DATES);
            rejects(() -> book(nightly(f.standardId, null, TODAY.plusDays(2))), ErrorCode.INVALID_STAY_DATES);
            rejects(() -> book(nightly(null, TODAY.plusDays(2), TODAY.plusDays(3))), ErrorCode.INVALID_ROOM_TYPE_DATA);
        }

        @Test
        void unknownRoomTypeIsNotFound() {
            rejects(() -> book(nightly(UUID.randomUUID(), TODAY.plusDays(2), TODAY.plusDays(3))), ErrorCode.ENTITY_NOT_FOUND);
        }
    }

    // ------------------------------------------------------------------ HOURLY: biên giờ (BR-04, BR-07)

    @Nested
    class HourlyBoundaries {
        @ParameterizedTest(name = "bắt đầu {0} thuê {1}h -> {2}")
        @CsvSource({"05:59,1,false", "06:00,1,true", "22:00,1,true", "22:00,2,true", "22:00,3,false",
                "22:01,1,false", "21:59,2,true", "23:00,1,false"})
        void startTimeWindowAndEndOfDay(String start, int hours, boolean ok) {
            CreateReservationCommand c = hourly(f.standardId, TODAY, start, hours);
            if (ok) {
                assertThat(book(c).reservation().getHourlyStartTime()).isEqualTo(LocalTime.parse(start));
            } else {
                rejects(() -> book(c), ErrorCode.INVALID_STAY_DATES);
            }
        }

        @ParameterizedTest(name = "{0} giờ -> {1}")
        @CsvSource({"0,false", "1,true", "10,true", "11,false", "-1,false"})
        void durationMustBeBetween1And10Hours(int hours, boolean ok) {
            CreateReservationCommand c = hourly(f.standardId, TODAY, "08:00", hours);
            if (ok) {
                assertThat(book(c).reservation().getHourlyDurationHours()).isEqualTo(hours);
            } else {
                rejects(() -> book(c), ErrorCode.INVALID_STAY_DATES);
            }
        }

        @Test
        void startTimeOneSecondBeforeNowIsRejectedButExactlyNowIsAccepted() {
            f.setNow("2026-12-14T03:00:01Z"); // 10:00:01 giờ VN
            rejects(() -> book(hourly(f.standardId, TODAY, "10:00", 2)), ErrorCode.INVALID_STAY_DATES);
            f.setNow("2026-12-14T03:00:00Z"); // đúng 10:00:00
            assertThat(book(hourly(f.standardId, TODAY, "10:00", 2)).reservation().getBookingType())
                    .isEqualTo(BookingType.HOURLY);
        }

        @Test
        void hourlyMustStayWithinOneDay() {
            CreateReservationCommand c = new CreateReservationCommand(f.standardId, BookingType.HOURLY,
                    "Nguyen Van A", "0901234567", null, false, 1, null, TODAY, TODAY.plusDays(1),
                    LocalTime.of(8, 0), 2, null);
            rejects(() -> book(c), ErrorCode.INVALID_STAY_DATES);
            CreateReservationCommand same = new CreateReservationCommand(f.standardId, BookingType.HOURLY,
                    "Nguyen Van A", "0901234567", null, false, 1, null, TODAY, TODAY,
                    LocalTime.of(8, 0), 2, null);
            assertThat(book(same).reservation().getCheckOutDate()).isEqualTo(TODAY);
        }

        @Test
        void hourlyRequiresStartTimeAndDuration() {
            CreateReservationCommand noStart = new CreateReservationCommand(f.standardId, BookingType.HOURLY,
                    "Nguyen Van A", "0901234567", null, false, 1, null, TODAY, null, null, 2, null);
            CreateReservationCommand noHours = new CreateReservationCommand(f.standardId, BookingType.HOURLY,
                    "Nguyen Van A", "0901234567", null, false, 1, null, TODAY, null, LocalTime.of(8, 0), null, null);
            rejects(() -> book(noStart), ErrorCode.INVALID_STAY_DATES);
            rejects(() -> book(noHours), ErrorCode.INVALID_STAY_DATES);
        }

        @ParameterizedTest(name = "{0}h -> {1}% giá đêm")
        @CsvSource({"1,30", "2,30", "3,30", "4,40", "5,50", "6,60", "7,70", "8,80", "9,90", "10,100"})
        void hourlyChargeAndDepositFollowTheRateTable(int hours, int percent) {
            ReservationDetail d = book(hourly(f.standardId, TODAY, "08:00", hours));
            BigDecimal roomCharge = new BigDecimal(600000L * percent / 100);
            assertThat(d.roomCharge()).isEqualByComparingTo(roomCharge);
            assertThat(d.reservation().getDepositRequired())
                    .isEqualByComparingTo(roomCharge.multiply(new BigDecimal("0.30")));
        }
    }

    // ------------------------------------------------------------------ khách (BR-09)

    @Nested
    class GuestInformation {
        @Test
        void nameIsTrimmedAndRequired() {
            assertThat(book(guest("  Nguyen Van A  ", "0901234567", null)).reservation().getGuest().guestName())
                    .isEqualTo("Nguyen Van A");
            rejects(() -> book(guest("   ", "0901234567", null)), ErrorCode.INVALID_GUEST_INFO);
            rejects(() -> book(guest(null, "0901234567", null)), ErrorCode.INVALID_GUEST_INFO);
        }

        @Test
        void nameLengthBoundaryIs100AfterTrim() {
            assertThat(book(guest(" " + "a".repeat(100) + " ", "0901234567", null)).reservation().getGuest().guestName())
                    .hasSize(100);
            rejects(() -> book(guest("a".repeat(101), "0901234567", null)), ErrorCode.INVALID_GUEST_INFO);
        }

        @ParameterizedTest(name = "SĐT \"{0}\" -> {1}")
        @CsvSource({"12345678,false", "123456789,true", "09012345678,true", "012345678901,false",
                "090123456a,false", "'090 123 456',false", "'+84901234567',false"})
        void phoneMustBe9To11Digits(String phone, boolean ok) {
            if (ok) {
                assertThat(book(guest("Nguyen Van A", phone, null)).reservation().getGuest().guestPhone()).isEqualTo(phone);
            } else {
                rejects(() -> book(guest("Nguyen Van A", phone, null)), ErrorCode.INVALID_GUEST_INFO);
            }
        }

        @Test
        void phoneIsRequired() {
            rejects(() -> book(guest("Nguyen Van A", null, null)), ErrorCode.INVALID_GUEST_INFO);
        }

        @Test
        void emailIsOptional() {
            assertThat(book(guest("Nguyen Van A", "0901234567", null)).reservation().getGuest().guestEmail()).isNull();
            assertThat(book(guest("Nguyen Van A", "0901234567", "")).reservation().getGuest().guestEmail()).isNull();
            assertThat(book(guest("Nguyen Van A", "0901234567", "   ")).reservation().getGuest().guestEmail()).isNull();
            assertThat(book(guest("Nguyen Van A", "0901234567", "guest@example.com")).reservation().getGuest().guestEmail())
                    .isEqualTo("guest@example.com");
        }

        @ParameterizedTest
        @ValueSource(strings = {"guest", "guest@", "@example.com", "a@@b.com", " guest@example.com ", "gu est@example.com"})
        void malformedEmailIsRejected(String email) {
            rejects(() -> book(guest("Nguyen Van A", "0901234567", email)), ErrorCode.INVALID_GUEST_INFO);
        }

        @Test
        void emailLengthBoundaryIs100() {
            String ok = "a".repeat(100 - "@example.com".length()) + "@example.com";
            assertThat(ok).hasSize(100);
            assertThat(book(guest("Nguyen Van A", "0901234567", ok)).reservation().getGuest().guestEmail()).isEqualTo(ok);
            rejects(() -> book(guest("Nguyen Van A", "0901234567", "a" + ok)), ErrorCode.INVALID_GUEST_INFO);
        }

        @Test
        void invalidGuestNeverReachesPaymentOrStorage() {
            rejects(() -> book(guest("Nguyen Van A", "abc", null)), ErrorCode.INVALID_GUEST_INFO);
            assertThat(f.gateway.charges.get()).isZero();
            assertThat(f.reservations.all()).isEmpty();
            assertThat(f.idempotency.recordCount()).isZero();
        }
    }

    // ------------------------------------------------------------------ trẻ em & sức chứa (BR-31, BR-32)

    @Nested
    class GuestCountsAndCapacity {
        final LocalDate checkIn = LocalDate.of(2026, 12, 20);

        int attempt;

        Reservation bookWithChildren(List<LocalDate> births) {
            // mỗi lần một cặp đêm khác nhau (suite chỉ có 1 phòng); tuổi vẫn tính theo ngày check-in thật của lần đó
            LocalDate in = checkIn.plusDays(2L * attempt++);
            return book(withGuests(f.suiteId, BookingType.NIGHTLY, 1, births, in)).reservation();
        }

        @Test
        void childTurningSixOnCheckInDayCountsAsSixToEleven() {
            Reservation r = bookWithChildren(List.of(LocalDate.of(2020, 12, 20)));
            assertThat(r.getChild6To11Count()).isEqualTo(1);
            assertThat(r.getChildUnder6Count()).isZero();
        }

        @Test
        void childOneDayShortOfSixIsUnderSix() {
            Reservation r = bookWithChildren(List.of(LocalDate.of(2020, 12, 21)));
            assertThat(r.getChild6To11Count()).isZero();
            assertThat(r.getChildUnder6Count()).isEqualTo(1);
        }

        @Test
        void childTurningTwelveOnCheckInDayCountsAsAdult() {
            Reservation r = bookWithChildren(List.of(LocalDate.of(2014, 12, 20)));
            assertThat(r.getAdultCount()).isEqualTo(2);
            assertThat(r.getChild6To11Count()).isZero();
        }

        @Test
        void childOneDayShortOfTwelveIsSixToEleven() {
            Reservation r = bookWithChildren(List.of(LocalDate.of(2014, 12, 21)));
            assertThat(r.getAdultCount()).isEqualTo(1);
            assertThat(r.getChild6To11Count()).isEqualTo(1);
        }

        @Test
        void hourlyAgeIsMeasuredOnTheRentalDay() {
            CreateReservationCommand c = withGuests(f.suiteId, BookingType.HOURLY, 1,
                    List.of(LocalDate.of(2020, 12, 14)), TODAY); // đúng 6 tuổi vào ngày thuê
            assertThat(book(c).reservation().getChild6To11Count()).isEqualTo(1);
        }

        @Test
        void birthDateAfterCheckInIsRejected() {
            rejects(() -> bookWithChildren(List.of(checkIn.plusDays(1))), ErrorCode.INVALID_GUEST_INFO);
        }

        @Test
        void atMostTwoChildrenUnderSix() {
            LocalDate baby = LocalDate.of(2025, 1, 1);
            assertThat(bookWithChildren(List.of(baby, baby)).getChildUnder6Count()).isEqualTo(2);
            rejects(() -> bookWithChildren(List.of(baby, baby, baby)), ErrorCode.CAPACITY_EXCEEDED);
        }

        @Test
        void nightlyCapacityCountsAdultsAndSixToElevenOnly() {
            // STANDARD sức chứa 2: 1 người lớn + 1 trẻ 6-11 = 2 hợp lệ; trẻ < 6 không tính
            CreateReservationCommand ok = withGuests(f.standardId, BookingType.NIGHTLY, 1,
                    List.of(LocalDate.of(2018, 1, 1), LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 1)), checkIn);
            assertThat(book(ok).reservation().getChildUnder6Count()).isEqualTo(2);
            CreateReservationCommand tooMany = withGuests(f.standardId, BookingType.NIGHTLY, 2,
                    List.of(LocalDate.of(2018, 1, 1)), checkIn.plusDays(3));
            rejects(() -> book(tooMany), ErrorCode.CAPACITY_EXCEEDED);
        }

        @Test
        void adultCountMustBeAtLeastOne() {
            rejects(() -> book(withGuests(f.standardId, BookingType.NIGHTLY, 0, null, checkIn)), ErrorCode.CAPACITY_EXCEEDED);
        }

        @Test
        void adultCountDefaultsToOneWhenOmitted() {
            CreateReservationCommand c = new CreateReservationCommand(f.standardId, BookingType.NIGHTLY, "Nguyen Van A",
                    "0901234567", null, null, null, null, checkIn, checkIn.plusDays(1), null, null, null);
            assertThat(book(c).reservation().getAdultCount()).isEqualTo(1);
        }

        @Test
        void hourlyAllowsAtMostTwoMainGuestsEvenInBigRooms() {
            assertThat(book(withGuests(f.suiteId, BookingType.HOURLY, 2, null, TODAY)).reservation().getAdultCount())
                    .isEqualTo(2);
            rejects(() -> book(withGuests(f.suiteId, BookingType.HOURLY, 3, null, TODAY.plusDays(1))),
                    ErrorCode.CAPACITY_EXCEEDED);
        }

        @Test
        void nightlyAllowsUpToRoomMaxCapacity() {
            assertThat(book(withGuests(f.suiteId, BookingType.NIGHTLY, 4, null, checkIn)).reservation().getAdultCount())
                    .isEqualTo(4);
            rejects(() -> book(withGuests(f.suiteId, BookingType.NIGHTLY, 5, null, checkIn.plusDays(5))),
                    ErrorCode.CAPACITY_EXCEEDED);
        }
    }

    // ------------------------------------------------------------------ tiền cọc & snapshot (BR-20, BR-26, BR-55)

    @Nested
    class DepositAndSnapshot {
        @Test
        void depositIsThirtyPercentOfRoomChargeAndIsChargedThroughTheGateway() {
            String key = key();
            ReservationDetail d = f.app.createReservation(
                    nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(8)), f.actor, key);
            Reservation r = d.reservation();
            assertThat(d.roomCharge()).isEqualByComparingTo("1800000");
            assertThat(r.getDepositRequired()).isEqualByComparingTo("540000");
            assertThat(r.getDepositPaid()).isEqualByComparingTo(r.getDepositRequired());
            assertThat(r.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
            assertThat(r.getCreatedByUserId()).isEqualTo(f.actor);
            assertThat(d.roomTypeName()).isEqualTo("STANDARD");

            assertThat(f.gateway.charges.get()).isEqualTo(1);
            assertThat(f.gateway.amounts).containsExactly(new BigDecimal("540000"));
            assertThat(f.gateway.txIds).containsExactly("TX-" + key);
            PaymentTransaction tx = f.payments.findByKey(key).orElseThrow();
            assertThat(tx.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            assertThat(tx.getType()).isEqualTo(TransactionType.DEPOSIT_CHARGE);
            assertThat(tx.getReservationId()).isEqualTo(r.getId());
            assertThat(tx.getAmount()).isEqualByComparingTo("540000");
        }

        @Test
        void depositRoundsHalfUpToOneDongExactlyOnce() {
            // 333.335 x 30% = 100.000,5 -> 100.001
            ReservationDetail d = book(nightly(f.oddRateId, TODAY.plusDays(5), TODAY.plusDays(6)));
            assertThat(d.reservation().getDepositRequired()).isEqualByComparingTo("100001");
            assertThat(d.reservation().getDepositRequired().scale()).isLessThanOrEqualTo(0);
        }

        @Test
        void depositIsComputedOnRoomChargeBeforeDiscounts() {
            ReservationDetail d = f.app.createReservation(
                    nightlyWithVoucher(f.standardId, TODAY.plusDays(5), TODAY.plusDays(10), true, "SALE10"),
                    f.actor, key());
            assertThat(d.roomCharge()).isEqualByComparingTo("3000000");
            assertThat(d.reservation().getDepositRequired()).isEqualByComparingTo("900000");
        }

        @Test
        void hourlyIgnoresVoucherAndVip() {
            CreateReservationCommand c = new CreateReservationCommand(f.standardId, BookingType.HOURLY,
                    "Nguyen Van A", "0901234567", null, true, 1, null, TODAY, null, LocalTime.of(8, 0), 2, null);
            assertThat(f.app.createReservation(c, f.actor, key()).reservation().getDepositRequired())
                    .isEqualByComparingTo("54000");
        }

        @Test
        void snapshotFreezesRatesVoucherAndHolidayNights() {
            var s = f.app.createReservation(
                    nightlyWithVoucher(f.standardId, TODAY.plusDays(5), TODAY.plusDays(7), false, " SALE10 "),
                    f.actor, key()).reservation().getSnapshot();
            assertThat(s.nightlyRate()).isEqualByComparingTo("600000");
            assertThat(s.appliedVoucherCode()).isEqualTo("SALE10");
            assertThat(s.voucherMaxDiscount()).isEqualByComparingTo("200000");
            assertThat(s.depositRatePercent()).isEqualByComparingTo("30");
            assertThat(s.serviceFeeRatePercent()).isEqualByComparingTo("5");
            assertThat(s.vatRatePercent()).isEqualByComparingTo("10");
            assertThat(s.holidayDatesInStay()).isEmpty();
        }

        @Test
        void holidayNightsAreSnapshotted() {
            var s = book(nightly(f.standardId, LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 2)))
                    .reservation().getSnapshot();
            assertThat(s.holidayDatesInStay()).containsExactly(MonthDay.of(1, 1));
        }

        @Test
        void voucherMustBeApplicable() {
            rejects(() -> f.app.createReservation(
                    nightlyWithVoucher(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6), false, "SALE10"),
                    f.actor, key()), ErrorCode.INVALID_VOUCHER); // minNights = 2
            rejects(() -> f.app.createReservation(
                    nightlyWithVoucher(f.standardId, TODAY.plusDays(5), TODAY.plusDays(8), false, "NOPE"),
                    f.actor, key()), ErrorCode.INVALID_VOUCHER);
            rejects(() -> f.app.createReservation(
                    nightlyWithVoucher(f.standardId, LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 3), false, "SALE10"),
                    f.actor, key()), ErrorCode.INVALID_VOUCHER); // có đêm lễ
            assertThat(f.gateway.charges.get()).isZero();
        }
    }

    // ------------------------------------------------------------------ kiểm tồn (BR-60, BR-61, BR-63, BR-64)

    @Nested
    class Inventory {
        final LocalDate d20 = LocalDate.of(2026, 12, 20);
        // --- Tính tồn theo đỉnh đồng thời, không cộng số đơn giao nhau (review PR #19) ---

        private long available(UUID type, LocalDate in, LocalDate out) {
            return ((Number) f.app.checkAvailability(type, in, out).get("availableCount")).longValue();
        }

        @Test
        void checkAvailabilityCountsPeakConcurrencyNotNumberOfOverlappingOrders() {
            // STANDARD có 3 phòng; hai đơn nối tiếp 20->21 và 21->22 không bao giờ chiếm quá 1 phòng cùng lúc.
            book(nightly(f.standardId, d20, d20.plusDays(1)));
            book(nightly(f.standardId, d20.plusDays(1), d20.plusDays(2)));
            assertThat(available(f.standardId, d20, d20.plusDays(2))).isEqualTo(2);
        }

        @Test
        void checkAvailabilityCountsSimultaneousOrdersAtThePeak() {
            book(nightly(f.standardId, d20, d20.plusDays(2)));
            book(nightly(f.standardId, d20.plusDays(1), d20.plusDays(3)));
            assertThat(available(f.standardId, d20, d20.plusDays(3))).isEqualTo(1);
            book(nightly(f.standardId, d20.plusDays(1), d20.plusDays(2)));
            assertThat(available(f.standardId, d20, d20.plusDays(3))).isZero();
            assertThat(f.app.checkAvailability(f.standardId, d20, d20.plusDays(3)).get("status")).isEqualTo("FULL");
        }


        @Test
        void typeWithManyRoomsButOnlyOneSlotLeftReportsOneSlotNotTheRoomList() {
            // STANDARD có 3 phòng; hai đơn chiếm đồng thời cả khoảng -> chỉ còn 1 suất, API trả số suất theo hạng.
            book(nightly(f.standardId, d20, d20.plusDays(2)));
            book(nightly(f.standardId, d20, d20.plusDays(2)));
            var r = f.app.checkAvailability(f.standardId, d20, d20.plusDays(2));
            assertThat(((Number) r.get("totalRooms")).longValue()).isEqualTo(3);
            assertThat(((Number) r.get("bookedRooms")).longValue()).isEqualTo(2);
            assertThat(((Number) r.get("availableCount")).longValue()).isEqualTo(1);
            assertThat(r.get("status")).isEqualTo("AVAILABLE");
        }
        @Test
        void checkAvailabilityOutsideBookedPeriodIsFullSupply() {
            book(nightly(f.standardId, d20, d20.plusDays(1)));
            assertThat(available(f.standardId, d20.plusDays(5), d20.plusDays(6))).isEqualTo(3);
        }


        @Test
        void backToBackStaysShareTheSingleSuite() {
            book(nightly(f.suiteId, d20, d20.plusDays(1)));            // 20 14:00 -> 21 12:00
            book(nightly(f.suiteId, d20.plusDays(2), d20.plusDays(3))); // 22 -> 23
            book(nightly(f.suiteId, d20.plusDays(1), d20.plusDays(2))); // 21 -> 22 lấp vào giữa
            assertThat(f.confirmedCount()).isEqualTo(3);
        }

        @Test
        void overlappingStayIsRejectedWith409AndNoSideEffects() {
            book(nightly(f.suiteId, d20, d20.plusDays(1)));
            book(nightly(f.suiteId, d20.plusDays(2), d20.plusDays(3)));
            book(nightly(f.suiteId, d20.plusDays(1), d20.plusDays(2)));
            int charges = f.gateway.charges.get();
            rejects(() -> book(nightly(f.suiteId, d20, d20.plusDays(2))), ErrorCode.ROOM_NOT_AVAILABLE);
            assertThat(f.confirmedCount()).isEqualTo(3);
            assertThat(f.gateway.charges.get()).isEqualTo(charges); // hết phòng thì không thu cọc
        }

        @Test
        void hourlyFitsBetweenTwoNightlyStays() {
            book(nightly(f.suiteId, d20, d20.plusDays(1)));                 // trống từ 21 12:00
            book(nightly(f.suiteId, d20.plusDays(1).plusDays(0), d20.plusDays(2))); // kín lại từ 21 14:00
            LocalDate d21 = d20.plusDays(1);
            assertThat(book(hourly(f.suiteId, d21, "12:00", 2)).reservation().getStatus())
                    .isEqualTo(ReservationStatus.CONFIRMED);
            rejects(() -> book(hourly(f.suiteId, d21, "12:00", 2)), ErrorCode.ROOM_NOT_AVAILABLE); // vừa bị chiếm
            rejects(() -> book(hourly(f.suiteId, d21, "11:00", 2)), ErrorCode.ROOM_NOT_AVAILABLE); // chạm 11:00-12:00
            rejects(() -> book(hourly(f.suiteId, d21, "13:00", 2)), ErrorCode.ROOM_NOT_AVAILABLE); // chạm 14:00
        }

        @Test
        void adjacentHourlyStaysDoNotConflict() {
            book(hourly(f.suiteId, TODAY, "08:00", 2));
            book(hourly(f.suiteId, TODAY, "10:00", 2));
            rejects(() -> book(hourly(f.suiteId, TODAY, "09:00", 1)), ErrorCode.ROOM_NOT_AVAILABLE);
        }

        @Test
        void supplyIsMeasuredPerRoomType() {
            for (int i = 0; i < 3; i++) book(nightly(f.standardId, d20, d20.plusDays(1)));
            rejects(() -> book(nightly(f.standardId, d20, d20.plusDays(1))), ErrorCode.ROOM_NOT_AVAILABLE);
            assertThat(book(nightly(f.suiteId, d20, d20.plusDays(1))).reservation().getRoomTypeId()).isEqualTo(f.suiteId);
        }

        @Test
        void outOfServiceAndDeletedRoomsAreNotSupply() {
            Room suite = f.rooms.ofType(f.suiteId).get(0);
            f.rooms.replace(Room.reconstitute(suite.getId(), suite.getRoomNumber(), f.suiteId,
                    RoomStatus.OUT_OF_SERVICE, "Sửa điều hòa", false, false, 0));
            rejects(() -> book(nightly(f.suiteId, d20, d20.plusDays(1))), ErrorCode.ROOM_NOT_AVAILABLE);

            f.rooms.replace(Room.reconstitute(suite.getId(), suite.getRoomNumber(), f.suiteId,
                    RoomStatus.AVAILABLE, null, false, true, 0)); // xóa mềm
            rejects(() -> book(nightly(f.suiteId, d20, d20.plusDays(1))), ErrorCode.ROOM_NOT_AVAILABLE);

            f.rooms.replace(Room.reconstitute(suite.getId(), suite.getRoomNumber(), f.suiteId,
                    RoomStatus.AVAILABLE, null, false, false, 0));
            assertThat(book(nightly(f.suiteId, d20, d20.plusDays(1))).reservation().getStatus())
                    .isEqualTo(ReservationStatus.CONFIRMED);
        }

        @Test
        void cancelledStaysReleaseTheirNights() {
            ReservationDetail first = book(nightly(f.suiteId, d20, d20.plusDays(1)));
            rejects(() -> book(nightly(f.suiteId, d20, d20.plusDays(1))), ErrorCode.ROOM_NOT_AVAILABLE);
            f.domain.cancel(first.reservation().getId(), f.actor, key());
            assertThat(book(nightly(f.suiteId, d20, d20.plusDays(1))).reservation().getStatus())
                    .isEqualTo(ReservationStatus.CONFIRMED);
        }
    }

    // ------------------------------------------------------------------ gateway (BR-26, BR-91)

    @Nested
    class PaymentGatewayBehaviour {
        @Test
        void gatewayFailureCreatesNoConfirmedReservation() {
            f.gateway.failing = true;
            String key = key();
            CreateReservationCommand c = nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6));
            rejects(() -> f.app.createReservation(c, f.actor, key), ErrorCode.PAYMENT_GATEWAY_FAILED);
            assertThat(f.confirmedCount()).isZero();
            assertThat(f.reservations.all()).isEmpty();
            PaymentTransaction tx = f.payments.findByKey(key).orElseThrow();
            assertThat(tx.getStatus()).isEqualTo(TransactionStatus.FAILED);
            assertThat(tx.getReservationId()).isNull();
        }

        @Test
        void retryWithSameKeyAfterRecoveryCreatesTheReservationOnce() {
            f.gateway.failing = true;
            String key = key();
            CreateReservationCommand c = nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6));
            rejects(() -> f.app.createReservation(c, f.actor, key), ErrorCode.PAYMENT_GATEWAY_FAILED);
            f.gateway.failing = false;

            ReservationDetail d = f.app.createReservation(c, f.actor, key);
            assertThat(f.confirmedCount()).isEqualTo(1);
            assertThat(f.payments.findByKey(key).orElseThrow().getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
            assertThat(f.payments.findByKey(key).orElseThrow().getReservationId()).isEqualTo(d.reservation().getId());
        }

        @Test
        void failedPaymentDoesNotConsumeInventory() {
            f.gateway.failing = true;
            LocalDate d20 = LocalDate.of(2026, 12, 20);
            rejects(() -> book(nightly(f.suiteId, d20, d20.plusDays(1))), ErrorCode.PAYMENT_GATEWAY_FAILED);
            f.gateway.failing = false;
            assertThat(book(nightly(f.suiteId, d20, d20.plusDays(1))).reservation().getStatus())
                    .isEqualTo(ReservationStatus.CONFIRMED);
        }
    }

    // ------------------------------------------------------------------ idempotency (BR-90, BR-91)

    @Nested
    class IdempotencyBehaviour {
        @Test
        void createGateRemainsHeldWhileLoadingResponseMetadata() {
            var gate = new ReservationCreateGate(1, 0);
            f = new BookingFixture(gate, key -> {
                rejects(() -> gate.run(() -> "permit acquired"), ErrorCode.CONCURRENT_CONFLICT);
                return Optional.of("STANDARD lúc đặt");
            });

            ReservationDetail created = book(nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6)));

            assertThat(created.roomTypeName()).isEqualTo("STANDARD lúc đặt");
            assertThat(gate.run(() -> "permit acquired")).isEqualTo("permit acquired");
        }

        @Test
        void missingKeyIsRejectedWith400BeforeAnyWork() {
            CreateReservationCommand c = nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6));
            rejects(() -> f.app.createReservation(c, f.actor, null), ErrorCode.MISSING_IDEMPOTENCY_KEY);
            rejects(() -> f.app.createReservation(c, f.actor, "  "), ErrorCode.MISSING_IDEMPOTENCY_KEY);
            assertThat(f.gateway.charges.get()).isZero();
        }

        @Test
        void sameKeyAndSameBodyReplaysTheOriginalResponseWithoutSecondCharge() {
            String key = key();
            CreateReservationCommand c = nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6));
            ReservationDetail first = f.app.createReservation(c, f.actor, key);
            ReservationDetail second = f.app.createReservation(c, f.actor, key);
            assertThat(second.reservation().getId()).isEqualTo(first.reservation().getId());
            assertThat(second.reservation().getDepositPaid()).isEqualByComparingTo(first.reservation().getDepositPaid());
            assertThat(second.roomCharge()).isEqualByComparingTo(first.roomCharge());
            assertThat(f.gateway.charges.get()).isEqualTo(1);
            assertThat(f.reservations.all()).hasSize(1);
        }

        @Test
        void replayDoesNotNeedRoomsToStillBeFree() {
            String key = key();
            LocalDate d20 = LocalDate.of(2026, 12, 20);
            CreateReservationCommand c = nightly(f.suiteId, d20, d20.plusDays(1));
            ReservationDetail first = f.app.createReservation(c, f.actor, key);
            assertThat(f.app.createReservation(c, f.actor, key).reservation().getId())
                    .isEqualTo(first.reservation().getId());
        }

        @Test
        void sameKeyWithDifferentBodyIs422() {
            String key = key();
            f.app.createReservation(nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6)), f.actor, key);
            CreateReservationCommand other = nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(7));
            rejects(() -> f.app.createReservation(other, f.actor, key), ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH);
            assertThat(f.reservations.all()).hasSize(1);
            assertThat(f.gateway.charges.get()).isEqualTo(1);
        }

        @Test
        void keyIsReplayedWithinTwentyFourHoursAndRefusedAfter() {
            String key = key();
            CreateReservationCommand c = nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6));
            f.app.createReservation(c, f.actor, key);

            f.now.set(BookingFixture.DEFAULT_NOW.plusSeconds(24 * 3600 - 1));
            assertThat(f.app.createReservation(c, f.actor, key).reservation().getStatus())
                    .isEqualTo(ReservationStatus.CONFIRMED);
            assertThat(f.gateway.charges.get()).isEqualTo(1);

            f.now.set(BookingFixture.DEFAULT_NOW.plusSeconds(24 * 3600)); // hết hạn: không thu cọc lần hai
            rejects(() -> f.app.createReservation(c, f.actor, key), ErrorCode.INVALID_OPERATION_STATE);
            assertThat(f.gateway.charges.get()).isEqualTo(1);
            assertThat(f.reservations.all()).hasSize(1);
        }

        @Test
        void keyStaysBoundToTheFirstBodyEvenAfterAValidationFailure() {
            String key = key();
            CreateReservationCommand bad = nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(5));
            rejects(() -> f.app.createReservation(bad, f.actor, key), ErrorCode.INVALID_STAY_DATES);
            rejects(() -> f.app.createReservation(
                            nightly(f.standardId, TODAY.plusDays(5), TODAY.plusDays(6)), f.actor, key),
                    ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH);
            assertThat(f.reservations.all()).isEmpty();
        }
    }
}
