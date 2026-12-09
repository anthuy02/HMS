package com.hms.application;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.ClockProvider;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.PaymentGatewayException;
import com.hms.domain.model.CleaningTask;
import com.hms.domain.model.Invoice;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.hms.domain.port.CleaningTaskRepository;
import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.IdempotencyStore;
import com.hms.domain.port.InvoiceRepository;
import com.hms.domain.port.PaymentGateway;
import com.hms.domain.port.PaymentTransactionRepository;
import com.hms.domain.port.ReservationRepository;
import com.hms.domain.port.RoomRepository;
import com.hms.domain.port.ServiceChargeRepository;
import com.hms.domain.port.TransactionRunner;
import com.hms.domain.service.BillingService;
import com.hms.domain.service.CancellationPolicy;
import com.hms.domain.service.PaymentPolicy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Application Service điều phối check-in, xem trước số dư và check-out 4 bước theo BR-91 (Hình 2a, F04, F05).
 */
public class CheckInOutService {

    private static final int HTTP_OK = 200;             // BR-90
    private static final String TX_ID_PREFIX = "TX-";   // BR-90, OPEN-41

    private final ReservationRepository reservationRepo;
    private final RoomRepository roomRepo;
    private final InvoiceRepository invoiceRepo;
    private final ServiceChargeRepository serviceChargeRepo;
    private final PaymentTransactionRepository paymentTxRepo;
    private final CleaningTaskRepository cleaningTaskRepo;
    private final PaymentGateway paymentGateway;
    private final IdempotencyStore idempotencyStore;
    private final ClockProvider clockProvider;
    private final TransactionRunner txRunner;
    private final IdempotencyGuard idempotencyGuard;

    private final CancellationPolicy cancellationPolicy;
    private final BillingService billingService;
    private final PaymentPolicy paymentPolicy;

    public CheckInOutService(
        ReservationRepository reservationRepo,
        RoomRepository roomRepo,
        InvoiceRepository invoiceRepo,
        ServiceChargeRepository serviceChargeRepo,
        PaymentTransactionRepository paymentTxRepo,
        CleaningTaskRepository cleaningTaskRepo,
        PaymentGateway paymentGateway,
        IdempotencyStore idempotencyStore,
        ClockProvider clockProvider,
        TransactionRunner txRunner
    ) {
        this.reservationRepo = Objects.requireNonNull(reservationRepo, "ReservationRepository không được null");
        this.roomRepo = Objects.requireNonNull(roomRepo, "RoomRepository không được null");
        this.invoiceRepo = Objects.requireNonNull(invoiceRepo, "InvoiceRepository không được null");
        this.serviceChargeRepo = Objects.requireNonNull(serviceChargeRepo, "ServiceChargeRepository không được null");
        this.paymentTxRepo = Objects.requireNonNull(paymentTxRepo, "PaymentTransactionRepository không được null");
        this.cleaningTaskRepo = Objects.requireNonNull(cleaningTaskRepo, "CleaningTaskRepository không được null");
        this.paymentGateway = Objects.requireNonNull(paymentGateway, "PaymentGateway không được null");
        this.idempotencyStore = Objects.requireNonNull(idempotencyStore, "IdempotencyStore không được null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "ClockProvider không được null");
        this.txRunner = Objects.requireNonNull(txRunner, "TransactionRunner không được null");
        this.idempotencyGuard = new IdempotencyGuard(idempotencyStore, paymentTxRepo);

        this.cancellationPolicy = new CancellationPolicy();
        this.billingService = new BillingService();
        this.paymentPolicy = new PaymentPolicy();
    }

    @Requirement({"BR-10", "BR-81", "BR-90"})
    public Reservation checkIn(UUID reservationId, UUID roomId, UUID actorId, String idempotencyKey) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(roomId, "Mã phòng không được null");
        Objects.requireNonNull(actorId, "Mã người thực hiện không được null");

        Instant now = clockProvider.now();
        ZoneId zone = clockProvider.getBusinessZone();
        String requestHash = IdempotencyGuard.sha256Hex("CHECK_IN|" + reservationId + "|" + roomId);
        IdempotencyGuard.OperationContext opCtx = new IdempotencyGuard.OperationContext(
            reservationId, false, Set.of()
        );

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now, opCtx);
        if (decision.isReplay()) {
            return IdempotencyPayloadCodec.decodeReservation(decision.existingRecord().getResponseBodyJson());
        }

