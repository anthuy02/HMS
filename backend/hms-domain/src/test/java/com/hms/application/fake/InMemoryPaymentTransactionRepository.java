package com.hms.application.fake;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.Invoice;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.hms.domain.port.PaymentTransactionRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fake PaymentTransactionRepository tuân thủ OPEN-41, OPEN-44 và ràng buộc CSDL v2:
 * upsert theo transactionId, UNIQUE(idempotency_key), fk_txn_reservation, fk_txn_invoice_same_reservation,
 * ck_txn_reservation_required và ck_txn_invoice_checkout_only.
 */
public final class InMemoryPaymentTransactionRepository implements PaymentTransactionRepository, Snapshotable {

    private final Map<String, PaymentTransaction> storeByTxId = new LinkedHashMap<>();
    private final InMemoryReservationRepository reservationRepo;
    private final InMemoryInvoiceRepository invoiceRepo;
    private boolean failNextSave = false;
    private long mutationCount = 0L;

    public InMemoryPaymentTransactionRepository() {
        this(null, null);
    }

    public InMemoryPaymentTransactionRepository(
        InMemoryReservationRepository reservationRepo,
        InMemoryInvoiceRepository invoiceRepo
    ) {
        this.reservationRepo = reservationRepo;
        this.invoiceRepo = invoiceRepo;
    }

    public void failOnNextSave() {
        this.failNextSave = true;
    }

    public int count() {
        return storeByTxId.size();
    }

    public List<PaymentTransaction> findAll() {
        return new ArrayList<>(storeByTxId.values());
    }

    public Optional<PaymentTransaction> findByKey(String idempotencyKey) {
        for (PaymentTransaction tx : storeByTxId.values()) {
            if (tx.getIdempotencyKey().equals(idempotencyKey)) {
                return Optional.of(tx);
            }
        }
        return Optional.empty();
    }

    @Override
    public PaymentTransaction save(PaymentTransaction tx) {
        if (failNextSave) {
            failNextSave = false;
            throw new IllegalStateException("Mô phỏng lỗi lưu PaymentTransaction");
        }
        // CSDL v2: ck_txn_reservation_required
        if (tx.getReservationId() == null && tx.getType() != TransactionType.DEPOSIT_CHARGE) {
            throw new IllegalStateException(
                "Vi phạm ck_txn_reservation_required: reservation_id chỉ được rỗng với DEPOSIT_CHARGE"
            );
        }
        // CSDL v2: ck_txn_invoice_checkout_only
        if (tx.getInvoiceId() != null
            && tx.getType() != TransactionType.CHECKOUT_CHARGE
            && tx.getType() != TransactionType.CHECKOUT_REFUND) {
            throw new IllegalStateException(
                "Vi phạm ck_txn_invoice_checkout_only: invoice_id chỉ hợp lệ với CHECKOUT_CHARGE/CHECKOUT_REFUND"
            );
        }
        // CSDL v2: fk_txn_reservation
        if (tx.getReservationId() != null && reservationRepo != null
            && reservationRepo.findById(tx.getReservationId()).isEmpty()) {
            throw new IllegalStateException(
                "Vi phạm fk_txn_reservation: không tồn tại đơn đặt phòng " + tx.getReservationId()
            );
        }
        // CSDL v2: fk_txn_invoice_same_reservation
        if (tx.getInvoiceId() != null && invoiceRepo != null) {
            Optional<Invoice> inv = invoiceRepo.findById(tx.getInvoiceId());
            if (inv.isEmpty() || !inv.get().getReservationId().equals(tx.getReservationId())) {
                throw new IllegalStateException(
                    "Vi phạm fk_txn_invoice_same_reservation: hóa đơn " + tx.getInvoiceId()
                        + " không tồn tại hoặc không thuộc đơn " + tx.getReservationId()
                );
            }
        }
        // OPEN-41: Từ chối dòng có transactionId khác nhưng trùng idempotencyKey (UNIQUE(idempotency_key))
        for (PaymentTransaction existing : storeByTxId.values()) {
            if (existing.getIdempotencyKey().equals(tx.getIdempotencyKey())
                && !existing.getTransactionId().equals(tx.getTransactionId())) {
                throw new ConflictException(
                    ErrorCode.DUPLICATE_ENTITY,
                    "Vi phạm UNIQUE(idempotency_key): đã có transactionId khác cho cùng Idempotency-Key"
                );
            }
        }
        storeByTxId.put(tx.getTransactionId(), tx);
        mutationCount++;
        return tx;
    }

    @Override
    public Optional<PaymentTransaction> findSucceededByKey(String idempotencyKey) {
        for (PaymentTransaction tx : storeByTxId.values()) {
            if (tx.getIdempotencyKey().equals(idempotencyKey)
                && tx.getStatus() == TransactionStatus.SUCCEEDED) {
                return Optional.of(tx);
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<PaymentTransaction> findSucceededCheckoutWithoutInvoice(UUID reservationId) {
        for (PaymentTransaction tx : storeByTxId.values()) {
            if (reservationId.equals(tx.getReservationId())
                && (tx.getType() == TransactionType.CHECKOUT_CHARGE
                    || tx.getType() == TransactionType.CHECKOUT_REFUND)
                && tx.getStatus() == TransactionStatus.SUCCEEDED
                && tx.getInvoiceId() == null) {
                return Optional.of(tx);
            }
        }
        return Optional.empty();
    }

    @Override
    public long getMutationCount() {
        return mutationCount;
    }

    @Override
    public Object takeSnapshot() {
        return new LinkedHashMap<>(storeByTxId);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        storeByTxId.clear();
        storeByTxId.putAll((Map<String, PaymentTransaction>) snapshot);
    }
}
