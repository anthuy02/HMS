package com.team12.hms.web.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class ReservationDtos {

    /** Phản hồi tạo đơn UC-07: kèm snapshot giá BR-55 để FE hiển thị. */
    public record CreatedReservationDto(
            UUID id,
            String reservationCode,
            String bookingType,
            String status,
            UUID roomTypeId,
            String roomTypeName,
            String guestName,
            String guestPhone,
            String guestEmail,
            boolean vipGuest,
            int adultCount,
            int child6To11Count,
            int childUnder6Count,
            String checkInDate,
            String checkOutDate,
            String hourlyStartTime,
            Integer hourlyDurationHours,
            BigDecimal totalPrice,
            BigDecimal depositRequired,
            BigDecimal depositPaid,
            BigDecimal snapNightlyRate,
            List<String> holidayNights,
            String snapVoucherCode,
            String snapVoucherType,
            BigDecimal snapVoucherValue,
            BigDecimal snapVoucherMaxDiscount,
            BigDecimal snapDepositRatePercent,
            BigDecimal snapServiceFeeRatePercent,
            BigDecimal snapVatRatePercent,
            Instant createdAt
    ) {}

    public record ReservationDto(
            UUID id,
            String reservationCode,
            String bookingType,
            String guestName,
            String guestPhone,
            String guestEmail,
            UUID roomTypeId,
            String roomTypeName,
            UUID roomId,
            String roomNumber,
            String checkInDate,
            String checkOutDate,
            String hourlyStartTime,
            Integer hourlyDurationHours,
            String status,
            BigDecimal totalPrice,
            BigDecimal depositRequired,
            BigDecimal depositPaid,
            UUID assignedRoomId,
            BigDecimal snapNightlyRate,
            String snapVoucherCode,
            String snapVoucherType,
            BigDecimal snapVoucherValue,
            BigDecimal snapVoucherMaxDiscount,
            BigDecimal snapDepositRatePercent,
            BigDecimal snapServiceFeeRatePercent,
            BigDecimal snapVatRatePercent
    ) {}

    public record AvailabilityResponse(
            String roomTypeId,
            String checkIn,
            String checkOut,
            long totalRooms,
            long bookedRooms,
            long availableCount,
            String status
    ) {}

    public record CancelReservationResponse(
            UUID reservationId,
            String status,
            BigDecimal refundAmount,
            BigDecimal depositPaid,
            boolean depositForfeited,
            Instant cancelledAt
    ) {}
}
