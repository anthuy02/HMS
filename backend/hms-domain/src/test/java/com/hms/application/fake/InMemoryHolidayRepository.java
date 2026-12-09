package com.hms.application.fake;

import com.hms.domain.model.Holiday;
import com.hms.domain.port.HolidayRepository;

import java.time.MonthDay;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fake HolidayRepository lưu danh sách ngày lễ dương lịch (BR-33).
 */
public final class InMemoryHolidayRepository implements HolidayRepository, Snapshotable {

    private final Map<MonthDay, Holiday> store = new LinkedHashMap<>();
    private long mutationCount = 0L;

    public void seed(Holiday holiday) {
        store.put(holiday.getMonthDay(), holiday);
        mutationCount++;
    }

    @Override
    public long getMutationCount() {
        return mutationCount;
    }

    @Override
    public List<Holiday> findAll() {
        return new ArrayList<>(store.values());
    }

    @Override
    public Object takeSnapshot() {
        return new LinkedHashMap<>(store);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        store.clear();
        store.putAll((Map<MonthDay, Holiday>) snapshot);
    }
}
