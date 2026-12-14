package com.team12.hms.application.port.in;

import com.hms.domain.model.BookingType;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Lệnh tạo đơn đặt phòng đã được tầng web ánh xạ kiểu (UC-07, BR-03..09, BR-31, BR-32, BR-40).
 * Các trường tùy chọn để null: {@code adultCount} mặc định 1, {@code childBirthDates} mặc định rỗng.
 */
public record CreateReservationCommand(
        UUID roomTypeId,
        BookingType bookingType,
        String guestName,
        String guestPhone,
        String guestEmail,
        Boolean vipGuest,
        Integer adultCount,
        List<LocalDate> childBirthDates,
        LocalDate checkInDate,
        LocalDate checkOutDate,
        LocalTime hourlyStartTime,
        Integer hourlyDurationHours,
        String voucherCode
) {
}
