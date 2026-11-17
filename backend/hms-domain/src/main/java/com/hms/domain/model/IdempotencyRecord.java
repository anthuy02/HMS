package com.hms.domain.model;

import java.time.Instant;

/**
 * Bản ghi Idempotency (Khung Entity cho Phase P1, hành vi chi tiết ở Phase P5).
 */
public final class IdempotencyRecord {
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

    public boolean isExpired(Instant now) {
        throw new UnsupportedOperationException("Phase P5");
    }

    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public int getResponseStatus() { return responseStatus; }
    public String getResponseBodyJson() { return responseBodyJson; }
    public Instant getLockedTimestamp() { return lockedTimestamp; }
    public Instant getCreatedAt() { return createdAt; }
}
