package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Lịch ngày lễ thuần đếm số đêm lễ và trích xuất tập ngày lễ trong kỳ lưu trú (BR-33).
 */
public class HolidayCalendar {

    @Requirement({"BR-33"})
    public int countHolidayNights(LocalDate checkIn, LocalDate checkOut, Set<MonthDay> holidays) {
        // TODO(OPEN-3): Chỉ hỗ trợ ngày lễ dương lịch cố định lặp lại hằng năm
        int count = 0;
        LocalDate current = checkIn;
        while (current.isBefore(checkOut)) { // BR-33: mốc mở [checkIn, checkOut)
            MonthDay monthDay = MonthDay.from(current);
            if (holidays.contains(monthDay)) {
                count++;
            }
            current = current.plusDays(1);
        }
        return count;
    }

    @Requirement({"BR-33"})
    public Set<MonthDay> holidayDatesInStay(LocalDate checkIn, LocalDate checkOut, Set<MonthDay> holidays) {
        // TODO(OPEN-3), TODO(OPEN-4): Trả về Set<MonthDay> bất biến cho khoảng lưu trú
        Set<MonthDay> result = new LinkedHashSet<>();
        LocalDate current = checkIn;
        while (current.isBefore(checkOut)) { // BR-33: mốc mở [checkIn, checkOut)
            MonthDay monthDay = MonthDay.from(current);
            if (holidays.contains(monthDay)) {
                result.add(monthDay);
            }
            current = current.plusDays(1);
        }
        return Set.copyOf(result);
    }
}
