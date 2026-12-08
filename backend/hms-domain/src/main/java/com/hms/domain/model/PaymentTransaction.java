package com.hms.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Giao dịch thanh toán (Khung Entity cho Phase P1).
 */
public final class PaymentTransaction {
    private final String transactionId;
    private final UUID reservationId;
    private final UUID invoiceId;
    private final UUID createdByUserId;
    private final TransactionType type;
    private final BigDecimal amount;
    private final TransactionStatus status;
    private final String idempotencyKey;
    private final Instant createdAt;

    private PaymentTransaction(String transactionId, UUID reservationId, UUID invoiceId, UUID createdByUserId, TransactionType type, BigDecimal amount, TransactionStatus status, String idempotencyKey, Instant createdAt) {
        this.transactionId = transactionId;
        this.reservationId = reservationId;
        this.invoiceId = invoiceId;
        this.createdByUserId = createdByUserId;
        this.type = type;
        this.amount = amount;
        this.status = status;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = createdAt;
    }

    public static PaymentTransaction create(String transactionId, UUID reservationId, UUID invoiceId, UUID createdByUserId, TransactionType type, BigDecimal amount, TransactionStatus status, String idempotencyKey, Instant createdAt) {
        return new PaymentTransaction(transactionId, reservationId, invoiceId, createdByUserId, type, amount, status, idempotencyKey, createdAt);
    }

    public PaymentTransaction withReservationId(UUID reservationId) {
        return new PaymentTransaction(
            this.transactionId, reservationId, this.invoiceId, this.createdByUserId,
            this.type, this.amount, this.status, this.idempotencyKey, this.createdAt
        );
    }

    public PaymentTransaction withInvoiceId(UUID invoiceId) {
        return new PaymentTransaction(
            this.transactionId, this.reservationId, invoiceId, this.createdByUserId,
            this.type, this.amount, this.status, this.idempotencyKey, this.createdAt
        );
    }

    public String getTransactionId() { return transactionId; }
    public UUID getReservationId() { return reservationId; }
    public UUID getInvoiceId() { return invoiceId; }
    public UUID getCreatedByUserId() { return createdByUserId; }
    public TransactionType getType() { return type; }
    public BigDecimal getAmount() { return amount; }
    public TransactionStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getCreatedAt() { return createdAt; }
}
