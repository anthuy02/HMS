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

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kho Idempotency-Key trên bảng {@code idempotency_records} (BR-90, BR-91, OPEN-30).
 *
 * <p>CSDL v2 chỉ có {@code response_status IS NULL} cho cả IN_PROGRESS lẫn INCOMPLETE. Adapter phân biệt hai
 * trạng thái bằng tập key đang được xử lý trong tiến trình hiện tại: bản ghi NULL mà key không còn "đang chạy"
 * được coi là INCOMPLETE (cho phép {@code RESUME_INCOMPLETE}); bản ghi mồ côi sau khi tiến trình chết cũng được
 * retry theo cách này.
 */
@Component
public class JpaIdempotencyStoreAdapter implements IdempotencyStore {
    private static final int MAX_LOCK_ATTEMPTS = 3;

    private final IdempotencyRecordRepository jpa;
    private final TransactionTemplate requiresNew;
    private final TransactionTemplate required;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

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
                // Hai request cùng key chèn đồng thời: request thua đọc lại dòng của request thắng.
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
            jpa.saveAndFlush(fresh);
            inFlight.add(key);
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
        if (!inFlight.add(key)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, record);
        }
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
            jpa.saveAndFlush(e);
        });
        // Chỉ bỏ cờ "đang chạy" khi giao dịch ngoài đã commit xong nhờ synchronization bên dưới.
        releaseAfterCompletion(key);
    }

    @Override
    public void markIncomplete(String key) {
        // Khoan dung: giao dịch ngoài rollback sau saveCompletedResponse đã nhả cờ qua afterCompletion.
        inFlight.remove(key);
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
        if (e.getResponseStatus() != null || !inFlight.contains(key)) {
            throw new IllegalStateException(operation + " chỉ hợp lệ khi bản ghi đang IN_PROGRESS: " + key);
        }
        return e;
    }

    private void releaseAfterCompletion(String key) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCompletion(int status) {
                            inFlight.remove(key);
                        }
                    });
        } else {
            inFlight.remove(key);
        }
    }

    private static IdempotencyRecord toDomain(IdempotencyRecordEntity e) {
        return IdempotencyRecord.create(e.getIdempotencyKey(), e.getRequestHash(),
                e.getResponseStatus() == null ? 0 : e.getResponseStatus(),
                e.getResponseBodyJson(), e.getLockedTimestamp(), e.getCreatedAt());
    }
}
