package com.hms.application.fake;

import com.hms.domain.model.CleaningTask;
import com.hms.domain.port.CleaningTaskRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fake CleaningTaskRepository sao chép sâu bằng getter + CleaningTask.reconstitute (BR-111, P7P-F02).
 */
public final class InMemoryCleaningTaskRepository implements CleaningTaskRepository, Snapshotable {

    private final Map<UUID, CleaningTask> store = new LinkedHashMap<>();
    private boolean failNextSave = false;
    private long mutationCount = 0L;

    public void failOnNextSave() {
        this.failNextSave = true;
    }

    public int count() {
        return store.size();
    }

    public List<CleaningTask> findAll() {
        List<CleaningTask> result = new ArrayList<>(store.size());
        for (CleaningTask task : store.values()) {
            result.add(copy(task));
        }
        return result;
    }

    @Override
    public CleaningTask saveWithVersion(CleaningTask task) {
        if (failNextSave) {
            failNextSave = false;
            throw new IllegalStateException("Mô phỏng lỗi lưu CleaningTask");
        }
        CleaningTask saved = copyWithVersion(task, task.getVersion() + 1L);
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
        Map<UUID, CleaningTask> snap = new LinkedHashMap<>();
        for (Map.Entry<UUID, CleaningTask> e : store.entrySet()) {
            snap.put(e.getKey(), copy(e.getValue()));
        }
        return snap;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        store.clear();
        Map<UUID, CleaningTask> snap = (Map<UUID, CleaningTask>) snapshot;
        for (Map.Entry<UUID, CleaningTask> e : snap.entrySet()) {
            store.put(e.getKey(), copy(e.getValue()));
        }
    }

    private static CleaningTask copy(CleaningTask t) {
        return copyWithVersion(t, t.getVersion());
    }

    private static CleaningTask copyWithVersion(CleaningTask t, long version) {
        return CleaningTask.reconstitute(
            t.getId(),
            t.getRoomId(),
            t.getReservationId(),
            t.getAssignedHousekeeperId(),
            t.getStatus(),
            t.getCreatedAt(),
            t.getCompletedAt(),
            version
        );
    }
}
