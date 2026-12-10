package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** SRS 4.3 Table 15 – giao dịch qua gateway (BR-26, BR-84 đến BR-86, BR-90, BR-91). */
@Entity
@Table(name = "payment_transactions")
public class PaymentTransactionEntity {

    /** BR-90: sinh từ Idempotency-Key, ứng dụng cấp. */
    @Id
    @Column(name = "transaction_id", nullable = false, updatable = false, length = 64)
    private String transactionId;

    /** Rỗng chỉ với DEPOSIT_CHARGE lúc tạo đơn (ck_txn_reservation_required). */
    @Column(name = "reservation_id")
    private UUID reservationId;

    /** Gán ở bước (4) BR-91, chỉ với giao dịch check-out. */
    @Column(name = "invoice_id")
    private UUID invoiceId;

    @Column(name = "created_by_user_id", nullable = false, updatable = false)
    private UUID createdByUserId;

    /** DEPOSIT_CHARGE, DEPOSIT_REFUND, CHECKOUT_CHARGE, CHECKOUT_REFUND (ck_txn_type). */
    @Column(name = "type", nullable = false, length = 25)
    private String type;

    @Column(name = "amount", nullable = false, precision = 15, scale = 0)
    private BigDecimal amount;

    /** SUCCEEDED, FAILED (ck_txn_status). */
    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public PaymentTransactionEntity() {}

    public String getTransactionId() { return transactionId; }
    public void setTransactionId(String transactionId) { this.transactionId = transactionId; }
    public UUID getReservationId() { return reservationId; }
    public void setReservationId(UUID reservationId) { this.reservationId = reservationId; }
    public UUID getInvoiceId() { return invoiceId; }
    public void setInvoiceId(UUID invoiceId) { this.invoiceId = invoiceId; }
    public UUID getCreatedByUserId() { return createdByUserId; }
    public void setCreatedByUserId(UUID createdByUserId) { this.createdByUserId = createdByUserId; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
