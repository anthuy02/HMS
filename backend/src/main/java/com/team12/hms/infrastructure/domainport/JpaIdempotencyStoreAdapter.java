package com.team12.hms.infrastructure.domainport;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.IdempotencyRecord;
import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyOutcome;
import com.hms.domain.port.IdempotencyStore;
import com.team12.hms.infrastructure.persistence.entity.IdempotencyRecordEntity;
import com.team12.hms.application.port.out.IdempotentResponseMetaPort;
import com.team12.hms.infrastructure.persistence.repository.IdempotencyRecordRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kho Idempotency-Key trên bảng {@code idempotency_records} (BR-90, BR-91, OPEN-30).
 *
 * <p>Toàn bộ trạng thái nằm trong CSDL nên đúng khi chạy nhiều instance backend. Trạng thái suy ra từ
 * {@code response_status} và {@code lease_expires_at} (migration V4), luôn đọc dưới khóa dòng
 * {@code SELECT ... FOR UPDATE}:
 * <ul>
 *   <li>{@code response_status} khác NULL: COMPLETED, request cùng nội dung được trả lại phản hồi cũ.</li>
 *   <li>NULL và {@code lease_expires_at > now}: IN_PROGRESS trên một instance nào đó, trả 409.</li>
 *   <li>NULL và lease rỗng hoặc đã quá hạn: INCOMPLETE, được tiếp tục (RESUME_INCOMPLETE). Lease quá hạn bao
 *       quát cả trường hợp instance đang xử lý bị chết giữa chừng.</li>
 * </ul>
 */
@Component
public class JpaIdempotencyStoreAdapter implements IdempotencyStore, IdempotentResponseMetaPort {
    /** Thời gian tối đa một lần xử lý được coi là còn sống; sau đó instance khác được phép tiếp tục. */
    static final Duration LEASE = Duration.ofMinutes(2);
    private static final int MAX_LOCK_ATTEMPTS = 3;

    private final IdempotencyRecordRepository jpa;
    private final RoomTypeRepository roomTypes;
    /** Token lease mà tiến trình hiện tại (theo thread) đang giữ cho từng key; chỉ chủ lease mới được ghi (fencing). */
    private final ThreadLocal<Map<String, UUID>> ownedLeases = ThreadLocal.withInitial(HashMap::new);
    private static final Pattern ROOM_TYPE_ID = Pattern.compile("\"roomTypeId\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern FROZEN_NAME = Pattern.compile("\"roomTypeNameB64\"\\s*:\\s*\"([^\"]*)\"");
    private final TransactionTemplate requiresNew;
    private final TransactionTemplate required;

    public JpaIdempotencyStoreAdapter(IdempotencyRecordRepository jpa, RoomTypeRepository roomTypes,
                                     PlatformTransactionManager tm) {
        this.jpa = jpa;
        this.roomTypes = roomTypes;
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
            fresh.setLeaseToken(acquire(key));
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
        e.setLeaseToken(acquire(key));
        jpa.saveAndFlush(e);
        return new IdempotencyCheckResult(IdempotencyOutcome.RESUME_INCOMPLETE, record);
    }

    /**
     * Ghi dữ liệu bước 2 (BR-91, OPEN-45). Tham gia giao dịch hiện tại (REQUIRED) thay vì mở REQUIRES_NEW: domain luôn
     * gọi trong {@code TransactionRunner.runInNewTx}, nên bước 2 vẫn commit độc lập với giao dịch tạo đơn ngoài, nhưng
     * không mở thêm kết nối thứ ba trong khi giao dịch ngoài (khóa loại phòng) và giao dịch bước 2 đang giữ 2 kết nối.
     * Gọi ngoài mọi giao dịch (ví dụ test) vẫn chạy được vì REQUIRED tự mở giao dịch mới.
     * Phối hợp PR #21: nếu domain đổi cách bọc giao dịch bước 2 thì giữ nguyên hợp đồng "commit độc lập" ở caller.
     */
    @Override
    public void saveInProgressData(String key, String dataJson) {
        required.executeWithoutResult(status -> {
            IdempotencyRecordEntity e = requireOwnedLease(key, "saveInProgressData");
            e.setResponseBodyJson(dataJson);
            jpa.saveAndFlush(e);
        });
    }

