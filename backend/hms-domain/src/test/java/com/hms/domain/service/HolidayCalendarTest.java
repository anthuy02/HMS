package com.hms.domain.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HolidayCalendarTest {

    private final HolidayCalendar calendar = new HolidayCalendar();

    // Tập 4 ngày lễ mẫu theo Phụ lục BR_v1.2.md: 01/01, 30/04, 01/05, 02/09
    private final Set<MonthDay> seedHolidays = Set.of(
        MonthDay.of(1, 1),
        MonthDay.of(4, 30),
        MonthDay.of(5, 1),
        MonthDay.of(9, 2)
    );

    @Test
    @DisplayName("BR-33: Đêm 31/12 không lễ, đêm 01/01 lễ (kỳ 31/12/2026 - 02/01/2027)")
    void newYearStay_countsOneHolidayNight() {
        LocalDate checkIn = LocalDate.of(2026, 12, 31);
        LocalDate checkOut = LocalDate.of(2027, 1, 2);

        assertEquals(1, calendar.countHolidayNights(checkIn, checkOut, seedHolidays));
        assertEquals(Set.of(MonthDay.of(1, 1)), calendar.holidayDatesInStay(checkIn, checkOut, seedHolidays));
    }

    @Test
    @DisplayName("BR-33: Đêm 29/04 không lễ, đêm 30/04 lễ; ngày checkOut 01/05 không tính là đêm lưu trú")
    void aprilStay_checkOutOnHolidayNotCounted() {
        LocalDate checkIn = LocalDate.of(2026, 4, 29);
        LocalDate checkOut = LocalDate.of(2026, 5, 1);

        assertEquals(1, calendar.countHolidayNights(checkIn, checkOut, seedHolidays));
        assertEquals(Set.of(MonthDay.of(4, 30)), calendar.holidayDatesInStay(checkIn, checkOut, seedHolidays));
    }

    @Test
    @DisplayName("BR-33: Tất cả các đêm trong kỳ lưu trú đều là đêm lễ (30/04/2026 - 02/05/2026)")
    void allNightsAreHolidays() {
        LocalDate checkIn = LocalDate.of(2026, 4, 30);
        LocalDate checkOut = LocalDate.of(2026, 5, 2);

        assertEquals(2, calendar.countHolidayNights(checkIn, checkOut, seedHolidays));
        assertEquals(
            Set.of(MonthDay.of(4, 30), MonthDay.of(5, 1)),
            calendar.holidayDatesInStay(checkIn, checkOut, seedHolidays)
        );
    }

    @Test
    @DisplayName("BR-33: Đêm 01/05 lễ, đêm 02/05 không lễ và đêm 02/09 lễ, đêm 03/09 không lễ")
    void mayDayAndNationalDayStays() {
        // 01/05 đến 03/05: đêm 01/05 lễ, đêm 02/05 không lễ
        LocalDate mayIn = LocalDate.of(2026, 5, 1);
        LocalDate mayOut = LocalDate.of(2026, 5, 3);
        assertEquals(1, calendar.countHolidayNights(mayIn, mayOut, seedHolidays));
        assertEquals(Set.of(MonthDay.of(5, 1)), calendar.holidayDatesInStay(mayIn, mayOut, seedHolidays));

        // 02/09 đến 04/09: đêm 02/09 lễ, đêm 03/09 không lễ
        LocalDate sepIn = LocalDate.of(2026, 9, 2);
        LocalDate sepOut = LocalDate.of(2026, 9, 4);
        assertEquals(1, calendar.countHolidayNights(sepIn, sepOut, seedHolidays));
        assertEquals(Set.of(MonthDay.of(9, 2)), calendar.holidayDatesInStay(sepIn, sepOut, seedHolidays));
    }

    @Test
    @DisplayName("BR-33: Kỳ lưu trú 0 đêm lễ và tập kết quả holidayDatesInStay bất biến")
    void noHolidayNights_andReturnedSetIsUnmodifiable() {
        LocalDate checkIn = LocalDate.of(2026, 10, 10);
        LocalDate checkOut = LocalDate.of(2026, 10, 15);

        assertEquals(0, calendar.countHolidayNights(checkIn, checkOut, seedHolidays));
        Set<MonthDay> emptySet = calendar.holidayDatesInStay(checkIn, checkOut, seedHolidays);
        assertTrue(emptySet.isEmpty());

        Set<MonthDay> nonEmptySet = calendar.holidayDatesInStay(
            LocalDate.of(2026, 4, 30),
            LocalDate.of(2026, 5, 2),
            seedHolidays
        );
        assertThrows(UnsupportedOperationException.class, () ->
            nonEmptySet.add(MonthDay.of(12, 25))
        );
    }
}
