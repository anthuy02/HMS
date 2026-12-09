package com.hms.application.fake;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.RoomType;
import com.hms.domain.port.RoomTypeRepository;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Fake RoomTypeRepository (RoomType bất biến nên sao chép nông Map khi snapshot/rollback, P7P-F02).
 * Kiểm tra ràng buộc giao dịch và khóa theo chủ giao dịch cho findByIdForUpdate (P8-V04, OPEN-46, P9P-F05).
 */
public final class InMemoryRoomTypeRepository implements RoomTypeRepository, Snapshotable {

    private final Map<UUID, RoomType> store = new LinkedHashMap<>();
    private final Map<UUID, Integer> locksByRoomTypeId = new HashMap<>();
    private BooleanSupplier inTransactionChecker = () -> true;
    private InMemoryTransactionRunner txRunner;
    private long mutationCount = 0L;

    public InMemoryRoomTypeRepository() {
    }

    public InMemoryRoomTypeRepository(BooleanSupplier inTransactionChecker) {
        this.inTransactionChecker = inTransactionChecker;
    }

    public void setTransactionChecker(BooleanSupplier inTransactionChecker) {
        this.inTransactionChecker = inTransactionChecker;
    }

    public void setTransactionRunner(InMemoryTransactionRunner txRunner) {
        this.txRunner = txRunner;
        this.inTransactionChecker = txRunner::isInTransaction;
        txRunner.addRootTxFinishedListener(this::releaseLocksOwnedBy);
    }

    private void releaseLocksOwnedBy(int rootTxId) {
        locksByRoomTypeId.entrySet().removeIf(e -> e.getValue().intValue() == rootTxId);
    }

    public void seed(RoomType roomType) {
        store.put(roomType.getId(), roomType);
        mutationCount++;
    }

    @Override
    public Optional<RoomType> findById(UUID id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public Optional<RoomType> findByIdForUpdate(UUID id) {
        if (!inTransactionChecker.getAsBoolean()) {
            throw new IllegalStateException(
                "findByIdForUpdate yêu cầu giao dịch đang hoạt động (SELECT FOR UPDATE)"
            );
        }
        if (txRunner != null) {
            int rootTxId = txRunner.getCurrentRootTxId().intValue();
            Integer owner = locksByRoomTypeId.get(id);
            if (owner != null && owner.intValue() != rootTxId) {
                throw new ConflictException(
                    ErrorCode.CONCURRENT_CONFLICT,
                    "Loại phòng đang bị giao dịch khác khóa"
                );
            }
            locksByRoomTypeId.put(id, Integer.valueOf(rootTxId));
        }
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public long getMutationCount() {
        return mutationCount;
    }

    @Override
    public Object takeSnapshot() {
        return new LinkedHashMap<>(store);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        store.clear();
        store.putAll((Map<UUID, RoomType>) snapshot);
    }
}
