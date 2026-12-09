package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.util.UUID;

/** SRS 4.3 Table 7 – snapshot đêm lễ của đơn (BR-33, BR-55). */
@Entity
@Table(name = "reservation_holiday_nights")
@IdClass(ReservationHolidayNightId.class)
public class ReservationHolidayNightEntity {

    @Id
    @Column(name = "reservation_id", nullable = false)
    private UUID reservationId;

    /** MM-DD (ck_rhn_month_day_format). */
    @Id
    @Column(name = "month_day", nullable = false, length = 5)
    private String monthDay;

    public ReservationHolidayNightEntity() {}

    public ReservationHolidayNightEntity(UUID reservationId, String monthDay) {
        this.reservationId = reservationId;
        this.monthDay = monthDay;
    }

    public UUID getReservationId() { return reservationId; }
    public String getMonthDay() { return monthDay; }
}
