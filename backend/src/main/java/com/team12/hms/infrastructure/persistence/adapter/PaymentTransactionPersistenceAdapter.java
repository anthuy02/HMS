package com.team12.hms.infrastructure.persistence.adapter;

import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.team12.hms.infrastructure.persistence.entity.PaymentTransactionEntity;
import com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Persistence adapter cho bảng {@code payment_transactions} (SRS Table 15, BR-90, BR-91, OPEN-41).
 */
@Component
public class PaymentTransactionPersistenceAdapter implements com.hms.domain.port.PaymentTransactionRepository {

    private final PaymentTransactionRepository jpaRepository;

    public PaymentTransactionPersistenceAdapter(PaymentTransactionRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    /**
     * Lưu hoặc cập nhật giao dịch trong transaction hiện tại (tương thích khi gắn
     * {@code reservation_id}/{@code invoice_id} cùng transaction nghiệp vụ, hoặc khi gọi
     * bên trong {@code TransactionRunner.runInNewTx(...)} để tách transaction độc lập).
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public PaymentTransaction save(PaymentTransaction tx) {
        Objects.requireNonNull(tx, "tx must not be null");
        Objects.requireNonNull(tx.getTransactionId(), "transactionId must not be null");

        if (tx.getIdempotencyKey() != null) {
            jpaRepository.findByIdempotencyKey(tx.getIdempotencyKey())
                    .filter(existing -> !existing.getTransactionId().equals(tx.getTransactionId()))
                    .ifPresent(existing -> {
                        throw new IllegalStateException(
                                "Idempotency key already bound to another transactionId: " + existing.getTransactionId());
                    });
        }

        PaymentTransactionEntity entity = jpaRepository.findById(tx.getTransactionId())
                .orElseGet(PaymentTransactionEntity::new);

        if (entity.getTransactionId() == null) {
            entity.setTransactionId(tx.getTransactionId());
            entity.setCreatedByUserId(tx.getCreatedByUserId());
            entity.setIdempotencyKey(tx.getIdempotencyKey());
            entity.setCreatedAt(tx.getCreatedAt());
        }

        entity.setReservationId(tx.getReservationId());
        entity.setInvoiceId(tx.getInvoiceId());
        entity.setType(tx.getType() != null ? tx.getType().name() : null);
        entity.setAmount(tx.getAmount());
        entity.setStatus(tx.getStatus() != null ? tx.getStatus().name() : null);

        PaymentTransactionEntity saved = jpaRepository.saveAndFlush(entity);
        return toDomain(saved);
    }

    /**
     * Lưu bản ghi giao dịch trong một transaction độc lập ({@code REQUIRES_NEW}) để giữ nguyên
     * dấu vết {@code payment_transactions} ngay cả khi transaction nghiệp vụ phía sau rollback (BR-91).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentTransaction saveInNewTransaction(PaymentTransaction tx) {
        return save(tx);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PaymentTransaction> findSucceededByKey(String idempotencyKey) {
        if (idempotencyKey == null) {
            return Optional.empty();
        }
        return jpaRepository.findByIdempotencyKeyAndStatus(idempotencyKey, TransactionStatus.SUCCEEDED.name())
                .map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PaymentTransaction> findByKey(String idempotencyKey) {
        if (idempotencyKey == null) {
            return Optional.empty();
        }
        return jpaRepository.findByIdempotencyKey(idempotencyKey).map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentTransaction> findSucceededByReservationId(UUID reservationId) {
        if (reservationId == null) {
            return List.of();
        }
        return jpaRepository.findByReservationIdAndStatus(reservationId, TransactionStatus.SUCCEEDED.name())
                .stream()
                .map(this::toDomain)
                .collect(Collectors.toList());
    }

    private PaymentTransaction toDomain(PaymentTransactionEntity e) {
        if (e == null) {
            return null;
        }
        return PaymentTransaction.create(
                e.getTransactionId(),
                e.getReservationId(),
                e.getInvoiceId(),
                e.getCreatedByUserId(),
                TransactionType.valueOf(e.getType()),
                e.getAmount(),
                TransactionStatus.valueOf(e.getStatus()),
                e.getIdempotencyKey(),
                e.getCreatedAt()
        );
    }
}
