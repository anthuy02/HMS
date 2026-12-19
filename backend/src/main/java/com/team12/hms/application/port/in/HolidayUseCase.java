package com.team12.hms.application.port.in;

import com.hms.domain.model.Holiday;

import java.util.List;

public interface HolidayUseCase {
    List<Holiday> listHolidays();
    Holiday createHoliday(String monthDay, String name);
    Holiday updateHoliday(String currentMonthDay, String newMonthDay, String name);
    void deleteHoliday(String monthDay);
}
