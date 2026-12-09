package com.hms.application;

import com.hms.application.fake.FakePaymentGateway;
import com.hms.application.fake.InMemoryCleaningTaskRepository;
import com.hms.application.fake.InMemoryHolidayRepository;
import com.hms.application.fake.InMemoryIdempotencyStore;
import com.hms.application.fake.InMemoryInvoiceRepository;
import com.hms.application.fake.InMemoryPaymentTransactionRepository;
import com.hms.application.fake.InMemoryReservationRepository;
import com.hms.application.fake.InMemoryRoomRepository;
import com.hms.application.fake.InMemoryRoomTypeRepository;
import com.hms.application.fake.InMemoryServiceChargeRepository;
import com.hms.application.fake.InMemorySystemConfigRepository;
import com.hms.application.fake.InMemoryTransactionRunner;
import com.hms.application.fake.InMemoryVoucherRepository;
import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.FixedClockProvider;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.IllegalStateTransitionException;
import com.hms.domain.exception.PaymentGatewayException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.ChargeLineType;
import com.hms.domain.model.CleaningTaskStatus;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.Invoice;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.model.InvoiceStatus;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.model.RoomType;
import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.model.SystemConfig;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckInOutServiceTest {

    private static final ZoneId ZONE = BusinessZone.ZONE;
    private static final UUID ACTOR_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    private InMemoryReservationRepository reservationRepo;
    private InMemoryRoomTypeRepository roomTypeRepo;
    private InMemoryRoomRepository roomRepo;
    private InMemoryHolidayRepository holidayRepo;
    private InMemorySystemConfigRepository systemConfigRepo;
    private InMemoryVoucherRepository voucherRepo;
    private InMemoryInvoiceRepository invoiceRepo;
    private InMemoryServiceChargeRepository serviceChargeRepo;
    private InMemoryPaymentTransactionRepository paymentTxRepo;
    private InMemoryCleaningTaskRepository cleaningTaskRepo;
    private FakePaymentGateway paymentGateway;
    private InMemoryIdempotencyStore idempotencyStore;
    private FixedClockProvider clock;
    private InMemoryTransactionRunner txRunner;

    private ReservationService reservationService;
    private CheckInOutService service;

    private RoomType standardType;
    private RoomType deluxeType;
    private Room r101;
    private Room r201;
    private Room r202;

    private static Instant vn(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, ZONE).toInstant();
    }

    private static void assertVndEquals(long expected, BigDecimal actual) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(actual),
            () -> "Expected " + expected + " VND but was " + actual);
    }

    private static GuestInfo defaultGuest() {
        return new GuestInfo("Le Thi C", "0901234567", "c@example.com");
    }

    @BeforeEach
    void setUp() {
        reservationRepo = new InMemoryReservationRepository(ZONE);
        roomTypeRepo = new InMemoryRoomTypeRepository();
        roomRepo = new InMemoryRoomRepository();
        holidayRepo = new InMemoryHolidayRepository();
        systemConfigRepo = new InMemorySystemConfigRepository();
        voucherRepo = new InMemoryVoucherRepository();
        invoiceRepo = new InMemoryInvoiceRepository();
        serviceChargeRepo = new InMemoryServiceChargeRepository();
        paymentTxRepo = new InMemoryPaymentTransactionRepository(reservationRepo, invoiceRepo);
        cleaningTaskRepo = new InMemoryCleaningTaskRepository();
        paymentGateway = new FakePaymentGateway();
        idempotencyStore = new InMemoryIdempotencyStore();
        clock = new FixedClockProvider(vn(2026, 4, 1, 10, 0, 0), ZONE);
        txRunner = new InMemoryTransactionRunner(
            reservationRepo, roomTypeRepo, roomRepo, holidayRepo, systemConfigRepo,
            voucherRepo, invoiceRepo, serviceChargeRepo, paymentTxRepo, cleaningTaskRepo, idempotencyStore
        );
        roomTypeRepo.setTransactionRunner(txRunner);
        reservationRepo.setTransactionRunner(txRunner);

        reservationService = new ReservationService(
            reservationRepo, roomTypeRepo, roomRepo, holidayRepo, systemConfigRepo,
            voucherRepo, paymentTxRepo, paymentGateway, idempotencyStore, clock, txRunner
        );
        service = new CheckInOutService(
            reservationRepo, roomRepo, invoiceRepo, serviceChargeRepo, paymentTxRepo,
            cleaningTaskRepo, paymentGateway, idempotencyStore, clock, txRunner
        );

        standardType = RoomType.create(UUID.randomUUID(), "STANDARD", BigDecimal.valueOf(600_000), 2);
        deluxeType = RoomType.create(UUID.randomUUID(), "DELUXE", BigDecimal.valueOf(1_000_000), 3);
        roomTypeRepo.seed(standardType);
        roomTypeRepo.seed(deluxeType);

        r101 = Room.create(UUID.randomUUID(), "101", standardType.getId());
        r201 = Room.create(UUID.randomUUID(), "201", deluxeType.getId());
        r202 = Room.create(UUID.randomUUID(), "202", deluxeType.getId());
        roomRepo.seed(r101);
        roomRepo.seed(r201);
        roomRepo.seed(r202);
    }

    private Reservation createNightly(UUID roomTypeId, LocalDate in, LocalDate out, String voucherCode, String key) {
        return reservationService.create(
            new CreateReservationCmd(
                BookingType.NIGHTLY, roomTypeId, defaultGuest(), false,
                2, List.of(), in, out, null, 0, voucherCode
            ),
            ACTOR_ID, key
        );
    }

    @Test
    @DisplayName("CI-01: checkIn từ chối phòng khác loại, phòng RESERVED của đơn khác, sai phòng đã gán, phòng CLEANING (sớm) và phòng xóa mềm")
    void ci01_checkIn_rejectsInvalidRoomsWithoutSideEffects() {
        Reservation resA = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI01-A");
        Reservation resB = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI01-B");

        clock.setNow(vn(2026, 4, 15, 14, 0, 0));

        // (a) Phòng khác loại (STANDARD vs DELUXE) -> 409 INVALID_OPERATION_STATE (OPEN-40)
        ConflictException exType = assertThrows(ConflictException.class,
            () -> service.checkIn(resA.getId(), r101.getId(), ACTOR_ID, "K-CI01-1"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exType.getErrorCode());

        // (b) Phòng 201 đang RESERVED cho đơn B, đơn A (chưa gán) check-in vào 201 -> 409 INVALID_OPERATION_STATE
        resB.assignRoom(r201.getId());
        r201.transitionTo(RoomStatus.RESERVED, null);
        reservationRepo.seed(resB);
        roomRepo.seed(r201);

        ConflictException exOtherReserved = assertThrows(ConflictException.class,
            () -> service.checkIn(resA.getId(), r201.getId(), ACTOR_ID, "K-CI01-2"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exOtherReserved.getErrorCode());

        // (c) Đơn B đã gán trước phòng 201 nhưng check-in phòng 202 -> 409 INVALID_OPERATION_STATE
        ConflictException exWrongAssigned = assertThrows(ConflictException.class,
            () -> service.checkIn(resB.getId(), r202.getId(), ACTOR_ID, "K-CI01-3"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exWrongAssigned.getErrorCode());

        // (d) Phòng 202 đang CLEANING lúc 08:00 (check-in sớm BR-10 khi phòng chưa sẵn sàng) -> 409 ILLEGAL_STATE_TRANSITION
        Room r202Cleaning = Room.reconstitute(r202.getId(), "202", deluxeType.getId(), RoomStatus.CLEANING, null, true, false, 1L);
        roomRepo.seed(r202Cleaning);
        clock.setNow(vn(2026, 4, 15, 8, 0, 0));
        IllegalStateTransitionException exCleaning = assertThrows(IllegalStateTransitionException.class,
            () -> service.checkIn(resA.getId(), r202.getId(), ACTOR_ID, "K-CI01-4"));
        assertEquals(ErrorCode.ILLEGAL_STATE_TRANSITION, exCleaning.getErrorCode());

        // (e) Phòng DELUXE đã xóa mềm (OPEN-33, OPEN-40) -> 409 INVALID_OPERATION_STATE
        Room r203Deleted = Room.reconstitute(UUID.randomUUID(), "203", deluxeType.getId(), RoomStatus.AVAILABLE, null, false, true, 0L);
        roomRepo.seed(r203Deleted);
        ConflictException exDeleted = assertThrows(ConflictException.class,
            () -> service.checkIn(resA.getId(), r203Deleted.getId(), ACTOR_ID, "K-CI01-5"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exDeleted.getErrorCode());

        // Kiểm trạng thái cuối: đơn A vẫn CONFIRMED, actualCheckInTime = null; phòng 201 vẫn RESERVED, 202 vẫn CLEANING
        Reservation resAAfter = reservationRepo.findById(resA.getId()).orElseThrow();
        assertEquals(ReservationStatus.CONFIRMED, resAAfter.getStatus());
        assertNull(resAAfter.getActualCheckInTime());
        assertEquals(RoomStatus.RESERVED, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
        assertEquals(RoomStatus.CLEANING, roomRepo.findById(r202.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("CI-02: checkIn thành công từ AVAILABLE và từ RESERVED của chính đơn đó, hỗ trợ replay Idempotency-Key")
    void ci02_checkIn_availableAndOwnReservedRoomSucceed() {
        Reservation resA = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI02-A");
        Reservation resB = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI02-B");
        resB.assignRoom(r202.getId());
        r202.transitionTo(RoomStatus.RESERVED, null);
        reservationRepo.seed(resB);
        roomRepo.seed(r202);

        clock.setNow(vn(2026, 4, 15, 14, 0, 0));

        // 1. Check-in vào phòng AVAILABLE chưa gán trước
        Reservation checkedInA = service.checkIn(resA.getId(), r201.getId(), ACTOR_ID, "K-CI-1");
        assertEquals(ReservationStatus.CHECKED_IN, checkedInA.getStatus());
        assertEquals(r201.getId(), checkedInA.getAssignedRoomId());
        assertEquals(RoomStatus.OCCUPIED, roomRepo.findById(r201.getId()).orElseThrow().getStatus());

        // Replay cùng key "K-CI-1"
        Reservation replayA = service.checkIn(resA.getId(), r201.getId(), ACTOR_ID, "K-CI-1");
        assertEquals(ReservationStatus.CHECKED_IN, replayA.getStatus());

        // 2. Check-in vào phòng RESERVED của chính đơn B
        Reservation checkedInB = service.checkIn(resB.getId(), r202.getId(), ACTOR_ID, "K-CI-2");
        assertEquals(ReservationStatus.CHECKED_IN, checkedInB.getStatus());
        assertEquals(RoomStatus.OCCUPIED, roomRepo.findById(r202.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("CI-03: previewBalance từ chối 409 khi đơn CONFIRMED; phản ánh dịch vụ mới thêm mà không gọi gateway (BR-87)")
    void ci03_previewBalance_reflectsNewServicesAndRejectsConfirmed() {
        Reservation res = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI03-CR");

        // (a) Đơn còn CONFIRMED -> 409 INVALID_OPERATION_STATE
        ConflictException exConf = assertThrows(ConflictException.class,
            () -> service.previewBalance(res.getId()));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exConf.getErrorCode());

        // (b) Check-in rồi xem trước -> thêm minibar 2 x 50.000 = 100.000 -> xem lại tăng đúng 110.000 (gồm 10% VAT)
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CI03-IN");
        int chargesAfterCreate = paymentGateway.getChargeCount();

        clock.setNow(vn(2026, 4, 16, 11, 0, 0));
        InvoiceDraft firstDraft = service.previewBalance(res.getId());
        assertVndEquals(1_155_000, firstDraft.totalAmount()); // 1.000.000 + 50.000 + 105.000
        assertVndEquals(855_000, firstDraft.amountDue());     // 1.155.000 - 300.000

        serviceChargeRepo.seed(ServiceChargeLine.create(
            UUID.randomUUID(), res.getId(), ACTOR_ID, ChargeLineType.MINIBAR, "MB05",
            2, BigDecimal.valueOf(50_000), null
        ));

        InvoiceDraft secondDraft = service.previewBalance(res.getId());
        assertVndEquals(1_265_000, secondDraft.totalAmount());
        assertVndEquals(965_000, secondDraft.amountDue());
        assertEquals(chargesAfterCreate, paymentGateway.getChargeCount());
        assertEquals(0, paymentGateway.getRefundCount());
        assertEquals(0, invoiceRepo.count());
        assertEquals(ReservationStatus.CHECKED_IN, reservationRepo.findById(res.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("CI-03b: previewBalance gọi 2 lần liên tiếp cho kết quả bằng nhau và không đổi bất kỳ repository nào (P7P-F07)")
    void ci03b_previewBalance_twiceIsReadOnlyAndDeterministic() {
        Reservation res = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI03B-CR");
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CI03B-IN");

        clock.setNow(vn(2026, 4, 16, 10, 0, 0));
        int txBefore = paymentTxRepo.count();
        int chargesBefore = paymentGateway.getChargeCount();
        long resVersionBefore = reservationRepo.findById(res.getId()).orElseThrow().getVersion();
        long roomVersionBefore = roomRepo.findById(r201.getId()).orElseThrow().getVersion();

        InvoiceDraft d1 = service.previewBalance(res.getId());
        InvoiceDraft d2 = service.previewBalance(res.getId());

        assertEquals(d1, d2);
        assertEquals(chargesBefore, paymentGateway.getChargeCount());
        assertEquals(0, paymentGateway.getRefundCount());
        assertEquals(1, reservationRepo.count());
        assertEquals(resVersionBefore, reservationRepo.findById(res.getId()).orElseThrow().getVersion());
        assertEquals(roomVersionBefore, roomRepo.findById(r201.getId()).orElseThrow().getVersion());
        assertEquals(0, invoiceRepo.count());
        assertEquals(txBefore, paymentTxRepo.count());
        assertEquals(0, cleaningTaskRepo.count());
    }

    @Test
    @DisplayName("CI-04: checkOut đủ 3 nhánh amountDue = +1, 0, -1 nhân với gateway thành công / lỗi (BR-84, OPEN-37, OPEN-38, OPEN-41)")
    void ci04_checkOut_threeAmountDueBranchesWithGatewaySuccessAndFailure() {
        // Cấu hình cọc 100%, phí dịch vụ 0%, VAT 0% (hợp lệ theo BR-88) để tạo đúng amountDue = +1, 0, -1 trên phòng 100.000 đ
        systemConfigRepo.setConfig(SystemConfig.create(
            BigDecimal.valueOf(100), BigDecimal.ZERO, BigDecimal.ZERO, vn(2026, 1, 1, 0, 0, 0)
        ));
        voucherRepo.seed(Voucher.create(
            "OFF1VND", VoucherType.FIXED, BigDecimal.ONE, null,
            1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)
        ));
        RoomType t100k = RoomType.create(UUID.randomUUID(), "PROMO100K", BigDecimal.valueOf(100_000), 2);
        roomTypeRepo.seed(t100k);
        Room rm1 = Room.create(UUID.randomUUID(), "P01", t100k.getId());
        Room rm2 = Room.create(UUID.randomUUID(), "P02", t100k.getId());
        Room rm3 = Room.create(UUID.randomUUID(), "P03", t100k.getId());
        roomRepo.seed(rm1);
        roomRepo.seed(rm2);
        roomRepo.seed(rm3);

        // 1. amountDue = +1 (phòng 100.000 + hư hao 1 đ - cọc 100.000 = +1 đ): lỗi gateway rồi thành công
        clock.setNow(vn(2026, 4, 1, 10, 0, 0));
        Reservation resPos = createNightly(t100k.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), null, "K-CI04-P-CR");
        clock.setNow(vn(2026, 4, 10, 14, 0, 0));
        service.checkIn(resPos.getId(), rm1.getId(), ACTOR_ID, "K-CI04-P-IN");
        serviceChargeRepo.seed(ServiceChargeLine.create(
            UUID.randomUUID(), resPos.getId(), ACTOR_ID, ChargeLineType.DAMAGE, null,
            1, BigDecimal.ONE, "Mẻ ly thủy tinh"
        ));

        clock.setNow(vn(2026, 4, 11, 11, 0, 0));
        paymentGateway.failNextCharge("CARD_ERROR");
        PaymentGatewayException exPosFail = assertThrows(PaymentGatewayException.class,
            () -> service.checkOut(resPos.getId(), BigDecimal.ONE, ACTOR_ID, "K-CI04-P-OUT"));
        assertEquals(ErrorCode.PAYMENT_GATEWAY_FAILED, exPosFail.getErrorCode());
        assertEquals(ReservationStatus.CHECKED_IN, reservationRepo.findById(resPos.getId()).orElseThrow().getStatus());
        assertEquals(RoomStatus.OCCUPIED, roomRepo.findById(rm1.getId()).orElseThrow().getStatus());
        assertEquals(0, invoiceRepo.count());
        assertEquals(0, cleaningTaskRepo.count());
        assertEquals(TransactionStatus.FAILED, paymentTxRepo.findByKey("K-CI04-P-OUT").orElseThrow().getStatus());

        Invoice invPos = service.checkOut(resPos.getId(), BigDecimal.ONE, ACTOR_ID, "K-CI04-P-OUT");
        assertVndEquals(1, invPos.getAmountDue());
        assertEquals(InvoiceStatus.ISSUED, invPos.getStatus());
        Reservation resPosAfter = reservationRepo.findById(resPos.getId()).orElseThrow();
        assertEquals(ReservationStatus.CHECKED_OUT, resPosAfter.getStatus());
        assertVndEquals(100_000, resPosAfter.getDepositPaid()); // OPEN-37: checkOut không đổi depositPaid
        assertEquals(RoomStatus.CLEANING, roomRepo.findById(rm1.getId()).orElseThrow().getStatus());
        assertEquals(TransactionStatus.SUCCEEDED, paymentTxRepo.findByKey("K-CI04-P-OUT").orElseThrow().getStatus());
        assertEquals(1, cleaningTaskRepo.count());
        assertEquals(CleaningTaskStatus.PENDING, cleaningTaskRepo.findAll().get(0).getStatus());

        // 2. amountDue = 0 (phòng 100.000 - cọc 100.000 = 0): không gọi gateway
        clock.setNow(vn(2026, 4, 1, 10, 0, 0));
        Reservation resZero = createNightly(t100k.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), null, "K-CI04-Z-CR");
        clock.setNow(vn(2026, 4, 10, 14, 0, 0));
        service.checkIn(resZero.getId(), rm2.getId(), ACTOR_ID, "K-CI04-Z-IN");
        clock.setNow(vn(2026, 4, 11, 11, 0, 0));
        int chargesBeforeZero = paymentGateway.getChargeCount();
        int refundsBeforeZero = paymentGateway.getRefundCount();

        Invoice invZero = service.checkOut(resZero.getId(), null, ACTOR_ID, "K-CI04-Z-OUT");
        assertVndEquals(0, invZero.getAmountDue());
        assertEquals(chargesBeforeZero, paymentGateway.getChargeCount());
        assertEquals(refundsBeforeZero, paymentGateway.getRefundCount());
        assertEquals(ReservationStatus.CHECKED_OUT, reservationRepo.findById(resZero.getId()).orElseThrow().getStatus());
        assertEquals(RoomStatus.CLEANING, roomRepo.findById(rm2.getId()).orElseThrow().getStatus());
        assertEquals(2, cleaningTaskRepo.count());

        // 3. amountDue = -1 (phòng 100.000 - voucher 1 đ - cọc 100.000 = -1 đ): lỗi gateway hoàn rồi thành công
        clock.setNow(vn(2026, 4, 1, 10, 0, 0));
        Reservation resNeg = createNightly(t100k.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), "OFF1VND", "K-CI04-N-CR");
        clock.setNow(vn(2026, 4, 10, 14, 0, 0));
        service.checkIn(resNeg.getId(), rm3.getId(), ACTOR_ID, "K-CI04-N-IN");
        clock.setNow(vn(2026, 4, 11, 11, 0, 0));

        paymentGateway.failNextRefund("REFUND_FAILED");
        PaymentGatewayException exNegFail = assertThrows(PaymentGatewayException.class,
            () -> service.checkOut(resNeg.getId(), null, ACTOR_ID, "K-CI04-N-OUT"));
        assertEquals(ErrorCode.PAYMENT_GATEWAY_FAILED, exNegFail.getErrorCode());
        assertEquals(ReservationStatus.CHECKED_IN, reservationRepo.findById(resNeg.getId()).orElseThrow().getStatus());
        assertEquals(RoomStatus.OCCUPIED, roomRepo.findById(rm3.getId()).orElseThrow().getStatus());
        assertEquals(2, invoiceRepo.count());
        assertEquals(2, cleaningTaskRepo.count());
        assertEquals(TransactionStatus.FAILED, paymentTxRepo.findByKey("K-CI04-N-OUT").orElseThrow().getStatus());

        Invoice invNeg = service.checkOut(resNeg.getId(), null, ACTOR_ID, "K-CI04-N-OUT");
        assertVndEquals(-1, invNeg.getAmountDue());
        assertEquals(ReservationStatus.CHECKED_OUT, reservationRepo.findById(resNeg.getId()).orElseThrow().getStatus());
        assertVndEquals(100_000, reservationRepo.findById(resNeg.getId()).orElseThrow().getDepositPaid());
        assertEquals(RoomStatus.CLEANING, roomRepo.findById(rm3.getId()).orElseThrow().getStatus());
        assertEquals(TransactionStatus.SUCCEEDED, paymentTxRepo.findByKey("K-CI04-N-OUT").orElseThrow().getStatus());
        assertEquals(3, invoiceRepo.count());
        assertEquals(3, cleaningTaskRepo.count());
    }

    @Test
    @DisplayName("CI-05: checkOut kiểm tra thanh toán đúng bằng amountDue (amountDue - 1 và + 1 bị từ chối 422, không gọi gateway)")
    void ci05_checkOut_exactPaymentAmountValidation() {
        Reservation res = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI05-CR");
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CI05-IN");

        // DELUXE 1 đêm: total = 1.155.000, depositPaid = 300.000 -> amountDue = 855.000
        clock.setNow(vn(2026, 4, 16, 11, 0, 0));
        int chargesBefore = paymentGateway.getChargeCount();

        ValidationException exUnder = assertThrows(ValidationException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(854_999), ACTOR_ID, "K-CI05-UNDER"));
        assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exUnder.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());

        ValidationException exOver = assertThrows(ValidationException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_001), ACTOR_ID, "K-CI05-OVER"));
        assertEquals(ErrorCode.INVALID_PAYMENT_AMOUNT, exOver.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());

        Invoice ok = service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CI05-OK");
        assertVndEquals(855_000, ok.getAmountDue());
        assertEquals(chargesBefore + 1, paymentGateway.getChargeCount());
    }

    @Test
    @DisplayName("CI-06: checkOut fault injection BR-91 - gateway thành công rồi bước 4 lỗi; retry cùng key không thu lần 2 và giữ mốc t lần 1")
    void ci06_checkOut_step4FailureThenRetrySkipsGatewayAndPreservesLockedTimestamp() {
        Reservation res = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI06-CR");
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CI06-IN");
        int chargesBefore = paymentGateway.getChargeCount();

        // Lần 1 gọi lúc 14:00 (phụ thu trễ 30% = 300.000 -> serviceFeeBase 1.300.000, fee 65.000, VAT 136.500 -> total 1.501.500, amountDue 1.201.500)
        clock.setNow(vn(2026, 4, 16, 14, 0, 0));
        cleaningTaskRepo.failOnNextSave(); // Bước 4 lỗi ở lệnh lưu cuối cùng -> rollback toàn bộ bước 4

        assertThrows(IllegalStateException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(1_201_500), ACTOR_ID, "K-CI06-FI"));

        // Sau lần 1: bước 4 rollback hoàn toàn nhưng giao dịch bước 3 vẫn SUCCEEDED
        assertEquals(chargesBefore + 1, paymentGateway.getChargeCount());
        assertEquals(ReservationStatus.CHECKED_IN, reservationRepo.findById(res.getId()).orElseThrow().getStatus());
        assertEquals(RoomStatus.OCCUPIED, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
        assertEquals(0, invoiceRepo.count());
        assertEquals(0, cleaningTaskRepo.count());
        assertEquals(TransactionStatus.SUCCEEDED, paymentTxRepo.findByKey("K-CI06-FI").orElseThrow().getStatus());
        assertEquals(InMemoryIdempotencyStore.EntryState.INCOMPLETE, idempotencyStore.getState("K-CI06-FI"));

        // Lần 2: đồng hồ đã nhảy sang 16:00 (nếu tính lại sẽ là 50%!), nhưng retry cùng key phải giữ t = 14:00 và không gọi gateway
        clock.setNow(vn(2026, 4, 16, 16, 0, 0));
        Invoice inv = service.checkOut(res.getId(), BigDecimal.valueOf(1_201_500), ACTOR_ID, "K-CI06-FI");

        assertEquals(chargesBefore + 1, paymentGateway.getChargeCount()); // Không thu lần 2!
        assertVndEquals(300_000, inv.getLateCheckOutSurcharge());
        assertVndEquals(1_201_500, inv.getAmountDue());
        assertEquals(1, invoiceRepo.count());
        assertEquals(1, cleaningTaskRepo.count());
        assertEquals(2, paymentTxRepo.count()); // 1 cọc + 1 checkout
        assertEquals(ReservationStatus.CHECKED_OUT, reservationRepo.findById(res.getId()).orElseThrow().getStatus());
        assertEquals(RoomStatus.CLEANING, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("CI-07: checkOut lần 2 cùng key trong 24h replay; key mới hoặc quá 24h hoặc đã có hóa đơn ISSUED trả 409 (BR-86, BR-90)")
    void ci07_checkOut_duplicatePaymentPreventionAndExpiry() {
        Reservation res = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI07-CR");
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CI07-IN");

        Instant tOut = vn(2026, 4, 16, 11, 0, 0);
        clock.setNow(tOut);
        Invoice first = service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-1");
        int chargesAfterFirst = paymentGateway.getChargeCount();
        int txAfterFirst = paymentTxRepo.count();

        // (a) Cùng key "K-CO-1" trong 24h -> replay đúng hóa đơn lần 1, không gọi gateway, vẫn 1 CleaningTask
        clock.setNow(vn(2026, 4, 17, 10, 59, 59));
        Invoice replay = service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-1");
        assertEquals(first.getId(), replay.getId());
        assertEquals(chargesAfterFirst, paymentGateway.getChargeCount());
        assertEquals(1, cleaningTaskRepo.count());

        // (b) Key mới "K-CO-2" trên đơn đã CHECKED_OUT -> 409 INVALID_OPERATION_STATE, không tạo giao dịch
        ConflictException exNewKey = assertThrows(ConflictException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-2"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exNewKey.getErrorCode());
        assertEquals(txAfterFirst, paymentTxRepo.count());

        // (c) Cùng key "K-CO-1" đúng +24:00:00 (hết hạn theo OPEN-30) -> coi như yêu cầu mới, bị chặn 409 vì đã CHECKED_OUT
        clock.setNow(vn(2026, 4, 17, 11, 0, 0));
        ConflictException exExpired = assertThrows(ConflictException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-1"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exExpired.getErrorCode());
        assertEquals(txAfterFirst, paymentTxRepo.count());

        // Bổ sung nhánh BR-86: đơn vẫn CHECKED_IN nhưng đã tồn tại hóa đơn ISSUED -> 409 INVALID_OPERATION_STATE
        clock.setNow(vn(2026, 4, 1, 10, 0, 0));
        Reservation res2 = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 18), LocalDate.of(2026, 4, 19), null, "K-CI07-CR2");
        clock.setNow(vn(2026, 4, 18, 14, 0, 0));
        service.checkIn(res2.getId(), r202.getId(), ACTOR_ID, "K-CI07-IN2");
        InvoiceDraft preDraft = service.previewBalance(res2.getId());
        invoiceRepo.seed(Invoice.issueFrom(UUID.randomUUID(), preDraft, ACTOR_ID, clock.now()));

        ConflictException exAlreadyIssued = assertThrows(ConflictException.class,
            () -> service.checkOut(res2.getId(), preDraft.amountDue(), ACTOR_ID, "K-CO-ALREADY"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exAlreadyIssued.getErrorCode());
    }

    @Test
    @DisplayName("CI-08: Ví dụ A-E trong bảng BR đi trọn luồng create -> checkIn -> checkOut, gồm D = 1.425.929 (BR-50..55, BR-84)")
    void ci08_examplesAToE_endToEndCheckoutTotalsAndAmountDue() {
        voucherRepo.seed(Voucher.create(
            "SALE10", VoucherType.PERCENT, BigDecimal.TEN, BigDecimal.valueOf(200_000),
            2, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)
        ));
        voucherRepo.seed(Voucher.create(
            "OFF570K", VoucherType.FIXED, BigDecimal.valueOf(570_000), null,
            1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)
        ));
        voucherRepo.seed(Voucher.create(
            "OFF1000K", VoucherType.FIXED, BigDecimal.valueOf(1_000_000), null,
            1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)
        ));

        RoomType typeA = RoomType.create(UUID.randomUUID(), "EXA", BigDecimal.valueOf(1_000_000), 3);
        RoomType typeB = RoomType.create(UUID.randomUUID(), "EXB", BigDecimal.valueOf(770_000), 2);
        RoomType typeC = RoomType.create(UUID.randomUUID(), "EXC", BigDecimal.valueOf(1_000_000), 2);
        RoomType typeD = RoomType.create(UUID.randomUUID(), "EXD", BigDecimal.valueOf(1_234_570), 2);
        RoomType typeE = RoomType.create(UUID.randomUUID(), "EXE", BigDecimal.valueOf(800_000), 2);
        for (RoomType rt : List.of(typeA, typeB, typeC, typeD, typeE)) {
            roomTypeRepo.seed(rt);
        }
        Room rmA = Room.create(UUID.randomUUID(), "A01", typeA.getId());
        Room rmB = Room.create(UUID.randomUUID(), "B01", typeB.getId());
        Room rmC = Room.create(UUID.randomUUID(), "C01", typeC.getId());
        Room rmD = Room.create(UUID.randomUUID(), "D01", typeD.getId());
        Room rmE = Room.create(UUID.randomUUID(), "E01", typeE.getId());
        for (Room rm : List.of(rmA, rmB, rmC, rmD, rmE)) {
            roomRepo.seed(rm);
        }

        // Ví dụ A: 3 đêm, 2 người lớn + 1 trẻ 8 tuổi, SALE10, check-out 14:00, minibar 2x50k + giặt ủi 4x25k
        clock.setNow(vn(2026, 5, 1, 10, 0, 0));
        Reservation resA = reservationService.create(
            new CreateReservationCmd(
                BookingType.NIGHTLY, typeA.getId(), defaultGuest(), false,
                2, List.of(LocalDate.of(2018, 1, 1)),
                LocalDate.of(2026, 5, 10), LocalDate.of(2026, 5, 13), null, 0, "SALE10"
            ),
            ACTOR_ID, "K-EX-A-CR"
        );
        assertVndEquals(900_000, resA.getDepositPaid());
        clock.setNow(vn(2026, 5, 10, 14, 0, 0));
        service.checkIn(resA.getId(), rmA.getId(), ACTOR_ID, "K-EX-A-IN");
        serviceChargeRepo.seed(ServiceChargeLine.create(
            UUID.randomUUID(), resA.getId(), ACTOR_ID, ChargeLineType.MINIBAR, "MB05",
            2, BigDecimal.valueOf(50_000), null
        ));
        serviceChargeRepo.seed(ServiceChargeLine.create(
            UUID.randomUUID(), resA.getId(), ACTOR_ID, ChargeLineType.LAUNDRY, "LD01",
            4, BigDecimal.valueOf(25_000), null
        ));
        clock.setNow(vn(2026, 5, 13, 14, 0, 0));
        Invoice invA = service.checkOut(resA.getId(), BigDecimal.valueOf(3_247_000), ACTOR_ID, "K-EX-A-OUT");
        assertVndEquals(4_147_000, invA.getTotalAmount());
        assertVndEquals(3_247_000, invA.getAmountDue());

        // Ví dụ B: 770.000, 1 đêm, voucher FIXED 570.000 -> total 231.000, depositPaid 231.000, amountDue = 0 (không gọi gateway)
        clock.setNow(vn(2026, 5, 1, 10, 0, 0));
        Reservation resB = createNightly(typeB.getId(), LocalDate.of(2026, 5, 10), LocalDate.of(2026, 5, 11), "OFF570K", "K-EX-B-CR");
        assertVndEquals(231_000, resB.getDepositPaid());
        clock.setNow(vn(2026, 5, 10, 14, 0, 0));
        service.checkIn(resB.getId(), rmB.getId(), ACTOR_ID, "K-EX-B-IN");
        clock.setNow(vn(2026, 5, 11, 11, 0, 0));
        int chargesBeforeB = paymentGateway.getChargeCount();
        int refundsBeforeB = paymentGateway.getRefundCount();
        Invoice invB = service.checkOut(resB.getId(), null, ACTOR_ID, "K-EX-B-OUT");
        assertVndEquals(231_000, invB.getTotalAmount());
        assertVndEquals(0, invB.getAmountDue());
        assertEquals(chargesBeforeB, paymentGateway.getChargeCount());
        assertEquals(refundsBeforeB, paymentGateway.getRefundCount());

        // Ví dụ C: 1.000.000, 1 đêm, voucher FIXED 1.000.000 -> total 0, depositPaid 300.000, amountDue = -300.000 (hoàn 300.000)
        clock.setNow(vn(2026, 5, 1, 10, 0, 0));
        Reservation resC = createNightly(typeC.getId(), LocalDate.of(2026, 5, 10), LocalDate.of(2026, 5, 11), "OFF1000K", "K-EX-C-CR");
        assertVndEquals(300_000, resC.getDepositPaid());
        clock.setNow(vn(2026, 5, 10, 14, 0, 0));
        service.checkIn(resC.getId(), rmC.getId(), ACTOR_ID, "K-EX-C-IN");
        clock.setNow(vn(2026, 5, 11, 11, 0, 0));
        int refundsBeforeC = paymentGateway.getRefundCount();
        Invoice invC = service.checkOut(resC.getId(), null, ACTOR_ID, "K-EX-C-OUT");
        assertVndEquals(0, invC.getTotalAmount());
        assertVndEquals(-300_000, invC.getAmountDue());
        assertEquals(refundsBeforeC + 1, paymentGateway.getRefundCount());

        // Ví dụ D: 1.234.570, 1 đêm, không ưu đãi -> total = 1.425.929, depositPaid = 370.371, amountDue = 1.055.558
        clock.setNow(vn(2026, 5, 1, 10, 0, 0));
        Reservation resD = createNightly(typeD.getId(), LocalDate.of(2026, 5, 10), LocalDate.of(2026, 5, 11), null, "K-EX-D-CR");
        assertVndEquals(370_371, resD.getDepositPaid());
        clock.setNow(vn(2026, 5, 10, 14, 0, 0));
        service.checkIn(resD.getId(), rmD.getId(), ACTOR_ID, "K-EX-D-IN");
        clock.setNow(vn(2026, 5, 11, 11, 0, 0));
        Invoice invD = service.checkOut(resD.getId(), BigDecimal.valueOf(1_055_558), ACTOR_ID, "K-EX-D-OUT");
        assertVndEquals(1_425_929, invD.getTotalAmount());
        assertVndEquals(1_055_558, invD.getAmountDue());

        // Ví dụ E: HOURLY 5 giờ trên giá đêm 800.000 -> roomCharge 400.000, total 462.000, depositPaid 120.000, amountDue 342.000
        clock.setNow(vn(2026, 5, 10, 9, 0, 0));
        Reservation resE = reservationService.create(
            new CreateReservationCmd(
                BookingType.HOURLY, typeE.getId(), defaultGuest(), false,
                2, List.of(), LocalDate.of(2026, 5, 10), null, LocalTime.of(10, 0), 5, null
            ),
            ACTOR_ID, "K-EX-E-CR"
        );
        assertVndEquals(120_000, resE.getDepositPaid());
        clock.setNow(vn(2026, 5, 10, 10, 0, 0));
        service.checkIn(resE.getId(), rmE.getId(), ACTOR_ID, "K-EX-E-IN");
        clock.setNow(vn(2026, 5, 10, 15, 0, 0));
        Invoice invE = service.checkOut(resE.getId(), BigDecimal.valueOf(342_000), ACTOR_ID, "K-EX-E-OUT");
        assertVndEquals(462_000, invE.getTotalAmount());
        assertVndEquals(342_000, invE.getAmountDue());
    }

    @Test
    @DisplayName("CI-09: checkOut khi bản ghi Idempotency đang IN_PROGRESS trả 409 và không gọi gateway (P7P-F03)")
    void ci09_checkOut_inProgressReturns409() {
        Reservation res = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI09-CR");
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CI09-IN");
        int chargesBefore = paymentGateway.getChargeCount();

        String hash = IdempotencyGuard.sha256Hex("CHECK_OUT|" + res.getId() + "|855000");
        idempotencyStore.seedInProgress("K-CO-INPROG", hash, clock.now(), clock.now());

        ConflictException ex = assertThrows(ConflictException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-INPROG"));
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ex.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());
    }

    @Test
    @DisplayName("CI-10: checkOut đã COMPLETED, gọi lại cùng key khác payload trả 422 và không làm hỏng trạng thái COMPLETED (P7P-F12)")
    void ci10_checkOut_payloadConflictDoesNotCorruptCompletedRecord() {
        Reservation res = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI10-CR");
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CI10-IN");
        clock.setNow(vn(2026, 4, 16, 11, 0, 0));

        Invoice first = service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-DONE");
        int chargesAfterFirst = paymentGateway.getChargeCount();

        // Lần 2: cùng key nhưng paymentAmount khác -> 422, bản ghi vẫn COMPLETED (không chạm markIncomplete)
        ValidationException ex422 = assertThrows(ValidationException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_001), ACTOR_ID, "K-CO-DONE"));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, ex422.getErrorCode());
        assertEquals(InMemoryIdempotencyStore.EntryState.COMPLETED, idempotencyStore.getState("K-CO-DONE"));

        // Lần 3: cùng key với payload gốc (kể cả khác scale 855000.00) -> vẫn DUPLICATE_REPLAY, trả hóa đơn cũ, không thu thêm
        Invoice replay = service.checkOut(res.getId(), new BigDecimal("855000.00"), ACTOR_ID, "K-CO-DONE");
        assertEquals(first.getId(), replay.getId());
        assertEquals(chargesAfterFirst, paymentGateway.getChargeCount());
    }

    @Test
    @DisplayName("CI-11: checkOut khi bản ghi đang IN_PROGRESS trả 409 và giữ nguyên IN_PROGRESS, không chuyển INCOMPLETE (P7P-F12)")
    void ci11_checkOut_inProgressConflictPreservesInProgressState() {
        Reservation res = createNightly(deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CI11-CR");
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CI11-IN");
        int chargesBefore = paymentGateway.getChargeCount();

        String hash = IdempotencyGuard.sha256Hex("CHECK_OUT|" + res.getId() + "|855000");
        idempotencyStore.seedInProgress("K-CO-LOCKED", hash, clock.now(), clock.now());

        ConflictException ex1 = assertThrows(ConflictException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-LOCKED"));
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ex1.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());
        assertEquals(InMemoryIdempotencyStore.EntryState.IN_PROGRESS, idempotencyStore.getState("K-CO-LOCKED"));

        // Gọi tiếp lần nữa vẫn phải nhận 409 (chứng minh lần gọi trên không làm chuyển sang INCOMPLETE / RESUME_INCOMPLETE)
        ConflictException ex2 = assertThrows(ConflictException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-LOCKED"));
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ex2.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());

        // Kiểm luôn hợp đồng port markIncomplete trên trạng thái khác IN_PROGRESS -> IllegalStateException
        assertThrows(IllegalStateException.class, () -> idempotencyStore.markIncomplete("NON_EXISTENT_KEY"));
    }

    @Test
    @DisplayName("P8-T01 (P8-V01, OPEN-44, P8P-F07): checkOut lỗi bước 4 -> key khác bị 409 không gọi gateway (cả nhánh thu và hoàn); key cũ hoàn tất")
    void p8v01_checkOut_differentKeyAfterStep4FailureThrows409AndSameKeyCompletes() {
        // Biến thể 1: nhánh thu (CHECKOUT_CHARGE, amountDue = +855.000)
        Reservation resCharge = createNightly(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-V01-CR1"
        );
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(resCharge.getId(), r201.getId(), ACTOR_ID, "K-V01-IN1");
        clock.setNow(vn(2026, 4, 16, 11, 0, 0));

        cleaningTaskRepo.failOnNextSave();
        assertThrows(IllegalStateException.class,
            () -> service.checkOut(resCharge.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-V01-1"));
        int chargesAfterFail = paymentGateway.getChargeCount();
        int txCountAfterFail = paymentTxRepo.count();
        assertEquals(0, invoiceRepo.count());

        // (1a) Gửi lại bằng key khác -> 409 INVALID_OPERATION_STATE, không gọi gateway, không tạo tx mới
        ConflictException exChargeDiffKey = assertThrows(ConflictException.class,
            () -> service.checkOut(resCharge.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-V01-2"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exChargeDiffKey.getErrorCode());
        assertEquals(chargesAfterFail, paymentGateway.getChargeCount());
        assertEquals(txCountAfterFail, paymentTxRepo.count());
        assertEquals(0, invoiceRepo.count());

        // (1b) Retry cùng key cũ -> hoàn tất, không gọi gateway lần 2, gắn invoiceId
        Invoice invCharge = service.checkOut(resCharge.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-V01-1");
        assertEquals(chargesAfterFail, paymentGateway.getChargeCount());
        assertEquals(ReservationStatus.CHECKED_OUT, reservationRepo.findById(resCharge.getId()).orElseThrow().getStatus());
        assertEquals(RoomStatus.CLEANING, roomRepo.findById(r201.getId()).orElseThrow().getStatus());
        assertEquals(1, invoiceRepo.count());
        assertEquals(1, cleaningTaskRepo.count());
        assertEquals(invCharge.getId(), paymentTxRepo.findByKey("K-V01-1").orElseThrow().getInvoiceId());

        // Biến thể 2: nhánh hoàn (CHECKOUT_REFUND, amountDue < 0, P8P-F07)
        clock.setNow(vn(2026, 4, 1, 10, 0, 0));
        systemConfigRepo.setConfig(SystemConfig.create(
            BigDecimal.valueOf(100), BigDecimal.ZERO, BigDecimal.ZERO, clock.now()
        ));
        voucherRepo.seed(Voucher.create(
            "OFF50K", VoucherType.FIXED, BigDecimal.valueOf(50_000), null,
            1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)
        ));
        Reservation resRefund = createNightly(
            standardType.getId(), LocalDate.of(2026, 4, 18), LocalDate.of(2026, 4, 19), "OFF50K", "K-V01-CR2"
        );
        clock.setNow(vn(2026, 4, 18, 14, 0, 0));
        service.checkIn(resRefund.getId(), r101.getId(), ACTOR_ID, "K-V01-IN2");
        clock.setNow(vn(2026, 4, 19, 11, 0, 0));

        cleaningTaskRepo.failOnNextSave();
        assertThrows(IllegalStateException.class,
            () -> service.checkOut(resRefund.getId(), null, ACTOR_ID, "K-V01-R1"));
        int refundsAfterFail = paymentGateway.getRefundCount();
        int txCountAfterRefundFail = paymentTxRepo.count();

        // (2a) Key khác -> 409, refundCount không tăng, không tạo tx mới
        ConflictException exRefundDiffKey = assertThrows(ConflictException.class,
            () -> service.checkOut(resRefund.getId(), null, ACTOR_ID, "K-V01-R2"));
        assertEquals(ErrorCode.INVALID_OPERATION_STATE, exRefundDiffKey.getErrorCode());
        assertEquals(refundsAfterFail, paymentGateway.getRefundCount());
        assertEquals(txCountAfterRefundFail, paymentTxRepo.count());

        // (2b) Key cũ -> hoàn tất, refundCount không tăng, giao dịch CHECKOUT_REFUND gắn invoiceId
        Invoice invRefund = service.checkOut(resRefund.getId(), null, ACTOR_ID, "K-V01-R1");
        assertEquals(refundsAfterFail, paymentGateway.getRefundCount());
        PaymentTransaction refundTx = paymentTxRepo.findByKey("K-V01-R1").orElseThrow();
        assertEquals(TransactionType.CHECKOUT_REFUND, refundTx.getType());
        assertEquals(invRefund.getId(), refundTx.getInvoiceId());
    }

    @Test
    @DisplayName("P8-T03c (P8-V03, OPEN-45, OPEN-47): checkOut retry sau khi thêm dịch vụ dùng lại InvoiceDraft bước 2 đã lưu")
    void p8v03_checkOut_retryAfterExtraServiceAddedUsesSavedStep2InvoiceDraft() {
        Reservation res = createNightly(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-V03-CO-CR"
        );
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-V03-CO-IN");
        clock.setNow(vn(2026, 4, 16, 11, 0, 0));

        // Lần 1: amountDue = 855.000, bước 3 thu thành công, bước 4 lỗi
        cleaningTaskRepo.failOnNextSave();
        assertThrows(IllegalStateException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-V03-CO"));
        int chargesAfterFirst = paymentGateway.getChargeCount();

        // Thêm dịch vụ sau khi bước 2 đã chốt (OPEN-45, OPEN-47)
        serviceChargeRepo.seed(ServiceChargeLine.create(
            UUID.randomUUID(), res.getId(), ACTOR_ID, ChargeLineType.MINIBAR, "MB01",
            1, BigDecimal.valueOf(100_000), null
        ));

        // Lần 2: retry cùng key -> dùng lại InvoiceDraft bước 2 (extraServicesTotal = 0, amountDue = 855.000), không gọi gateway lần 2
        Invoice inv = service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-V03-CO");
        assertEquals(chargesAfterFirst, paymentGateway.getChargeCount());
        assertVndEquals(0, inv.getExtraServicesTotal());
        assertVndEquals(855_000, inv.getAmountDue());
    }

    @Test
    @DisplayName("P8-T05 (P8-V05, BR-90, D4): replay checkIn sau khi đơn đã CHECKED_OUT vẫn trả bản chụp CHECKED_IN lần đầu")
    void p8v05_checkInReplayAfterCheckOutReturnsCheckedInSnapshot() {
        Reservation created = createNightly(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-V05-IN-CR"
        );
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        Reservation checkedIn = service.checkIn(created.getId(), r201.getId(), ACTOR_ID, "K-V05-IN");
        assertEquals(ReservationStatus.CHECKED_IN, checkedIn.getStatus());

        clock.setNow(vn(2026, 4, 16, 11, 0, 0));
        service.checkOut(created.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-V05-IN-OUT");
        assertEquals(ReservationStatus.CHECKED_OUT, reservationRepo.findById(created.getId()).orElseThrow().getStatus());

        // Replay checkIn trong 24h (14:00 ngày 15 -> 11:00 ngày 16 vẫn < 24h)
        Reservation replayCheckIn = service.checkIn(created.getId(), r201.getId(), ACTOR_ID, "K-V05-IN");
        assertEquals(ReservationStatus.CHECKED_IN, replayCheckIn.getStatus());
        assertNull(replayCheckIn.getActualCheckOutTime());
        assertEquals(r201.getId(), replayCheckIn.getAssignedRoomId());
        assertEquals(checkedIn.getActualCheckInTime(), replayCheckIn.getActualCheckInTime());
    }

    @Test
    @DisplayName("P8-T06 (P8-V06): checkOut gắn invoiceId cho CHECKOUT_CHARGE và CHECKOUT_REFUND; amountDue=0 không tạo giao dịch")
    void p8v06_checkOut_linksInvoiceIdForChargeAndRefundAndSkipsTxWhenZero() {
        systemConfigRepo.setConfig(SystemConfig.create(
            BigDecimal.valueOf(100), BigDecimal.ZERO, BigDecimal.ZERO, clock.now()
        ));
        voucherRepo.seed(Voucher.create(
            "OFF10K", VoucherType.FIXED, BigDecimal.valueOf(10_000), null,
            1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)
        ));

        // (a) amountDue > 0 (CHECKOUT_CHARGE): thêm minibar 50.000
        Reservation resPos = createNightly(
            deluxeType.getId(), LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 11), null, "K-V06-POS-CR"
        );
        clock.setNow(vn(2026, 4, 10, 14, 0, 0));
        service.checkIn(resPos.getId(), r201.getId(), ACTOR_ID, "K-V06-POS-IN");
        serviceChargeRepo.seed(ServiceChargeLine.create(
            UUID.randomUUID(), resPos.getId(), ACTOR_ID, ChargeLineType.MINIBAR, "MB01",
            1, BigDecimal.valueOf(50_000), null
        ));
        clock.setNow(vn(2026, 4, 11, 11, 0, 0));
        Invoice invPos = service.checkOut(resPos.getId(), BigDecimal.valueOf(50_000), ACTOR_ID, "K-V06-POS-OUT");
        PaymentTransaction txPos = paymentTxRepo.findByKey("K-V06-POS-OUT").orElseThrow();
        assertEquals(TransactionType.CHECKOUT_CHARGE, txPos.getType());
        assertEquals(TransactionStatus.SUCCEEDED, txPos.getStatus());
        assertEquals(invPos.getId(), txPos.getInvoiceId());
        assertEquals(resPos.getId(), txPos.getReservationId());

        // (b) amountDue < 0 (CHECKOUT_REFUND): áp voucher 10.000 khi đã cọc 100%
        clock.setNow(vn(2026, 4, 1, 10, 0, 0));
        Reservation resNeg = createNightly(
            deluxeType.getId(), LocalDate.of(2026, 4, 12), LocalDate.of(2026, 4, 13), "OFF10K", "K-V06-NEG-CR"
        );
        clock.setNow(vn(2026, 4, 12, 14, 0, 0));
        service.checkIn(resNeg.getId(), r202.getId(), ACTOR_ID, "K-V06-NEG-IN");
        clock.setNow(vn(2026, 4, 13, 11, 0, 0));
        Invoice invNeg = service.checkOut(resNeg.getId(), null, ACTOR_ID, "K-V06-NEG-OUT");
        PaymentTransaction txNeg = paymentTxRepo.findByKey("K-V06-NEG-OUT").orElseThrow();
        assertEquals(TransactionType.CHECKOUT_REFUND, txNeg.getType());
        assertEquals(TransactionStatus.SUCCEEDED, txNeg.getStatus());
        assertEquals(invNeg.getId(), txNeg.getInvoiceId());
        assertEquals(resNeg.getId(), txNeg.getReservationId());

        // (c) amountDue == 0: không tạo PaymentTransaction mới
        clock.setNow(vn(2026, 4, 1, 10, 0, 0));
        Reservation resZero = createNightly(
            standardType.getId(), LocalDate.of(2026, 4, 14), LocalDate.of(2026, 4, 15), null, "K-V06-ZERO-CR"
        );
        clock.setNow(vn(2026, 4, 14, 14, 0, 0));
        service.checkIn(resZero.getId(), r101.getId(), ACTOR_ID, "K-V06-ZERO-IN");
        clock.setNow(vn(2026, 4, 15, 11, 0, 0));
        Invoice invZero = service.checkOut(resZero.getId(), null, ACTOR_ID, "K-V06-ZERO-OUT");
        assertVndEquals(0, invZero.getAmountDue());
        assertTrue(paymentTxRepo.findByKey("K-V06-ZERO-OUT").isEmpty());
    }

    @Test
    @DisplayName("P9-T1 (T1, P9-V01, OPEN-48): hai checkOut khác key chạy chồng nhau -> chỉ 1 yêu cầu gọi gateway, yêu cầu kia nhận 409")
    void t1_checkOut_concurrentDifferentKeys_onlyOneGatewayCall() {
        Reservation res = createNightly(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-T1-CR"
        );
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-T1-IN");
        clock.setNow(vn(2026, 4, 16, 11, 0, 0));
        int chargesBefore = paymentGateway.getChargeCount();

        // Chen yêu cầu B ngay trước khi yêu cầu A gọi gateway (trước khi giao dịch đầu tiên được ghi)
        RuntimeException[] bException = new RuntimeException[1];
        paymentGateway.setBeforeNextCallHook(() -> txRunner.runAsConcurrentRequest(() -> {
            try {
                service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-B");
            } catch (RuntimeException ex) {
                bException[0] = ex;
            }
        }));

        Invoice invA = service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-A");

        assertTrue(bException[0] instanceof ConflictException,
            () -> "Kỳ vọng yêu cầu B nhận ConflictException (409) nhưng nhận: " + bException[0]);
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ((ConflictException) bException[0]).getErrorCode());
        assertEquals(chargesBefore + 1, paymentGateway.getChargeCount());
        assertEquals(1, invoiceRepo.count());
        assertEquals(InvoiceStatus.ISSUED, invA.getStatus());
        assertEquals(1, cleaningTaskRepo.count());
        PaymentTransaction txA = paymentTxRepo.findByKey("K-CO-A").orElseThrow();
        assertEquals(TransactionStatus.SUCCEEDED, txA.getStatus());
        assertEquals(invA.getId(), txA.getInvoiceId());
        assertTrue(paymentTxRepo.findByKey("K-CO-B").isEmpty());
    }

    @Test
    @DisplayName("P9-T4b (T4, OPEN-50, P9P-F06): checkOut sau 24h dùng lại key tạo đơn (cùng đơn, khác thao tác) -> 422, giữ nguyên bản ghi cũ")
    void t4_checkOut_expiredKeyReuseThrows422WithoutGateway() {
        Reservation res = createNightly(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-CO-EXP"
        );
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-CO-EXP-IN");
        clock.setNow(vn(2026, 4, 16, 11, 0, 0)); // > 24h so với createdAt của "K-CO-EXP" (01/04)
        int chargesBefore = paymentGateway.getChargeCount();

        ValidationException ex = assertThrows(ValidationException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-EXP"));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, ex.getErrorCode());
        assertEquals(chargesBefore, paymentGateway.getChargeCount());
        assertEquals(0, invoiceRepo.count());
        assertEquals(InMemoryIdempotencyStore.EntryState.COMPLETED, idempotencyStore.getState("K-CO-EXP"));
    }

    @Test
    @DisplayName("P9-T3d (OPEN-49): checkOut dừng ở bước 3 FAILED -> đơn đổi version (vẫn CHECKED_IN) -> retry checkOut nhận 409 CONCURRENT_CONFLICT")
    void t3d_checkOut_retryAfterReservationVersionChangedThrows409() {
        Reservation res = createNightly(
            deluxeType.getId(), LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 16), null, "K-T3D-CR"
        );
        clock.setNow(vn(2026, 4, 15, 14, 0, 0));
        service.checkIn(res.getId(), r201.getId(), ACTOR_ID, "K-T3D-IN");
        clock.setNow(vn(2026, 4, 16, 11, 0, 0));

        paymentGateway.failNextCharge("GW_ERR");
        assertThrows(PaymentGatewayException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-VER"));
        int chargesAfterFail = paymentGateway.getChargeCount();

        // Giả lập đơn đổi version (vd updateGuest) nhưng vẫn CHECKED_IN
        Reservation current = reservationRepo.findById(res.getId()).orElseThrow();
        reservationRepo.saveWithVersion(current);

        ConflictException ex = assertThrows(ConflictException.class,
            () -> service.checkOut(res.getId(), BigDecimal.valueOf(855_000), ACTOR_ID, "K-CO-VER"));
        assertEquals(ErrorCode.CONCURRENT_CONFLICT, ex.getErrorCode());
        assertEquals(chargesAfterFail, paymentGateway.getChargeCount());
        assertEquals(0, invoiceRepo.count());
        assertEquals(ReservationStatus.CHECKED_IN, reservationRepo.findById(res.getId()).orElseThrow().getStatus());
    }
}
