package com.hms.application;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.ClockProvider;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidVoucherException;
import com.hms.domain.exception.PaymentGatewayException;
import com.hms.domain.exception.RoomNotAvailableException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.Holiday;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.model.RoomType;
import com.hms.domain.model.SystemConfig;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.hms.domain.model.Voucher;
import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.HolidayRepository;
import com.hms.domain.port.IdempotencyStore;
import com.hms.domain.port.PaymentGateway;
import com.hms.domain.port.PaymentTransactionRepository;
import com.hms.domain.port.ReservationRepository;
import com.hms.domain.port.RoomRepository;
import com.hms.domain.port.RoomTypeRepository;
import com.hms.domain.port.SystemConfigRepository;
import com.hms.domain.port.TransactionRunner;
import com.hms.domain.port.VoucherRepository;
import com.hms.domain.service.BillingService;
import com.hms.domain.service.CancellationPolicy;
import com.hms.domain.service.CapacityValidator;
import com.hms.domain.service.PaymentPolicy;
import com.hms.domain.service.PricingSnapshotFactory;
import com.hms.domain.service.RoomAvailabilityChecker;
import com.hms.domain.service.StayValidator;
import com.hms.domain.service.VoucherValidator;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Application Service điều phối tìm phòng, đặt phòng, hủy đơn, đổi lịch và đánh dấu no-show (Hình 2a, F03).
 */
public class ReservationService {

    private static final int ADULT_AGE_MIN = 12;            // BR-31
    private static final int CHILD_6_TO_11_AGE_MIN = 6;     // BR-31
    private static final int HTTP_OK = 200;                 // BR-90
    private static final int HTTP_CREATED = 201;            // BR-90
    private static final String TX_ID_PREFIX = "TX-";       // BR-90, OPEN-41
    private static final String RES_ID_SEED_PREFIX = "RES:";

    private final ReservationRepository reservationRepo;
    private final RoomTypeRepository roomTypeRepo;
    private final RoomRepository roomRepo;
    private final HolidayRepository holidayRepo;
    private final SystemConfigRepository systemConfigRepo;
    private final VoucherRepository voucherRepo;
    private final PaymentTransactionRepository paymentTxRepo;
    private final PaymentGateway paymentGateway;
    private final IdempotencyStore idempotencyStore;
    private final ClockProvider clockProvider;
    private final TransactionRunner txRunner;
    private final IdempotencyGuard idempotencyGuard;

    private final StayValidator stayValidator;
    private final CapacityValidator capacityValidator;
    private final RoomAvailabilityChecker roomAvailabilityChecker;
    private final VoucherValidator voucherValidator;
    private final PricingSnapshotFactory pricingSnapshotFactory;
    private final BillingService billingService;
    private final CancellationPolicy cancellationPolicy;
    private final PaymentPolicy paymentPolicy;

