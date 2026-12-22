package com.hms.application;

import com.hms.application.fake.FakePaymentGateway;
import com.hms.application.fake.InMemoryHolidayRepository;
import com.hms.application.fake.InMemoryIdempotencyStore;
import com.hms.application.fake.InMemoryInvoiceRepository;
import com.hms.application.fake.InMemoryPaymentTransactionRepository;
import com.hms.application.fake.InMemoryReservationRepository;
import com.hms.application.fake.InMemoryRoomRepository;
import com.hms.application.fake.InMemoryRoomTypeRepository;
import com.hms.application.fake.InMemorySystemConfigRepository;
import com.hms.application.fake.InMemoryTransactionRunner;
import com.hms.application.fake.InMemoryVoucherRepository;
import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.FixedClockProvider;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.IllegalStateTransitionException;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.exception.InvalidVoucherException;
import com.hms.domain.exception.PaymentGatewayException;
import com.hms.domain.exception.RoomNotAvailableException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.Holiday;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.model.RoomType;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.hms.domain.model.Voucher;
import com.hms.domain.model.VoucherType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReservationServiceTest {

    private static final ZoneId ZONE = BusinessZone.ZONE;
    private static final UUID ACTOR_ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    private InMemoryReservationRepository reservationRepo;
    private InMemoryRoomTypeRepository roomTypeRepo;
    private InMemoryRoomRepository roomRepo;
    private InMemoryHolidayRepository holidayRepo;
    private InMemorySystemConfigRepository systemConfigRepo;
    private InMemoryVoucherRepository voucherRepo;
    private InMemoryPaymentTransactionRepository paymentTxRepo;
    private FakePaymentGateway paymentGateway;
    private InMemoryIdempotencyStore idempotencyStore;
    private FixedClockProvider clock;
    private InMemoryTransactionRunner txRunner;
    private ReservationService service;

    private RoomType deluxeType;
    private RoomType suiteType;

    private static Instant vn(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, ZONE).toInstant();
    }

    private static void assertVndEquals(long expected, BigDecimal actual) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(actual),
            () -> "Expected " + expected + " VND but was " + actual);
    }

    private static GuestInfo defaultGuest() {
        return new GuestInfo("Nguyen Van A", "0912345678", "a@example.com");
    }

    @BeforeEach
    void setUp() {
        reservationRepo = new InMemoryReservationRepository(ZONE);
        roomTypeRepo = new InMemoryRoomTypeRepository();
        roomRepo = new InMemoryRoomRepository();
        holidayRepo = new InMemoryHolidayRepository();
        systemConfigRepo = new InMemorySystemConfigRepository();
        voucherRepo = new InMemoryVoucherRepository();
        paymentTxRepo = new InMemoryPaymentTransactionRepository(reservationRepo, new InMemoryInvoiceRepository());
        paymentGateway = new FakePaymentGateway();
        idempotencyStore = new InMemoryIdempotencyStore();
        clock = new FixedClockProvider(vn(2026, 4, 1, 10, 0, 0), ZONE);
        txRunner = new InMemoryTransactionRunner(
            reservationRepo, roomTypeRepo, roomRepo, holidayRepo,
            systemConfigRepo, voucherRepo, paymentTxRepo, idempotencyStore
        );
        roomTypeRepo.setTransactionRunner(txRunner);
        reservationRepo.setTransactionRunner(txRunner);

        service = new ReservationService(
            reservationRepo, roomTypeRepo, roomRepo, holidayRepo,
            systemConfigRepo, voucherRepo, paymentTxRepo,
            paymentGateway, idempotencyStore, clock, txRunner
        );

        deluxeType = RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.valueOf(1_000_000), 3);
        suiteType = RoomType.create(UUID.randomUUID(), "SUITE", BigDecimal.valueOf(1_800_000), 4);
        roomTypeRepo.seed(deluxeType);
        roomTypeRepo.seed(suiteType);

        holidayRepo.seed(Holiday.of(4, 30, "Ngày Giải phóng miền Nam"));
        holidayRepo.seed(Holiday.of(5, 1, "Quốc tế Lao động"));

        voucherRepo.seed(Voucher.create(
            "SALE10", VoucherType.PERCENT, BigDecimal.TEN, BigDecimal.valueOf(200_000),
            2, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)
        ));
        voucherRepo.seed(Voucher.create(
            "OFF300K", VoucherType.FIXED, BigDecimal.valueOf(300_000), null,
            1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)
        ));
    }

    private CreateReservationCmd nightlyCmd(UUID roomTypeId, LocalDate in, LocalDate out, String voucherCode) {
        return new CreateReservationCmd(
            BookingType.NIGHTLY, roomTypeId, defaultGuest(), false,
            2, List.of(), in, out, null, 0, voucherCode
        );
    }

    @Test
    @DisplayName("RS-01: searchAvailability loại trừ phòng OUT_OF_SERVICE và phòng xóa mềm, không cộng tổng đơn không chồng")
    void rs01_searchAvailability_excludesOutOfServiceAndSoftDeleted() {
        Room r201 = Room.create(UUID.randomUUID(), "201", deluxeType.getId());
        Room r202 = Room.create(UUID.randomUUID(), "202", deluxeType.getId());
        Room r203Oos = Room.create(UUID.randomUUID(), "203", deluxeType.getId());
        r203Oos.transitionTo(RoomStatus.OUT_OF_SERVICE, "Bảo trì điều hòa");
        Room r204Deleted = Room.reconstitute(
            UUID.randomUUID(), "204", deluxeType.getId(), RoomStatus.AVAILABLE, null, false, true, 0L
        );
        roomRepo.seed(r201);
        roomRepo.seed(r202);
        roomRepo.seed(r203Oos);
        roomRepo.seed(r204Deleted);

        // Đơn A đêm 10-11 và đơn B đêm 12-13 (CONFIRMED)
        service.create(nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), null), ACTOR_ID, "K-RS01-A");
        service.create(nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 12), LocalDate.of(2026, 4, 13), null), ACTOR_ID, "K-RS01-B");

        TimeInterval night11To12 = Reservation.occupancyIntervalOf(
            BookingType.NIGHTLY, LocalDate.of(2026, 4, 11), LocalDate.of(2026, 4, 12), null, null, ZONE
        );
        assertEquals(2, service.searchAvailability(deluxeType.getId(), night11To12));

        // Yêu cầu đêm 10-13 giao cả A và B nhưng A, B không chồng nhau -> còn 1 phòng
        TimeInterval night10To13 = Reservation.occupancyIntervalOf(
            BookingType.NIGHTLY, LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 13), null, null, ZONE
        );
        assertEquals(1, service.searchAvailability(deluxeType.getId(), night10To13));

        // Loại phòng không tồn tại -> 404 ENTITY_NOT_FOUND
        EntityNotFoundException exNotFound = assertThrows(EntityNotFoundException.class,
            () -> service.searchAvailability(UUID.randomUUID(), night11To12));
        assertEquals(ErrorCode.ENTITY_NOT_FOUND, exNotFound.getErrorCode());
    }

    @Test
    @DisplayName("RS-02: searchAvailability bỏ qua đơn CANCELLED giữ phòng cuối (BR-63)")
    void rs02_searchAvailability_ignoresCancelledReservation() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "301", suiteType.getId()));
        Reservation res = service.create(
            nightlyCmd(suiteType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null),
            ACTOR_ID, "K-RS02-CR"
        );
        service.cancel(res.getId(), ACTOR_ID, "K-RS02-CN");

        TimeInterval period = Reservation.occupancyIntervalOf(
            BookingType.NIGHTLY, LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null, null, ZONE
        );
        assertEquals(1, service.searchAvailability(suiteType.getId(), period));
    }

    @Test
    @DisplayName("RS-03: searchAvailability hết phòng ném RoomNotAvailableException 409 (BR-61, BR-63)")
    void rs03_searchAvailability_noRoomThrows409() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "301", suiteType.getId()));
        service.create(
            nightlyCmd(suiteType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null),
            ACTOR_ID, "K-RS03-CR"
        );

        TimeInterval period = Reservation.occupancyIntervalOf(
            BookingType.NIGHTLY, LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null, null, ZONE
        );
        RoomNotAvailableException ex = assertThrows(RoomNotAvailableException.class,
            () -> service.searchAvailability(suiteType.getId(), period));
        assertEquals(ErrorCode.ROOM_NOT_AVAILABLE, ex.getErrorCode());
    }

    @Test
    @DisplayName("RS-04: create thành công thu cọc qua gateway, cập nhật depositPaid = depositRequired và phân loại trẻ em")
    void rs04_create_chargesDepositAndSavesConfirmedReservation() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        roomRepo.seed(Room.create(UUID.randomUUID(), "301", suiteType.getId()));

        Reservation res = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), " SALE10 "),
            ACTOR_ID, "K-CR-1"
        );

        assertEquals(ReservationStatus.CONFIRMED, res.getStatus());
        assertVndEquals(600_000, res.getDepositRequired());
        assertVndEquals(600_000, res.getDepositPaid());
        assertEquals("SALE10", res.getSnapshot().appliedVoucherCode());
        assertEquals(1, paymentGateway.getChargeCount());
        assertEquals(1, paymentTxRepo.count());
        PaymentTransaction tx = paymentTxRepo.findByKey("K-CR-1").orElseThrow();
        assertEquals(TransactionType.DEPOSIT_CHARGE, tx.getType());
        assertEquals(TransactionStatus.SUCCEEDED, tx.getStatus());
        assertEquals(res.getId(), tx.getReservationId());

        // Phân loại trẻ em (13 tuổi -> người lớn, 8 tuổi -> trẻ 6-11, 4 tuổi -> dưới 6) trên SUITE maxCap 4
        CreateReservationCmd familyCmd = new CreateReservationCmd(
            BookingType.NIGHTLY, suiteType.getId(), new GuestInfo("Tran B", "0988888888", null), true,
            1,
            List.of(LocalDate.of(2013, 1, 1), LocalDate.of(2018, 1, 1), LocalDate.of(2022, 1, 1)),
            LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), null, 0, "   "
        );
        Reservation familyRes = service.create(familyCmd, ACTOR_ID, "K-CR-FAM");
        assertEquals(2, familyRes.getAdultCount());
        assertEquals(1, familyRes.getChild6To11Count());
        assertEquals(1, familyRes.getChildUnder6Count());
        assertNull(familyRes.getSnapshot().appliedVoucherCode());

        // Biên depositRequired == 0 (giá đêm 1 đ, cọc 30% -> Money.round(0.3) = 0 đ -> không gọi gateway)
        RoomType microType = RoomType.create(UUID.randomUUID(), "MICRO", BigDecimal.ONE, 2);
        roomTypeRepo.seed(microType);
        roomRepo.seed(Room.create(UUID.randomUUID(), "901", microType.getId()));
        int chargesBeforeMicro = paymentGateway.getChargeCount();
        Reservation zeroDep = service.create(
            nightlyCmd(microType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), null),
            ACTOR_ID, "K-CR-ZERO"
        );
        assertVndEquals(0, zeroDep.getDepositRequired());
        assertVndEquals(0, zeroDep.getDepositPaid());
        assertEquals(chargesBeforeMicro, paymentGateway.getChargeCount());

        // Hết phòng khi create -> RoomNotAvailableException 409; voucher sai/không thỏa -> InvalidVoucherException 422
        RoomNotAvailableException exFull = assertThrows(RoomNotAvailableException.class, () -> service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null),
            ACTOR_ID, "K-CR-FULL"
        ));
        assertEquals(ErrorCode.ROOM_NOT_AVAILABLE, exFull.getErrorCode());
        assertTrue(exFull.isNoDepositAttempted());

        // Thử lại cùng khóa của đơn hết phòng vẫn xác nhận chưa tới bước thu cọc.
        RoomNotAvailableException exRetryFull = assertThrows(RoomNotAvailableException.class, () -> service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null),
            ACTOR_ID, "K-CR-FULL"
        ));
        assertTrue(exRetryFull.isNoDepositAttempted());

        InvalidVoucherException exMissingVoucher = assertThrows(InvalidVoucherException.class, () -> service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), "NOPE99"),
            ACTOR_ID, "K-CR-BAD-V1"
        ));
        assertEquals(ErrorCode.INVALID_VOUCHER, exMissingVoucher.getErrorCode());

        InvalidVoucherException exInapplicableVoucher = assertThrows(InvalidVoucherException.class, () -> service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 21), "SALE10"),
            ACTOR_ID, "K-CR-BAD-V2"
        ));
        assertEquals(ErrorCode.INVALID_VOUCHER, exInapplicableVoucher.getErrorCode());
    }

    @Test
    @DisplayName("RS-05: create khi gateway thu cọc lỗi thì ném 502 và không có đơn nào được lưu (BR-26, OPEN-38, OPEN-41)")
    void rs05_create_gatewayFailureSavesNoReservation() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        paymentGateway.failNextCharge("CARD_DECLINED");

        PaymentGatewayException ex = assertThrows(PaymentGatewayException.class, () -> service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null),
            ACTOR_ID, "K-CR-2"
        ));
        assertEquals(ErrorCode.PAYMENT_GATEWAY_FAILED, ex.getErrorCode());
        assertEquals(0, reservationRepo.count());
        assertEquals(1, paymentTxRepo.count());
        PaymentTransaction failedTx = paymentTxRepo.findByKey("K-CR-2").orElseThrow();
        assertEquals(TransactionStatus.FAILED, failedTx.getStatus());
        assertEquals(InMemoryIdempotencyStore.EntryState.INCOMPLETE, idempotencyStore.getState("K-CR-2"));
    }

    @Test
    @DisplayName("RS-06: create idempotency - cùng key cùng payload replay, khác payload 422, thiếu key 400 (BR-90)")
    void rs06_create_idempotencyReplayConflictAndMissingKey() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        CreateReservationCmd cmd1 = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null
        );
        Reservation first = service.create(cmd1, ACTOR_ID, "K-CR-1");

        // Cùng key + cùng payload -> trả đúng đơn cũ, không gọi gateway lần 2
        Reservation replay = service.create(cmd1, ACTOR_ID, "K-CR-1");
        assertEquals(first.getId(), replay.getId());
        assertEquals(1, paymentGateway.getChargeCount());
        assertEquals(1, reservationRepo.count());

        // Cùng key + khác payload -> 422 IDEMPOTENCY_PAYLOAD_MISMATCH
        CreateReservationCmd cmdDiff = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 13), null
        );
        ValidationException exMismatch = assertThrows(ValidationException.class,
            () -> service.create(cmdDiff, ACTOR_ID, "K-CR-1"));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exMismatch.getErrorCode());

        // Thiếu key (null và blank) -> 400 MISSING_IDEMPOTENCY_KEY
        InvalidConfigException exNullKey = assertThrows(InvalidConfigException.class,
            () -> service.create(cmd1, ACTOR_ID, null));
        assertEquals(ErrorCode.MISSING_IDEMPOTENCY_KEY, exNullKey.getErrorCode());

        InvalidConfigException exBlankKey = assertThrows(InvalidConfigException.class,
            () -> service.create(cmd1, ACTOR_ID, "   "));
        assertEquals(ErrorCode.MISSING_IDEMPOTENCY_KEY, exBlankKey.getErrorCode());
    }

    @Test
    @DisplayName("RS-06b: create khi bản ghi Idempotency đang IN_PROGRESS trả 409 và không gọi gateway (P7P-F03)")
    void rs06b_create_inProgressReturns409() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        CreateReservationCmd cmd = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 12), null
        );
        String canonical = "CREATE|NIGHTLY|" + deluxeType.getId()
            + "|Nguyen Van A|0912345678|a@example.com|false|2||2026-04-10|2026-04-12|<null>|0|<null>";
        idempotencyStore.seedInProgress("K-CR-INPROG", IdempotencyGuard.sha256Hex(canonical), clock.now(), clock.now());

        ConflictException ex = assertThrows(ConflictException.class,
            () -> service.create(cmd, ACTOR_ID, "K-CR-INPROG"));
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ex.getErrorCode());
        assertEquals(0, paymentGateway.getChargeCount());
        assertEquals(InMemoryIdempotencyStore.EntryState.IN_PROGRESS, idempotencyStore.getState("K-CR-INPROG"));
    }

    @Test
    @DisplayName("RS-07: cancel hoàn lỗi rồi retry cùng key thành công, ghi đè 1 dòng SUCCEEDED và trả phòng RESERVED -> AVAILABLE")
    void rs07_cancel_gatewayRefundFailureThenRetrySucceeds() {
        Room r201 = Room.create(UUID.randomUUID(), "201", deluxeType.getId());
        roomRepo.seed(r201);
        Reservation created = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-RS07-CR"
        );
        // Gán trước phòng 201 (AVAILABLE -> RESERVED)
        created.assignRoom(r201.getId());
        r201.transitionTo(RoomStatus.RESERVED, null);
        reservationRepo.seed(created);
        roomRepo.seed(r201);

        // Đặt đồng hồ đúng H = 24:00 (14/04 14:00)
        clock.setNow(vn(2026, 4, 14, 14, 0, 0));
        paymentGateway.failNextRefund("GATEWAY_TIMEOUT");

        // Lần 1: gateway refund lỗi -> 502, đơn vẫn CONFIRMED, phòng vẫn RESERVED, 1 dòng FAILED
        PaymentGatewayException ex = assertThrows(PaymentGatewayException.class,
            () -> service.cancel(created.getId(), ACTOR_ID, "K-CN-1"));
        assertEquals(ErrorCode.PAYMENT_GATEWAY_FAILED, ex.getErrorCode());

        Reservation afterFail = reservationRepo.findById(created.getId()).orElseThrow();
        assertEquals(ReservationStatus.CONFIRMED, afterFail.getStatus());
        assertVndEquals(300_000, afterFail.getDepositPaid());
        assertFalse(afterFail.isDepositForfeited());
        assertEquals(r201.getId(), afterFail.getAssignedRoomId());
        assertEquals(RoomStatus.RESERVED, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
        assertEquals(TransactionStatus.FAILED, paymentTxRepo.findByKey("K-CN-1").orElseThrow().getStatus());
        assertEquals(InMemoryIdempotencyStore.EntryState.INCOMPLETE, idempotencyStore.getState("K-CN-1"));

        // Lần 2: tăng đồng hồ sang H = 23:00 nhưng retry cùng key vẫn giữ lockedTimestamp H = 24:00 -> hoàn đủ 300.000
        clock.setNow(vn(2026, 4, 14, 15, 0, 0));
        Reservation cancelled = service.cancel(created.getId(), ACTOR_ID, "K-CN-1");
        assertEquals(ReservationStatus.CANCELLED, cancelled.getStatus());
        assertVndEquals(0, cancelled.getDepositPaid());
        assertFalse(cancelled.isDepositForfeited());
        assertNull(cancelled.getAssignedRoomId());
        assertEquals(RoomStatus.AVAILABLE, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
        assertEquals(2, paymentGateway.getRefundCount());
        // OPEN-41: chỉ có đúng 1 dòng cho key "K-CN-1" (ghi đè thành SUCCEEDED), cộng 1 dòng tạo đơn ban đầu = 2 dòng tổng
        assertEquals(2, paymentTxRepo.count());
        assertEquals(TransactionStatus.SUCCEEDED, paymentTxRepo.findByKey("K-CN-1").orElseThrow().getStatus());

        // Lần 3: replay cùng key -> không gọi gateway thêm
        Reservation replayed = service.cancel(created.getId(), ACTOR_ID, "K-CN-1");
        assertEquals(ReservationStatus.CANCELLED, replayed.getStatus());
        assertEquals(2, paymentGateway.getRefundCount());
    }

    @Test
    @DisplayName("RS-08: cancel tại H = 12:00 hoàn 50% (depositForfeited = true) và tại H < 12 hoàn 0% không gọi gateway")
    void rs08_cancel_halfRefundAndZeroRefund() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        roomRepo.seed(Room.create(UUID.randomUUID(), "202", deluxeType.getId()));

        Reservation resHalf = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-RS08-CR1"
        );
        clock.setNow(vn(2026, 4, 15, 2, 0, 0)); // H = 12:00
        Reservation afterHalf = service.cancel(resHalf.getId(), ACTOR_ID, "K-CN-2");
        assertEquals(ReservationStatus.CANCELLED, afterHalf.getStatus());
        assertVndEquals(150_000, afterHalf.getDepositPaid());
        assertTrue(afterHalf.isDepositForfeited());
        assertEquals(1, paymentGateway.getRefundCount());

        Reservation resZero = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 21), null),
            ACTOR_ID, "K-RS08-CR2"
        );
        clock.setNow(vn(2026, 4, 20, 3, 0, 0)); // H = 11:00 -> refund = 0 -> không gọi gateway
        Reservation afterZero = service.cancel(resZero.getId(), ACTOR_ID, "K-CN-3");
        assertEquals(ReservationStatus.CANCELLED, afterZero.getStatus());
        assertVndEquals(300_000, afterZero.getDepositPaid());
        assertTrue(afterZero.isDepositForfeited());
        assertEquals(1, paymentGateway.getRefundCount());
    }

    @Test
    @DisplayName("RS-09: reschedule biên H = 23:59 (422) và H = 24:00 (loại trừ chính đơn, thu chênh lệch, trả phòng RESERVED)")
    void rs09_reschedule_hBoundaryExcludesSelfAndReleasesAssignedRoom() {
        // Loại SUITE chỉ có 1 phòng duy nhất
        Room r301 = Room.create(UUID.randomUUID(), "301", suiteType.getId());
        roomRepo.seed(r301);

        Reservation created = service.create(
            nightlyCmd(suiteType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-RS09-CR"
        );
        assertVndEquals(540_000, created.getDepositPaid()); // 30% * 1.800.000
        created.assignRoom(r301.getId());
        r301.transitionTo(RoomStatus.RESERVED, null);
        reservationRepo.seed(created);
        roomRepo.seed(r301);

        RescheduleCmd cmdOverlap = new RescheduleCmd(
            LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), null
        );

        // Tại H = 23:59 (14/04 14:01) -> từ chối 422, giữ nguyên lịch cũ, cọc cũ và phòng 301 RESERVED
        clock.setNow(vn(2026, 4, 14, 14, 1, 0));
        ValidationException ex2359 = assertThrows(ValidationException.class,
            () -> service.reschedule(created.getId(), cmdOverlap, ACTOR_ID, "K-RS09-FAIL"));
        assertEquals(ErrorCode.INVALID_STAY_DATES, ex2359.getErrorCode());
        Reservation stillOld = reservationRepo.findById(created.getId()).orElseThrow();
        assertEquals(LocalDate.of(2026, 4, 16), stillOld.getCheckOutDate());
        assertVndEquals(540_000, stillOld.getDepositPaid());
        assertEquals(r301.getId(), stillOld.getAssignedRoomId());
        assertEquals(RoomStatus.RESERVED, roomRepo.findById(r301.getId()).orElseThrow().getStatus());

        // Tại H = 24:00 (14/04 14:00) -> loại trừ chính đơn nên còn phòng, thu thêm 540.000, trả phòng 301 về AVAILABLE
        clock.setNow(vn(2026, 4, 14, 14, 0, 0));
        Reservation rescheduled = service.reschedule(created.getId(), cmdOverlap, ACTOR_ID, "K-RS09-OK");
        assertEquals(LocalDate.of(2026, 4, 17), rescheduled.getCheckOutDate());
        assertVndEquals(1_080_000, rescheduled.getDepositPaid());
        assertNull(rescheduled.getAssignedRoomId());
        assertEquals(RoomStatus.AVAILABLE, roomRepo.findById(r301.getId()).orElseThrow().getStatus());

        // Replay cùng key -> không gọi gateway thêm
        int chargesAfter = paymentGateway.getChargeCount();
        Reservation replay = service.reschedule(created.getId(), cmdOverlap, ACTOR_ID, "K-RS09-OK");
        assertEquals(LocalDate.of(2026, 4, 17), replay.getCheckOutDate());
        assertEquals(chargesAfter, paymentGateway.getChargeCount());
    }

    @Test
    @DisplayName("RS-10: reschedule hết phòng hoặc gateway lỗi đều giữ nguyên lịch cũ, snapshot cũ, cọc cũ và phòng gán cũ")
    void rs10_reschedule_noRoomOrGatewayFailurePreservesOriginalState() {
        Room r301 = Room.create(UUID.randomUUID(), "301", suiteType.getId());
        roomRepo.seed(r301);

        Reservation target = service.create(
            nightlyCmd(suiteType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-RS10-A"
        );
        service.create(
            nightlyCmd(suiteType.getId(), LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null),
            ACTOR_ID, "K-RS10-B"
        );
        target.assignRoom(r301.getId());
        r301.transitionTo(RoomStatus.RESERVED, null);
        reservationRepo.seed(target);
        roomRepo.seed(r301);

        clock.setNow(vn(2026, 4, 10, 10, 0, 0));

        // 1. Hết phòng (đơn B đang chiếm 20-22) -> 409 ROOM_NOT_AVAILABLE
        RoomNotAvailableException exNoRoom = assertThrows(RoomNotAvailableException.class, () -> service.reschedule(
            target.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null),
            ACTOR_ID, "K-RS10-FULL"
        ));
        assertEquals(ErrorCode.ROOM_NOT_AVAILABLE, exNoRoom.getErrorCode());

        // 2. Còn phòng (23-25) nhưng gateway lỗi khi thu thêm cọc -> 502 PAYMENT_GATEWAY_FAILED
        paymentGateway.failNextCharge("DECLINED");
        PaymentGatewayException exGw = assertThrows(PaymentGatewayException.class, () -> service.reschedule(
            target.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 23), LocalDate.of(2026, 4, 25), null),
            ACTOR_ID, "K-RS10-GW"
        ));
        assertEquals(ErrorCode.PAYMENT_GATEWAY_FAILED, exGw.getErrorCode());

        Reservation unchanged = reservationRepo.findById(target.getId()).orElseThrow();
        assertEquals(LocalDate.of(2026, 4, 15), unchanged.getCheckInDate());
        assertEquals(LocalDate.of(2026, 4, 16), unchanged.getCheckOutDate());
        assertVndEquals(540_000, unchanged.getDepositPaid());
        assertEquals(r301.getId(), unchanged.getAssignedRoomId());
        assertEquals(RoomStatus.RESERVED, roomRepo.findById(r301.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("RS-11a: reschedule giữ voucher SALE10 (minNights = 2) nhưng đổi sang 1 đêm bị từ chối 422 (P7P-F11)")
    void rs11a_reschedule_voucherMinNightsViolatedThrows422() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        Reservation res = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), "SALE10"),
            ACTOR_ID, "K-RS11A-CR"
        );

        InvalidVoucherException ex = assertThrows(InvalidVoucherException.class, () -> service.reschedule(
            res.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 21), null),
            ACTOR_ID, "K-RS11A-RS"
        ));
        assertEquals(ErrorCode.INVALID_VOUCHER, ex.getErrorCode());
        assertEquals(LocalDate.of(2026, 4, 17), reservationRepo.findById(res.getId()).orElseThrow().getCheckOutDate());
    }

    @Test
    @DisplayName("RS-11b: reschedule giữ voucher SALE10 nhưng đổi sang khoảng chứa đêm lễ 30/04 bị từ chối 422 (P7P-F11)")
    void rs11b_reschedule_voucherOnHolidayThrows422() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        Reservation res = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), "SALE10"),
            ACTOR_ID, "K-RS11B-CR"
        );

        InvalidVoucherException ex = assertThrows(InvalidVoucherException.class, () -> service.reschedule(
            res.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 2), null),
            ACTOR_ID, "K-RS11B-RS"
        ));
        assertEquals(ErrorCode.INVALID_VOUCHER, ex.getErrorCode());
        assertEquals(LocalDate.of(2026, 4, 15), reservationRepo.findById(res.getId()).orElseThrow().getCheckInDate());
    }

    @Test
    @DisplayName("RS-11c: reschedule gỡ voucher bằng chuỗi rỗng, áp voucher mới và đổi lịch chênh lệch 0 đ (OPEN-7)")
    void rs11c_reschedule_removeAndApplyNewVoucherAndZeroDelta() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        Reservation res = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), "SALE10"),
            ACTOR_ID, "K-RS11C-CR"
        );
        int chargesBefore = paymentGateway.getChargeCount();
        int refundsBefore = paymentGateway.getRefundCount();

        // Gỡ voucher (""), cùng 2 đêm nên delta == 0 (không gọi gateway)
        Reservation removed = service.reschedule(
            res.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 2), ""),
            ACTOR_ID, "K-RS11C-RM"
        );
        assertNull(removed.getSnapshot().appliedVoucherCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());
        assertEquals(refundsBefore, paymentGateway.getRefundCount());

        // Áp mã voucher mới (" OFF300K ")
        Reservation appliedNew = service.reschedule(
            res.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), " OFF300K "),
            ACTOR_ID, "K-RS11C-NEW"
        );
        assertEquals("OFF300K", appliedNew.getSnapshot().appliedVoucherCode());

        // Áp mã mới không tồn tại -> 422; voucher cũ bị xóa khỏi repo khi giữ null -> 422
        InvalidVoucherException exUnknown = assertThrows(InvalidVoucherException.class, () -> service.reschedule(
            res.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 22), LocalDate.of(2026, 4, 24), "UNKNOWN1"),
            ACTOR_ID, "K-RS11C-UNK"
        ));
        assertEquals(ErrorCode.INVALID_VOUCHER, exUnknown.getErrorCode());

        voucherRepo.remove("OFF300K");
        InvalidVoucherException exRemovedOld = assertThrows(InvalidVoucherException.class, () -> service.reschedule(
            res.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 22), LocalDate.of(2026, 4, 24), null),
            ACTOR_ID, "K-RS11C-OLDGONE"
        ));
        assertEquals(ErrorCode.INVALID_VOUCHER, exRemovedOld.getErrorCode());
    }

    @Test
    @DisplayName("RS-12: markNoShow chuyển NO_SHOW, depositForfeited = true và trả phòng RESERVED -> AVAILABLE (BR-24, BR-08)")
    void rs12_markNoShow_releasesAssignedRoom() {
        Room r201 = Room.create(UUID.randomUUID(), "201", deluxeType.getId());
        Room r202 = Room.create(UUID.randomUUID(), "202", deluxeType.getId());
        roomRepo.seed(r201);
        roomRepo.seed(r202);

        Reservation assigned = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-RS12-A"
        );
        assigned.assignRoom(r201.getId());
        r201.transitionTo(RoomStatus.RESERVED, null);
        reservationRepo.seed(assigned);
        roomRepo.seed(r201);

        // Trước mốc 1 giây -> 409, phòng vẫn RESERVED
        IllegalStateTransitionException exEarly = assertThrows(IllegalStateTransitionException.class,
            () -> service.markNoShow(assigned.getId(), vn(2026, 4, 16, 11, 59, 59)));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exEarly.getErrorCode());
        assertEquals(RoomStatus.RESERVED, roomRepo.findById(r201.getId()).orElseThrow().getStatus());

        // Đúng 12:00:00 ngày kế -> NO_SHOW, phòng 201 về AVAILABLE
        Reservation noShow = service.markNoShow(assigned.getId(), vn(2026, 4, 16, 12, 0, 0));
        assertEquals(ReservationStatus.NO_SHOW, noShow.getStatus());
        assertTrue(noShow.isDepositForfeited());
        assertNull(noShow.getAssignedRoomId());
        assertEquals(RoomStatus.AVAILABLE, roomRepo.findById(r201.getId()).orElseThrow().getStatus());

        // Đơn không gán trước phòng cũng markNoShow thành công
        Reservation unassigned = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 18), LocalDate.of(2026, 4, 19), null),
            ACTOR_ID, "K-RS12-B"
        );
        Reservation noShowUnassigned = service.markNoShow(unassigned.getId(), vn(2026, 4, 19, 12, 0, 0));
        assertEquals(ReservationStatus.NO_SHOW, noShowUnassigned.getStatus());
    }

    @Test
    @DisplayName("RS-13: create fault injection BR-91 - bước 4 lỗi sau khi gateway thành công; retry không thu lần 2 và khớp reservationId")
    void rs13_create_step4StorageFailureThenRetrySkipsGatewayAndMatchesReservationId() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        CreateReservationCmd cmd = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), null
        );

        // Lần 1: bước 3 (tx #1) thành công, bước 4 (lưu Reservation) ném lỗi
        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class, () -> service.create(cmd, ACTOR_ID, "K-CR-FI"));

        assertEquals(0, reservationRepo.count());
        assertEquals(1, paymentGateway.getChargeCount());
        assertEquals(1, paymentTxRepo.count());
        PaymentTransaction txAfterStep3 = paymentTxRepo.findSucceededByKey("K-CR-FI").orElseThrow();
        assertEquals(TransactionStatus.SUCCEEDED, txAfterStep3.getStatus());
        assertNull(txAfterStep3.getReservationId()); // OPEN-46, P8-V02: chưa có đơn -> reservationId = null
        assertEquals(InMemoryIdempotencyStore.EntryState.INCOMPLETE, idempotencyStore.getState("K-CR-FI"));

        // Lần 2: retry cùng key -> bỏ qua gateway, hoàn tất bước 4 và gắn reservationId vào giao dịch (OPEN-46)
        Reservation res = service.create(cmd, ACTOR_ID, "K-CR-FI");
        assertEquals(1, paymentGateway.getChargeCount());
        assertEquals(1, paymentTxRepo.count());
        assertEquals(1, reservationRepo.count());
        assertEquals(ReservationStatus.CONFIRMED, res.getStatus());
        assertVndEquals(600_000, res.getDepositPaid());
        PaymentTransaction txAfterRetry = paymentTxRepo.findSucceededByKey("K-CR-FI").orElseThrow();
        assertEquals(res.getId(), txAfterRetry.getReservationId());
    }

    @Test
    @DisplayName("RS-14: cancel fault injection BR-91 - gateway hoàn thành công, bước 4 lỗi; retry bỏ qua gateway")
    void rs14_cancel_step4StorageFailureThenRetrySkipsGateway() {
        Room r201 = Room.create(UUID.randomUUID(), "201", deluxeType.getId());
        roomRepo.seed(r201);
        Reservation created = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-RS14-CR"
        );
        created.assignRoom(r201.getId());
        r201.transitionTo(RoomStatus.RESERVED, null);
        reservationRepo.seed(created);
        roomRepo.seed(r201);

        clock.setNow(vn(2026, 4, 14, 14, 0, 0));
        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class, () -> service.cancel(created.getId(), ACTOR_ID, "K-CN-FI"));

        assertEquals(1, paymentGateway.getRefundCount());
        assertEquals(ReservationStatus.CONFIRMED, reservationRepo.findById(created.getId()).orElseThrow().getStatus());
        assertVndEquals(300_000, reservationRepo.findById(created.getId()).orElseThrow().getDepositPaid());
        assertEquals(RoomStatus.RESERVED, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
        assertEquals(TransactionStatus.SUCCEEDED, paymentTxRepo.findByKey("K-CN-FI").orElseThrow().getStatus());

        Reservation cancelled = service.cancel(created.getId(), ACTOR_ID, "K-CN-FI");
        assertEquals(1, paymentGateway.getRefundCount());
        assertEquals(ReservationStatus.CANCELLED, cancelled.getStatus());
        assertVndEquals(0, cancelled.getDepositPaid());
        assertFalse(cancelled.isDepositForfeited());
        assertEquals(RoomStatus.AVAILABLE, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("RS-15: reschedule fault injection BR-91 - gateway bước 4 thành công, bước 5 lỗi; retry bỏ qua gateway")
    void rs15_reschedule_step5StorageFailureThenRetrySkipsGateway() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        Reservation created = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-RS15-CR"
        );
        int initialCharges = paymentGateway.getChargeCount();
        RescheduleCmd cmd = new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null);

        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class,
            () -> service.reschedule(created.getId(), cmd, ACTOR_ID, "K-RS-FI"));

        assertEquals(initialCharges + 1, paymentGateway.getChargeCount());
        Reservation rolledBack = reservationRepo.findById(created.getId()).orElseThrow();
        assertEquals(LocalDate.of(2026, 4, 15), rolledBack.getCheckInDate());
        assertVndEquals(300_000, rolledBack.getDepositPaid());
        assertEquals(TransactionStatus.SUCCEEDED, paymentTxRepo.findByKey("K-RS-FI").orElseThrow().getStatus());

        Reservation succeeded = service.reschedule(created.getId(), cmd, ACTOR_ID, "K-RS-FI");
        assertEquals(initialCharges + 1, paymentGateway.getChargeCount());
        assertEquals(LocalDate.of(2026, 4, 20), succeeded.getCheckInDate());
        assertEquals(LocalDate.of(2026, 4, 22), succeeded.getCheckOutDate());
        assertVndEquals(600_000, succeeded.getDepositPaid());
    }

    @Test
    @DisplayName("RS-16: reschedule nhiều lần liên tiếp 1 đêm -> 3 đêm (+600.000) -> 2 đêm (-300.000) (BR-26, OPEN-37)")
    void rs16_reschedule_multipleTimesTracksNetDepositPaid() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        Reservation created = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-RS16-CR"
        );
        assertVndEquals(300_000, created.getDepositPaid());

        // Lần 1: 1 đêm -> 3 đêm (thu thêm 600.000, depositPaid = 900.000)
        Reservation step1 = service.reschedule(
            created.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 23), null),
            ACTOR_ID, "K-RS16-1"
        );
        assertVndEquals(900_000, step1.getDepositPaid());
        assertEquals(2, paymentGateway.getChargeCount());
        assertEquals(0, paymentGateway.getRefundCount());

        // Lần 2: 3 đêm -> 2 đêm (hoàn 300.000, depositPaid = 600.000)
        Reservation step2 = service.reschedule(
            created.getId(), new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null),
            ACTOR_ID, "K-RS16-2"
        );
        assertVndEquals(600_000, step2.getDepositPaid());
        assertEquals(2, paymentGateway.getChargeCount());
        assertEquals(1, paymentGateway.getRefundCount());
    }

    @Test
    @DisplayName("RS-17: IdempotencyGuard.sha256Hex trả đúng giá trị SHA-256 tính trước, khớp ^[0-9a-f]{64}$ (P7P-F13)")
    void rs17_sha256Hex_matchesPrecomputedDigestAndFormat() {
        String canonical = "CANCEL|00000000-0000-0000-0000-000000000001";
        String actual = IdempotencyGuard.sha256Hex(canonical);
        assertEquals("317e3872206d8094198f4217078b6e68fe5f545fe4ec47287a21b4108c2b7390", actual);
        assertTrue(actual.matches("^[0-9a-f]{64}$"));
    }

    @Test
    @DisplayName("RS-18: searchAvailability ném 409 ROOM_NOT_AVAILABLE khi nguồn cung giảm dưới nhu cầu hiện có (BR-61, BR-63, P7-F01)")
    void rs18_searchAvailability_throws409WhenSupplyDropsBelowDemand() {
        Room r201 = Room.create(UUID.randomUUID(), "201", deluxeType.getId());
        Room r202 = Room.create(UUID.randomUUID(), "202", deluxeType.getId());
        roomRepo.seed(r201);
        roomRepo.seed(r202);

        // 2 đơn CONFIRMED cho đêm 10-11 khi loại phòng còn 2 phòng khả dụng
        service.create(nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), null), ACTOR_ID, "K-RS18-1");
        service.create(nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), null), ACTOR_ID, "K-RS18-2");

        // Sau đó 1 phòng chuyển OUT_OF_SERVICE -> activeSupply = 1, maxDemand = 2 -> countAvailable = -1 <= 0
        roomRepo.seed(Room.reconstitute(
            r202.getId(), "202", deluxeType.getId(), RoomStatus.OUT_OF_SERVICE, "Bảo trì đột xuất", false, false, 1L
        ));

        TimeInterval night10To11 = Reservation.occupancyIntervalOf(
            BookingType.NIGHTLY, LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), null, null, ZONE
        );
        RoomNotAvailableException ex = assertThrows(RoomNotAvailableException.class,
            () -> service.searchAvailability(deluxeType.getId(), night10To11));
        assertEquals(ErrorCode.ROOM_NOT_AVAILABLE, ex.getErrorCode());
        assertEquals(409, ex.getErrorCode().getHttpStatus());
    }

    @Test
    @DisplayName("P8-T02 (P8-V02, P8-V04): findByIdForUpdate ngoài tx bị từ chối; bước 3 ghi reservationId=null; retry gắn reservationId")
    void p8v02_p8v04_create_nullReservationIdOnStep3FailureThenLinkedOnRetryAndLockInTx() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        CreateReservationCmd cmd = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), null
        );

        // (a) Test của fake (P8P-F06): gọi findByIdForUpdate ngoài giao dịch bị từ chối
        assertThrows(IllegalStateException.class, () -> roomTypeRepo.findByIdForUpdate(deluxeType.getId()));

        // (b) Tái hiện P8-V02, P8-V04: giao dịch ngoài lỗi khi lưu đơn -> đơn không tồn tại, giao dịch DEPOSIT_CHARGE SUCCEEDED với reservationId = null
        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class, () -> service.create(cmd, ACTOR_ID, "K-V02-1"));

        assertEquals(0, reservationRepo.count());
        assertEquals(1, paymentGateway.getChargeCount());
        PaymentTransaction txAfterFail = paymentTxRepo.findSucceededByKey("K-V02-1").orElseThrow();
        assertEquals(TransactionType.DEPOSIT_CHARGE, txAfterFail.getType());
        assertEquals(TransactionStatus.SUCCEEDED, txAfterFail.getStatus());
        assertNull(txAfterFail.getReservationId());

        // (c) Retry cùng key: bỏ qua gateway, tạo được đơn và gắn reservationId vào giao dịch
        Reservation res = service.create(cmd, ACTOR_ID, "K-V02-1");
        assertEquals(1, paymentGateway.getChargeCount());
        assertEquals(1, reservationRepo.count());
        PaymentTransaction txAfterRetry = paymentTxRepo.findSucceededByKey("K-V02-1").orElseThrow();
        assertEquals(res.getId(), txAfterRetry.getReservationId());
    }

    @Test
    @DisplayName("P8-T03a (P8-V03): create retry sau khi giá phòng tăng dùng dữ liệu bước 2 đã lưu, depositPaid=600.000 (OPEN-45)")
    void p8v03_create_retryAfterPriceChangeUsesSavedStep2DepositAndSnapshot() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        CreateReservationCmd cmd = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), null
        );

        // Lần 1: giá 1.000.000/đêm * 2 đêm -> cọc 600.000; bước 4 lỗi
        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class, () -> service.create(cmd, ACTOR_ID, "K-V03-CR"));
        assertEquals(1, paymentGateway.getChargeCount());

        // Đổi giá DELUXE lên 2.000.000/đêm trước khi retry
        roomTypeRepo.seed(RoomType.create(deluxeType.getId(), "DELUXE", BigDecimal.valueOf(2_000_000), 3));

        // Lần 2: retry cùng key -> không gọi gateway lần 2, dùng dữ liệu bước 2 đã lưu (600.000, giá 1.000.000)
        Reservation res = service.create(cmd, ACTOR_ID, "K-V03-CR");
        assertEquals(1, paymentGateway.getChargeCount());
        assertVndEquals(600_000, res.getDepositRequired());
        assertVndEquals(600_000, res.getDepositPaid());
        assertVndEquals(1_000_000, res.getSnapshot().nightlyRate());
    }

    @Test
    @DisplayName("P8-T03b (P8-V03, P8-V04): reschedule retry sau khi giá phòng tăng dùng dữ liệu bước 2 đã lưu và khóa trong tx (OPEN-45, OPEN-46)")
    void p8v03_reschedule_retryAfterPriceChangeUsesSavedStep2DeltaAndSnapshot() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        Reservation created = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-V03-RS-CR"
        );
        int chargesAfterCreate = paymentGateway.getChargeCount();

        // Lần 1 đổi sang 2 đêm: cọc mới 600.000, delta = +300.000; bước 4 lỗi
        RescheduleCmd cmd = new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null);
        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class,
            () -> service.reschedule(created.getId(), cmd, ACTOR_ID, "K-V03-RS"));
        assertEquals(chargesAfterCreate + 1, paymentGateway.getChargeCount());

        // Đổi giá DELUXE lên 2.000.000/đêm trước khi retry
        roomTypeRepo.seed(RoomType.create(deluxeType.getId(), "DELUXE", BigDecimal.valueOf(2_000_000), 3));

        // Lần 2: retry cùng key -> không gọi gateway thêm, giữ snapshot giá 1.000.000 và depositPaid = 600.000
        Reservation rescheduled = service.reschedule(created.getId(), cmd, ACTOR_ID, "K-V03-RS");
        assertEquals(chargesAfterCreate + 1, paymentGateway.getChargeCount());
        assertEquals(LocalDate.of(2026, 4, 20), rescheduled.getCheckInDate());
        assertEquals(LocalDate.of(2026, 4, 22), rescheduled.getCheckOutDate());
        assertVndEquals(600_000, rescheduled.getDepositRequired());
        assertVndEquals(600_000, rescheduled.getDepositPaid());
        assertVndEquals(1_000_000, rescheduled.getSnapshot().nightlyRate());
    }

    @Test
    @DisplayName("P8-T04 (P8-V05): replay create, reschedule, cancel sau khi đơn đổi trạng thái vẫn trả đúng bản chụp lần đầu (BR-90, D4)")
    void p8v05_replay_createRescheduleCancelReturnFirstTimeSnapshots() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        CreateReservationCmd cmd1 = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), null
        );

        // (a) create -> cancel -> replay create trong 24h phải trả CONFIRMED (depositPaid = 600.000, cancelledAt = null)
        Reservation created = service.create(cmd1, ACTOR_ID, "K-V05-CR");
        assertEquals(ReservationStatus.CONFIRMED, created.getStatus());
        assertVndEquals(600_000, created.getDepositPaid());

        clock.setNow(vn(2026, 4, 1, 12, 0, 0));
        Reservation cancelled = service.cancel(created.getId(), ACTOR_ID, "K-V05-CN");
        assertEquals(ReservationStatus.CANCELLED, cancelled.getStatus());
        assertVndEquals(0, cancelled.getDepositPaid());

        Reservation replayCreate = service.create(cmd1, ACTOR_ID, "K-V05-CR");
        assertEquals(created.getId(), replayCreate.getId());
        assertEquals(ReservationStatus.CONFIRMED, replayCreate.getStatus());
        assertVndEquals(600_000, replayCreate.getDepositPaid());
        assertNull(replayCreate.getCancelledAt());
        assertEquals(ReservationStatus.CANCELLED, reservationRepo.findById(created.getId()).orElseThrow().getStatus());

        // (b) create đơn 2 -> reschedule -> cancel -> replay reschedule trả CONFIRMED với lịch mới
        CreateReservationCmd cmd2 = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 21), null
        );
        Reservation created2 = service.create(cmd2, ACTOR_ID, "K-V05-CR2");
        RescheduleCmd reschedCmd = new RescheduleCmd(LocalDate.of(2026, 4, 22), LocalDate.of(2026, 4, 24), null);
        Reservation rescheduled = service.reschedule(created2.getId(), reschedCmd, ACTOR_ID, "K-V05-RS");
        service.cancel(created2.getId(), ACTOR_ID, "K-V05-CN2");

        Reservation replayReschedule = service.reschedule(created2.getId(), reschedCmd, ACTOR_ID, "K-V05-RS");
        assertEquals(ReservationStatus.CONFIRMED, replayReschedule.getStatus());
        assertEquals(LocalDate.of(2026, 4, 22), replayReschedule.getCheckInDate());
        assertEquals(LocalDate.of(2026, 4, 24), replayReschedule.getCheckOutDate());
        assertVndEquals(600_000, replayReschedule.getDepositPaid());
        assertEquals(rescheduled.getId(), replayReschedule.getId());

        // (c) replay cancel trả đúng bản chụp CANCELLED với cancelledAt lần đầu
        Reservation replayCancel = service.cancel(created.getId(), ACTOR_ID, "K-V05-CN");
        assertEquals(ReservationStatus.CANCELLED, replayCancel.getStatus());
        assertEquals(cancelled.getCancelledAt(), replayCancel.getCancelledAt());
        assertVndEquals(0, replayCancel.getDepositPaid());
    }

    @Test
    @DisplayName("P8-T07 (OPEN-47, P8P-F01): retry create khi suất cuối bị đơn khác lấy sau khi đã thu cọc -> 409, giữ tx SUCCEEDED reservationId=null")
    void p8v07_create_retryWhenLastRoomTakenAfterDepositSucceededThrows409AndKeepsTx() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        CreateReservationCmd cmd = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), null
        );

        // Lần 1: gateway thu thành công, bước 4 lỗi
        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class, () -> service.create(cmd, ACTOR_ID, "K-V07-1"));
        assertEquals(1, paymentGateway.getChargeCount());

        // Đơn khác đặt thành công suất cuối cùng trong cùng khoảng ngày
        Reservation other = service.create(cmd, ACTOR_ID, "K-V07-OTHER");
        int chargesBeforeRetry = paymentGateway.getChargeCount();

        // Retry key K-V07-1 -> bước 1 hết phòng ném 409, không gọi gateway, không tự hoàn, giữ tx SUCCEEDED với reservationId = null
        RoomNotAvailableException ex = assertThrows(RoomNotAvailableException.class,
            () -> service.create(cmd, ACTOR_ID, "K-V07-1"));
        assertEquals(ErrorCode.ROOM_NOT_AVAILABLE, ex.getErrorCode());
        assertFalse(ex.isNoDepositAttempted());
        assertEquals(chargesBeforeRetry, paymentGateway.getChargeCount());
        assertEquals(0, paymentGateway.getRefundCount());

        PaymentTransaction tx1 = paymentTxRepo.findByKey("K-V07-1").orElseThrow();
        assertEquals("TX-K-V07-1", tx1.getTransactionId());
        assertEquals(TransactionStatus.SUCCEEDED, tx1.getStatus());
        assertNull(tx1.getReservationId());

        assertEquals(1, reservationRepo.count());
        assertTrue(reservationRepo.findById(other.getId()).isPresent());
        assertEquals(InMemoryIdempotencyStore.EntryState.INCOMPLETE, idempotencyStore.getState("K-V07-1"));
    }

    @Test
    @DisplayName("P9-T2 (T2, P9-V02, OPEN-49): hủy lỗi bước 4 -> key mới nhận 409 không gọi gateway; key cũ hoàn tất và nhả phòng 1 lần")
    void t2_cancel_newKeyAfterStep4FailureThrows409AndOldKeyCompletes() {
        Room r201 = Room.create(UUID.randomUUID(), "201", deluxeType.getId());
        roomRepo.seed(r201);
        Reservation created = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-T2-CR"
        );
        created.assignRoom(r201.getId());
        r201.transitionTo(RoomStatus.RESERVED, null);
        reservationRepo.seed(created);
        roomRepo.seed(r201);

        // H = 24:00 -> hoàn 100% (300.000); bước 3 hoàn thành công, bước 4 lưu hủy lỗi
        clock.setNow(vn(2026, 4, 14, 14, 0, 0));
        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class, () -> service.cancel(created.getId(), ACTOR_ID, "K-CN-1"));
        assertEquals(1, paymentGateway.getRefundCount());
        int txCountAfterFail = paymentTxRepo.count();
        assertEquals(ReservationStatus.CONFIRMED, reservationRepo.findById(created.getId()).orElseThrow().getStatus());

        // (a) Hủy lại bằng key mới -> 409 INVALID_OPERATION_STATE, không gọi gateway, không tạo tx mới
        ConflictException exDiffKey = assertThrows(ConflictException.class,
            () -> service.cancel(created.getId(), ACTOR_ID, "K-CN-2"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exDiffKey.getErrorCode());
        assertEquals(1, paymentGateway.getRefundCount());
        assertEquals(txCountAfterFail, paymentTxRepo.count());
        assertEquals(RoomStatus.RESERVED, roomRepo.findById(r201.getId()).orElseThrow().getStatus());

        // (b) Retry bằng key cũ -> hoàn tất hủy, ghi đúng cọc còn lại (0), giải phóng phòng 1 lần
        Reservation cancelled = service.cancel(created.getId(), ACTOR_ID, "K-CN-1");
        assertEquals(1, paymentGateway.getRefundCount());
        assertEquals(ReservationStatus.CANCELLED, cancelled.getStatus());
        assertVndEquals(0, cancelled.getDepositPaid());
        assertFalse(cancelled.isDepositForfeited());
        assertNull(cancelled.getAssignedRoomId());
        assertEquals(RoomStatus.AVAILABLE, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("P9-T3 (T3a, T3b, P9-V03, OPEN-49): K2 bị chặn trước gateway khi K1 dở dang; K1 dừng trước bước 3 -> K2 xong -> retry K1 nhận 409 giữ dữ liệu K2")
    void t3_reschedule_pendingTxBlocksNewKeyAndVersionMismatchRejectsRetry() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        roomRepo.seed(Room.create(UUID.randomUUID(), "202", deluxeType.getId()));

        // Nhánh (a): K1 thu chênh lệch (+300.000) xong nhưng lưu lỗi -> K2 bị chặn 409 trước gateway -> retry K1 hoàn tất
        Reservation resA = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-T3A-CR"
        );
        RescheduleCmd cmd2Nights = new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null);
        RescheduleCmd cmd3Nights = new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 23), null);

        reservationRepo.failOnNextSave();
        assertThrows(IllegalStateException.class,
            () -> service.reschedule(resA.getId(), cmd2Nights, ACTOR_ID, "K-T3A-1"));
        int chargesAfterK1 = paymentGateway.getChargeCount();

        ConflictException exK2Blocked = assertThrows(ConflictException.class,
            () -> service.reschedule(resA.getId(), cmd3Nights, ACTOR_ID, "K-T3A-2"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exK2Blocked.getErrorCode());
        assertEquals(chargesAfterK1, paymentGateway.getChargeCount());

        Reservation k1Done = service.reschedule(resA.getId(), cmd2Nights, ACTOR_ID, "K-T3A-1");
        assertEquals(chargesAfterK1, paymentGateway.getChargeCount());
        assertEquals(LocalDate.of(2026, 4, 22), k1Done.getCheckOutDate());
        assertVndEquals(600_000, k1Done.getDepositRequired());
        assertVndEquals(600_000, k1Done.getDepositPaid());

        // Nhánh (b): K1 dừng ở bước 3 FAILED (không có tx SUCCEEDED), K2 đổi sang 3 đêm thành công -> retry K1 bị 409 CONCURRENT_CONFLICT
        Reservation resB = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-T3B-CR"
        );
        paymentGateway.failNextCharge("GW_ERR");
        assertThrows(PaymentGatewayException.class,
            () -> service.reschedule(resB.getId(), cmd2Nights, ACTOR_ID, "K-T3B-1"));

        Reservation k2Done = service.reschedule(resB.getId(), cmd3Nights, ACTOR_ID, "K-T3B-2");
        assertEquals(LocalDate.of(2026, 4, 23), k2Done.getCheckOutDate());
        assertVndEquals(900_000, k2Done.getDepositRequired());
        assertVndEquals(900_000, k2Done.getDepositPaid());
        int chargesBeforeK1Retry = paymentGateway.getChargeCount();

        ConflictException exVersionMismatch = assertThrows(ConflictException.class,
            () -> service.reschedule(resB.getId(), cmd2Nights, ACTOR_ID, "K-T3B-1"));
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, exVersionMismatch.getErrorCode());
        assertEquals(chargesBeforeK1Retry, paymentGateway.getChargeCount());

        Reservation afterK1Retry = reservationRepo.findById(resB.getId()).orElseThrow();
        assertEquals(LocalDate.of(2026, 4, 20), afterK1Retry.getCheckInDate());
        assertEquals(LocalDate.of(2026, 4, 23), afterK1Retry.getCheckOutDate());
        assertVndEquals(900_000, afterK1Retry.getDepositRequired());
        assertVndEquals(900_000, afterK1Retry.getDepositPaid());
    }

    @Test
    @DisplayName("P9-T4 (T4, P9-V04, OPEN-50, BR-90, P9P-F01, P9P-F06): sau 24h dùng lại key khác đơn/loại -> 422, lặp cùng đơn & loại -> 409, giữ nguyên bản ghi cũ và đơn A vẫn hủy được")
    void t4_expiredKeyReuse_rejectedAcrossAllPaymentOps() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        roomRepo.seed(Room.create(UUID.randomUUID(), "202", deluxeType.getId()));
        roomRepo.seed(Room.create(UUID.randomUUID(), "203", deluxeType.getId()));

        // Tạo đơn A bằng key "K-EXP-1" (DEPOSIT_CHARGE SUCCEEDED 300.000) và đơn B bằng key riêng
        CreateReservationCmd cmdA = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null
        );
        Reservation resA = service.create(cmdA, ACTOR_ID, "K-EXP-1");
        Reservation resB = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-T4-B"
        );

        // Tạo dòng DEPOSIT_CHARGE FAILED với key "K-FAIL-1"
        paymentGateway.failNextCharge("GW_FAIL");
        assertThrows(PaymentGatewayException.class, () -> service.create(cmdA, ACTOR_ID, "K-FAIL-1"));
        assertEquals(TransactionStatus.FAILED, paymentTxRepo.findByKey("K-FAIL-1").orElseThrow().getStatus());

        // Tăng đồng hồ +25 giờ (hết hạn OPEN-30)
        clock.setNow(vn(2026, 4, 2, 11, 0, 0));
        int chargesBefore = paymentGateway.getChargeCount();
        int refundsBefore = paymentGateway.getRefundCount();

        // (a) Ca nhóm trưởng (P9-V04): dùng lại "K-EXP-1" (của A) để đổi lịch đơn B -> 422, đơn B không nhận tiền của A
        RescheduleCmd reschedB = new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null);
        ValidationException exCrossRes = assertThrows(ValidationException.class,
            () -> service.reschedule(resB.getId(), reschedB, ACTOR_ID, "K-EXP-1"));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exCrossRes.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());
        assertVndEquals(300_000, reservationRepo.findById(resB.getId()).orElseThrow().getDepositPaid());
        assertEquals(InMemoryIdempotencyStore.EntryState.COMPLETED, idempotencyStore.getState("K-EXP-1"));

        // (b) Kiểm cả dòng FAILED: dùng lại "K-FAIL-1" để đổi lịch đơn B -> 422, không ghi đè dòng FAILED
        ValidationException exCrossFailed = assertThrows(ValidationException.class,
            () -> service.reschedule(resB.getId(), reschedB, ACTOR_ID, "K-FAIL-1"));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exCrossFailed.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());
        assertEquals(TransactionStatus.FAILED, paymentTxRepo.findByKey("K-FAIL-1").orElseThrow().getStatus());
        assertEquals(InMemoryIdempotencyStore.EntryState.INCOMPLETE, idempotencyStore.getState("K-FAIL-1"));

        // (c1) Cùng đơn A nhưng khác thao tác (cancel bằng key tạo đơn) -> 422
        ValidationException exDiffOp = assertThrows(ValidationException.class,
            () -> service.cancel(resA.getId(), ACTOR_ID, "K-EXP-1"));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exDiffOp.getErrorCode());
        assertEquals(refundsBefore, paymentGateway.getRefundCount());
        assertEquals(InMemoryIdempotencyStore.EntryState.COMPLETED, idempotencyStore.getState("K-EXP-1"));

        // (c2) Gọi lặp cùng đơn, cùng loại thao tác create sau 24h ("K-EXP-1" có resId=A và "K-FAIL-1" có resId=null) -> 409 (BR-90, P9P-F06)
        ConflictException exRepeatCreate = assertThrows(ConflictException.class,
            () -> service.create(cmdA, ACTOR_ID, "K-EXP-1"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exRepeatCreate.getErrorCode());
        ConflictException exRepeatFailedCreate = assertThrows(ConflictException.class,
            () -> service.create(cmdA, ACTOR_ID, "K-FAIL-1"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exRepeatFailedCreate.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());
        assertEquals(InMemoryIdempotencyStore.EntryState.COMPLETED, idempotencyStore.getState("K-EXP-1"));
        assertEquals(InMemoryIdempotencyStore.EntryState.INCOMPLETE, idempotencyStore.getState("K-FAIL-1"));

        // Hồi quy P9P-F01: đơn A vẫn hủy được bằng key mới hợp lệ (không bị 409 oan do OPEN-49)
        Reservation cancelledA = service.cancel(resA.getId(), ACTOR_ID, "K-CANCEL-A-OK");
        assertEquals(ReservationStatus.CANCELLED, cancelledA.getStatus());
        assertEquals(refundsBefore + 1, paymentGateway.getRefundCount());
    }

    @Test
    @DisplayName("P9-T1b (OPEN-48): hai cancel hoặc hai reschedule chạy chồng nhau trên cùng đơn -> yêu cầu B nhận 409 CONCURRENT_CONFLICT")
    void t1b_cancelAndReschedule_concurrentDifferentKeys_rejectedWith409() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        roomRepo.seed(Room.create(UUID.randomUUID(), "202", deluxeType.getId()));

        // (a) Hai cancel chồng nhau
        Reservation res1 = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-T1B-CR1"
        );
        RuntimeException[] cancelBEx = new RuntimeException[1];
        paymentGateway.setBeforeNextCallHook(() -> txRunner.runAsConcurrentRequest(() -> {
            try {
                service.cancel(res1.getId(), ACTOR_ID, "K-T1B-CN-B");
            } catch (RuntimeException ex) {
                cancelBEx[0] = ex;
            }
        }));
        Reservation cancelled = service.cancel(res1.getId(), ACTOR_ID, "K-T1B-CN-A");
        assertEquals(ReservationStatus.CANCELLED, cancelled.getStatus());
        assertTrue(cancelBEx[0] instanceof ConflictException);
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ((ConflictException) cancelBEx[0]).getErrorCode());
        assertEquals(1, paymentGateway.getRefundCount());

        // (b) Hai reschedule chồng nhau
        Reservation res2 = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-T1B-CR2"
        );
        int chargesBefore = paymentGateway.getChargeCount();
        RescheduleCmd cmdA = new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null);
        RescheduleCmd cmdB = new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 23), null);
        RuntimeException[] reschedBEx = new RuntimeException[1];
        paymentGateway.setBeforeNextCallHook(() -> txRunner.runAsConcurrentRequest(() -> {
            try {
                service.reschedule(res2.getId(), cmdB, ACTOR_ID, "K-T1B-RS-B");
            } catch (RuntimeException ex) {
                reschedBEx[0] = ex;
            }
        }));
        Reservation rescheduled = service.reschedule(res2.getId(), cmdA, ACTOR_ID, "K-T1B-RS-A");
        assertEquals(LocalDate.of(2026, 4, 22), rescheduled.getCheckOutDate());
        assertTrue(reschedBEx[0] instanceof ConflictException);
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ((ConflictException) reschedBEx[0]).getErrorCode());
        assertEquals(chargesBefore + 1, paymentGateway.getChargeCount());
    }

    @Test
    @DisplayName("P9-T1c (BR-64, OPEN-46, P9P-F05): hai create song song vào suất cuối -> yêu cầu thứ hai bị từ chối 409 khi xin khóa loại phòng")
    void t1c_create_concurrentLastRoom_secondRejectedWith409() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        CreateReservationCmd cmd = nightlyCmd(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 17), null
        );
        RuntimeException[] createBEx = new RuntimeException[1];
        paymentGateway.setBeforeNextCallHook(() -> txRunner.runAsConcurrentRequest(() -> {
            try {
                service.create(cmd, ACTOR_ID, "K-T1C-B");
            } catch (RuntimeException ex) {
                createBEx[0] = ex;
            }
        }));

        Reservation createdA = service.create(cmd, ACTOR_ID, "K-T1C-A");
        assertEquals(ReservationStatus.CONFIRMED, createdA.getStatus());
        assertTrue(createBEx[0] instanceof ConflictException);
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ((ConflictException) createBEx[0]).getErrorCode());
        assertEquals(1, paymentGateway.getChargeCount());
        assertEquals(1, reservationRepo.count());
    }

    @Test
    @DisplayName("P9-T2b (OPEN-49, P9P-F07): giao dịch SUCCEEDED không còn bản ghi idempotency không bị coi là dở dang -> cancel bằng key mới thành công")
    void t2b_cancel_succeededTxWithoutIdempotencyRecordIsNotPending() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        Reservation res = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-T2B-CR"
        );
        // Chèn thẳng 1 giao dịch SUCCEEDED gắn với đơn mà không có bản ghi trong IdempotencyStore (mô phỏng dọn bảng / fixture SQL)
        paymentTxRepo.save(PaymentTransaction.create(
            "TX-LEGACY-SEED", res.getId(), null, ACTOR_ID,
            TransactionType.DEPOSIT_CHARGE, BigDecimal.valueOf(100_000),
            TransactionStatus.SUCCEEDED, "LEGACY-SEED-KEY", clock.now()
        ));

        Reservation cancelled = service.cancel(res.getId(), ACTOR_ID, "K-CN-CLEAN");
        assertEquals(ReservationStatus.CANCELLED, cancelled.getStatus());
        assertVndEquals(0, cancelled.getDepositPaid());
    }

    @Test
    @DisplayName("P9-T3c (OPEN-49): cancel dừng ở bước 3 FAILED -> đơn bị reschedule tăng version -> retry cancel nhận 409 CONCURRENT_CONFLICT")
    void t3c_cancel_retryAfterReservationVersionChangedThrows409() {
        roomRepo.seed(Room.create(UUID.randomUUID(), "201", deluxeType.getId()));
        Reservation res = service.create(
            nightlyCmd(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null),
            ACTOR_ID, "K-T3C-CR"
        );

        paymentGateway.failNextRefund("REFUND_ERR");
        assertThrows(PaymentGatewayException.class, () -> service.cancel(res.getId(), ACTOR_ID, "K-CN-VER"));
        int refundsAfterFail = paymentGateway.getRefundCount();

        // Đơn bị reschedule thành công -> vẫn CONFIRMED nhưng version đã tăng
        service.reschedule(
            res.getId(),
            new RescheduleCmd(LocalDate.of(2026, 4, 20), LocalDate.of(2026, 4, 22), null),
            ACTOR_ID, "K-T3C-RS"
        );

        ConflictException ex = assertThrows(ConflictException.class,
            () -> service.cancel(res.getId(), ACTOR_ID, "K-CN-VER"));
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ex.getErrorCode());
        assertEquals(refundsAfterFail, paymentGateway.getRefundCount());
        assertEquals(ReservationStatus.CONFIRMED, reservationRepo.findById(res.getId()).orElseThrow().getStatus());
    }
}
