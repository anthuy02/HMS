package com.hms.application;

import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Lệnh đầu vào tạo đơn đặt phòng mới (Hình 2a, BR-03..09, BR-31..32, BR-40, BR-55, OPEN-34).
 */
public record CreateReservationCmd(
    BookingType bookingType,
    UUID roomTypeId,
    GuestInfo guest,
    boolean vipGuest,
    int adultCount,
    List<LocalDate> childBirthDates,
    LocalDate checkInDate,
    LocalDate checkOutDate,
    LocalTime hourlyStartTime,
    int hourlyDurationHours,
    String voucherCode
) {
}