    public ReservationService(
        ReservationRepository reservationRepo,
        RoomTypeRepository roomTypeRepo,
        RoomRepository roomRepo,
        HolidayRepository holidayRepo,
        SystemConfigRepository systemConfigRepo,
        VoucherRepository voucherRepo,
        PaymentTransactionRepository paymentTxRepo,
        PaymentGateway paymentGateway,
        IdempotencyStore idempotencyStore,
        ClockProvider clockProvider,
        TransactionRunner txRunner
    ) {
        this.reservationRepo = Objects.requireNonNull(reservationRepo, "ReservationRepository không được null");
        this.roomTypeRepo = Objects.requireNonNull(roomTypeRepo, "RoomTypeRepository không được null");
        this.roomRepo = Objects.requireNonNull(roomRepo, "RoomRepository không được null");
        this.holidayRepo = Objects.requireNonNull(holidayRepo, "HolidayRepository không được null");
        this.systemConfigRepo = Objects.requireNonNull(systemConfigRepo, "SystemConfigRepository không được null");
        this.voucherRepo = Objects.requireNonNull(voucherRepo, "VoucherRepository không được null");
        this.paymentTxRepo = Objects.requireNonNull(paymentTxRepo, "PaymentTransactionRepository không được null");
        this.paymentGateway = Objects.requireNonNull(paymentGateway, "PaymentGateway không được null");
        this.idempotencyStore = Objects.requireNonNull(idempotencyStore, "IdempotencyStore không được null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "ClockProvider không được null");
        this.txRunner = Objects.requireNonNull(txRunner, "TransactionRunner không được null");
        this.idempotencyGuard = new IdempotencyGuard(idempotencyStore, paymentTxRepo);

        this.stayValidator = new StayValidator();
        this.capacityValidator = new CapacityValidator();
        this.roomAvailabilityChecker = new RoomAvailabilityChecker();
        this.voucherValidator = new VoucherValidator();
        this.pricingSnapshotFactory = new PricingSnapshotFactory();
        this.billingService = new BillingService();
        this.cancellationPolicy = new CancellationPolicy();
        this.paymentPolicy = new PaymentPolicy();
    }

    @Requirement({"BR-61", "BR-63"})
    public int searchAvailability(UUID roomTypeId, TimeInterval interval) {
        Objects.requireNonNull(roomTypeId, "Mã loại phòng không được null");
        Objects.requireNonNull(interval, "Khoảng thời gian tìm phòng không được null");

        // TODO(OPEN-39): Không tìm thấy loại phòng ném EntityNotFoundException (404)
        roomTypeRepo.findById(roomTypeId)
            .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng"));

        int activeSupply = roomRepo.countActiveSupplyByType(roomTypeId);
        List<Reservation> active = reservationRepo.findActiveByRoomTypeInPeriod(roomTypeId, interval);
        ZoneId zone = clockProvider.getBusinessZone();
        List<TimeInterval> occupied = new ArrayList<>();
        for (Reservation r : active) {
            occupied.add(r.getOccupancyInterval(zone));
        }

        int available = roomAvailabilityChecker.countAvailable(activeSupply, occupied, interval);
        if (available <= 0) { // BR-63: mốc đóng (available <= 0 -> hết phòng)
            throw new RoomNotAvailableException("Không còn phòng trống khả dụng trong khoảng thời gian yêu cầu");
        }
        return available;
    }

    @Requirement({"BR-26", "BR-63", "BR-90"})
    public Reservation create(CreateReservationCmd cmd, UUID actorId, String idempotencyKey) {
        Objects.requireNonNull(cmd, "CreateReservationCmd không được null");
        Objects.requireNonNull(actorId, "Mã người thực hiện không được null");

        Instant now = clockProvider.now();
        ZoneId zone = clockProvider.getBusinessZone();
        String requestHash = IdempotencyGuard.sha256Hex(canonicalCreate(cmd));
        // Plan v1.3: tính reservationId trước begin để truyền vào OperationContext (ghép chuỗi an toàn khi null)
        UUID reservationId = UUID.nameUUIDFromBytes(
            (RES_ID_SEED_PREFIX + idempotencyKey).getBytes(StandardCharsets.UTF_8)
        );
        IdempotencyGuard.OperationContext opCtx = new IdempotencyGuard.OperationContext(
            reservationId, true, Set.of(TransactionType.DEPOSIT_CHARGE)
        );

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now, opCtx);
        if (decision.isReplay()) {
            return IdempotencyPayloadCodec.decodeReservation(decision.existingRecord().getResponseBodyJson());
        }

        Instant lockedNow = decision.lockedTimestamp();
        String savedStep2 = decision.existingRecord().getResponseBodyJson();

        try {
            // TODO(OPEN-46): Giao dịch ngoài bao trọn khóa loại phòng (findByIdForUpdate), kiểm tồn và lưu đơn
            return txRunner.runInNewTx(() -> {
                // Bước 1 BR-91: Kiểm trạng thái, khóa loại phòng và kiểm tồn phòng (chạy lại ở mọi lần retry, OPEN-45, OPEN-47)
                int nights = 0;
                int hours = 0;
                LocalTime hourlyStart = null;
                Integer hourlyDuration = null;
                final LocalDate effectiveCheckOutDate;

                if (cmd.bookingType() == BookingType.NIGHTLY) {
                    stayValidator.validateNightly(cmd.checkInDate(), cmd.checkOutDate(), lockedNow, zone);
                    nights = (int) ChronoUnit.DAYS.between(cmd.checkInDate(), cmd.checkOutDate());
                    effectiveCheckOutDate = cmd.checkOutDate();
                } else {
                    stayValidator.validateHourly(
                        cmd.checkInDate(), cmd.hourlyStartTime(), cmd.hourlyDurationHours(), lockedNow, zone
                    );
                    hours = cmd.hourlyDurationHours();
                    hourlyStart = cmd.hourlyStartTime();
                    hourlyDuration = Integer.valueOf(cmd.hourlyDurationHours());
                    effectiveCheckOutDate = cmd.checkInDate(); // BR-04: HOURLY thuê trong cùng một ngày
                }

                TimeInterval requestedInterval = Reservation.occupancyIntervalOf(
                    cmd.bookingType(), cmd.checkInDate(), effectiveCheckOutDate, hourlyStart, hourlyDuration, zone
                );

                // TODO(OPEN-39), TODO(OPEN-46): Khóa loại phòng trong giao dịch ngoài
                RoomType roomType = roomTypeRepo.findByIdForUpdate(cmd.roomTypeId())
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng"));

                int activeSupply = roomRepo.countActiveSupplyByType(cmd.roomTypeId());
                List<Reservation> active = reservationRepo.findActiveByRoomTypeInPeriod(cmd.roomTypeId(), requestedInterval);
                List<TimeInterval> occupied = new ArrayList<>();
                for (Reservation r : active) {
                    occupied.add(r.getOccupancyInterval(zone));
                }
                if (!roomAvailabilityChecker.isAvailable(activeSupply, occupied, requestedInterval)) {
                    // TODO(OPEN-47): Hết suất khi retry dù đã thu cọc -> trả 409, không gọi gateway, không tự hoàn
                    // Gateway chỉ được gọi sau khi dữ liệu bước 2 đã được lưu bền vững.
                    throw new RoomNotAvailableException(
                        "Không còn phòng trống khả dụng cho loại phòng yêu cầu", savedStep2 == null
                    );
                }

                // Bước 2 BR-91: Tính và chốt dữ liệu bước 2 cùng Idempotency-Key (OPEN-45)
                IdempotencyPayloadCodec.CreateStep2Data step2 = resolveOrSaveCreateStep2(
                    savedStep2, idempotencyKey, cmd, roomType, nights, hours,
                    effectiveCheckOutDate, hourlyStart, hourlyDuration
                );

                // Bước 3 BR-91: Kiểm OPEN-50, gọi gateway và ghi PaymentTransaction(reservationId=null) trong giao dịch lồng REQUIRES_NEW (OPEN-46)
                Optional<PaymentTransaction> depositTx = executeDepositChargeIfNeeded(
                    reservationId, actorId, idempotencyKey, step2.depositRequired(), now
                );

                // Bước 4 BR-91: Lưu đơn, gắn reservationId vào giao dịch cọc và lưu bản chụp kết quả (OPEN-45, OPEN-46, D4)
                Reservation res = Reservation.create(
                    reservationId, cmd.bookingType(), cmd.roomTypeId(), actorId,
                    cmd.guest(), cmd.vipGuest(), step2.adultCount(), step2.child6To11Count(), step2.childUnder6Count(),
                    step2.checkInDate(), step2.effectiveCheckOutDate(), step2.hourlyStartTime(), step2.hourlyDurationHours(),
                    step2.depositRequired(), step2.snapshot(), lockedNow
                );
                if (depositTx.isPresent()) {
                    // TODO(OPEN-45): Số tiền ghi vào depositPaid luôn bằng số tiền giao dịch SUCCEEDED (BR-26)
                    res.recordDepositCharge(depositTx.get().getAmount());
                }
                Reservation saved = reservationRepo.saveWithVersion(res);
                if (depositTx.isPresent()) {
                    // TODO(OPEN-46): Gắn reservationId vào giao dịch DEPOSIT_CHARGE ngay trong giao dịch ngoài sau khi lưu đơn
                    paymentTxRepo.save(depositTx.get().withReservationId(saved.getId()));
                }
                idempotencyStore.saveCompletedResponse(
                    idempotencyKey, HTTP_CREATED, IdempotencyPayloadCodec.encodeReservation(saved)
                );
                return saved;
            });
        } catch (RuntimeException ex) {
            idempotencyStore.markIncomplete(idempotencyKey);
            throw ex;
        }
    }

