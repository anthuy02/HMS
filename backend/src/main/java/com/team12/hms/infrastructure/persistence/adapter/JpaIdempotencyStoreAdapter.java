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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * JPA/PostgreSQL adapter cho {@link IdempotencyStore} (SRS Table 16, BR-90, BR-91, OPEN-30, OPEN-45, OPEN-49).
 *
 * <p><strong>Hợp đồng transaction cho caller (BE-05, BE-06, BE-08, BE-10):</strong>
 * Caller bắt buộc phải mở một transaction ngoài (ví dụ qua {@code TransactionRunner.runInCurrentTx} hoặc
 * {@code @Transactional}) bao trọn từ {@link #checkAndLock} đến {@link #saveCompletedResponse}.
 * KHÔNG bọc riêng {@link #checkAndLock} trong {@code REQUIRES_NEW}, vì khóa phân tán
 * {@code pg_try_advisory_xact_lock} gắn với vòng đời transaction ngoài và chỉ tự nhả khi transaction ngoài
 * thực sự COMMIT hoặc ROLLBACK.
 *
 * <p>Các thao tác ngắn độc lập trên {@code idempotency_records} (đọc committed snapshot, chèn/reset dòng
 * {@code response_status = NULL}, {@link #saveInProgressData}, {@link #isPending}, {@link #hasLiveRecord})
 * được thực thi qua {@link IdempotencyAuxTransactionExecutor} trên pool phụ riêng ({@code idempotency-aux-pool}),
 * tách biệt khỏi pool chính để không bao giờ gây cạn connection pool khi lồng trong transaction ngoài.
 */
@Component
public class JpaIdempotencyStoreAdapter implements IdempotencyStore {

    private static final long ADVISORY_LOCK_SEED = 0x484D535F4944454DL;
    private static final int FALLBACK_AUX_POOL_SIZE = 4;

    private static final String SQL_FIND_BY_KEY =
            "SELECT idempotency_key, request_hash, response_status, response_body_json, locked_timestamp, created_at "
                    + "FROM idempotency_records WHERE idempotency_key = ?";

    private static final String SQL_INSERT_NEW =
            "INSERT INTO idempotency_records "
                    + "(idempotency_key, request_hash, response_status, response_body_json, locked_timestamp, created_at) "
                    + "VALUES (?, ?, NULL, NULL, ?, ?)";

    private static final String SQL_DELETE_BY_KEY =
            "DELETE FROM idempotency_records WHERE idempotency_key = ?";

    private static final String SQL_UPDATE_IN_PROGRESS_DATA =
            "UPDATE idempotency_records SET response_body_json = CAST(? AS jsonb) "
                    + "WHERE idempotency_key = ? AND response_status IS NULL";

    private static final RowMapper<IdempotencyRow> ROW_MAPPER = (rs, rowNum) -> {
        Number statusNum = (Number) rs.getObject("response_status");
        Short responseStatus = statusNum != null ? statusNum.shortValue() : null;
        Timestamp lockedTs = rs.getTimestamp("locked_timestamp");
        Timestamp createdTs = rs.getTimestamp("created_at");
        return new IdempotencyRow(
                rs.getString("idempotency_key"),
                rs.getString("request_hash"),
                responseStatus,
                rs.getString("response_body_json"),
                lockedTs != null ? lockedTs.toInstant() : null,
                createdTs != null ? createdTs.toInstant() : null
        );
    };

    private final IdempotencyRecordRepository repository;
    private final EntityManager entityManager;
    private final TransactionTemplate currentTxTemplate;
    private final IdempotencyAuxTransactionExecutor auxExecutor;

    @Autowired
    public JpaIdempotencyStoreAdapter(
            IdempotencyRecordRepository repository,
            EntityManager entityManager,
            PlatformTransactionManager transactionManager,
            IdempotencyAuxTransactionExecutor auxExecutor) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
        Objects.requireNonNull(transactionManager, "transactionManager must not be null");
        this.auxExecutor = Objects.requireNonNull(auxExecutor, "auxExecutor must not be null");

        this.currentTxTemplate = new TransactionTemplate(transactionManager);
        this.currentTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    /**
     * Constructor tương thích cho các caller/test khởi tạo thủ công khi không inject
     * {@link IdempotencyAuxTransactionExecutor} dùng chung.
     */
    public JpaIdempotencyStoreAdapter(
            IdempotencyRecordRepository repository,
            EntityManager entityManager,
            PlatformTransactionManager transactionManager) {
        this(repository, entityManager, transactionManager, resolveFallbackAuxExecutor(transactionManager));
    }

    private static IdempotencyAuxTransactionExecutor resolveFallbackAuxExecutor(
            PlatformTransactionManager transactionManager) {
        Objects.requireNonNull(transactionManager, "transactionManager must not be null");
        DataSource dataSource = null;
        if (transactionManager instanceof JpaTransactionManager jpaTxManager) {
            dataSource = jpaTxManager.getDataSource();
        } else if (transactionManager instanceof DataSourceTransactionManager dsTxManager) {
            dataSource = dsTxManager.getDataSource();
        }
        if (dataSource == null) {
            throw new IllegalStateException(
                    "Không thể suy ra DataSource từ PlatformTransactionManager; hãy truyền IdempotencyAuxTransactionExecutor");
        }
        return new IdempotencyAuxTransactionExecutor(dataSource, FALLBACK_AUX_POOL_SIZE);
    }

    /**
     * Phải được gọi bên trong transaction ngoài đang hoạt động (xem Javadoc của lớp).
     * Xin khóa transaction-level PostgreSQL {@code pg_try_advisory_xact_lock} trên transaction ngoài (pool chính),
     * sau đó dùng {@link IdempotencyAuxTransactionExecutor} (pool phụ) đọc/ghi/reset bản ghi
     * {@code response_status = NULL}.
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
            return auxExecutor.executeWrite(jdbc ->
                    checkAndLockInAuxTx(jdbc, key, requestHash, effectiveLockedTs, effectiveNow));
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
        IdempotencyRow existing = auxExecutor.executeRead(jdbc -> findRowByKey(jdbc, key));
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
        if (existing.responseStatus() != null) {
            return new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, existingDomain);
        }
        return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, existingDomain);
    }

    private IdempotencyCheckResult checkAndLockInAuxTx(
            JdbcTemplate jdbc,
            String key,
            String requestHash,
            Instant lockedTimestamp,
            Instant now) {
        IdempotencyRow existing = findRowByKey(jdbc, key);

        if (existing == null) {
            insertNewRow(jdbc, key, requestHash, lockedTimestamp, now);
            return new IdempotencyCheckResult(
                    IdempotencyOutcome.NEW_REQUEST,
                    IdempotencyRecord.create(key, requestHash, 0, null, lockedTimestamp, now));
        }

        IdempotencyRecord existingDomain = toDomain(existing);

        if (existingDomain.isExpired(now)) {
            jdbc.update(SQL_DELETE_BY_KEY, key);
            insertNewRow(jdbc, key, requestHash, lockedTimestamp, now);
            return new IdempotencyCheckResult(
                    IdempotencyOutcome.NEW_REQUEST,
                    IdempotencyRecord.create(key, requestHash, 0, null, lockedTimestamp, now));
        }

        if (!Objects.equals(existingDomain.getRequestHash(), requestHash)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.PAYLOAD_CONFLICT_422, existingDomain);
        }

        if (existing.responseStatus() != null) {
            return new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, existingDomain);
        }

        return new IdempotencyCheckResult(IdempotencyOutcome.RESUME_INCOMPLETE, existingDomain);
    }

    private static void insertNewRow(
            JdbcTemplate jdbc,
            String key,
            String requestHash,
            Instant lockedTimestamp,
            Instant createdAt) {
        jdbc.update(
                SQL_INSERT_NEW,
                key,
                requestHash,
                Timestamp.from(lockedTimestamp),
                Timestamp.from(createdAt));
    }

    @Override
    public void saveInProgressData(String key, String dataJson) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Idempotency-Key không hợp lệ");
        }
        auxExecutor.executeWriteWithoutResult(jdbc -> {
            int updated = jdbc.update(
                    SQL_UPDATE_IN_PROGRESS_DATA,
                    new SqlParameterValue(Types.VARCHAR, dataJson),
                    key);
            if (updated == 0) {
                throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
            }
        });
    }

    /**
     * Cập nhật {@code response_status} và {@code response_body_json} trong chính transaction ngoài hiện tại
     * ({@code REQUIRED}) và {@code saveAndFlush}. Đọc lại bản ghi mới nhất từ DB (evict khỏi Hibernate L1 cache
     * nếu đã load trước đó) để không bị stale entity do các thao tác trên {@code auxPool}. Không nhả advisory
     * lock tại đây; PostgreSQL tự giữ khóa cho đến khi transaction ngoài COMMIT hoặc ROLLBACK thực sự.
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
            IdempotencyRecordEntity entity = findFreshEntityInCurrentTx(key);
            if (entity == null || entity.getResponseStatus() != null) {
                throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
            }
            entity.setResponseStatus((short) httpStatus);
            entity.setResponseBodyJson(responseJson);
            repository.saveAndFlush(entity);
        });
    }

    /**
     * Đánh dấu thao tác chưa hoàn tất (hợp đồng {@code P7P-F12}) và tránh self-deadlock nếu được gọi trong
     * transaction ngoài sau {@link #saveCompletedResponse}:
     *
     * <ol>
     *   <li>Đọc bản ghi committed qua {@link IdempotencyAuxTransactionExecutor} ({@code readOnly} trên pool phụ,
     *       không bị row lock của transaction ngoài chặn); ném {@link IllegalStateException} nếu chưa tồn tại hoặc
     *       đã có {@code response_status} committed.</li>
     *   <li>Nếu đang có transaction ngoài hoạt động: đặt lại {@code responseStatus = null} VÀ khôi phục luôn
     *       {@code responseBodyJson = committed.responseBodyJson()} rồi {@code saveAndFlush}.</li>
     * </ol>
     *
     * <p><strong>Hợp đồng commit/rollback (BE-03):</strong> Phương thức này KHÔNG gọi {@code setRollbackOnly()}
     * trên transaction hiện tại, vì {@code IdempotencyGuard} không gọi {@code markIncomplete} và không bắt buộc
     * rollback-only tại đây, đồng thời một số caller dùng {@code TransactionTemplate}/{@code SpringTransactionRunner}
     * (không phải {@code @Transactional} AOP) có thể kết thúc bình thường sau {@code markIncomplete} (nếu ép
     * {@code rollbackOnly} sẽ gây {@code UnexpectedRollbackException} hoặc {@code NoTransactionException}).
     * Việc khôi phục cả {@code responseStatus = null} lẫn {@code responseBodyJson = committed.responseBodyJson()}
     * đảm bảo không rò rỉ payload của response hoàn tất ngay cả khi caller commit nhầm thay vì rollback.
     */
    @Override
    public void markIncomplete(String key) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("Idempotency-Key không hợp lệ");
        }
        IdempotencyRow committed = auxExecutor.executeRead(jdbc -> findRowByKey(jdbc, key));
        if (committed == null || committed.responseStatus() != null) {
            throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            currentTxTemplate.executeWithoutResult(status -> {
                IdempotencyRecordEntity current = findFreshEntityInCurrentTx(key);
                if (current == null) {
                    throw new IllegalStateException("Bản ghi idempotency không ở trạng thái IN_PROGRESS: " + key);
                }
                if (current.getResponseStatus() != null
                        || !Objects.equals(current.getResponseBodyJson(), committed.responseBodyJson())) {
                    current.setResponseStatus(null);
                    current.setResponseBodyJson(committed.responseBodyJson());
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
        Boolean pending = auxExecutor.executeRead(jdbc -> {
            IdempotencyRow row = findRowByKey(jdbc, key);
            return row != null && row.responseStatus() == null;
        });
        return Boolean.TRUE.equals(pending);
    }

    @Override
    public boolean hasLiveRecord(String key, Instant now) {
        if (key == null || key.trim().isEmpty()) {
            return false;
        }
        Instant effectiveNow = now != null ? now : Instant.now();
        Boolean live = auxExecutor.executeRead(jdbc -> {
            IdempotencyRow row = findRowByKey(jdbc, key);
            return row != null && !toDomain(row).isExpired(effectiveNow);
        });
        return Boolean.TRUE.equals(live);
    }

    private IdempotencyRecordEntity findFreshEntityInCurrentTx(String key) {
        IdempotencyRecordEntity cachedOrLoaded = repository.findById(key).orElse(null);
        if (cachedOrLoaded != null) {
            entityManager.detach(cachedOrLoaded);
            return repository.findById(key).orElse(null);
        }
        return null;
    }

    private static IdempotencyRow findRowByKey(JdbcTemplate jdbc, String key) {
        List<IdempotencyRow> rows = jdbc.query(SQL_FIND_BY_KEY, ROW_MAPPER, key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static IdempotencyRecord toDomain(IdempotencyRow row) {
        if (row == null) {
            return null;
        }
        int status = row.responseStatus() != null ? row.responseStatus().intValue() : 0;
        String hash = row.requestHash() != null ? row.requestHash().trim() : null;
        return IdempotencyRecord.create(
                row.idempotencyKey(),
                hash,
                status,
                row.responseBodyJson(),
                row.lockedTimestamp(),
                row.createdAt()
        );
    }

    private record IdempotencyRow(
            String idempotencyKey,
            String requestHash,
            Short responseStatus,
            String responseBodyJson,
            Instant lockedTimestamp,
            Instant createdAt) {
    }
}
