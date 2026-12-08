package com.hms.application.fake;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.port.PaymentTransactionRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fake PaymentTransactionRepository tuân thủ OPEN-41:
 * upsert theo transactionId và từ chối dòng khác transactionId nhưng trùng idempotencyKey.
 */
public final class InMemoryPaymentTransactionRepository implements PaymentTransactionRepository, Snapshotable {

    private final Map<String, PaymentTransaction> storeByTxId = new LinkedHashMap<>();
    private boolean failNextSave = false;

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