    /**
     * Chạy trong giao dịch ngoài của {@code create} để kết quả hoàn tất commit cùng với đơn (BR-91).
     * Chỉ chủ lease mới hoàn tất được: tiến trình cũ đã mất lease nhận 409 và giao dịch ngoài bị rollback.
     * Cùng lúc chốt tên hạng phòng vào phản hồi để replay không phụ thuộc dữ liệu tham chiếu hiện tại (BR-90).
     */
    @Override
    public void saveCompletedResponse(String key, int httpStatus, String responseJson) {
        required.executeWithoutResult(status -> {
            IdempotencyRecordEntity e = requireOwnedLease(key, "saveCompletedResponse");
            e.setResponseStatus((short) httpStatus);
            e.setResponseBodyJson(withFrozenRoomTypeName(responseJson));
            e.setLeaseExpiresAt(null);
            e.setLeaseToken(null);
            jpa.saveAndFlush(e);
        });
        releaseOwnershipAfterCompletion(key);
    }

    /**
     * saveCompletedResponse chạy trong giao dịch ngoài chưa commit. Token chỉ được bỏ khi giao dịch đó COMMIT thành công;
     * nếu commit thất bại (rollback) dòng idempotency trở lại trạng thái đang xử lý với token cũ và token phải còn để
     * markIncomplete nhả lease ngay, thay vì buộc retry cùng key chờ hết hạn lease.
     */
    private void releaseOwnershipAfterCompletion(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            ownedLeases.get().remove(key);
            return;
        }
        Map<String, UUID> owned = ownedLeases.get();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    owned.remove(key);
                }
            }
        });
    }

    /** Nhả lease để retry cùng key được tiếp tục ngay. Tiến trình không còn là chủ lease thì không làm gì cả. */
    @Override
    public void markIncomplete(String key) {
        UUID token = ownedLeases.get().remove(key);
        requiresNew.executeWithoutResult(status -> jpa.findByKeyForUpdate(key)
                .filter(e -> e.getResponseStatus() == null && token != null && token.equals(e.getLeaseToken()))
                .ifPresent(e -> {
                    e.setLeaseExpiresAt(null);
                    e.setLeaseToken(null);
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

    @Override
    public Optional<String> frozenRoomTypeName(String key) {
        return jpa.findById(key).map(IdempotencyRecordEntity::getResponseBodyJson).flatMap(json -> {
            Matcher m = FROZEN_NAME.matcher(json == null ? "" : json);
            return m.find()
                    ? Optional.of(new String(Base64.getDecoder().decode(m.group(1)), StandardCharsets.UTF_8))
                    : Optional.empty();
        });
    }

    private UUID acquire(String key) {
        UUID token = UUID.randomUUID();
        ownedLeases.get().put(key, token);
        return token;
    }

    private IdempotencyRecordEntity requireOwnedLease(String key, String operation) {
        IdempotencyRecordEntity e = jpa.findByKeyForUpdate(key).orElseThrow(() ->
                new IllegalStateException(operation + " chỉ hợp lệ khi bản ghi tồn tại: " + key));
        if (e.getResponseStatus() != null) {
            throw new IllegalStateException(operation + " chỉ hợp lệ khi bản ghi đang IN_PROGRESS: " + key);
        }
        UUID mine = ownedLeases.get().get(key);
        if (mine == null || !mine.equals(e.getLeaseToken())) {
            // Lease đã hết hạn và được cấp cho tiến trình khác: tiến trình cũ phải dừng, không ghi đè.
            throw new ConflictException(ErrorCode.CONCURRENT_CONFLICT,
                    "Lease của Idempotency-Key đã được cấp cho tiến trình khác");
        }
        return e;
    }

    /** Thêm {@code roomTypeNameB64} vào JSON phản hồi nếu tìm được loại phòng; ngược lại giữ nguyên. */
    private String withFrozenRoomTypeName(String json) {
        if (json == null) return null;
        Matcher m = ROOM_TYPE_ID.matcher(json);
        if (!m.find()) return json;
        try {
            Optional<String> name = roomTypes.findById(UUID.fromString(m.group(1)))
                    .map(t -> t.getRoomTypeName());
            int close = json.lastIndexOf('}');
            if (name.isEmpty() || close < 0) return json;
            String b64 = Base64.getEncoder().encodeToString(name.get().getBytes(StandardCharsets.UTF_8));
            return json.substring(0, close) + ",\"roomTypeNameB64\":\"" + b64 + "\"}";
        } catch (IllegalArgumentException notAUuid) {
            return json;
        }
    }

    private static IdempotencyRecord toDomain(IdempotencyRecordEntity e) {
        return IdempotencyRecord.create(e.getIdempotencyKey(), e.getRequestHash(),
                e.getResponseStatus() == null ? 0 : e.getResponseStatus(),
                e.getResponseBodyJson(), e.getLockedTimestamp(), e.getCreatedAt());
    }
}
