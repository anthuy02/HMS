package com.hms.domain.port;

import com.hms.domain.model.IdempotencyRecord;

/**
 * Kết quả kiểm tra và khóa Idempotency-Key kèm bản ghi tương ứng (Hình 2b, BR-90, BR-91).
 */
public record IdempotencyCheckResult(IdempotencyOutcome outcome, IdempotencyRecord existingRecord) {
}
