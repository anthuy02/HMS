package com.hms.application;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.IdempotencyRecord;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyOutcome;
import com.hms.domain.port.IdempotencyStore;
import com.hms.domain.port.PaymentTransactionRepository;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Helper điều phối kiểm tra Idempotency-Key, chống tái sử dụng key gắn giao dịch tiền (OPEN-50, P9P-F01, P9P-F06),
 * kiểm thao tác tiền dở dang (OPEN-49, P9P-F07) và băm SHA-256 chuỗi chuẩn hóa (BR-90, BR-91).
 */
public final class IdempotencyGuard {

    private static final String NULL_TOKEN = "<null>";
    private static final String SHA_256_ALGORITHM = "SHA-256";

    private final IdempotencyStore idempotencyStore;
    private final PaymentTransactionRepository paymentTxRepo;

    public IdempotencyGuard(IdempotencyStore idempotencyStore, PaymentTransactionRepository paymentTxRepo) {
        this.idempotencyStore = Objects.requireNonNull(idempotencyStore, "IdempotencyStore không được null");
        this.paymentTxRepo = Objects.requireNonNull(paymentTxRepo, "PaymentTransactionRepository không được null");
    }

    public record Decision(boolean isReplay, Instant lockedTimestamp, IdempotencyRecord existingRecord) {
    }

    record OperationContext(
        UUID reservationId,
        boolean allowNullReservationId,
        Set<TransactionType> allowedTransactionTypes
    ) {
    }

    public Decision beginCheckIn(String key, UUID reservationId, UUID requestedRoomId, Instant now) {
        String requestHash = sha256Hex("CHECK_IN|" + reservationId + "|" + requestedRoomId);
        return begin(key, requestHash, now, new OperationContext(reservationId, false, Set.of()));
    }

    Decision begin(String idempotencyKey, String requestHash, Instant now, OperationContext opCtx) {
        if (idempotencyKey == null || idempotencyKey.trim().isEmpty()) {
            throw new InvalidConfigException(ErrorCode.MISSING_IDEMPOTENCY_KEY, "Thiếu Idempotency-Key bắt buộc");
        }
        // TODO(OPEN-50), P9P-F01, P9P-F06: Kiểm key đã gắn giao dịch tiền TRƯỚC checkAndLock để không ghi đè bản ghi cũ
        rejectExpiredPaymentKeyIfPresent(idempotencyKey, now, opCtx);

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

    private void rejectExpiredPaymentKeyIfPresent(String key, Instant now, OperationContext opCtx) {
        Optional<PaymentTransaction> existingOpt = paymentTxRepo.findByKey(key);
        if (existingOpt.isEmpty() || idempotencyStore.hasLiveRecord(key, now)) {
            return;
        }
        PaymentTransaction tx = existingOpt.get();
        boolean sameReservation;
        if (opCtx.allowNullReservationId()) {
            sameReservation = tx.getReservationId() == null
                || opCtx.reservationId().equals(tx.getReservationId());
        } else {
            sameReservation = opCtx.reservationId().equals(tx.getReservationId());
        }
        boolean sameOperation = opCtx.allowedTransactionTypes().contains(tx.getType());
        if (sameReservation && sameOperation) {
            // BR-90, BR-66, TODO(OPEN-50), P9P-F06: Gọi lặp sau 24 giờ cùng đơn, cùng loại thao tác -> 409
            throw new ConflictException(
                ErrorCode.INVALID_OPERATION_STATE,
                "Yêu cầu lặp lại sau 24 giờ cho cùng đơn và cùng thao tác bị từ chối"
            );
        }
        // TODO(OPEN-50), P9P-F01, P9P-F06: Dùng lại key đã gắn giao dịch tiền cho đơn khác hoặc thao tác khác -> 422
        throw new ValidationException(
            ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH,
            "Idempotency-Key đã gắn với một giao dịch thanh toán khác và không thể tái sử dụng"
        );
    }

    static void ensureNoOtherPendingPayment(
        UUID reservationId,
        String currentKey,
        PaymentTransactionRepository paymentTxRepo,
        IdempotencyStore idempotencyStore
    ) {
        List<PaymentTransaction> succeeded = paymentTxRepo.findSucceededByReservationId(reservationId);
        for (PaymentTransaction tx : succeeded) {
            if (!tx.getIdempotencyKey().equals(currentKey)
                && idempotencyStore.isPending(tx.getIdempotencyKey())) {
                // TODO(OPEN-49), P9P-F07: Đơn đang có thao tác tiền dở dang với key khác -> 409
                throw new ConflictException(
                    ErrorCode.INVALID_OPERATION_STATE,
                    "Đơn đặt phòng đang có giao dịch thanh toán dở dang chưa hoàn tất với Idempotency-Key khác"
                );
            }
        }
    }

    static Optional<PaymentTransaction> matchExistingTransactionForRetry(
        Optional<PaymentTransaction> existingOpt,
        UUID expectedReservationId,
        boolean allowNullReservationId,
        TransactionType expectedType,
        BigDecimal expectedAmount
    ) {
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        PaymentTransaction existing = existingOpt.get();
        boolean reservationMatches;
        if (allowNullReservationId) {
            // TODO(OPEN-50): Tạo đơn: reservation_id phải rỗng hoặc bằng id đơn sinh từ key
            reservationMatches = existing.getReservationId() == null
                || expectedReservationId.equals(existing.getReservationId());
        } else {
            reservationMatches = expectedReservationId.equals(existing.getReservationId());
        }
        if (!reservationMatches
            || existing.getType() != expectedType
            || existing.getAmount().compareTo(expectedAmount) != 0) {
            // TODO(OPEN-50), P9P-F03: Giao dịch cũ (SUCCEEDED hoặc FAILED) không khớp thao tác hiện tại -> 422
            throw new ValidationException(
                ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH,
                "Idempotency-Key đã gắn với một giao dịch thanh toán khác"
            );
        }
        if (existing.getStatus() == TransactionStatus.SUCCEEDED) {
            return existingOpt; // BR-91: Dùng lại giao dịch SUCCEEDED, bỏ qua gateway
        }
        // OPEN-41: FAILED và khớp hoàn toàn -> cho phép gọi lại gateway và ghi đè
        return Optional.empty();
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
