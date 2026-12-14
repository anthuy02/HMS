package com.team12.hms.infrastructure.domainport;

import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.hms.domain.port.PaymentTransactionRepository;
import com.team12.hms.infrastructure.persistence.entity.PaymentTransactionEntity;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lưu giao dịch thanh toán theo upsert {@code transactionId} (BR-26, BR-90, OPEN-41). */
@Component
public class JpaPaymentTransactionRepositoryAdapter implements PaymentTransactionRepository {
    private final com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository jpa;

    public JpaPaymentTransactionRepositoryAdapter(
            com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public PaymentTransaction save(PaymentTransaction tx) {
        Optional<PaymentTransactionEntity> sameKey = jpa.findByIdempotencyKey(tx.getIdempotencyKey());
        if (sameKey.isPresent() && !sameKey.get().getTransactionId().equals(tx.getTransactionId())) {
            throw new IllegalStateException("Idempotency-Key đã gắn với giao dịch khác: " + tx.getIdempotencyKey());
        }
        PaymentTransactionEntity e = jpa.findById(tx.getTransactionId()).orElseGet(PaymentTransactionEntity::new);
        boolean isNew = e.getTransactionId() == null;
        if (isNew) {
            e.setTransactionId(tx.getTransactionId());
            e.setIdempotencyKey(tx.getIdempotencyKey());
            e.setCreatedByUserId(tx.getCreatedByUserId());
            e.setCreatedAt(tx.getCreatedAt());
        }
        e.setReservationId(tx.getReservationId());
        e.setInvoiceId(tx.getInvoiceId());
        e.setType(tx.getType().name());
        e.setAmount(tx.getAmount());
        e.setStatus(tx.getStatus().name());
        return toDomain(jpa.saveAndFlush(e));
    }

    @Override
    public Optional<PaymentTransaction> findSucceededByKey(String idempotencyKey) {
        return jpa.findByIdempotencyKey(idempotencyKey)
                .filter(e -> TransactionStatus.SUCCEEDED.name().equals(e.getStatus()))
                .map(JpaPaymentTransactionRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<PaymentTransaction> findByKey(String idempotencyKey) {
        return jpa.findByIdempotencyKey(idempotencyKey).map(JpaPaymentTransactionRepositoryAdapter::toDomain);
    }

    @Override
    public List<PaymentTransaction> findSucceededByReservationId(UUID reservationId) {
        return jpa.findByReservationIdAndStatus(reservationId, TransactionStatus.SUCCEEDED.name()).stream()
                .map(JpaPaymentTransactionRepositoryAdapter::toDomain).toList();
    }

    private static PaymentTransaction toDomain(PaymentTransactionEntity e) {
        return PaymentTransaction.create(e.getTransactionId(), e.getReservationId(), e.getInvoiceId(),
                e.getCreatedByUserId(), TransactionType.valueOf(e.getType()), e.getAmount(),
                TransactionStatus.valueOf(e.getStatus()), e.getIdempotencyKey(), e.getCreatedAt());
    }
}
