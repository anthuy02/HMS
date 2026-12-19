package com.team12.hms.application.port.out;

import com.hms.domain.model.Holiday;

import java.util.List;

public interface HolidayPort {
    List<Holiday> findAllOrdered();
    boolean existsByMonthDay(String monthDay);
    Holiday create(Holiday holiday);
    Holiday update(String currentMonthDay, Holiday updated);
    boolean deleteByMonthDay(String monthDay);
}