    @Requirement({"BR-26", "BR-90", "BR-91"})
    public Reservation cancel(UUID reservationId, UUID actorId, String idempotencyKey) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(actorId, "Mã người thực hiện không được null");

        Instant now = clockProvider.now();
        ZoneId zone = clockProvider.getBusinessZone();
        String requestHash = IdempotencyGuard.sha256Hex("CANCEL|" + reservationId);
        IdempotencyGuard.OperationContext opCtx = new IdempotencyGuard.OperationContext(
            reservationId, false, Set.of(TransactionType.DEPOSIT_REFUND)
        );

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now, opCtx);
        if (decision.isReplay()) {
            return IdempotencyPayloadCodec.decodeReservation(decision.existingRecord().getResponseBodyJson());
        }

        Instant lockedNow = decision.lockedTimestamp();
        String savedStep2 = decision.existingRecord().getResponseBodyJson();
        try {
            // TODO(OPEN-48): Một giao dịch ngoài giữ khóa bi quan trên đơn từ bước (1) tới bước (4)
            return txRunner.runInNewTx(() -> {
                // Bước 1 BR-91: Khóa đơn, kiểm trạng thái/mốc no-show (OPEN-45, OPEN-47) và kiểm thao tác tiền dở dang (OPEN-49)
                // TODO(OPEN-39), TODO(OPEN-48): Khóa bi quan đơn trong giao dịch ngoài
                Reservation res = reservationRepo.findByIdForUpdate(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
                BigDecimal computedRefund = res.previewCancelRefund(lockedNow, zone, cancellationPolicy);
                // TODO(OPEN-49): Từ chối 409 nếu đơn đang có thao tác tiền dở dang với key khác
                IdempotencyGuard.ensureNoOtherPendingPayment(reservationId, idempotencyKey, paymentTxRepo, idempotencyStore);

                // Bước 2 BR-91: Chốt số tiền hoàn và version đơn cùng Idempotency-Key (OPEN-45, OPEN-49)
                BigDecimal refundAmount = resolveOrSaveCancelStep2(
                    savedStep2, idempotencyKey, res.getVersion(), computedRefund
                );

                // Bước 3 BR-91: Kiểm OPEN-50, gọi gateway hoàn cọc và ghi PaymentTransaction trong giao dịch lồng REQUIRES_NEW
                Optional<PaymentTransaction> refundTx = executeDepositRefundIfNeeded(
                    reservationId, actorId, idempotencyKey, refundAmount, now
                );

                // Bước 4 BR-91: Cập nhật đơn, trả phòng và lưu bản chụp kết quả (vẫn trong giao dịch ngoài, OPEN-48, D4)
                UUID oldAssignedRoomId = res.getAssignedRoomId();
                res.cancel(lockedNow, zone, cancellationPolicy);
                if (refundTx.isPresent()) {
                    // TODO(OPEN-45): Ghi hoàn đúng bằng số tiền giao dịch SUCCEEDED (BR-26)
                    res.recordDepositRefund(refundTx.get().getAmount());
                }
                if (oldAssignedRoomId != null) {
                    Room room = roomRepo.findById(oldAssignedRoomId)
                        .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đã gán"));
                    room.transitionTo(RoomStatus.AVAILABLE, null);
                    roomRepo.saveWithVersion(room);
                }
                Reservation saved = reservationRepo.saveWithVersion(res);
                idempotencyStore.saveCompletedResponse(
                    idempotencyKey, HTTP_OK, IdempotencyPayloadCodec.encodeReservation(saved)
                );
                return saved;
            });
        } catch (RuntimeException ex) {
            idempotencyStore.markIncomplete(idempotencyKey);
            throw ex;
        }
    }

    @Requirement({"BR-25", "BR-26", "BR-63", "BR-90", "BR-91"})
    public Reservation reschedule(UUID reservationId, RescheduleCmd cmd, UUID actorId, String idempotencyKey) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(cmd, "RescheduleCmd không được null");
        Objects.requireNonNull(actorId, "Mã người thực hiện không được null");

        Instant now = clockProvider.now();
        ZoneId zone = clockProvider.getBusinessZone();
        String requestHash = IdempotencyGuard.sha256Hex(canonicalReschedule(reservationId, cmd));
        IdempotencyGuard.OperationContext opCtx = new IdempotencyGuard.OperationContext(
            reservationId, false, Set.of(TransactionType.DEPOSIT_CHARGE, TransactionType.DEPOSIT_REFUND)
        );

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now, opCtx);
        if (decision.isReplay()) {
            return IdempotencyPayloadCodec.decodeReservation(decision.existingRecord().getResponseBodyJson());
        }

        Instant lockedNow = decision.lockedTimestamp();
        String savedStep2 = decision.existingRecord().getResponseBodyJson();
        try {
            // TODO(OPEN-46), TODO(OPEN-48): Giao dịch ngoài giữ khóa loại phòng TRƯỚC, khóa đơn SAU từ bước (1) tới bước (4)
            return txRunner.runInNewTx(() -> {
                // Bước 1 BR-91 / BR-25: Đọc roomTypeId bất biến, khóa loại phòng trước, khóa đơn sau (tránh deadlock, OPEN-48)
                // TODO(OPEN-39): Không tìm thấy đơn ném EntityNotFoundException (404)
                UUID roomTypeId = reservationRepo.findById(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"))
                    .getRoomTypeId();
                // Khóa 1: Loại phòng trước (OPEN-46, OPEN-48)
                RoomType roomType = roomTypeRepo.findByIdForUpdate(roomTypeId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng"));
                // Khóa 2: Đơn đặt phòng sau (OPEN-48)
                Reservation res = reservationRepo.findByIdForUpdate(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));

                res.validateCanReschedule(lockedNow, zone, cancellationPolicy);
                stayValidator.validateNightly(cmd.newCheckInDate(), cmd.newCheckOutDate(), lockedNow, zone);
                int newNights = (int) ChronoUnit.DAYS.between(cmd.newCheckInDate(), cmd.newCheckOutDate());

                // TODO(OPEN-49): Từ chối 409 nếu đơn đang có thao tác tiền dở dang với key khác (trước khi kiểm/gọi gateway)
                IdempotencyGuard.ensureNoOtherPendingPayment(reservationId, idempotencyKey, paymentTxRepo, idempotencyStore);

                // Kiểm còn phòng, loại trừ chính đơn đang đổi
                TimeInterval newInterval = Reservation.occupancyIntervalOf(
                    BookingType.NIGHTLY, cmd.newCheckInDate(), cmd.newCheckOutDate(), null, null, zone
                );
                int activeSupply = roomRepo.countActiveSupplyByType(roomTypeId);
                List<Reservation> active = reservationRepo.findActiveByRoomTypeInPeriod(
                    roomTypeId, newInterval
                );
                List<TimeInterval> occupiedExcludingSelf = new ArrayList<>();
                for (Reservation r : active) {
                    if (!r.getId().equals(reservationId)) {
                        occupiedExcludingSelf.add(r.getOccupancyInterval(zone));
                    }
                }
                if (!roomAvailabilityChecker.isAvailable(activeSupply, occupiedExcludingSelf, newInterval)) {
                    // TODO(OPEN-47): Hết suất khi retry dù đã có giao dịch SUCCEEDED -> trả 409, không tự hoàn
                    throw new RoomNotAvailableException("Không còn phòng trống khả dụng cho khoảng ngày đổi lịch");
                }

                // Bước 2 BR-91: Chốt snapshot mới, depositRequired mới, delta và version đơn (OPEN-45, OPEN-49)
                IdempotencyPayloadCodec.RescheduleStep2Data step2 = resolveOrSaveRescheduleStep2(
                    savedStep2, idempotencyKey, res, cmd, roomType, newNights
                );

                // Bước 3 BR-91: Kiểm OPEN-50 và thu/hoàn chênh lệch cọc trong giao dịch lồng REQUIRES_NEW (OPEN-46, OPEN-48, OPEN-50)
                Optional<PaymentTransaction> paymentTx = executeReschedulePaymentIfNeeded(
                    reservationId, actorId, idempotencyKey, step2.delta(), now
                );

                // Bước 4 BR-91: Cập nhật đơn, depositPaid, trả phòng và lưu bản chụp kết quả (OPEN-45, OPEN-46, OPEN-48, D4)
                UUID oldAssignedRoomId = res.getAssignedRoomId();
                res.reschedule(
                    cmd.newCheckInDate(), cmd.newCheckOutDate(), step2.newSnapshot(), step2.newDepositRequired(),
                    lockedNow, zone, cancellationPolicy
                );
                int cmp = step2.delta().compareTo(BigDecimal.ZERO);
                if (cmp > 0) { // BR-25, BR-26: mốc mở (delta > 0 -> thu thêm chênh lệch)
                    res.recordDepositCharge(paymentTx.orElseThrow().getAmount());
                } else if (cmp < 0) { // BR-25, BR-26: mốc mở (delta < 0 -> hoàn chênh lệch)
                    res.recordDepositRefund(paymentTx.orElseThrow().getAmount());
                }
                if (oldAssignedRoomId != null) {
                    Room room = roomRepo.findById(oldAssignedRoomId)
                        .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đã gán"));
                    room.transitionTo(RoomStatus.AVAILABLE, null);
                    roomRepo.saveWithVersion(room);
                }
                Reservation saved = reservationRepo.saveWithVersion(res);
                idempotencyStore.saveCompletedResponse(
                    idempotencyKey, HTTP_OK, IdempotencyPayloadCodec.encodeReservation(saved)
                );
                return saved;
            });
        } catch (RuntimeException ex) {
            idempotencyStore.markIncomplete(idempotencyKey);
            throw ex;
        }
    }

    public Reservation markNoShow(UUID reservationId, Instant now) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(now, "Thời điểm đánh dấu no-show không được null");

        ZoneId zone = clockProvider.getBusinessZone();
        return txRunner.runInNewTx(() -> {
            // TODO(OPEN-39): Không tìm thấy đơn ném EntityNotFoundException (404)
            Reservation res = reservationRepo.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
            UUID oldAssignedRoomId = res.getAssignedRoomId();
            res.markNoShow(now, zone, cancellationPolicy);
            if (oldAssignedRoomId != null) {
                Room room = roomRepo.findById(oldAssignedRoomId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đã gán"));
                room.transitionTo(RoomStatus.AVAILABLE, null);
                roomRepo.saveWithVersion(room);
            }
            return reservationRepo.saveWithVersion(res);
        });
    }

    private record GuestCounts(int adults, int child6To11, int childUnder6) {
    }

    private GuestCounts classifyChildren(int baseAdults, List<LocalDate> childBirthDates, LocalDate checkInDate) {
        int adults = baseAdults;
        int child6To11 = 0;
        int childUnder6 = 0;
        for (LocalDate birthDate : childBirthDates) {
            int age = capacityValidator.calculateChildAge(birthDate, checkInDate);
            if (age >= ADULT_AGE_MIN) { // BR-31: mốc đóng (từ 12 tuổi tính như người lớn)
                adults++;
            } else if (age >= CHILD_6_TO_11_AGE_MIN) { // BR-31: mốc đóng dưới, mở trên (6 đến 11 tuổi)
                child6To11++;
            } else { // BR-31: mốc mở (dưới 6 tuổi)
                childUnder6++;
            }
        }
        return new GuestCounts(adults, child6To11, childUnder6);
    }

    private Voucher resolveVoucherForCreate(String voucherCode) {
        if (voucherCode == null || voucherCode.trim().isEmpty()) {
            return null;
        }
        // TODO(OPEN-35): Khi áp mã thì trim rồi so khớp chính xác
        String trimmed = voucherCode.trim();
        return voucherRepo.findByCode(trimmed)
            .orElseThrow(() -> new InvalidVoucherException("Mã voucher không tồn tại"));
    }

    private Voucher resolveVoucherForReschedule(String cmdVoucherCode, PricingSnapshot currentSnapshot) {
        if (cmdVoucherCode == null) {
            // OPEN-7: null = giữ voucher cũ (kiểm tra lại với khoảng ngày mới)
            String existingCode = currentSnapshot.appliedVoucherCode();
            if (existingCode == null) {
                return null;
            }
            return voucherRepo.findByCode(existingCode)
                .orElseThrow(() -> new InvalidVoucherException("Mã voucher cũ không còn tồn tại"));
        }
        String trimmed = cmdVoucherCode.trim();
        if (trimmed.isEmpty()) {
            // OPEN-7: chuỗi rỗng/blank = gỡ voucher
            return null;
        }
        // OPEN-7, TODO(OPEN-35): chuỗi khác rỗng = trim rồi áp mã voucher mới
        return voucherRepo.findByCode(trimmed)
            .orElseThrow(() -> new InvalidVoucherException("Mã voucher không tồn tại"));
    }

    private void validateVoucherApplicableIfPresent(
        Voucher voucher,
        PricingSnapshot snapshot,
        BookingType bookingType,
        LocalDate checkInDate,
        int nights
    ) {
        if (voucher == null) {
            return;
        }
        int holidayNights = snapshot.holidayDatesInStay().size();
        if (!voucherValidator.isApplicable(snapshot, bookingType, checkInDate, nights, holidayNights)) {
            throw new InvalidVoucherException("Mã voucher không đủ điều kiện áp dụng cho kỳ lưu trú này");
        }
    }

    private Set<MonthDay> loadHolidaySet() {
        List<Holiday> all = holidayRepo.findAll();
        Set<MonthDay> result = new HashSet<>();
        for (Holiday h : all) {
            result.add(h.getMonthDay());
        }
        return result;
    }

    private IdempotencyPayloadCodec.CreateStep2Data resolveOrSaveCreateStep2(
        String savedStep2,
        String idempotencyKey,
        CreateReservationCmd cmd,
        RoomType roomType,
        int nights,
        int hours,
        LocalDate effectiveCheckOutDate,
        LocalTime hourlyStart,
        Integer hourlyDuration
    ) {
        if (savedStep2 != null) {
            // TODO(OPEN-45): RESUME_INCOMPLETE dùng lại dữ liệu bước 2 đã lưu, không tính lại từ dữ liệu hiện tại
            return IdempotencyPayloadCodec.decodeCreateStep2(savedStep2);
        }
        GuestCounts counts = classifyChildren(cmd.adultCount(), cmd.childBirthDates(), cmd.checkInDate());
        capacityValidator.validateCapacity(
            cmd.bookingType(), counts.adults(), counts.child6To11(), counts.childUnder6(), roomType.getMaxCapacity()
        );

        SystemConfig config = systemConfigRepo.get();
        Set<MonthDay> holidays = loadHolidaySet();
        Voucher voucher = resolveVoucherForCreate(cmd.voucherCode());
        PricingSnapshot snapshot = pricingSnapshotFactory.build(
            cmd.bookingType(), cmd.checkInDate(), effectiveCheckOutDate,
            roomType.getNightlyRate(), config, holidays, voucher
        );
        validateVoucherApplicableIfPresent(voucher, snapshot, cmd.bookingType(), cmd.checkInDate(), nights);

        BigDecimal roomCharge = billingService.calcRoomCharge(
            cmd.bookingType(), nights, hours, roomType.getNightlyRate()
        );
        BigDecimal depositRequired = billingService.calcDepositRequired(roomCharge, config.getDepositRatePercent());

        IdempotencyPayloadCodec.CreateStep2Data computed = new IdempotencyPayloadCodec.CreateStep2Data(
            depositRequired, snapshot, cmd.checkInDate(), effectiveCheckOutDate,
            hourlyStart, hourlyDuration, counts.adults(), counts.child6To11(), counts.childUnder6()
        );
        // TODO(OPEN-45), P8P-F05: Lưu dữ liệu bước 2 trong giao dịch độc lập
        txRunner.runInNewTx(() -> {
            idempotencyStore.saveInProgressData(idempotencyKey, IdempotencyPayloadCodec.encodeCreateStep2(computed));
            return null;
        });
        return computed;
    }

    private BigDecimal resolveOrSaveCancelStep2(
        String savedStep2,
        String idempotencyKey,
        long currentVersion,
        BigDecimal computedRefund
    ) {
        if (savedStep2 != null) {
            // TODO(OPEN-45), TODO(OPEN-49): RESUME_INCOMPLETE kiểm version đơn và dùng lại số tiền hoàn bước 2
            IdempotencyPayloadCodec.CancelStep2Data saved = IdempotencyPayloadCodec.decodeCancelStep2(savedStep2);
            if (currentVersion != saved.reservationVersion()) {
                throw new ConflictException(
                    ErrorCode.CONCURRENT_CONFLICT,
                    "Đơn đặt phòng đã bị thay đổi bởi thao tác khác trước khi hoàn tất hủy"
                );
            }
            return saved.refundAmount();
        }
        IdempotencyPayloadCodec.CancelStep2Data data =
            new IdempotencyPayloadCodec.CancelStep2Data(computedRefund, currentVersion);
        // TODO(OPEN-45), P8P-F05: Lưu dữ liệu bước 2 trong giao dịch độc lập
        txRunner.runInNewTx(() -> {
            idempotencyStore.saveInProgressData(idempotencyKey, IdempotencyPayloadCodec.encodeCancelStep2(data));
            return null;
        });
        return computedRefund;
    }

    private IdempotencyPayloadCodec.RescheduleStep2Data resolveOrSaveRescheduleStep2(
        String savedStep2,
        String idempotencyKey,
        Reservation res,
        RescheduleCmd cmd,
        RoomType roomType,
        int newNights
    ) {
        if (savedStep2 != null) {
            // TODO(OPEN-45), TODO(OPEN-49): RESUME_INCOMPLETE kiểm version đơn và dùng lại dữ liệu bước 2 đã lưu
            IdempotencyPayloadCodec.RescheduleStep2Data saved = IdempotencyPayloadCodec.decodeRescheduleStep2(savedStep2);
            if (res.getVersion() != saved.reservationVersion()) {
                throw new ConflictException(
                    ErrorCode.CONCURRENT_CONFLICT,
                    "Đơn đặt phòng đã bị thay đổi bởi thao tác khác trước khi hoàn tất đổi lịch"
                );
            }
            return saved;
        }
        SystemConfig config = systemConfigRepo.get();
        Set<MonthDay> holidays = loadHolidaySet();
        Voucher voucher = resolveVoucherForReschedule(cmd.voucherCode(), res.getSnapshot());
        PricingSnapshot newSnapshot = pricingSnapshotFactory.build(
            BookingType.NIGHTLY, cmd.newCheckInDate(), cmd.newCheckOutDate(),
            roomType.getNightlyRate(), config, holidays, voucher
        );
        validateVoucherApplicableIfPresent(
            voucher, newSnapshot, BookingType.NIGHTLY, cmd.newCheckInDate(), newNights
        );

        BigDecimal newRoomCharge = billingService.calcRoomCharge(
            BookingType.NIGHTLY, newNights, 0, roomType.getNightlyRate()
        );
        BigDecimal newDepositRequired = billingService.calcDepositRequired(
            newRoomCharge, config.getDepositRatePercent()
        );
        BigDecimal delta = paymentPolicy.calcRefundOrCollect(res.getDepositPaid(), newDepositRequired);

        IdempotencyPayloadCodec.RescheduleStep2Data computed = new IdempotencyPayloadCodec.RescheduleStep2Data(
            newSnapshot, newDepositRequired, delta, res.getVersion()
        );
        // TODO(OPEN-45), P8P-F05: Lưu dữ liệu bước 2 trong giao dịch độc lập
        txRunner.runInNewTx(() -> {
            idempotencyStore.saveInProgressData(idempotencyKey, IdempotencyPayloadCodec.encodeRescheduleStep2(computed));
            return null;
        });
        return computed;
    }

    private Optional<PaymentTransaction> executeDepositChargeIfNeeded(
        UUID reservationId,
        UUID actorId,
        String idempotencyKey,
        BigDecimal depositRequired,
        Instant now
    ) {
        if (depositRequired.compareTo(BigDecimal.ZERO) <= 0) { // BR-26: mốc đóng (<= 0 không gọi gateway)
            return Optional.empty();
        }
        // TODO(OPEN-50): Kiểm khớp giao dịch cũ (SUCCEEDED hoặc FAILED) trước khi dùng lại hoặc ghi đè (OPEN-41)
        Optional<PaymentTransaction> reused = IdempotencyGuard.matchExistingTransactionForRetry(
            paymentTxRepo.findByKey(idempotencyKey),
            reservationId,
            true,
            TransactionType.DEPOSIT_CHARGE,
            depositRequired
        );
        if (reused.isPresent()) {
            return reused;
        }
        String txId = TX_ID_PREFIX + idempotencyKey; // TODO(OPEN-41): transactionId = "TX-" + idempotencyKey
        PaymentTransaction tx = txRunner.runInNewTx(() -> {
            GatewayResult result = paymentGateway.charge(txId, depositRequired);
            TransactionStatus txStatus = result.success() ? TransactionStatus.SUCCEEDED : TransactionStatus.FAILED;
            // TODO(OPEN-46): Giao dịch DEPOSIT_CHARGE ghi reservationId = null trong bước 3 (ck_txn_reservation_required)
            PaymentTransaction created = PaymentTransaction.create(
                txId, null, null, actorId,
                TransactionType.DEPOSIT_CHARGE, depositRequired, txStatus, idempotencyKey, now
            );
            return paymentTxRepo.save(created);
        });
        if (tx.getStatus() != TransactionStatus.SUCCEEDED) {
            // TODO(OPEN-38): Gateway lỗi trả HTTP 502 sau khi đã ghi giao dịch FAILED
            throw new PaymentGatewayException("Thu tiền cọc qua cổng thanh toán thất bại");
        }
        return Optional.of(tx);
    }

    private Optional<PaymentTransaction> executeDepositRefundIfNeeded(
        UUID reservationId,
        UUID actorId,
        String idempotencyKey,
        BigDecimal refundAmount,
        Instant now
    ) {
        if (refundAmount.compareTo(BigDecimal.ZERO) <= 0) { // BR-21, BR-26: mốc đóng (<= 0 không gọi gateway)
            return Optional.empty();
        }
        // TODO(OPEN-50): Kiểm khớp giao dịch cũ (SUCCEEDED hoặc FAILED) trước khi dùng lại hoặc ghi đè (OPEN-41)
        Optional<PaymentTransaction> reused = IdempotencyGuard.matchExistingTransactionForRetry(
            paymentTxRepo.findByKey(idempotencyKey),
            reservationId,
            false,
            TransactionType.DEPOSIT_REFUND,
            refundAmount
        );
        if (reused.isPresent()) {
            return reused;
        }
        String txId = TX_ID_PREFIX + idempotencyKey;
        PaymentTransaction tx = txRunner.runInNewTx(() -> {
            GatewayResult result = paymentGateway.refund(txId, refundAmount);
            TransactionStatus txStatus = result.success() ? TransactionStatus.SUCCEEDED : TransactionStatus.FAILED;
            PaymentTransaction created = PaymentTransaction.create(
                txId, reservationId, null, actorId,
                TransactionType.DEPOSIT_REFUND, refundAmount, txStatus, idempotencyKey, now
            );
            return paymentTxRepo.save(created);
        });
        if (tx.getStatus() != TransactionStatus.SUCCEEDED) {
            // TODO(OPEN-38): Gateway lỗi trả HTTP 502 sau khi đã ghi giao dịch FAILED
            throw new PaymentGatewayException("Hoàn tiền cọc qua cổng thanh toán thất bại");
        }
        return Optional.of(tx);
    }

    private Optional<PaymentTransaction> executeReschedulePaymentIfNeeded(
        UUID reservationId,
        UUID actorId,
        String idempotencyKey,
        BigDecimal delta,
        Instant now
    ) {
        int cmp = delta.compareTo(BigDecimal.ZERO);
        if (cmp == 0) {
            return Optional.empty();
        }
        final TransactionType txType;
        final BigDecimal txAmount;
        if (cmp > 0) { // BR-25, BR-26: mốc mở (delta > 0 -> thu thêm)
            txType = TransactionType.DEPOSIT_CHARGE;
            txAmount = delta;
        } else { // BR-25, BR-26: mốc mở (delta < 0 -> hoàn chênh lệch)
            txType = TransactionType.DEPOSIT_REFUND;
            txAmount = delta.abs();
        }
        // TODO(OPEN-50): Kiểm khớp giao dịch cũ (SUCCEEDED hoặc FAILED) trước khi dùng lại hoặc ghi đè (OPEN-41)
        Optional<PaymentTransaction> reused = IdempotencyGuard.matchExistingTransactionForRetry(
            paymentTxRepo.findByKey(idempotencyKey),
            reservationId,
            false,
            txType,
            txAmount
        );
        if (reused.isPresent()) {
            return reused;
        }
        String txId = TX_ID_PREFIX + idempotencyKey;
        PaymentTransaction tx = txRunner.runInNewTx(() -> {
            GatewayResult result = (txType == TransactionType.DEPOSIT_CHARGE)
                ? paymentGateway.charge(txId, txAmount)
                : paymentGateway.refund(txId, txAmount);
            TransactionStatus txStatus = result.success() ? TransactionStatus.SUCCEEDED : TransactionStatus.FAILED;
            PaymentTransaction created = PaymentTransaction.create(
                txId, reservationId, null, actorId, txType, txAmount, txStatus, idempotencyKey, now
            );
            return paymentTxRepo.save(created);
        });
        if (tx.getStatus() != TransactionStatus.SUCCEEDED) {
            // TODO(OPEN-38): Gateway lỗi trả HTTP 502 sau khi đã ghi giao dịch FAILED
            throw new PaymentGatewayException("Thanh toán chênh lệch cọc khi đổi lịch thất bại");
        }
        return Optional.of(tx);
    }

    private static String canonicalCreate(CreateReservationCmd cmd) {
        return "CREATE|" + cmd.bookingType()
            + "|" + cmd.roomTypeId()
            + "|" + cmd.guest().guestName()
            + "|" + cmd.guest().guestPhone()
            + "|" + IdempotencyGuard.nullSafe(cmd.guest().guestEmail())
            + "|" + cmd.vipGuest()
            + "|" + cmd.adultCount()
            + "|" + IdempotencyGuard.joinDates(cmd.childBirthDates())
            + "|" + cmd.checkInDate()
            + "|" + IdempotencyGuard.nullSafe(cmd.checkOutDate())
            + "|" + IdempotencyGuard.nullSafe(cmd.hourlyStartTime())
            + "|" + cmd.hourlyDurationHours()
            + "|" + IdempotencyGuard.nullSafe(cmd.voucherCode());
    }

    private static String canonicalReschedule(UUID reservationId, RescheduleCmd cmd) {
        return "RESCHEDULE|" + reservationId
            + "|" + cmd.newCheckInDate()
            + "|" + cmd.newCheckOutDate()
            + "|" + IdempotencyGuard.nullSafe(cmd.voucherCode());
    }
}
