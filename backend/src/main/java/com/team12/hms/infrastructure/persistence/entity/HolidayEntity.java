package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** SRS 4.3 Table 10 – ngày lễ dương lịch lặp hằng năm (BR-33, BR-89). */
@Entity
@Table(name = "holidays")
public class HolidayEntity {

    /** MM-DD, không có 02-29 (ck_holiday_month_day_valid). */
    @Id
    @Column(name = "month_day", nullable = false, length = 5)
    private String monthDay;

    @Column(name = "holiday_name", nullable = false, length = 100)
    private String holidayName;

    public HolidayEntity() {}

    public HolidayEntity(String monthDay, String holidayName) {
        this.monthDay = monthDay;
        this.holidayName = holidayName;
    }

    public String getMonthDay() { return monthDay; }
    public void setMonthDay(String monthDay) { this.monthDay = monthDay; }
    public String getHolidayName() { return holidayName; }
    public void setHolidayName(String holidayName) { this.holidayName = holidayName; }
}
