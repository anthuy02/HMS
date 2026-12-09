package com.hms.application.fake;

import com.hms.domain.model.IdempotencyRecord;
import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyOutcome;
import com.hms.domain.port.IdempotencyStore;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Fake IdempotencyStore cài đúng bảng trạng thái §2.4 (BR-90, BR-91, OPEN-30, P7P-F03, P7P-F12).
 */
public final class InMemoryIdempotencyStore implements IdempotencyStore, Snapshotable {

    public enum EntryState {
        IN_PROGRESS,
        INCOMPLETE,
        COMPLETED
    }

    private record Entry(IdempotencyRecord record, EntryState state) {
    }

    private final Map<String, Entry> entries = new HashMap<>();
    private long mutationCount = 0L;

    public void seedInProgress(String key, String requestHash, Instant lockedTimestamp, Instant createdAt) {
        IdempotencyRecord rec = IdempotencyRecord.create(key, requestHash, 0, null, lockedTimestamp, createdAt);
        entries.put(key, new Entry(rec, EntryState.IN_PROGRESS));
        mutationCount++;
    }

    public EntryState getState(String key) {
        Entry entry = entries.get(key);
        return entry == null ? null : entry.state();
    }

    public IdempotencyRecord getRecord(String key) {
        Entry entry = entries.get(key);
        return entry == null ? null : entry.record();
    }

    @Override
    public IdempotencyCheckResult checkAndLock(String key, String requestHash, Instant lockedTimestamp, Instant now) {
        Entry existing = entries.get(key);
        if (existing == null || existing.record().isExpired(now)) {
            IdempotencyRecord fresh = IdempotencyRecord.create(key, requestHash, 0, null, lockedTimestamp, now);
            entries.put(key, new Entry(fresh, EntryState.IN_PROGRESS));
            mutationCount++;
            return new IdempotencyCheckResult(IdempotencyOutcome.NEW_REQUEST, fresh);
        }

        IdempotencyRecord rec = existing.record();
        if (!rec.getRequestHash().equals(requestHash)) {
            return new IdempotencyCheckResult(IdempotencyOutcome.PAYLOAD_CONFLICT_422, rec);
        }

        if (existing.state() == EntryState.IN_PROGRESS) {
            return new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, rec);
        } else if (existing.state() == EntryState.INCOMPLETE) {
            // Giữ nguyên lockedTimestamp, createdAt và responseBodyJson bước 2 của lần gọi đầu, chuyển lại IN_PROGRESS
            entries.put(key, new Entry(rec, EntryState.IN_PROGRESS));
            mutationCount++;
            return new IdempotencyCheckResult(IdempotencyOutcome.RESUME_INCOMPLETE, rec);
        } else {
            // COMPLETED
            return new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, rec);
        }
    }

    @Override
    public void saveInProgressData(String key, String dataJson) {
        Entry existing = entries.get(key);
        if (existing == null || existing.state() != EntryState.IN_PROGRESS) {
            throw new IllegalStateException("saveInProgressData chỉ hợp lệ khi bản ghi đang ở IN_PROGRESS: " + key);
        }
        IdempotencyRecord prev = existing.record();
        IdempotencyRecord updated = IdempotencyRecord.create(
            prev.getIdempotencyKey(),
            prev.getRequestHash(),
            0,
            dataJson,
            prev.getLockedTimestamp(),
            prev.getCreatedAt()
        );
        entries.put(key, new Entry(updated, EntryState.IN_PROGRESS));
        mutationCount++;
    }

    @Override
    public void saveCompletedResponse(String key, int httpStatus, String responseJson) {
        Entry existing = entries.get(key);
        if (existing == null || existing.state() != EntryState.IN_PROGRESS) {
            throw new IllegalStateException("Chỉ được hoàn tất bản ghi đang ở trạng thái IN_PROGRESS: " + key);
        }
        IdempotencyRecord prev = existing.record();
        IdempotencyRecord completed = IdempotencyRecord.create(
            prev.getIdempotencyKey(),
            prev.getRequestHash(),
            httpStatus,
            responseJson,
            prev.getLockedTimestamp(),
            prev.getCreatedAt()
        );
        entries.put(key, new Entry(completed, EntryState.COMPLETED));
        mutationCount++;
    }

    @Override
    public void markIncomplete(String key) {
        Entry existing = entries.get(key);
        if (existing == null || existing.state() != EntryState.IN_PROGRESS) {
            throw new IllegalStateException("markIncomplete chỉ hợp lệ khi bản ghi đang ở IN_PROGRESS: " + key);
        }
        entries.put(key, new Entry(existing.record(), EntryState.INCOMPLETE));
        mutationCount++;
    }

    @Override
    public boolean isPending(String key) {
        Entry existing = entries.get(key);
        return existing != null && existing.state() != EntryState.COMPLETED;
    }

    @Override
    public boolean hasLiveRecord(String key, Instant now) {
        Entry existing = entries.get(key);
        return existing != null && !existing.record().isExpired(now);
    }

    @Override
    public long getMutationCount() {
        return mutationCount;
    }

    @Override
    public Object takeSnapshot() {
        return new HashMap<>(entries);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        entries.clear();
        entries.putAll((Map<String, Entry>) snapshot);
    }
}
