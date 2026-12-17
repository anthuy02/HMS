package com.team12.hms.infrastructure.persistence.adapter;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.model.IdempotencyRecord;
import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyOutcome;
import com.hms.domain.port.IdempotencyStore;
import com.team12.hms.infrastructure.persistence.entity.IdempotencyRecordEntity;
import com.team12.hms.infrastructure.persistence.repository.IdempotencyRecordRepository;
import jakarta.persistence.EntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Objects;

/**
 * JPA/PostgreSQL adapter cho {@link IdempotencyStore} (SRS Table 16, BR-90, BR-91, OPEN-30, OPEN-45, OPEN-49).
 *
 * <p><strong>Hợp đồng transaction cho caller (BE-05, BE-06, BE-08, BE-10):</strong>
 * Caller bắt buộc phải mở một transaction ngoài (ví dụ qua {@code TransactionRunner.runInCurrentTx} hoặc
 * {@code @Transactional}) bao trọn từ {@link #checkAndLock} đến {@link #saveCompletedResponse}.
 * KHÔNG bọc riêng {@link #checkAndLock} trong {@code REQUIRES_NEW}, vì khóa phân tán
 * {@code pg_try_advisory_xact_lock} gắn với vòng đời transaction ngoài và chỉ tự nhả khi transaction ngoài
 * thực sự COMMIT hoặc ROLLBACK. {@link #saveInProgressData} chạy {@code REQUIRES_NEW} để commit độc lập
 * {@code locked_timestamp} và dữ liệu trung gian, giúp retry sau rollback nhận {@code RESUME_INCOMPLETE}.
 */
@Component
public class JpaIdempotencyStoreAdapter implements IdempotencyStore {

    private static final long ADVISORY_LOCK_SEED = 0x484D535F4944454DL;

    private final IdempotencyRecordRepository repository;
    private final EntityManager entityManager;
    private final TransactionTemplate newTxTemplate;
    private final TransactionTemplate currentTxTemplate;
    private final TransactionTemplate readTxTemplate;

    public JpaIdempotencyStoreAdapter(
            IdempotencyRecordRepository repository,
            EntityManager entityManager,
            PlatformTransactionManager transactionManager) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
        Objects.requireNonNull(transactionManager, "transactionManager must not be null");

