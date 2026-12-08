package com.hms.application.fake;

import com.hms.domain.model.RoomType;
import com.hms.domain.port.RoomTypeRepository;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fake RoomTypeRepository (RoomType bất biến nên sao chép nông Map khi snapshot/rollback, P7P-F02).
 */
public final class InMemoryRoomTypeRepository implements RoomTypeRepository, Snapshotable {

    private final Map<UUID, RoomType> store = new LinkedHashMap<>();

    public void seed(RoomType roomType) {
        store.put(roomType.getId(), roomType);
    }

    @Override
    public Optional<RoomType> findById(UUID id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public Optional<RoomType> findByIdForUpdate(UUID id) {
        return Optional.ofNullable(store.get(id));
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
