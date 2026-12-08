package com.hms.application.fake;

import com.hms.domain.model.RoomType;
import com.hms.domain.port.RoomTypeRepository;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Fake RoomTypeRepository (RoomType bất biến nên sao chép nông Map khi snapshot/rollback, P7P-F02).
 * Kiểm tra ràng buộc giao dịch cho findByIdForUpdate (P8-V04, OPEN-46).
 */
public final class InMemoryRoomTypeRepository implements RoomTypeRepository, Snapshotable {

    private final Map<UUID, RoomType> store = new LinkedHashMap<>();
    private BooleanSupplier inTransactionChecker = () -> true;
    private long mutationCount = 0L;

    public InMemoryRoomTypeRepository() {
    }

    public InMemoryRoomTypeRepository(BooleanSupplier inTransactionChecker) {
        this.inTransactionChecker = inTransactionChecker;
    }

    public void setTransactionChecker(BooleanSupplier inTransactionChecker) {
        this.inTransactionChecker = inTransactionChecker;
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
