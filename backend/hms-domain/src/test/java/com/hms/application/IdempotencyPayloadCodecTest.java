package com.hms.application;

import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.VoucherType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class IdempotencyPayloadCodecTest {

    @Test
    @DisplayName("Round-trip Reservation NIGHTLY: có voucher, có nhiều ngày lễ, có email, có phòng gán, có cancelledAt và chuỗi tiếng Việt/ký tự đặc biệt")
    void roundTripReservationNightlyWithAllNonNullFieldsAndSpecialChars() {
        UUID id = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID roomTypeId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID assignedRoomId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID createdBy = UUID.fromString("44444444-4444-4444-4444-444444444444");
        GuestInfo guest = new GuestInfo("Nguyễn Văn Ánh \"VIP\", phòng:101\\A", "0912345678", "anh.nguyen@example.com");
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(1_250_000),
            Set.of(MonthDay.of(4, 30), MonthDay.of(5, 1)),
            "SALE10",
            VoucherType.PERCENT,
            BigDecimal.TEN,
            BigDecimal.valueOf(200_000),
            2,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 12, 31),
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Instant createdAt = Instant.parse("2026-04-01T03:00:00Z");
        Instant cancelledAt = Instant.parse("2026-04-02T05:30:15Z");

        Reservation original = Reservation.reconstitute(
            id, BookingType.NIGHTLY, roomTypeId, assignedRoomId, createdBy,
            ReservationStatus.CANCELLED, guest, true, 2, 1, 1,
            LocalDate.of(2026, 4, 29), LocalDate.of(2026, 5, 2),
            null, null,
            BigDecimal.valueOf(1_125_000), BigDecimal.valueOf(562_500), true,
            snap, createdAt, cancelledAt, null, null, null, 3L
        );

        String json = IdempotencyPayloadCodec.encodeReservation(original);
        Reservation decoded = IdempotencyPayloadCodec.decodeReservation(json);

        assertEquals(original.getId(), decoded.getId());
        assertEquals(original.getBookingType(), decoded.getBookingType());
        assertEquals(original.getRoomTypeId(), decoded.getRoomTypeId());
        assertEquals(original.getAssignedRoomId(), decoded.getAssignedRoomId());
        assertEquals(original.getCreatedByUserId(), decoded.getCreatedByUserId());
        assertEquals(original.getStatus(), decoded.getStatus());
        assertEquals(original.getGuest(), decoded.getGuest());
        assertEquals(original.isVipGuest(), decoded.isVipGuest());
        assertEquals(original.getAdultCount(), decoded.getAdultCount());
        assertEquals(original.getChild6To11Count(), decoded.getChild6To11Count());
        assertEquals(original.getChildUnder6Count(), decoded.getChildUnder6Count());
        assertEquals(original.getCheckInDate(), decoded.getCheckInDate());
        assertEquals(original.getCheckOutDate(), decoded.getCheckOutDate());
        assertNull(decoded.getHourlyStartTime());
        assertNull(decoded.getHourlyDurationHours());
        assertEquals(original.getDepositRequired(), decoded.getDepositRequired());
        assertEquals(original.getDepositPaid(), decoded.getDepositPaid());
        assertEquals(original.isDepositForfeited(), decoded.isDepositForfeited());
        assertEquals(original.getSnapshot(), decoded.getSnapshot());
        assertEquals(original.getCreatedAt(), decoded.getCreatedAt());
        assertEquals(original.getCancelledAt(), decoded.getCancelledAt());
        assertNull(decoded.getNoShowAt());
        assertNull(decoded.getActualCheckInTime());
        assertNull(decoded.getActualCheckOutTime());
        assertEquals(original.getVersion(), decoded.getVersion());
    }

    @Test
    @DisplayName("Round-trip Reservation HOURLY: không voucher, không ngày lễ, email null, không phòng gán, cancelledAt null")
    void roundTripReservationHourlyWithNullableFieldsNull() {
        UUID id = UUID.fromString("55555555-5555-5555-5555-555555555555");
        UUID roomTypeId = UUID.fromString("66666666-6666-6666-6666-666666666666");
        UUID createdBy = UUID.fromString("77777777-7777-7777-7777-777777777777");
        GuestInfo guest = new GuestInfo("Trần Thị Bích", "0909876543", null);
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(800_000),
            Set.of(),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );
        Instant createdAt = Instant.parse("2026-04-10T01:00:00Z");
        Instant checkInTime = Instant.parse("2026-04-10T03:00:00Z");

        Reservation original = Reservation.reconstitute(
            id, BookingType.HOURLY, roomTypeId, null, createdBy,
            ReservationStatus.CHECKED_IN, guest, false, 2, 0, 0,
            LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 10),
            LocalTime.of(10, 0), 3,
            BigDecimal.valueOf(72_000), BigDecimal.valueOf(72_000), false,
            snap, createdAt, null, null, checkInTime, null, 1L
        );

        String json = IdempotencyPayloadCodec.encodeReservation(original);
        Reservation decoded = IdempotencyPayloadCodec.decodeReservation(json);

        assertEquals(original.getId(), decoded.getId());
        assertEquals(BookingType.HOURLY, decoded.getBookingType());
        assertNull(decoded.getAssignedRoomId());
        assertEquals(original.getGuest(), decoded.getGuest());
        assertNull(decoded.getGuest().guestEmail());
        assertEquals(LocalTime.of(10, 0), decoded.getHourlyStartTime());
        assertEquals(Integer.valueOf(3), decoded.getHourlyDurationHours());
        assertEquals(original.getSnapshot(), decoded.getSnapshot());
        assertNull(decoded.getCancelledAt());
        assertEquals(checkInTime, decoded.getActualCheckInTime());
        assertEquals(1L, decoded.getVersion());
    }

    @Test
    @DisplayName("Giải mã được JSON đã bị PostgreSQL JSONB chuẩn hóa khoảng trắng")
    void decodesJsonWhitespaceNormalizedByJsonb() {
        UUID id = UUID.fromString("55555555-5555-5555-5555-555555555555");
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(800_000), Set.of(MonthDay.of(1, 1)),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30), BigDecimal.valueOf(5), BigDecimal.valueOf(10));
        Reservation original = Reservation.reconstitute(
            id, BookingType.HOURLY, UUID.randomUUID(), null, UUID.randomUUID(),
            ReservationStatus.CONFIRMED, new GuestInfo("Trần Thị Bích", "0909876543", null), false, 2, 0, 0,
            LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 10), LocalTime.of(10, 0), 3,
            BigDecimal.valueOf(72_000), BigDecimal.valueOf(72_000), false,
            snap, Instant.parse("2026-04-10T01:00:00Z"), null, null, null, null, 1L);

        String compact = IdempotencyPayloadCodec.encodeReservation(original);
        // JSONB trả về {"k": "v", "k2": null}: có khoảng trắng sau dấu hai chấm và dấu phẩy
        String jsonb = compact.replace("\":", "\": ").replace(",\"", ", \"").replace("{", "{ ").replace("}", " }");

        Reservation decoded = IdempotencyPayloadCodec.decodeReservation(jsonb);

        assertEquals(original.getId(), decoded.getId());
        assertEquals(original.getGuest(), decoded.getGuest());
        assertNull(decoded.getGuest().guestEmail());
        assertEquals(original.getSnapshot(), decoded.getSnapshot());
        assertEquals(original.getDepositPaid(), decoded.getDepositPaid());
        assertNull(decoded.getCancelledAt());
        assertEquals(1L, decoded.getVersion());
    }

    @Test
    @DisplayName("Round-trip CreateStep2Data, CancelStep2Data, RescheduleStep2Data và InvoiceDraft so từng trường")
    void roundTripStep2PayloadsAndInvoiceDraft() {
        PricingSnapshot snap = new PricingSnapshot(
            BigDecimal.valueOf(1_000_000),
            Set.of(MonthDay.of(4, 30)),
            "OFF300K",
            VoucherType.FIXED,
            BigDecimal.valueOf(300_000),
            null,
            1,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 12, 31),
            BigDecimal.valueOf(30),
            BigDecimal.valueOf(5),
            BigDecimal.valueOf(10)
        );

        IdempotencyPayloadCodec.CreateStep2Data createData = new IdempotencyPayloadCodec.CreateStep2Data(
            BigDecimal.valueOf(600_000),
            snap,
            LocalDate.of(2026, 4, 29),
            LocalDate.of(2026, 5, 1),
            LocalTime.of(14, 0),
            2,
            2, 1, 1
        );
        IdempotencyPayloadCodec.CreateStep2Data decodedCreate =
            IdempotencyPayloadCodec.decodeCreateStep2(IdempotencyPayloadCodec.encodeCreateStep2(createData));
        assertEquals(createData, decodedCreate);

        IdempotencyPayloadCodec.CancelStep2Data cancelData =
            new IdempotencyPayloadCodec.CancelStep2Data(BigDecimal.valueOf(150_000), 2L);
        IdempotencyPayloadCodec.CancelStep2Data decodedCancel =
            IdempotencyPayloadCodec.decodeCancelStep2(IdempotencyPayloadCodec.encodeCancelStep2(cancelData));
        assertEquals(cancelData, decodedCancel);

        IdempotencyPayloadCodec.RescheduleStep2Data reschedData = new IdempotencyPayloadCodec.RescheduleStep2Data(
            snap, BigDecimal.valueOf(900_000), BigDecimal.valueOf(300_000), 3L
        );
        IdempotencyPayloadCodec.RescheduleStep2Data decodedResched =
            IdempotencyPayloadCodec.decodeRescheduleStep2(IdempotencyPayloadCodec.encodeRescheduleStep2(reschedData));
        assertEquals(reschedData, decodedResched);

        InvoiceDraft draft = new InvoiceDraft(
            UUID.fromString("88888888-8888-8888-8888-888888888888"),
            BigDecimal.valueOf(2_000_000),
            BigDecimal.valueOf(200_000),
            BigDecimal.valueOf(300_000),
            BigDecimal.valueOf(500_000),
            BigDecimal.valueOf(400_000),
            BigDecimal.valueOf(200_000),
            BigDecimal.valueOf(300_000),
            BigDecimal.valueOf(3_300_000),
            BigDecimal.valueOf(165_000),
            BigDecimal.valueOf(100_000),
            BigDecimal.valueOf(3_565_000),
            BigDecimal.valueOf(356_500),
            BigDecimal.valueOf(3_921_500),
            BigDecimal.valueOf(600_000),
            BigDecimal.valueOf(3_321_500)
        );
        IdempotencyPayloadCodec.CheckOutStep2Data checkOutData =
            new IdempotencyPayloadCodec.CheckOutStep2Data(draft, 4L);
        IdempotencyPayloadCodec.CheckOutStep2Data decodedCheckOut =
            IdempotencyPayloadCodec.decodeCheckOutStep2(IdempotencyPayloadCodec.encodeCheckOutStep2(checkOutData));
        assertEquals(checkOutData, decodedCheckOut);
    }
}
