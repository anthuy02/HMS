package com.hms.application;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.ClockProvider;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.InvalidVoucherException;
import com.hms.domain.exception.PaymentGatewayException;
import com.hms.domain.exception.RoomNotAvailableException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.Holiday;
import com.hms.domain.model.IdempotencyRecord;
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
        this.idempotencyGuard = new IdempotencyGuard(idempotencyStore);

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

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now);
        if (decision.isReplay()) {
            return loadSavedReservation(decision.existingRecord());
        }

        UUID reservationId = UUID.nameUUIDFromBytes(
            (RES_ID_SEED_PREFIX + idempotencyKey).getBytes(StandardCharsets.UTF_8)
        );
        Instant lockedNow = decision.lockedTimestamp();

        try {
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

            // TODO(OPEN-39): Không tìm thấy loại phòng ném EntityNotFoundException (404)
            RoomType roomType = roomTypeRepo.findByIdForUpdate(cmd.roomTypeId())
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng"));

            GuestCounts counts = classifyChildren(cmd.adultCount(), cmd.childBirthDates(), cmd.checkInDate());
            capacityValidator.validateCapacity(
                cmd.bookingType(), counts.adults(), counts.child6To11(), counts.childUnder6(), roomType.getMaxCapacity()
            );

            int activeSupply = roomRepo.countActiveSupplyByType(cmd.roomTypeId());
            List<Reservation> active = reservationRepo.findActiveByRoomTypeInPeriod(cmd.roomTypeId(), requestedInterval);
            List<TimeInterval> occupied = new ArrayList<>();
            for (Reservation r : active) {
                occupied.add(r.getOccupancyInterval(zone));
            }
            if (!roomAvailabilityChecker.isAvailable(activeSupply, occupied, requestedInterval)) {
                throw new RoomNotAvailableException("Không còn phòng trống khả dụng cho loại phòng yêu cầu");
            }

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

            executeDepositChargeIfNeeded(reservationId, actorId, idempotencyKey, depositRequired, now);

            final int finalAdults = counts.adults();
            final int finalChild6To11 = counts.child6To11();
            final int finalChildUnder6 = counts.childUnder6();
            final LocalTime finalHourlyStart = hourlyStart;
            final Integer finalHourlyDuration = hourlyDuration;

            return txRunner.runInNewTx(() -> {
                Reservation res = Reservation.create(
                    reservationId, cmd.bookingType(), cmd.roomTypeId(), actorId,
                    cmd.guest(), cmd.vipGuest(), finalAdults, finalChild6To11, finalChildUnder6,
                    cmd.checkInDate(), effectiveCheckOutDate, finalHourlyStart, finalHourlyDuration,
                    depositRequired, snapshot, lockedNow
                );
                if (depositRequired.compareTo(BigDecimal.ZERO) > 0) { // BR-26: mốc mở (depositRequired > 0 mới ghi thu cọc)
                    res.recordDepositCharge(depositRequired);
                }
                Reservation saved = reservationRepo.saveWithVersion(res);
                idempotencyStore.saveCompletedResponse(idempotencyKey, HTTP_CREATED, saved.getId().toString());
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

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now);
        if (decision.isReplay()) {
            return loadSavedReservation(decision.existingRecord());
        }

        Instant lockedNow = decision.lockedTimestamp();
        try {
            // TODO(OPEN-39): Không tìm thấy đơn ném EntityNotFoundException (404)
            Reservation preview = reservationRepo.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
            BigDecimal refundAmount = preview.previewCancelRefund(lockedNow, zone, cancellationPolicy);

            executeDepositRefundIfNeeded(reservationId, actorId, idempotencyKey, refundAmount, now);

            return txRunner.runInNewTx(() -> {
                Reservation res = reservationRepo.findById(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
                UUID oldAssignedRoomId = res.getAssignedRoomId();
                res.cancel(lockedNow, zone, cancellationPolicy);
                if (refundAmount.compareTo(BigDecimal.ZERO) > 0) { // BR-21, BR-26: mốc mở (refundAmount > 0 mới ghi hoàn)
                    res.recordDepositRefund(refundAmount);
                }
                if (oldAssignedRoomId != null) {
                    Room room = roomRepo.findById(oldAssignedRoomId)
                        .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đã gán"));
                    room.transitionTo(RoomStatus.AVAILABLE, null);
                    roomRepo.saveWithVersion(room);
                }
                Reservation saved = reservationRepo.saveWithVersion(res);
                idempotencyStore.saveCompletedResponse(idempotencyKey, HTTP_OK, saved.getId().toString());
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

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now);
        if (decision.isReplay()) {
            return loadSavedReservation(decision.existingRecord());
        }

        Instant lockedNow = decision.lockedTimestamp();
        try {
            // Bước 1 BR-25: Kiểm điều kiện đơn và khoảng ngày mới
            // TODO(OPEN-39): Không tìm thấy đơn ném EntityNotFoundException (404)
            Reservation preview = reservationRepo.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
            preview.validateCanReschedule(lockedNow, zone, cancellationPolicy);
            stayValidator.validateNightly(cmd.newCheckInDate(), cmd.newCheckOutDate(), lockedNow, zone);
            int newNights = (int) ChronoUnit.DAYS.between(cmd.newCheckInDate(), cmd.newCheckOutDate());

            // Bước 2 BR-25: Khóa loại phòng
            RoomType roomType = roomTypeRepo.findByIdForUpdate(preview.getRoomTypeId())
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy loại phòng"));

            // Voucher theo OPEN-7, OPEN-35 và chốt lại snapshot mới (BR-55)
            SystemConfig config = systemConfigRepo.get();
            Set<MonthDay> holidays = loadHolidaySet();
            Voucher voucher = resolveVoucherForReschedule(cmd.voucherCode(), preview.getSnapshot());
            PricingSnapshot newSnapshot = pricingSnapshotFactory.build(
                BookingType.NIGHTLY, cmd.newCheckInDate(), cmd.newCheckOutDate(),
                roomType.getNightlyRate(), config, holidays, voucher
            );
            validateVoucherApplicableIfPresent(
                voucher, newSnapshot, BookingType.NIGHTLY, cmd.newCheckInDate(), newNights
            );

            // Bước 3 BR-25: Kiểm còn phòng, loại trừ chính đơn đang đổi
            TimeInterval newInterval = Reservation.occupancyIntervalOf(
                BookingType.NIGHTLY, cmd.newCheckInDate(), cmd.newCheckOutDate(), null, null, zone
            );
            int activeSupply = roomRepo.countActiveSupplyByType(preview.getRoomTypeId());
            List<Reservation> active = reservationRepo.findActiveByRoomTypeInPeriod(
                preview.getRoomTypeId(), newInterval
            );
            List<TimeInterval> occupiedExcludingSelf = new ArrayList<>();
            for (Reservation r : active) {
                if (!r.getId().equals(reservationId)) {
                    occupiedExcludingSelf.add(r.getOccupancyInterval(zone));
                }
            }
            if (!roomAvailabilityChecker.isAvailable(activeSupply, occupiedExcludingSelf, newInterval)) {
                throw new RoomNotAvailableException("Không còn phòng trống khả dụng cho khoảng ngày đổi lịch");
            }

            // Bước 4 BR-25: Thu hoặc hoàn chênh lệch cọc trong giao dịch riêng (BR-91, OPEN-8, OPEN-37, OPEN-41)
            BigDecimal newRoomCharge = billingService.calcRoomCharge(
                BookingType.NIGHTLY, newNights, 0, roomType.getNightlyRate()
            );
            BigDecimal newDepositRequired = billingService.calcDepositRequired(
                newRoomCharge, config.getDepositRatePercent()
            );
            BigDecimal delta = paymentPolicy.calcRefundOrCollect(preview.getDepositPaid(), newDepositRequired);
            executeReschedulePaymentIfNeeded(reservationId, actorId, idempotencyKey, delta, now);

            // Bước 5 BR-25: Thay khoảng ngày, chốt lại snapshot, cập nhật depositPaid và bỏ gán phòng
            return txRunner.runInNewTx(() -> {
                Reservation res = reservationRepo.findById(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
                UUID oldAssignedRoomId = res.getAssignedRoomId();
                res.reschedule(
                    cmd.newCheckInDate(), cmd.newCheckOutDate(), newSnapshot, newDepositRequired,
                    lockedNow, zone, cancellationPolicy
                );
                int cmp = delta.compareTo(BigDecimal.ZERO);
                if (cmp > 0) { // BR-25, BR-26: mốc mở (delta > 0 -> thu thêm chênh lệch)
                    res.recordDepositCharge(delta);
                } else if (cmp < 0) { // BR-25, BR-26: mốc mở (delta < 0 -> hoàn chênh lệch)
                    res.recordDepositRefund(delta.abs());
                }
                if (oldAssignedRoomId != null) {
                    Room room = roomRepo.findById(oldAssignedRoomId)
                        .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đã gán"));
                    room.transitionTo(RoomStatus.AVAILABLE, null);
                    roomRepo.saveWithVersion(room);
                }
                Reservation saved = reservationRepo.saveWithVersion(res);
                idempotencyStore.saveCompletedResponse(idempotencyKey, HTTP_OK, saved.getId().toString());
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

    private void executeDepositChargeIfNeeded(
        UUID reservationId,
        UUID actorId,
        String idempotencyKey,
        BigDecimal depositRequired,
        Instant now
    ) {
        if (depositRequired.compareTo(BigDecimal.ZERO) <= 0) { // BR-26: mốc đóng (<= 0 không gọi gateway)
            return;
        }
        if (paymentTxRepo.findSucceededByKey(idempotencyKey).isPresent()) {
            // TODO(OPEN-41): Đã có giao dịch SUCCEEDED cho key này -> retry bỏ qua gateway
            return;
        }
        String txId = TX_ID_PREFIX + idempotencyKey; // TODO(OPEN-41): transactionId = "TX-" + idempotencyKey
        GatewayResult gw = txRunner.runInNewTx(() -> {
            GatewayResult result = paymentGateway.charge(txId, depositRequired);
            TransactionStatus txStatus = result.success() ? TransactionStatus.SUCCEEDED : TransactionStatus.FAILED;
            PaymentTransaction tx = PaymentTransaction.create(
                txId, reservationId, null, actorId,
                TransactionType.DEPOSIT_CHARGE, depositRequired, txStatus, idempotencyKey, now
            );
            paymentTxRepo.save(tx);
            return result;
        });
        if (!gw.success()) {
            // TODO(OPEN-38): Gateway lỗi trả HTTP 502 sau khi đã ghi giao dịch FAILED
            throw new PaymentGatewayException("Thu tiền cọc qua cổng thanh toán thất bại");
        }
    }

    private void executeDepositRefundIfNeeded(
        UUID reservationId,
        UUID actorId,
        String idempotencyKey,
        BigDecimal refundAmount,
        Instant now
    ) {
        if (refundAmount.compareTo(BigDecimal.ZERO) <= 0) { // BR-21, BR-26: mốc đóng (<= 0 không gọi gateway)
            return;
        }
        if (paymentTxRepo.findSucceededByKey(idempotencyKey).isPresent()) {
            // TODO(OPEN-41): Đã có giao dịch SUCCEEDED cho key này -> retry bỏ qua gateway
            return;
        }
        String txId = TX_ID_PREFIX + idempotencyKey;
        GatewayResult gw = txRunner.runInNewTx(() -> {
            GatewayResult result = paymentGateway.refund(txId, refundAmount);
            TransactionStatus txStatus = result.success() ? TransactionStatus.SUCCEEDED : TransactionStatus.FAILED;
            PaymentTransaction tx = PaymentTransaction.create(
                txId, reservationId, null, actorId,
                TransactionType.DEPOSIT_REFUND, refundAmount, txStatus, idempotencyKey, now
            );
            paymentTxRepo.save(tx);
            return result;
        });
        if (!gw.success()) {
            // TODO(OPEN-38): Gateway lỗi trả HTTP 502 sau khi đã ghi giao dịch FAILED
            throw new PaymentGatewayException("Hoàn tiền cọc qua cổng thanh toán thất bại");
        }
    }

    private void executeReschedulePaymentIfNeeded(
        UUID reservationId,
        UUID actorId,
        String idempotencyKey,
        BigDecimal delta,
        Instant now
    ) {
        int cmp = delta.compareTo(BigDecimal.ZERO);
        if (cmp == 0) {
            return;
        }
        if (paymentTxRepo.findSucceededByKey(idempotencyKey).isPresent()) {
            // TODO(OPEN-41): Đã có giao dịch SUCCEEDED cho key này -> retry bỏ qua gateway
            return;
        }
        String txId = TX_ID_PREFIX + idempotencyKey;
        GatewayResult gw = txRunner.runInNewTx(() -> {
            final GatewayResult result;
            final TransactionType txType;
            final BigDecimal txAmount;
            if (cmp > 0) { // BR-25, BR-26: mốc mở (delta > 0 -> thu thêm)
                txAmount = delta;
                txType = TransactionType.DEPOSIT_CHARGE;
                result = paymentGateway.charge(txId, txAmount);
            } else { // BR-25, BR-26: mốc mở (delta < 0 -> hoàn chênh lệch)
                txAmount = delta.abs();
                txType = TransactionType.DEPOSIT_REFUND;
                result = paymentGateway.refund(txId, txAmount);
            }
            TransactionStatus txStatus = result.success() ? TransactionStatus.SUCCEEDED : TransactionStatus.FAILED;
            PaymentTransaction tx = PaymentTransaction.create(
                txId, reservationId, null, actorId, txType, txAmount, txStatus, idempotencyKey, now
            );
            paymentTxRepo.save(tx);
            return result;
        });
        if (!gw.success()) {
            // TODO(OPEN-38): Gateway lỗi trả HTTP 502 sau khi đã ghi giao dịch FAILED
            throw new PaymentGatewayException("Thanh toán chênh lệch cọc khi đổi lịch thất bại");
        }
    }

    private Reservation loadSavedReservation(IdempotencyRecord record) {
        UUID savedId = UUID.fromString(record.getResponseBodyJson());
        return reservationRepo.findById(savedId)
            .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng đã lưu"));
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