        Instant lockedNow = decision.lockedTimestamp();
        try {
            return txRunner.runInNewTx(() -> {
                // TODO(OPEN-39): Không tìm thấy đơn hoặc phòng ném EntityNotFoundException (404)
                Reservation res = reservationRepo.findById(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
                Room room = roomRepo.findById(roomId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng"));

                // BR-81, OPEN-33, TODO(OPEN-40): Phòng đã xóa mềm hoặc khác loại với đơn bị từ chối HTTP 409
                if (room.isDeleted() || !room.getRoomTypeId().equals(res.getRoomTypeId())) {
                    throw new ConflictException(
                        ErrorCode.INVALID_OPERATION_STATE,
                        "Phòng đã bị xóa hoặc không cùng loại phòng với đơn đặt"
                    );
                }
                // BR-81, BR-10: Phòng RESERVED nhưng giữ cho đơn khác bị từ chối HTTP 409
                if (room.getStatus() == RoomStatus.RESERVED && !roomId.equals(res.getAssignedRoomId())) {
                    throw new ConflictException(
                        ErrorCode.INVALID_OPERATION_STATE,
                        "Phòng đang được giữ trước cho đơn đặt phòng khác"
                    );
                }

                res.checkIn(roomId, lockedNow, zone, cancellationPolicy);
                // BR-65, BR-81, BR-10: Phòng chưa sẵn sàng (CLEANING/OCCUPIED/OUT_OF_SERVICE) tự bị từ chối tại đây
                room.transitionTo(RoomStatus.OCCUPIED, null);

                roomRepo.saveWithVersion(room);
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

    @Requirement({"BR-87"})
    public InvoiceDraft previewBalance(UUID reservationId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");

        // TODO(OPEN-39): Không tìm thấy đơn ném EntityNotFoundException (404)
        Reservation res = reservationRepo.findById(reservationId)
            .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        if (res.getStatus() != ReservationStatus.CHECKED_IN) {
            throw new ConflictException(
                ErrorCode.INVALID_OPERATION_STATE,
                "Chỉ được xem số dư tạm tính khi đơn đang ở trạng thái CHECKED_IN"
            );
        }
        List<ServiceChargeLine> services = serviceChargeRepo.findByReservationId(reservationId);
        return billingService.calculateInvoice(res, services, clockProvider.now(), clockProvider.getBusinessZone());
    }

    @Requirement({"BR-54", "BR-84", "BR-86", "BR-90", "BR-91", "BR-111"})
    public Invoice checkOut(UUID reservationId, BigDecimal paymentAmount, UUID actorId, String idempotencyKey) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        Objects.requireNonNull(actorId, "Mã người thực hiện không được null");

        Instant now = clockProvider.now();
        ZoneId zone = clockProvider.getBusinessZone();
        String requestHash = IdempotencyGuard.sha256Hex(
            "CHECK_OUT|" + reservationId + "|" + IdempotencyGuard.normalizeAmount(paymentAmount)
        );
        IdempotencyGuard.OperationContext opCtx = new IdempotencyGuard.OperationContext(
            reservationId, false, Set.of(TransactionType.CHECKOUT_CHARGE, TransactionType.CHECKOUT_REFUND)
        );

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now, opCtx);
        if (decision.isReplay()) {
            return invoiceRepo.findByReservationId(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy hóa đơn đã phát hành"));
        }

        // BR-11, BR-91: Thời điểm check-out t được chốt ở lần gọi đầu tiên của idempotencyKey
        Instant checkoutTimestamp = decision.lockedTimestamp();
        String savedStep2 = decision.existingRecord().getResponseBodyJson();
        try {
            // TODO(OPEN-48): Một giao dịch ngoài giữ khóa bi quan trên đơn từ bước (1) tới bước (4)
            return txRunner.runInNewTx(() -> {
                // Bước 1 BR-91: Khóa đơn, kiểm trạng thái đơn, hóa đơn (BR-83, BR-86), thao tác tiền dở dang (OPEN-49/OPEN-44) và phòng
                // TODO(OPEN-39), TODO(OPEN-48): Khóa bi quan đơn trong giao dịch ngoài
                Reservation res = reservationRepo.findByIdForUpdate(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
                if (res.getStatus() != ReservationStatus.CHECKED_IN
                    || invoiceRepo.findByReservationId(reservationId).isPresent()) {
                    throw new ConflictException(
                        ErrorCode.INVALID_OPERATION_STATE,
                        "Đơn đặt phòng không ở trạng thái CHECKED_IN hoặc hóa đơn đã được phát hành"
                    );
                }
                // TODO(OPEN-44), TODO(OPEN-49): Từ chối 409 nếu đơn đang có giao dịch thanh toán dở dang với key khác
                IdempotencyGuard.ensureNoOtherPendingPayment(reservationId, idempotencyKey, paymentTxRepo, idempotencyStore);
                Room room = roomRepo.findById(res.getAssignedRoomId())
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đang lưu trú"));

                // Bước 2 BR-91: Tính và chốt CheckOutStep2Data(draft, version) cùng Idempotency-Key (BR-50, BR-85, OPEN-45, OPEN-47, OPEN-49)
                InvoiceDraft draft = resolveOrSaveCheckOutStep2(
                    savedStep2, idempotencyKey, res, paymentAmount, checkoutTimestamp, zone
                );

                // Bước 3 BR-91: Kiểm OPEN-50, gọi gateway và ghi PaymentTransaction trong giao dịch lồng REQUIRES_NEW (BR-84, OPEN-38, OPEN-41, OPEN-48, OPEN-50)
                Optional<PaymentTransaction> checkoutTx = executeCheckoutPaymentIfNeeded(
                    reservationId, actorId, idempotencyKey, draft.amountDue(), now
                );

                // Bước 4 BR-91: Trong cùng giao dịch ngoài: hóa đơn ISSUED + gắn invoiceId + đổi trạng thái đơn/phòng + CleaningTask
                Invoice invoice = Invoice.issueFrom(UUID.randomUUID(), draft, actorId, checkoutTimestamp);
                Invoice savedInvoice = invoiceRepo.save(invoice);

                if (checkoutTx.isPresent()) {
                    // P8-V06: Gắn invoiceId vào giao dịch check-out trong cùng giao dịch phát hành hóa đơn (OPEN-41)
                    paymentTxRepo.save(checkoutTx.get().withInvoiceId(savedInvoice.getId()));
                }

                // OPEN-37 mục 5: checkOut không đổi depositPaid
                res.checkOut(checkoutTimestamp);
                reservationRepo.saveWithVersion(res);

                room.transitionTo(RoomStatus.CLEANING, null);
                roomRepo.saveWithVersion(room);

                CleaningTask task = CleaningTask.create(
                    UUID.randomUUID(), room.getId(), reservationId, checkoutTimestamp
                );
                cleaningTaskRepo.saveWithVersion(task);

                idempotencyStore.saveCompletedResponse(idempotencyKey, HTTP_OK, savedInvoice.getId().toString());
                return savedInvoice;
            });
        } catch (RuntimeException ex) {
            idempotencyStore.markIncomplete(idempotencyKey);
            throw ex;
        }
    }

    private InvoiceDraft resolveOrSaveCheckOutStep2(
        String savedStep2,
        String idempotencyKey,
        Reservation res,
        BigDecimal paymentAmount,
        Instant checkoutTimestamp,
        ZoneId zone
    ) {
        if (savedStep2 != null) {
            // TODO(OPEN-45), TODO(OPEN-47), TODO(OPEN-49): RESUME_INCOMPLETE kiểm version và dùng lại InvoiceDraft bước 2
            IdempotencyPayloadCodec.CheckOutStep2Data saved = IdempotencyPayloadCodec.decodeCheckOutStep2(savedStep2);
            if (res.getVersion() != saved.reservationVersion()) {
                throw new ConflictException(
                    ErrorCode.CONCURRENT_CONFLICT,
                    "Đơn đặt phòng đã bị thay đổi bởi thao tác khác trước khi hoàn tất check-out"
                );
            }
            return saved.draft();
        }
        List<ServiceChargeLine> services = serviceChargeRepo.findByReservationId(res.getId());
        InvoiceDraft draft = billingService.calculateInvoice(res, services, checkoutTimestamp, zone);
        paymentPolicy.validateExactAmount(draft.amountDue(), paymentAmount);
        IdempotencyPayloadCodec.CheckOutStep2Data data =
            new IdempotencyPayloadCodec.CheckOutStep2Data(draft, res.getVersion());
        // TODO(OPEN-45), P8P-F05: Lưu dữ liệu bước 2 trong giao dịch độc lập
        txRunner.runInNewTx(() -> {
            idempotencyStore.saveInProgressData(idempotencyKey, IdempotencyPayloadCodec.encodeCheckOutStep2(data));
            return null;
        });
        return draft;
    }

    private Optional<PaymentTransaction> executeCheckoutPaymentIfNeeded(
        UUID reservationId,
        UUID actorId,
        String idempotencyKey,
        BigDecimal amountDue,
        Instant now
    ) {
        int cmp = amountDue.compareTo(BigDecimal.ZERO);
        if (cmp == 0) {
            // BR-84: amountDue = 0 -> không gọi gateway
            return Optional.empty();
        }
        final TransactionType txType;
        final BigDecimal txAmount;
        if (cmp > 0) { // BR-84: mốc mở (amountDue > 0 -> thu)
            txType = TransactionType.CHECKOUT_CHARGE;
            txAmount = amountDue;
        } else { // BR-84: mốc mở (amountDue < 0 -> hoàn |amountDue|)
            txType = TransactionType.CHECKOUT_REFUND;
            txAmount = amountDue.abs();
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
            GatewayResult result = (txType == TransactionType.CHECKOUT_CHARGE)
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
            throw new PaymentGatewayException("Thanh toán lúc check-out qua cổng thanh toán thất bại");
        }
        return Optional.of(tx);
    }
}
