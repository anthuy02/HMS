package com.hms.application;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.IdempotencyRecord;
import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyOutcome;
import com.hms.domain.port.IdempotencyStore;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Helper điều phối kiểm tra Idempotency-Key và băm SHA-256 chuỗi chuẩn hóa (BR-90, BR-91, P7P-F12, P7P-F13).
 */
final class IdempotencyGuard {

    private static final String NULL_TOKEN = "<null>";
    private static final String SHA_256_ALGORITHM = "SHA-256";

    private final IdempotencyStore idempotencyStore;

    IdempotencyGuard(IdempotencyStore idempotencyStore) {
        this.idempotencyStore = Objects.requireNonNull(idempotencyStore, "IdempotencyStore không được null");
    }

    record Decision(boolean isReplay, Instant lockedTimestamp, IdempotencyRecord existingRecord) {
    }

    Decision begin(String idempotencyKey, String requestHash, Instant now) {
        if (idempotencyKey == null || idempotencyKey.trim().isEmpty()) {
            throw new InvalidConfigException(ErrorCode.MISSING_IDEMPOTENCY_KEY, "Thiếu Idempotency-Key bắt buộc");
        }
        IdempotencyCheckResult check = idempotencyStore.checkAndLock(idempotencyKey, requestHash, now, now);
        IdempotencyOutcome outcome = check.outcome();

        if (outcome == IdempotencyOutcome.PAYLOAD_CONFLICT_422) {
            throw new ValidationException(
                ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH,
                "Trùng Idempotency-Key nhưng nội dung yêu cầu khác nhau"
            );
        } else if (outcome == IdempotencyOutcome.IN_PROGRESS_409) {
            throw new ConflictException(
                ErrorCode.CONCURRENT_CONFLICT,
                "Yêu cầu cùng Idempotency-Key đang được xử lý"
            );
        } else if (outcome == IdempotencyOutcome.DUPLICATE_REPLAY) {
            return new Decision(true, check.existingRecord().getLockedTimestamp(), check.existingRecord());
        } else if (outcome == IdempotencyOutcome.RESUME_INCOMPLETE) {
            return new Decision(false, check.existingRecord().getLockedTimestamp(), check.existingRecord());
        } else {
            // NEW_REQUEST (IdempotencyOutcome chỉ có 5 giá trị)
            return new Decision(false, now, check.existingRecord());
        }
    }

    static String sha256Hex(String canonicalPayload) {
        Objects.requireNonNull(canonicalPayload, "Chuỗi chuẩn hóa không được null");
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance(SHA_256_ALGORITHM);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JDK bắt buộc hỗ trợ SHA-256", ex);
        }
        byte[] hashBytes = digest.digest(canonicalPayload.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hashBytes);
    }

    static String nullSafe(Object value) {
        if (value == null) {
            return NULL_TOKEN;
        }
        return value.toString();
    }

    static String normalizeAmount(BigDecimal amount) {
        if (amount == null) {
            return NULL_TOKEN;
        }
        return amount.stripTrailingZeros().toPlainString();
    }

    static String joinDates(List<LocalDate> dates) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dates.size(); i++) {
            if (i > 0) { // BR-90: phân tách từ phần tử thứ 2 trở đi
                sb.append(',');
            }
            sb.append(dates.get(i));
        }
        return sb.toString();
    }
}
