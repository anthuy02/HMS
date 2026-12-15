package com.team12.hms.infrastructure.domainport;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.IdempotencyRecord;
import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyOutcome;
import com.hms.domain.port.IdempotencyStore;
import com.team12.hms.infrastructure.persistence.entity.IdempotencyRecordEntity;
import com.team12.hms.infrastructure.persistence.repository.IdempotencyRecordRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Kho Idempotency-Key trên bảng {@code idempotency_records} (BR-90, BR-91, OPEN-30).
 *
 * <p>Toàn bộ trạng thái nằm trong CSDL nên đúng khi chạy nhiều instance backend. Trạng thái suy ra từ
 * {@code response_status} và {@code lease_expires_at} (migration V3), luôn đọc dưới khóa dòng
 * {@code SELECT ... FOR UPDATE}:
 * <ul>
 *   <li>{@code response_status} khác NULL: COMPLETED, request cùng nội dung được trả lại phản hồi cũ.</li>
 *   <li>NULL và {@code lease_expires_at > now}: IN_PROGRESS trên một instance nào đó, trả 409.</li>
 *   <li>NULL và lease rỗng hoặc đã quá hạn: INCOMPLETE, được tiếp tục (RESUME_INCOMPLETE). Lease quá hạn bao
 *       quát cả trường hợp instance đang xử lý bị chết giữa chừng.</li>
 * </ul>
 */
@Component
public class JpaIdempotencyStoreAdapter implements IdempotencyStore {
    /** Thời gian tối đa một lần xử lý được coi là còn sống; sau đó instance khác được phép tiếp tục. */
    static final Duration LEASE = Duration.ofMinutes(2);
    private static final int MAX_LOCK_ATTEMPTS = 3;

    private final IdempotencyRecordRepository jpa;
    private final TransactionTemplate requiresNew;
    private final TransactionTemplate required;

    public JpaIdempotencyStoreAdapter(IdempotencyRecordRepository jpa, PlatformTransactionManager tm) {
        this.jpa = jpa;
        this.requiresNew = new TransactionTemplate(tm);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.required = new TransactionTemplate(tm);
        this.required.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    @Override
    public IdempotencyCheckResult checkAndLock(String key, String requestHash, Instant lockedTimestamp, Instant now) {
        for (int attempt = 0; attempt < MAX_LOCK_ATTEMPTS; attempt++) {
            try {
                return requiresNew.execute(status -> doCheckAndLock(key, requestHash, lockedTimestamp, now));
            } catch (DataIntegrityViolationException raceOnInsert) {
                // Hai request cùng key chèn đồng thời (có thể ở hai instance): request thua đọc lại dòng của request thắng.
            }
        }
        throw new ConflictException(ErrorCode.CONCURRENT_CONFLICT, "Yêu cầu cùng Idempotency-Key đang được xử lý");
    }

    private IdempotencyCheckResult doCheckAndLock(String key, String requestHash, Instant locked, Instant now) {
        Optional<IdempotencyRecordEntity> found = jpa.findByKeyForUpdate(key);
        if (found.isEmpty() || toDomain(found.get()).isExpired(now)) {
            found.ifPresent(old -> {
                jpa.delete(old);
                jpa.flush();
            });
            IdempotencyRecordEntity fresh = new IdempotencyRecordEntity();
            fresh.setIdempotencyKey(key);
            fresh.setRequestHash(requestHash);
            fresh.setLockedTimestamp(locked);
            fresh.setCreatedAt(now);
            fresh.setLeaseExpiresAt(now.plus(LEASE));
            jpa.saveAndFlush(fresh);
            return new IdempotencyCheckResult(IdempotencyOutcome.NEW_REQUEST, toDomain(fresh));
        }
        IdempotencyRecordEntity e = found.get();
        IdempotencyRecord record = toDomain(e);
        if (!e.getRequestHash().equals(requestHash)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.PAYLOAD_CONFLICT_422, record);
        }
        if (e.getResponseStatus() != null) {
            return new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, record);
        }
        if (e.getLeaseExpiresAt() != null && e.getLeaseExpiresAt().isAfter(now)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, record);
        }
        e.setLeaseExpiresAt(now.plus(LEASE));
        jpa.saveAndFlush(e);
        return new IdempotencyCheckResult(IdempotencyOutcome.RESUME_INCOMPLETE, record);
    }

    @Override
    public void saveInProgressData(String key, String dataJson) {
        requiresNew.executeWithoutResult(status -> {
            IdempotencyRecordEntity e = requireInProgress(key, "saveInProgressData");
            e.setResponseBodyJson(dataJson);
            jpa.saveAndFlush(e);
        });
    }

    /** Chạy trong giao dịch ngoài của {@code create} để kết quả hoàn tất commit cùng với đơn (BR-91). */
    @Override
    public void saveCompletedResponse(String key, int httpStatus, String responseJson) {
        required.executeWithoutResult(status -> {
            IdempotencyRecordEntity e = requireInProgress(key, "saveCompletedResponse");
            e.setResponseStatus((short) httpStatus);
            e.setResponseBodyJson(responseJson);
            e.setLeaseExpiresAt(null);
            jpa.saveAndFlush(e);
        });
    }

    /** Nhả lease để retry cùng key được tiếp tục ngay, không phải chờ lease hết hạn. */
    @Override
    public void markIncomplete(String key) {
        requiresNew.executeWithoutResult(status -> jpa.findByKeyForUpdate(key)
                .filter(e -> e.getResponseStatus() == null)
                .ifPresent(e -> {
                    e.setLeaseExpiresAt(null);
                    jpa.saveAndFlush(e);
                }));
    }

    @Override
    public boolean isPending(String key) {
        return jpa.findById(key).map(e -> e.getResponseStatus() == null).orElse(false);
    }

    @Override
    public boolean hasLiveRecord(String key, Instant now) {
        return jpa.findById(key).map(e -> !toDomain(e).isExpired(now)).orElse(false);
    }

    private IdempotencyRecordEntity requireInProgress(String key, String operation) {
        IdempotencyRecordEntity e = jpa.findById(key).orElseThrow(() ->
                new IllegalStateException(operation + " chỉ hợp lệ khi bản ghi tồn tại: " + key));
        if (e.getResponseStatus() != null || e.getLeaseExpiresAt() == null) {
            throw new IllegalStateException(operation + " chỉ hợp lệ khi bản ghi đang IN_PROGRESS: " + key);
        }
        return e;
    }

    private static IdempotencyRecord toDomain(IdempotencyRecordEntity e) {
        return IdempotencyRecord.create(e.getIdempotencyKey(), e.getRequestHash(),
                e.getResponseStatus() == null ? 0 : e.getResponseStatus(),
                e.getResponseBodyJson(), e.getLockedTimestamp(), e.getCreatedAt());
    }
}
