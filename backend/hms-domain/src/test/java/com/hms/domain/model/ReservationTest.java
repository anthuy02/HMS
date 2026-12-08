package com.hms.domain.model;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.IllegalStateTransitionException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.service.CancellationPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReservationTest {

    private static final ZoneId ZONE = BusinessZone.ZONE;
    private final CancellationPolicy policy = new CancellationPolicy();

    private static Instant vn(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, ZONE).toInstant();
    }

    private static void assertVndEquals(long expected, BigDecimal actual) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(actual),
            () -> "Expected " + expected + " VND but was " + actual);
    }

    private static PricingSnapshot snapshot(long nightlyRate) {
        return new PricingSnapshot(
            BigDecimal.valueOf(nightlyRate), Set.of(),
            null, null, null, null, null, null, null,
            BigDecimal.valueOf(30), BigDecimal.valueOf(5), BigDecimal.valueOf(10)
        );
    }

    private static Reservation nightly(ReservationStatus status, LocalDate checkIn, LocalDate checkOut, UUID assignedRoomId) {
        return nightlyWithDeposits(status, checkIn, checkOut, assignedRoomId, 300_000, 300_000);
    }

    private static Reservation nightlyWithDeposits(
        ReservationStatus status,
        LocalDate checkIn,
        LocalDate checkOut,
        UUID assignedRoomId,
        long depositRequired,
        long depositPaid
    ) {
        return Reservation.reconstitute(
            UUID.randomUUID(), BookingType.NIGHTLY, UUID.randomUUID(), assignedRoomId, UUID.randomUUID(),
            status, new GuestInfo("Nguyen Van A", "0912345678", "a@example.com"),
            false, 2, 0, 0, checkIn, checkOut, null, null,
            BigDecimal.valueOf(depositRequired), BigDecimal.valueOf(depositPaid), false,
            snapshot(1_000_000), vn(2026, 10, 1, 10, 0, 0), null, null, null, null, 0L
        );
    }

    private static Reservation hourly(ReservationStatus status, LocalDate date, LocalTime startTime, int hours) {
        return Reservation.reconstitute(
            UUID.randomUUID(), BookingType.HOURLY, UUID.randomUUID(), null, UUID.randomUUID(),
            status, new GuestInfo("Nguyen Van A", "0912345678", null),
            false, 2, 0, 0, date, date, startTime, hours,
            BigDecimal.valueOf(120_000), BigDecimal.valueOf(120_000), false,
            snapshot(800_000), vn(2026, 10, 1, 10, 0, 0), null, null, null, null, 0L
        );
    }

    @Test
    @DisplayName("BR-66: Vòng đời đơn đặt phòng - tạo mới CONFIRMED, 4 chuyển hợp lệ và toàn bộ chuyển bất hợp lệ kể cả 3 trạng thái cuối")
    void lifecycleTransitions_validAndInvalid() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);
        UUID roomId = UUID.randomUUID();
        Instant validCheckInTime = vn(2026, 10, 15, 14, 0, 0);
        Instant validCheckOutTime = vn(2026, 10, 16, 12, 0, 0);
        Instant validCancelTime = vn(2026, 10, 14, 14, 0, 0);
        Instant validNoShowTime = vn(2026, 10, 16, 12, 0, 0);

        // Tạo mới -> CONFIRMED
        Reservation created = Reservation.create(
            UUID.randomUUID(), BookingType.NIGHTLY, UUID.randomUUID(), UUID.randomUUID(),
            new GuestInfo("Nguyen Van A", "0912345678", null), false, 2, 0, 0,
            checkIn, checkOut, null, null, BigDecimal.valueOf(300_000), snapshot(1_000_000),
            vn(2026, 10, 1, 10, 0, 0)
        );
        assertEquals(ReservationStatus.CONFIRMED, created.getStatus());

        // CONFIRMED -> CHECKED_OUT bị từ chối (BR-66, BR-83)
        IllegalStateTransitionException exConfOut = assertThrows(IllegalStateTransitionException.class,
            () -> created.checkOut(validCheckOutTime));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exConfOut.getErrorCode());

        // CONFIRMED -> CHECKED_IN -> CHECKED_OUT
        created.checkIn(roomId, validCheckInTime, ZONE, policy);
        assertEquals(ReservationStatus.CHECKED_IN, created.getStatus());
        assertEquals(roomId, created.getAssignedRoomId());
        assertEquals(validCheckInTime, created.getActualCheckInTime());

        // Từ CHECKED_IN: checkIn, cancel, markNoShow đều bị từ chối
        IllegalStateTransitionException exInIn = assertThrows(IllegalStateTransitionException.class,
            () -> created.checkIn(roomId, validCheckInTime, ZONE, policy));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exInIn.getErrorCode());

        IllegalStateTransitionException exInCancel = assertThrows(IllegalStateTransitionException.class,
            () -> created.cancel(validCancelTime, ZONE, policy));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exInCancel.getErrorCode());

        IllegalStateTransitionException exInNoShow = assertThrows(IllegalStateTransitionException.class,
            () -> created.markNoShow(validNoShowTime, ZONE, policy));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exInNoShow.getErrorCode());

        // CHECKED_IN -> CHECKED_OUT
        created.checkOut(validCheckOutTime);
        assertEquals(ReservationStatus.CHECKED_OUT, created.getStatus());
        assertEquals(validCheckOutTime, created.getActualCheckOutTime());

        // 3 trạng thái cuối CHECKED_OUT, CANCELLED, NO_SHOW không chuyển đi đâu được
        for (ReservationStatus terminal : new ReservationStatus[]{
            ReservationStatus.CHECKED_OUT, ReservationStatus.CANCELLED, ReservationStatus.NO_SHOW
        }) {
            Reservation termRes = nightly(terminal, checkIn, checkOut, null);

            IllegalStateTransitionException e1 = assertThrows(IllegalStateTransitionException.class,
                () -> termRes.checkIn(roomId, validCheckInTime, ZONE, policy));
            assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, e1.getErrorCode());

            IllegalStateTransitionException e2 = assertThrows(IllegalStateTransitionException.class,
                () -> termRes.checkOut(validCheckOutTime));
            assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, e2.getErrorCode());

            IllegalStateTransitionException e3 = assertThrows(IllegalStateTransitionException.class,
                () -> termRes.cancel(validCancelTime, ZONE, policy));
            assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, e3.getErrorCode());

            IllegalStateTransitionException e4 = assertThrows(IllegalStateTransitionException.class,
                () -> termRes.markNoShow(validNoShowTime, ZONE, policy));
            assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, e4.getErrorCode());
        }
    }

    @Test
    @DisplayName("BR-21, BR-22, BR-23, BR-24: Hủy đơn tại H >= 24, H = 0, H = -0:01, trước mốc no-show 1s và tại đúng mốc no-show")
    void cancel_refundsAndNoShowBoundary() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);
        UUID roomId = UUID.randomUUID();

        // H = 24:00 -> hoàn 100%, bỏ gán phòng, không sửa depositPaid
        Reservation r1 = nightly(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId);
        BigDecimal refund1 = r1.cancel(vn(2026, 10, 14, 14, 0, 0), ZONE, policy);
        assertVndEquals(300_000, refund1);
        assertEquals(ReservationStatus.CANCELLED, r1.getStatus());
        assertEquals(vn(2026, 10, 14, 14, 0, 0), r1.getCancelledAt());
        assertNull(r1.getAssignedRoomId());
        assertVndEquals(300_000, r1.getDepositPaid());

        // BR-22: H = 0:00 -> hủy thành công, hoàn 0
        Reservation r2 = nightly(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId);
        assertVndEquals(0, r2.cancel(vn(2026, 10, 15, 14, 0, 0), ZONE, policy));
        assertEquals(ReservationStatus.CANCELLED, r2.getStatus());

        // BR-22: H = -0:01 -> hủy thành công, hoàn 0
        Reservation r3 = nightly(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId);
        assertVndEquals(0, r3.cancel(vn(2026, 10, 15, 14, 1, 0), ZONE, policy));
        assertEquals(ReservationStatus.CANCELLED, r3.getStatus());

        // BR-22, BR-24: 11:59:59 ngày hôm sau -> vẫn hủy được, hoàn 0
        Reservation r4 = nightly(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId);
        assertVndEquals(0, r4.cancel(vn(2026, 10, 16, 11, 59, 59), ZONE, policy));
        assertEquals(ReservationStatus.CANCELLED, r4.getStatus());

        // BR-24: đúng 12:00:00 ngày hôm sau -> từ chối hủy (no-show ưu tiên), trạng thái vẫn CONFIRMED
        Reservation r5 = nightly(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId);
        IllegalStateTransitionException exAtDeadline = assertThrows(IllegalStateTransitionException.class,
            () -> r5.cancel(vn(2026, 10, 16, 12, 0, 0), ZONE, policy));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exAtDeadline.getErrorCode());
        assertEquals(ReservationStatus.CONFIRMED, r5.getStatus());
        assertEquals(roomId, r5.getAssignedRoomId());
    }

    @Test
    @DisplayName("BR-21, BR-26 (P4-F01): Hủy đơn tính hoàn trên depositPaid tách biệt depositRequired ở cả 3 bậc H")
    void cancel_refundUsesDepositPaidNotDepositRequired() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);
        UUID roomId = UUID.randomUUID();

        // Ca 1: H = 24:00:00 -> hoàn 100% depositPaid = 250.001 (không phải depositRequired 300.000)
        Instant t1 = vn(2026, 10, 14, 14, 0, 0);
        Reservation r1 = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId, 300_000, 250_001);
        BigDecimal refund1 = r1.cancel(t1, ZONE, policy);
        assertVndEquals(250_001, refund1);
        assertEquals(ReservationStatus.CANCELLED, r1.getStatus());
        assertEquals(t1, r1.getCancelledAt());
        assertNull(r1.getAssignedRoomId());
        assertVndEquals(250_001, r1.getDepositPaid());
        assertVndEquals(300_000, r1.getDepositRequired());

        // Ca 2: H = 12:00:00 -> hoàn 50% depositPaid = R(250.001 * 50%) = R(125.000,5) = 125.001
        Instant t2 = vn(2026, 10, 15, 2, 0, 0);
        Reservation r2 = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId, 300_000, 250_001);
        BigDecimal refund2 = r2.cancel(t2, ZONE, policy);
        assertVndEquals(125_001, refund2);
        assertEquals(ReservationStatus.CANCELLED, r2.getStatus());
        assertEquals(t2, r2.getCancelledAt());
        assertNull(r2.getAssignedRoomId());
        assertVndEquals(250_001, r2.getDepositPaid());
        assertVndEquals(300_000, r2.getDepositRequired());

        // Ca 3: H = 11:59:59 -> hoàn 0
        Instant t3 = vn(2026, 10, 15, 2, 0, 1);
        Reservation r3 = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId, 300_000, 250_001);
        BigDecimal refund3 = r3.cancel(t3, ZONE, policy);
        assertVndEquals(0, refund3);
        assertEquals(ReservationStatus.CANCELLED, r3.getStatus());
        assertEquals(t3, r3.getCancelledAt());
        assertNull(r3.getAssignedRoomId());
        assertVndEquals(250_001, r3.getDepositPaid());
        assertVndEquals(300_000, r3.getDepositRequired());
    }

    @Test
    @DisplayName("BR-24: markNoShow trước mốc bị từ chối; đúng mốc thành công, depositForfeited = true, bỏ gán phòng")
    void markNoShow_boundary() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);
        UUID roomId = UUID.randomUUID();
        Reservation res = nightly(ReservationStatus.CONFIRMED, checkIn, checkOut, roomId);

        // Trước mốc 1 giây -> từ chối, không đổi gì
        IllegalStateTransitionException exBefore = assertThrows(IllegalStateTransitionException.class,
            () -> res.markNoShow(vn(2026, 10, 16, 11, 59, 59), ZONE, policy));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exBefore.getErrorCode());
        assertEquals(ReservationStatus.CONFIRMED, res.getStatus());
        assertFalse(res.isDepositForfeited());
        assertEquals(roomId, res.getAssignedRoomId());

        // Đúng mốc 12:00:00 -> thành công
        Instant deadline = vn(2026, 10, 16, 12, 0, 0);
        res.markNoShow(deadline, ZONE, policy);
        assertEquals(ReservationStatus.NO_SHOW, res.getStatus());
        assertEquals(deadline, res.getNoShowAt());
        assertTrue(res.isDepositForfeited());
        assertNull(res.getAssignedRoomId());
    }

    @Test
    @DisplayName("BR-80, BR-81: checkIn ngoài cửa sổ bị từ chối; đơn đã gán phòng A check-in phòng B bị từ chối 409")
    void checkIn_windowAndAssignedRoom() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);
        UUID roomA = UUID.randomUUID();
        UUID roomB = UUID.randomUUID();

        // Ngoài cửa sổ check-in (trước 00:00 và đúng mốc no-show)
        Reservation res = nightly(ReservationStatus.CONFIRMED, checkIn, checkOut, roomA);
        IllegalStateTransitionException exEarly = assertThrows(IllegalStateTransitionException.class,
            () -> res.checkIn(roomA, vn(2026, 10, 14, 23, 59, 59), ZONE, policy));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exEarly.getErrorCode());
        assertEquals(ReservationStatus.CONFIRMED, res.getStatus());

        IllegalStateTransitionException exLate = assertThrows(IllegalStateTransitionException.class,
            () -> res.checkIn(roomA, vn(2026, 10, 16, 12, 0, 0), ZONE, policy));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exLate.getErrorCode());
        assertEquals(ReservationStatus.CONFIRMED, res.getStatus());

        // Đã gán phòng A nhưng check-in phòng B -> ConflictException(INVALID_OPERATION_STATE, 409)
        ConflictException exWrongRoom = assertThrows(ConflictException.class,
            () -> res.checkIn(roomB, vn(2026, 10, 15, 14, 0, 0), ZONE, policy));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exWrongRoom.getErrorCode());
        assertEquals(ReservationStatus.CONFIRMED, res.getStatus());
        assertEquals(roomA, res.getAssignedRoomId());

        // Check-in đúng phòng A -> thành công
        res.checkIn(roomA, vn(2026, 10, 15, 14, 0, 0), ZONE, policy);
        assertEquals(ReservationStatus.CHECKED_IN, res.getStatus());
        assertEquals(roomA, res.getAssignedRoomId());
    }

    @Test
    @DisplayName("BR-25, BR-08, BR-55: reschedule biên H = 24:00, H = 23:59, HOURLY, trạng thái khác CONFIRMED và bỏ gán phòng")
    void reschedule_boundaries() {
        LocalDate oldIn = LocalDate.of(2026, 10, 15);
        LocalDate oldOut = LocalDate.of(2026, 10, 16);
        LocalDate newIn = LocalDate.of(2026, 10, 20);
        LocalDate newOut = LocalDate.of(2026, 10, 22);
        PricingSnapshot newSnap = snapshot(1_200_000);
        BigDecimal newDep = BigDecimal.valueOf(720_000);
        UUID roomA = UUID.randomUUID();

        // H = 23:59 -> bị từ chối 422, giữ nguyên lịch cũ và assignedRoomId
        Reservation resFail = nightly(ReservationStatus.CONFIRMED, oldIn, oldOut, roomA);
        ValidationException exH2359 = assertThrows(ValidationException.class,
            () -> resFail.reschedule(newIn, newOut, newSnap, newDep, vn(2026, 10, 14, 14, 1, 0), ZONE, policy));
        assertEquals(ErrorCode.INVALID_STAY_DATES, exH2359.getErrorCode());
        assertEquals(oldIn, resFail.getCheckInDate());
        assertEquals(roomA, resFail.getAssignedRoomId());

        // Đơn HOURLY -> bị từ chối 422
        Reservation hourlyRes = hourly(ReservationStatus.CONFIRMED, oldIn, LocalTime.of(10, 0), 2);
        ValidationException exHourly = assertThrows(ValidationException.class,
            () -> hourlyRes.reschedule(newIn, newOut, newSnap, newDep, vn(2026, 10, 13, 10, 0, 0), ZONE, policy));
        assertEquals(ErrorCode.INVALID_STAY_DATES, exHourly.getErrorCode());

        // Trạng thái CHECKED_IN -> bị từ chối 409
        Reservation checkedIn = nightly(ReservationStatus.CHECKED_IN, oldIn, oldOut, roomA);
        IllegalStateTransitionException exState = assertThrows(IllegalStateTransitionException.class,
            () -> checkedIn.reschedule(newIn, newOut, newSnap, newDep, vn(2026, 10, 13, 10, 0, 0), ZONE, policy));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exState.getErrorCode());

        // H = 24:00:00 -> thành công, đổi ngày, chốt snapshot & depositRequired mới, bỏ gán phòng
        Reservation resOk = nightly(ReservationStatus.CONFIRMED, oldIn, oldOut, roomA);
        resOk.reschedule(newIn, newOut, newSnap, newDep, vn(2026, 10, 14, 14, 0, 0), ZONE, policy);
        assertEquals(newIn, resOk.getCheckInDate());
        assertEquals(newOut, resOk.getCheckOutDate());
        assertEquals(newSnap, resOk.getSnapshot());
        assertVndEquals(720_000, resOk.getDepositRequired());
        assertNull(resOk.getAssignedRoomId());
    }

    @Test
    @DisplayName("BR-08: assignRoom và unassignRoom chỉ hợp lệ khi CONFIRMED và đúng điều kiện gán")
    void assignAndUnassignRoom() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);
        UUID roomA = UUID.randomUUID();
        UUID roomB = UUID.randomUUID();

        Reservation res = nightly(ReservationStatus.CONFIRMED, checkIn, checkOut, null);

        // Chưa gán mà bỏ gán -> ConflictException(INVALID_OPERATION_STATE)
        ConflictException exUnassignEmpty = assertThrows(ConflictException.class, res::unassignRoom);
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exUnassignEmpty.getErrorCode());

        // Gán phòng A -> thành công
        res.assignRoom(roomA);
        assertEquals(roomA, res.getAssignedRoomId());

        // Đã gán A mà gán tiếp B -> ConflictException(INVALID_OPERATION_STATE)
        ConflictException exAssignTwice = assertThrows(ConflictException.class, () -> res.assignRoom(roomB));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exAssignTwice.getErrorCode());

        // Bỏ gán -> thành công
        res.unassignRoom();
        assertNull(res.getAssignedRoomId());

        // Không ở CONFIRMED -> IllegalStateTransitionException
        Reservation checkedIn = nightly(ReservationStatus.CHECKED_IN, checkIn, checkOut, roomA);
        IllegalStateTransitionException exAssignState = assertThrows(IllegalStateTransitionException.class,
            () -> checkedIn.assignRoom(roomB));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exAssignState.getErrorCode());

        IllegalStateTransitionException exUnassignState = assertThrows(IllegalStateTransitionException.class,
            checkedIn::unassignRoom);
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exUnassignState.getErrorCode());
    }

    @Test
    @DisplayName("BR-27: updateGuest thành công khi CONFIRMED/CHECKED_IN (không đổi giá/cọc/snapshot/trạng thái); lỗi 409 ở trạng thái cuối")
    void updateGuest_validAndInvalidStates() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);
        GuestInfo updated = new GuestInfo("Tran Thi B", "0987654321", "b@example.com");

        for (ReservationStatus allowed : new ReservationStatus[]{ReservationStatus.CONFIRMED, ReservationStatus.CHECKED_IN}) {
            Reservation res = nightly(allowed, checkIn, checkOut, null);
            PricingSnapshot snapBefore = res.getSnapshot();
            BigDecimal depReqBefore = res.getDepositRequired();
            BigDecimal depPaidBefore = res.getDepositPaid();

            res.updateGuest(updated);

            assertEquals(updated, res.getGuest());
            assertEquals(allowed, res.getStatus());
            assertEquals(snapBefore, res.getSnapshot());
            assertEquals(depReqBefore, res.getDepositRequired());
            assertEquals(depPaidBefore, res.getDepositPaid());
        }

        for (ReservationStatus disallowed : new ReservationStatus[]{
            ReservationStatus.CHECKED_OUT, ReservationStatus.CANCELLED, ReservationStatus.NO_SHOW
        }) {
            Reservation res = nightly(disallowed, checkIn, checkOut, null);
            ConflictException ex = assertThrows(ConflictException.class, () -> res.updateGuest(updated));
            assertEquals(ErrorCode.INVALID_OPERATION_STATE, ex.getErrorCode());
        }
    }

    @Test
    @DisplayName("BR-37: ensureCanAddService chỉ hợp lệ khi CHECKED_IN; 4 trạng thái còn lại ném ConflictException 409")
    void ensureCanAddService_boundaries() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);

        Reservation checkedIn = nightly(ReservationStatus.CHECKED_IN, checkIn, checkOut, null);
        assertDoesNotThrow(checkedIn::ensureCanAddService);

        for (ReservationStatus disallowed : new ReservationStatus[]{
            ReservationStatus.CONFIRMED, ReservationStatus.CHECKED_OUT,
            ReservationStatus.CANCELLED, ReservationStatus.NO_SHOW
        }) {
            Reservation res = nightly(disallowed, checkIn, checkOut, null);
            ConflictException ex = assertThrows(ConflictException.class, res::ensureCanAddService);
            assertEquals(ErrorCode.INVALID_OPERATION_STATE, ex.getErrorCode());
        }
    }

    @Test
    @DisplayName("BR-01, BR-60 (P4-P04): getOccupancyInterval cho NIGHTLY, HOURLY (kể cả kết thúc 24:00) và xung đột khoảng")
    void getOccupancyInterval_andOverlaps() {
        Reservation stay1 = nightly(ReservationStatus.CONFIRMED, LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 11), null);
        Reservation stay2 = nightly(ReservationStatus.CONFIRMED, LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 12), null);
        TimeInterval i1 = stay1.getOccupancyInterval(ZONE);
        TimeInterval i2 = stay2.getOccupancyInterval(ZONE);
        assertEquals(vn(2026, 10, 10, 14, 0, 0), i1.start());
        assertEquals(vn(2026, 10, 11, 12, 0, 0), i1.end());
        assertFalse(i1.overlaps(i2));

        // HOURLY 12:00-14:00 giữa 2 đơn kề nhau -> không giao
        Reservation hGap = hourly(ReservationStatus.CONFIRMED, LocalDate.of(2026, 10, 11), LocalTime.of(12, 0), 2);
        TimeInterval iGap = hGap.getOccupancyInterval(ZONE);
        assertFalse(iGap.overlaps(i1));
        assertFalse(iGap.overlaps(i2));

        // HOURLY 11:00-13:00 -> giao với đơn 10-11
        Reservation hConflict = hourly(ReservationStatus.CONFIRMED, LocalDate.of(2026, 10, 11), LocalTime.of(11, 0), 2);
        assertTrue(hConflict.getOccupancyInterval(ZONE).overlaps(i1));

        // P4-P04: HOURLY 15/10 bắt đầu 21:00, 3 giờ -> [15/10 21:00, 16/10 00:00)
        Reservation hMidnight = hourly(ReservationStatus.CONFIRMED, LocalDate.of(2026, 10, 15), LocalTime.of(21, 0), 3);
        TimeInterval iMidnight = hMidnight.getOccupancyInterval(ZONE);
        assertEquals(vn(2026, 10, 15, 21, 0, 0), iMidnight.start());
        assertEquals(vn(2026, 10, 16, 0, 0, 0), iMidnight.end());
    }

    @Test
    @DisplayName("BR-26, OPEN-37: recordDepositCharge và recordDepositRefund đủ 11 ca oracle")
    void recordDepositCharge_and_recordDepositRefund_oracle() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);

        // 1. Đơn CONFIRMED mới tạo (depositPaid = 0), thu 300.000 -> depositPaid = 300.000
        Reservation created = Reservation.create(
            UUID.randomUUID(), BookingType.NIGHTLY, UUID.randomUUID(), UUID.randomUUID(),
            new GuestInfo("Nguyen Van A", "0912345678", null), false, 2, 0, 0,
            checkIn, checkOut, null, null, BigDecimal.valueOf(300_000), snapshot(1_000_000),
            vn(2026, 10, 1, 10, 0, 0)
        );
        created.recordDepositCharge(BigDecimal.valueOf(300_000));
        assertVndEquals(300_000, created.getDepositPaid());

        // 2. Đổi lịch tăng cọc: depositPaid 300.000, newDepositRequired 450.000 -> thu 150.000, depositPaid = 450.000
        Reservation resUp = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        resUp.reschedule(
            LocalDate.of(2026, 10, 20), LocalDate.of(2026, 10, 22),
            snapshot(1_500_000), BigDecimal.valueOf(450_000),
            vn(2026, 10, 14, 14, 0, 0), ZONE, policy
        );
        resUp.recordDepositCharge(BigDecimal.valueOf(150_000));
        assertVndEquals(450_000, resUp.getDepositPaid());

        // 3. Đổi lịch giảm cọc: depositPaid 300.000, newDepositRequired 200.000 -> hoàn 100.000, depositPaid = 200.000
        Reservation resDown = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        resDown.reschedule(
            LocalDate.of(2026, 10, 20), LocalDate.of(2026, 10, 21),
            snapshot(666_667), BigDecimal.valueOf(200_000),
            vn(2026, 10, 14, 14, 0, 0), ZONE, policy
        );
        resDown.recordDepositRefund(BigDecimal.valueOf(100_000));
        assertVndEquals(200_000, resDown.getDepositPaid());

        // 4. Đổi lịch chênh lệch bằng 0 -> không gọi giao dịch, depositPaid giữ nguyên 300.000
        Reservation resSame = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        resSame.reschedule(
            LocalDate.of(2026, 10, 20), LocalDate.of(2026, 10, 21),
            snapshot(1_000_000), BigDecimal.valueOf(300_000),
            vn(2026, 10, 14, 14, 0, 0), ZONE, policy
        );
        assertVndEquals(300_000, resSame.getDepositPaid());

        // 5. Hủy lúc H = 12:00, depositPaid 300.000 -> hoàn 150.000, depositPaid = 150.000, depositForfeited = true
        Reservation cancelHalf = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        BigDecimal refundHalf = cancelHalf.cancel(vn(2026, 10, 15, 2, 0, 0), ZONE, policy);
        assertVndEquals(150_000, refundHalf);
        cancelHalf.recordDepositRefund(refundHalf);
        assertVndEquals(150_000, cancelHalf.getDepositPaid());
        assertTrue(cancelHalf.isDepositForfeited());

        // 6. Hủy lúc H = 24:00, depositPaid 300.000 -> hoàn 300.000, depositPaid = 0, depositForfeited = false
        Reservation cancelFull = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        BigDecimal refundFull = cancelFull.cancel(vn(2026, 10, 14, 14, 0, 0), ZONE, policy);
        assertVndEquals(300_000, refundFull);
        cancelFull.recordDepositRefund(refundFull);
        assertVndEquals(0, cancelFull.getDepositPaid());
        assertFalse(cancelFull.isDepositForfeited());

        // 7. Hoàn 300.001 khi depositPaid 300.000 -> 422
        Reservation overRefund = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        ValidationException exOver = assertThrows(ValidationException.class,
            () -> overRefund.recordDepositRefund(BigDecimal.valueOf(300_001)));
        assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exOver.getErrorCode());
        assertVndEquals(300_000, overRefund.getDepositPaid());

        // 8. Hoàn đúng 300.000 khi depositPaid 300.000 -> hợp lệ
        assertDoesNotThrow(() -> overRefund.recordDepositRefund(BigDecimal.valueOf(300_000)));
        assertVndEquals(0, overRefund.getDepositPaid());

        // 9. amount = 0, -1, 1.000,5 -> 422 cho cả thu và hoàn
        Reservation invalidAmt = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        for (BigDecimal bad : new BigDecimal[]{BigDecimal.ZERO, BigDecimal.valueOf(-1), new BigDecimal("1000.5")}) {
            ValidationException exCharge = assertThrows(ValidationException.class,
                () -> invalidAmt.recordDepositCharge(bad));
            assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exCharge.getErrorCode());

            ValidationException exRefund = assertThrows(ValidationException.class,
                () -> invalidAmt.recordDepositRefund(bad));
            assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exRefund.getErrorCode());
        }

        // 10. Thu cọc khi đơn CHECKED_IN -> 409
        Reservation checkedIn = nightlyWithDeposits(ReservationStatus.CHECKED_IN, checkIn, checkOut, null, 300_000, 300_000);
        ConflictException exChargeState = assertThrows(ConflictException.class,
            () -> checkedIn.recordDepositCharge(BigDecimal.valueOf(100_000)));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exChargeState.getErrorCode());

        // 11. Hoàn cọc khi đơn NO_SHOW -> 409
        Reservation noShow = nightlyWithDeposits(ReservationStatus.NO_SHOW, checkIn, checkOut, null, 300_000, 300_000);
        ConflictException exRefundState = assertThrows(ConflictException.class,
            () -> noShow.recordDepositRefund(BigDecimal.valueOf(100_000)));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exRefundState.getErrorCode());
    }

    @Test
    @DisplayName("BR-21, OPEN-37 (PG-F01): cancel đặt depositForfeited tại H = 24:00, 23:59, 12:00, 11:59 và depositPaid = 0")
    void cancel_setsDepositForfeited_beforeRefund() {
        LocalDate checkIn = LocalDate.of(2026, 10, 15);
        LocalDate checkOut = LocalDate.of(2026, 10, 16);

        // H = 24:00 -> refund 300.000 == depositPaid -> false
        Reservation r2400 = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        assertVndEquals(300_000, r2400.cancel(vn(2026, 10, 14, 14, 0, 0), ZONE, policy));
        assertFalse(r2400.isDepositForfeited());

        // H = 23:59 -> refund 150.000 < 300.000 -> true
        Reservation r2359 = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        assertVndEquals(150_000, r2359.cancel(vn(2026, 10, 14, 14, 1, 0), ZONE, policy));
        assertTrue(r2359.isDepositForfeited());

        // H = 12:00 -> refund 150.000 < 300.000 -> true
        Reservation r1200 = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        assertVndEquals(150_000, r1200.cancel(vn(2026, 10, 15, 2, 0, 0), ZONE, policy));
        assertTrue(r1200.isDepositForfeited());

        // H = 11:59 -> refund 0 < 300.000 -> true
        Reservation r1159 = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 300_000);
        assertVndEquals(0, r1159.cancel(vn(2026, 10, 15, 2, 1, 0), ZONE, policy));
        assertTrue(r1159.isDepositForfeited());

        // depositPaid = 0 (kể cả H = 11:59) -> refund 0 == 0 -> false
        Reservation rZero = nightlyWithDeposits(ReservationStatus.CONFIRMED, checkIn, checkOut, null, 300_000, 0);
        assertVndEquals(0, rZero.cancel(vn(2026, 10, 15, 2, 1, 0), ZONE, policy));
        assertFalse(rZero.isDepositForfeited());
    }
}
