package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.time.DateTimeException;
import java.time.MonthDay;

/**
 * BR-89: Ngày lễ dương lịch cố định lặp lại hằng năm.
 */
public final class Holiday {
    private final MonthDay monthDay;
    private final String name;

    private Holiday(MonthDay monthDay, String name) {
        this.monthDay = monthDay;
        this.name = name;
    }

    @Requirement({"BR-89"})
    public static Holiday of(int month, int day, String name) {
        if (month == 2 && day == 29) {
            throw new ValidationException(ErrorCode.INVALID_HOLIDAY_DATE, "Không được dùng ngày 29/02 làm ngày lễ (BR-89)");
        }
        MonthDay md;
        try {
            md = MonthDay.of(month, day);
        } catch (DateTimeException e) {
            throw new ValidationException(ErrorCode.INVALID_HOLIDAY_DATE, "Ngày tháng không hợp lệ (BR-89): " + month + "/" + day);
        }
        return new Holiday(md, name);
    }

    public MonthDay getMonthDay() {
        return monthDay;
    }

    public String getName() {
        return name;
    }
}
