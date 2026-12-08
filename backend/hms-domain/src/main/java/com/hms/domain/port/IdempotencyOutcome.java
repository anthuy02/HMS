package com.hms.domain.port;

/**
 * Kết quả phân loại khi kiểm tra Idempotency-Key (Hình 2b, BR-90, BR-91).
 */
public enum IdempotencyOutcome {
    NEW_REQUEST,
    DUPLICATE_REPLAY,
    PAYLOAD_CONFLICT_422,
    IN_PROGRESS_409,
    RESUME_INCOMPLETE
}
