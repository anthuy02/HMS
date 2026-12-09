package com.hms.application.fake;

import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.port.ServiceChargeRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fake ServiceChargeRepository (ServiceChargeLine bất biến nên sao chép nông Map khi snapshot/rollback).
 */
public final class InMemoryServiceChargeRepository implements ServiceChargeRepository, Snapshotable {

    private final Map<UUID, ServiceChargeLine> store = new LinkedHashMap<>();
    private long mutationCount = 0L;

    public void seed(ServiceChargeLine line) {
        store.put(line.getId(), line);
        mutationCount++;
    }

    @Override
    public long getMutationCount() {
        return mutationCount;
    }

    @Override
    public List<ServiceChargeLine> findByReservationId(UUID reservationId) {
        List<ServiceChargeLine> result = new ArrayList<>();
        for (ServiceChargeLine line : store.values()) {
            if (line.getReservationId().equals(reservationId)) {
                result.add(line);
            }
        }
        return result;
    }

    @Override
    public Object takeSnapshot() {
        return new LinkedHashMap<>(store);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        store.clear();
        store.putAll((Map<UUID, ServiceChargeLine>) snapshot);
    }
}
