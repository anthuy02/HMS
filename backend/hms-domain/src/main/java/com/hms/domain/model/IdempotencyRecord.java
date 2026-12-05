package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Bản ghi Idempotency (BR-90).
 */
public final class IdempotencyRecord {
    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24); // BR-90

    private final String idempotencyKey;
    private final String requestHash;
    private final int responseStatus;
    private final String responseBodyJson;
    private final Instant lockedTimestamp;
    private final Instant createdAt;

    private IdempotencyRecord(String idempotencyKey, String requestHash, int responseStatus, String responseBodyJson, Instant lockedTimestamp, Instant createdAt) {
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.responseStatus = responseStatus;
        this.responseBodyJson = responseBodyJson;
        this.lockedTimestamp = lockedTimestamp;
        this.createdAt = createdAt;
    }

    public static IdempotencyRecord create(String idempotencyKey, String requestHash, int responseStatus, String responseBodyJson, Instant lockedTimestamp, Instant createdAt) {
        return new IdempotencyRecord(idempotencyKey, requestHash, responseStatus, responseBodyJson, lockedTimestamp, createdAt);
    }

    @Requirement({"BR-90"})
    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "Thời điểm hiện tại không được null");
        // BR-90, TODO(OPEN-30): mốc mở — còn hiệu lực khi now < createdAt + 24h, hết hạn khi now >= createdAt + 24h
        return !now.isBefore(this.createdAt.plus(IDEMPOTENCY_TTL));
    }

    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public int getResponseStatus() { return responseStatus; }
    public String getResponseBodyJson() { return responseBodyJson; }
    public Instant getLockedTimestamp() { return lockedTimestamp; }
    public Instant getCreatedAt() { return createdAt; }
}