        this.newTxTemplate = new TransactionTemplate(transactionManager);
        this.newTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        this.currentTxTemplate = new TransactionTemplate(transactionManager);
        this.currentTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);

        this.readTxTemplate = new TransactionTemplate(transactionManager);
        this.readTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readTxTemplate.setReadOnly(true);
    }

    /**
     * Phải được gọi bên trong transaction ngoài đang hoạt động (xem Javadoc của lớp).
     * Xin khóa transaction-level PostgreSQL {@code pg_try_advisory_xact_lock} trên transaction ngoài,
     * sau đó dùng {@code REQUIRES_NEW} đọc/ghi/reset bản ghi {@code response_status = NULL}.
     */
    @Override
    public IdempotencyCheckResult checkAndLock(String key, String requestHash, Instant lockedTimestamp, Instant now) {
        if (key == null || key.trim().isEmpty()) {
            throw new InvalidConfigException(ErrorCode.MISSING_IDEMPOTENCY_KEY, "Thiếu Idempotency-Key bắt buộc");
        }
        Objects.requireNonNull(requestHash, "requestHash must not be null");
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "checkAndLock phải được gọi bên trong transaction ngoài đang hoạt động "
                            + "(ví dụ TransactionRunner.runInCurrentTx hoặc @Transactional), "
                            + "không gọi ngoài transaction hoặc bọc riêng trong REQUIRES_NEW");
        }

        Instant effectiveNow = now != null ? now : Instant.now();
        Instant effectiveLockedTs = lockedTimestamp != null ? lockedTimestamp : effectiveNow;

        boolean lockAcquired = Boolean.TRUE.equals(currentTxTemplate.execute(status -> tryAcquireAdvisoryXactLock(key)));
        if (!lockAcquired) {
            return handleLockContention(key, requestHash, effectiveLockedTs, effectiveNow);
        }

        try {
            return newTxTemplate.execute(status ->
                    checkAndLockInNewTx(key, requestHash, effectiveLockedTs, effectiveNow));
        } catch (DataIntegrityViolationException ex) {
            return handleLockContention(key, requestHash, effectiveLockedTs, effectiveNow);
        }
    }

    private boolean tryAcquireAdvisoryXactLock(String key) {
        Object result = entityManager
                .createNativeQuery(
                        "SELECT pg_try_advisory_xact_lock(hashtextextended(CAST(:key AS text), CAST(:seed AS bigint)))")
                .setParameter("key", key)
                .setParameter("seed", ADVISORY_LOCK_SEED)
                .getSingleResult();
        return Boolean.TRUE.equals(result);
    }

    private IdempotencyCheckResult handleLockContention(
            String key,
            String requestHash,
            Instant lockedTimestamp,
            Instant now) {
        IdempotencyRecordEntity existing = readTxTemplate.execute(status ->
                repository.findById(key).orElse(null));
        if (existing == null) {
            IdempotencyRecord synthetic = IdempotencyRecord.create(
                    key, requestHash, 0, null, lockedTimestamp, now);
            return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, synthetic);
        }
        IdempotencyRecord existingDomain = toDomain(existing);
        if (existingDomain.isExpired(now)) {
            IdempotencyRecord synthetic = IdempotencyRecord.create(
                    key, requestHash, 0, null, lockedTimestamp, now);
            return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, synthetic);
        }
        if (!Objects.equals(existingDomain.getRequestHash(), requestHash)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.PAYLOAD_CONFLICT_422, existingDomain);
        }
        if (existing.getResponseStatus() != null) {
            return new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, existingDomain);
        }
        return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, existingDomain);
    }

    private IdempotencyCheckResult checkAndLockInNewTx(
            String key,
            String requestHash,
            Instant lockedTimestamp,
            Instant now) {
        IdempotencyRecordEntity existing = repository.findById(key).orElse(null);

        if (existing == null) {
            IdempotencyRecordEntity fresh = newEntity(key, requestHash, lockedTimestamp, now);
            entityManager.persist(fresh);
            entityManager.flush();
            return new IdempotencyCheckResult(IdempotencyOutcome.NEW_REQUEST, toDomain(fresh));
        }

        IdempotencyRecord existingDomain = toDomain(existing);

        if (existingDomain.isExpired(now)) {
            repository.delete(existing);
            repository.flush();

            IdempotencyRecordEntity fresh = newEntity(key, requestHash, lockedTimestamp, now);
            entityManager.persist(fresh);
            entityManager.flush();
            return new IdempotencyCheckResult(IdempotencyOutcome.NEW_REQUEST, toDomain(fresh));
        }

        if (!Objects.equals(existingDomain.getRequestHash(), requestHash)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.PAYLOAD_CONFLICT_422, existingDomain);
        }

        if (existing.getResponseStatus() != null) {
            return new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, existingDomain);
        }

        return new IdempotencyCheckResult(IdempotencyOutcome.RESUME_INCOMPLETE, existingDomain);
    }

    @Override
    public void saveInProgressData(String key, String dataJson) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Idempotency-Key không hợp lệ");
        }
        newTxTemplate.executeWithoutResult(status -> {
            IdempotencyRecordEntity entity = repository.findById(key).orElse(null);
            if (entity == null || entity.getResponseStatus() != null) {
                throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
            }
            entity.setResponseBodyJson(dataJson);
            repository.saveAndFlush(entity);
        });
    }

    /**
     * Cập nhật {@code response_status} và {@code response_body_json} trong chính transaction ngoài hiện tại
     * ({@code REQUIRED}) và {@code saveAndFlush}. Không nhả advisory lock tại đây; PostgreSQL tự giữ khóa
     * cho đến khi transaction ngoài COMMIT hoặc ROLLBACK thực sự.
     */
    @Override
    public void saveCompletedResponse(String key, int httpStatus, String responseJson) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Idempotency-Key không hợp lệ");
        }
        if (httpStatus < 100 || httpStatus > 599) {
            throw new IllegalArgumentException("HTTP status không hợp lệ cho idempotency_records: " + httpStatus);
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "saveCompletedResponse phải được gọi bên trong transaction ngoài đang hoạt động "
                            + "(cùng transaction với checkAndLock)");
        }
        currentTxTemplate.executeWithoutResult(status -> {
            IdempotencyRecordEntity entity = repository.findById(key).orElse(null);
            if (entity == null || entity.getResponseStatus() != null) {
                throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
            }
            entity.setResponseStatus((short) httpStatus);
            entity.setResponseBodyJson(responseJson);
            repository.saveAndFlush(entity);
        });
    }

    /**
     * Đánh dấu thất bại chưa hoàn tất (hợp đồng P7P-F12) và tránh self-deadlock nếu được gọi trong transaction
     * ngoài sau {@link #saveCompletedResponse} trước khi rollback: kiểm tra trạng thái committed qua {@code readOnly}
     * {@code REQUIRES_NEW} (không mở {@code UPDATE} trên {@code REQUIRES_NEW}), đồng thời kiểm tra/khôi phục
     * trạng thái trong chính transaction hiện tại nếu đang có transaction hoạt động.
     */
    @Override
    public void markIncomplete(String key) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Idempotency-Key không hợp lệ");
        }
        IdempotencyRecordEntity committed = readTxTemplate.execute(status ->
                repository.findById(key).orElse(null));
        if (committed == null || committed.getResponseStatus() != null) {
            throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            currentTxTemplate.executeWithoutResult(status -> {
                IdempotencyRecordEntity current = repository.findById(key).orElse(null);
                if (current == null) {
                    throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
                }
                if (current.getResponseStatus() != null) {
                    current.setResponseStatus(null);
                    repository.saveAndFlush(current);
                }
            });
        }
    }

    @Override
    public boolean isPending(String key) {
        if (key == null || key.trim().isEmpty()) {
            return false;
        }
        Boolean pending = readTxTemplate.execute(status ->
                repository.findById(key)
                        .map(entity -> entity.getResponseStatus() == null)
                        .orElse(false));
        return Boolean.TRUE.equals(pending);
    }

    @Override
    public boolean hasLiveRecord(String key, Instant now) {
        if (key == null || key.trim().isEmpty()) {
            return false;
        }
        Instant effectiveNow = now != null ? now : Instant.now();
        Boolean live = readTxTemplate.execute(status ->
                repository.findById(key)
                        .map(entity -> !toDomain(entity).isExpired(effectiveNow))
                        .orElse(false));
        return Boolean.TRUE.equals(live);
    }

    private static IdempotencyRecordEntity newEntity(
            String key,
            String requestHash,
            Instant lockedTimestamp,
            Instant createdAt) {
        IdempotencyRecordEntity entity = new IdempotencyRecordEntity();
        entity.setIdempotencyKey(key);
        entity.setRequestHash(requestHash);
        entity.setResponseStatus(null);
        entity.setResponseBodyJson(null);
        entity.setLockedTimestamp(lockedTimestamp);
        entity.setCreatedAt(createdAt);
        return entity;
    }

    private static IdempotencyRecord toDomain(IdempotencyRecordEntity entity) {
        if (entity == null) {
            return null;
        }
        int status = entity.getResponseStatus() != null ? entity.getResponseStatus().intValue() : 0;
        String hash = entity.getRequestHash() != null ? entity.getRequestHash().trim() : null;
        return IdempotencyRecord.create(
                entity.getIdempotencyKey(),
                hash,
                status,
                entity.getResponseBodyJson(),
                entity.getLockedTimestamp(),
                entity.getCreatedAt()
        );
    }
}
