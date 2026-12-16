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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * JPA/PostgreSQL adapter cho {@link IdempotencyStore} (SRS Table 16, BR-90, BR-91, OPEN-30, OPEN-45, OPEN-49).
 */
@Component
public class JpaIdempotencyStoreAdapter implements IdempotencyStore {

    private final IdempotencyRecordRepository repository;
    private final EntityManager entityManager;
    private final TransactionTemplate newTxTemplate;
    private final TransactionTemplate currentTxTemplate;
    private final TransactionTemplate readTxTemplate;

    private final Set<String> inProgressKeys = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Object> keyLocks = new ConcurrentHashMap<>();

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

    @Override
    public IdempotencyCheckResult checkAndLock(String key, String requestHash, Instant lockedTimestamp, Instant now) {
        if (key == null || key.trim().isEmpty()) {
            throw new InvalidConfigException(ErrorCode.MISSING_IDEMPOTENCY_KEY, "Thiếu Idempotency-Key bắt buộc");
        }
        Objects.requireNonNull(requestHash, "requestHash must not be null");

        Instant effectiveNow = now != null ? now : Instant.now();
        Instant effectiveLockedTs = lockedTimestamp != null ? lockedTimestamp : effectiveNow;

        synchronized (keyLock(key)) {
            try {
                return newTxTemplate.execute(status ->
                        checkAndLockInNewTx(key, requestHash, effectiveLockedTs, effectiveNow));
            } catch (DataIntegrityViolationException ex) {
                IdempotencyRecordEntity winner = readTxTemplate.execute(status ->
                        repository.findById(key).orElse(null));
                if (winner == null) {
                    throw ex;
                }
                IdempotencyRecord winnerDomain = toDomain(winner);
                if (!Objects.equals(winnerDomain.getRequestHash(), requestHash)) {
                    return new IdempotencyCheckResult(IdempotencyOutcome.PAYLOAD_CONFLICT_422, winnerDomain);
                }
                if (winner.getResponseStatus() != null) {
                    return new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, winnerDomain);
                }
                return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, winnerDomain);
            }
        }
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
            inProgressKeys.add(key);
            return new IdempotencyCheckResult(IdempotencyOutcome.NEW_REQUEST, toDomain(fresh));
        }

        IdempotencyRecord existingDomain = toDomain(existing);

        if (existingDomain.isExpired(now)) {
            inProgressKeys.remove(key);
            repository.delete(existing);
            repository.flush();

            IdempotencyRecordEntity fresh = newEntity(key, requestHash, lockedTimestamp, now);
            entityManager.persist(fresh);
            entityManager.flush();
            inProgressKeys.add(key);
            return new IdempotencyCheckResult(IdempotencyOutcome.NEW_REQUEST, toDomain(fresh));
        }

        if (!Objects.equals(existingDomain.getRequestHash(), requestHash)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.PAYLOAD_CONFLICT_422, existingDomain);
        }

        if (existing.getResponseStatus() != null) {
            inProgressKeys.remove(key);
            return new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, existingDomain);
        }

        if (inProgressKeys.contains(key)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, existingDomain);
        }

        inProgressKeys.add(key);
        return new IdempotencyCheckResult(IdempotencyOutcome.RESUME_INCOMPLETE, existingDomain);
    }

    @Override
    public void saveInProgressData(String key, String dataJson) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Idempotency-Key không hợp lệ");
        }
        synchronized (keyLock(key)) {
            newTxTemplate.executeWithoutResult(status -> {
                IdempotencyRecordEntity entity = repository.findById(key).orElse(null);
                if (entity == null || entity.getResponseStatus() != null || !inProgressKeys.contains(key)) {
                    throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
                }
                entity.setResponseBodyJson(dataJson);
                repository.saveAndFlush(entity);
            });
        }
    }

    @Override
    public void saveCompletedResponse(String key, int httpStatus, String responseJson) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Idempotency-Key không hợp lệ");
        }
        if (httpStatus < 100 || httpStatus > 599) {
            throw new IllegalArgumentException("HTTP status không hợp lệ cho idempotency_records: " + httpStatus);
        }
        synchronized (keyLock(key)) {
            currentTxTemplate.executeWithoutResult(status -> {
                IdempotencyRecordEntity entity = repository.findById(key).orElse(null);
                if (entity == null || entity.getResponseStatus() != null || !inProgressKeys.contains(key)) {
                    throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
                }
                entity.setResponseStatus((short) httpStatus);
                entity.setResponseBodyJson(responseJson);
                repository.saveAndFlush(entity);
            });
            inProgressKeys.remove(key);
        }
    }

    @Override
    public void markIncomplete(String key) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Idempotency-Key không hợp lệ");
        }
        synchronized (keyLock(key)) {
            IdempotencyRecordEntity entity = readTxTemplate.execute(status ->
                    repository.findById(key).orElse(null));
            if (entity == null || entity.getResponseStatus() != null || !inProgressKeys.contains(key)) {
                throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
            }
            inProgressKeys.remove(key);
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

    private Object keyLock(String key) {
        return keyLocks.computeIfAbsent(key, k -> new Object());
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
