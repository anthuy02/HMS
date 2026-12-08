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
        this.idempotencyGuard = new IdempotencyGuard(idempotencyStore);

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

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now);
        if (decision.isReplay()) {
            UUID savedId = UUID.fromString(decision.existingRecord().getResponseBodyJson());
            return reservationRepo.findById(savedId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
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
                idempotencyStore.saveCompletedResponse(idempotencyKey, HTTP_OK, saved.getId().toString());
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

        // P7P-F12: Gọi guard NGOÀI try để lỗi 400 / 422 / 409 và DUPLICATE_REPLAY không chạm markIncomplete
        IdempotencyGuard.Decision decision = idempotencyGuard.begin(idempotencyKey, requestHash, now);
        if (decision.isReplay()) {
            return invoiceRepo.findByReservationId(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy hóa đơn đã phát hành"));
        }

        // BR-11, BR-91: Thời điểm check-out t được chốt ở lần gọi đầu tiên của idempotencyKey
        Instant checkoutTimestamp = decision.lockedTimestamp();
        try {
            // Bước 1 BR-91: Kiểm tra trạng thái đơn, hóa đơn (BR-83, BR-86) và phòng
            // TODO(OPEN-39): Không tìm thấy đơn hoặc phòng ném EntityNotFoundException (404)
            Reservation preview = reservationRepo.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
            if (preview.getStatus() != ReservationStatus.CHECKED_IN
                || invoiceRepo.findByReservationId(reservationId).isPresent()) {
                throw new ConflictException(
                    ErrorCode.INVALID_OPERATION_STATE,
                    "Đơn đặt phòng không ở trạng thái CHECKED_IN hoặc hóa đơn đã được phát hành"
                );
            }
            roomRepo.findById(preview.getAssignedRoomId())
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đang lưu trú"));

            // Bước 2 BR-91: Tính hóa đơn tại thời điểm t đã chốt và kiểm số tiền thanh toán (BR-50, BR-85)
            List<ServiceChargeLine> services = serviceChargeRepo.findByReservationId(reservationId);
            InvoiceDraft draft = billingService.calculateInvoice(preview, services, checkoutTimestamp, zone);
            paymentPolicy.validateExactAmount(draft.amountDue(), paymentAmount);

            // Bước 3 BR-91: Gọi gateway và ghi PaymentTransaction trong giao dịch riêng (BR-84, OPEN-38, OPEN-41)
            executeCheckoutPaymentIfNeeded(reservationId, actorId, idempotencyKey, draft.amountDue(), now);

            // Bước 4 BR-91: Trong một giao dịch duy nhất: hóa đơn ISSUED + đổi trạng thái đơn/phòng + CleaningTask
            return txRunner.runInNewTx(() -> {
                Reservation res = reservationRepo.findById(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
                Room room = roomRepo.findById(res.getAssignedRoomId())
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đang lưu trú"));

                Invoice invoice = Invoice.issueFrom(UUID.randomUUID(), draft, actorId, checkoutTimestamp);
                Invoice savedInvoice = invoiceRepo.save(invoice);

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

    private void executeCheckoutPaymentIfNeeded(
        UUID reservationId,
        UUID actorId,
        String idempotencyKey,
        BigDecimal amountDue,
        Instant now
    ) {
        int cmp = amountDue.compareTo(BigDecimal.ZERO);
        if (cmp == 0) {
            // BR-84: amountDue = 0 -> không gọi gateway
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
            if (cmp > 0) { // BR-84: mốc mở (amountDue > 0 -> thu)
                txAmount = amountDue;
                txType = TransactionType.CHECKOUT_CHARGE;
                result = paymentGateway.charge(txId, txAmount);
            } else { // BR-84: mốc mở (amountDue < 0 -> hoàn |amountDue|)
                txAmount = amountDue.abs();
                txType = TransactionType.CHECKOUT_REFUND;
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
            throw new PaymentGatewayException("Thanh toán lúc check-out qua cổng thanh toán thất bại");
        }
    }
}
