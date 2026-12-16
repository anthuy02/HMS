package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * SRS 4.3 Table 16 – bản ghi idempotency (BR-90, BR-91).
 * Hết hạn khi now >= created_at + 24 giờ; ứng dụng tính.
 */
@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecordEntity {

    @Id
    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    /** SHA-256 hex chữ thường, CHAR(64) (ck_idem_hash); khác nội dung thì 422. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    /** NULL = đang xử lý: BR-91 bước (2) lưu t trước khi có phản hồi. */
    @Column(name = "response_status")
    private Short responseStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_body_json")
    private String responseBodyJson;

    /** BR-91 bước (2): thời điểm t được chốt. */
    @Column(name = "locked_timestamp")
    private Instant lockedTimestamp;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    /** V4: hạn lease của lần xử lý hiện tại; NULL = không có lần xử lý nào đang chạy. */
    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    /** V4: token chủ sở hữu lease; tiến trình cũ mất lease không còn ghi được (fencing). */
    @Column(name = "lease_token")
    private java.util.UUID leaseToken;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public IdempotencyRecordEntity() {}

    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public void setRequestHash(String requestHash) { this.requestHash = requestHash; }
    public Short getResponseStatus() { return responseStatus; }
    public void setResponseStatus(Short responseStatus) { this.responseStatus = responseStatus; }
    public String getResponseBodyJson() { return responseBodyJson; }
    public void setResponseBodyJson(String responseBodyJson) { this.responseBodyJson = responseBodyJson; }
    public Instant getLockedTimestamp() { return lockedTimestamp; }
    public void setLockedTimestamp(Instant lockedTimestamp) { this.lockedTimestamp = lockedTimestamp; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLeaseExpiresAt() { return leaseExpiresAt; }
    public void setLeaseExpiresAt(Instant leaseExpiresAt) { this.leaseExpiresAt = leaseExpiresAt; }
    public java.util.UUID getLeaseToken() { return leaseToken; }
    public void setLeaseToken(java.util.UUID leaseToken) { this.leaseToken = leaseToken; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
