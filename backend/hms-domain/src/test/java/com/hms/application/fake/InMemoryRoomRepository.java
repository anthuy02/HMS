package com.hms.application.fake;

import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.port.RoomRepository;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fake RoomRepository sao chép sâu bằng getter + Room.reconstitute (BR-61, OPEN-33, P7P-F02).
 */
public final class InMemoryRoomRepository implements RoomRepository, Snapshotable {

    private final Map<UUID, Room> store = new LinkedHashMap<>();
    private boolean failNextSave = false;
    private long mutationCount = 0L;

    public void failOnNextSave() {
        this.failNextSave = true;
    }

    public void seed(Room room) {
        store.put(room.getId(), copy(room));
        mutationCount++;
    }

    public int count() {
        return store.size();
    }

    @Override
    public Optional<Room> findById(UUID id) {
        Room found = store.get(id);
        return found == null ? Optional.empty() : Optional.of(copy(found));
    }

    @Override
    public int countActiveSupplyByType(UUID roomTypeId) {
        int supply = 0;
        for (Room room : store.values()) {
            if (room.getRoomTypeId().equals(roomTypeId)
                && !room.isDeleted()
                && room.getStatus() != RoomStatus.OUT_OF_SERVICE) {
                supply++;
            }
        }
        return supply;
    }

    @Override
    public Room saveWithVersion(Room room) {
        if (failNextSave) {
            failNextSave = false;
            throw new IllegalStateException("Mô phỏng lỗi lưu Room");
        }
        Room saved = copyWithVersion(room, room.getVersion() + 1L);
        store.put(saved.getId(), saved);
        mutationCount++;
        return copy(saved);
    }

    @Override
    public long getMutationCount() {
        return mutationCount;
    }

    @Override
    public Object takeSnapshot() {
        Map<UUID, Room> snap = new LinkedHashMap<>();
        for (Map.Entry<UUID, Room> e : store.entrySet()) {
            snap.put(e.getKey(), copy(e.getValue()));
        }
        return snap;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        store.clear();
        Map<UUID, Room> snap = (Map<UUID, Room>) snapshot;
        for (Map.Entry<UUID, Room> e : snap.entrySet()) {
            store.put(e.getKey(), copy(e.getValue()));
        }
    }

    private static Room copy(Room r) {
        return copyWithVersion(r, r.getVersion());
    }

    private static Room copyWithVersion(Room r, long version) {
        return Room.reconstitute(
            r.getId(),
            r.getRoomNumber(),
            r.getRoomTypeId(),
            r.getStatus(),
            r.getMaintenanceReason(),
            r.isEverUsed(),
            r.isDeleted(),
            version
        );
    }
}
