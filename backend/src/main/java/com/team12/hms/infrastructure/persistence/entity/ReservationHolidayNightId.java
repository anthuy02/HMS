package com.team12.hms.infrastructure.persistence.entity;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Khóa kép (reservation_id, month_day) của {@link ReservationHolidayNightEntity}. */
public class ReservationHolidayNightId implements Serializable {

    private UUID reservationId;
    private String monthDay;

    public ReservationHolidayNightId() {}

    public ReservationHolidayNightId(UUID reservationId, String monthDay) {
        this.reservationId = reservationId;
        this.monthDay = monthDay;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ReservationHolidayNightId other)) return false;
        return Objects.equals(reservationId, other.reservationId) && Objects.equals(monthDay, other.monthDay);
    }

    @Override
    public int hashCode() {
        return Objects.hash(reservationId, monthDay);
    }
}
