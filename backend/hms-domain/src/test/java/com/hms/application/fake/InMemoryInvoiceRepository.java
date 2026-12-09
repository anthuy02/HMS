package com.hms.application.fake;

import com.hms.domain.model.Invoice;
import com.hms.domain.port.InvoiceRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fake InvoiceRepository (Invoice bất biến nên sao chép nông Map khi snapshot/rollback, P7P-F02).
 */
public final class InMemoryInvoiceRepository implements InvoiceRepository, Snapshotable {

    private final Map<UUID, Invoice> store = new LinkedHashMap<>();
    private boolean failNextSave = false;
    private long mutationCount = 0L;

    public void failOnNextSave() {
        this.failNextSave = true;
    }

    public void seed(Invoice invoice) {
        store.put(invoice.getId(), invoice);
        mutationCount++;
    }

    public int count() {
        return store.size();
    }

    public Optional<Invoice> findById(UUID invoiceId) {
        return Optional.ofNullable(store.get(invoiceId));
    }

    public List<Invoice> findAll() {
        return new ArrayList<>(store.values());
    }

    @Override
    public Optional<Invoice> findByReservationId(UUID reservationId) {
        for (Invoice inv : store.values()) {
            if (inv.getReservationId().equals(reservationId)) {
                return Optional.of(inv);
            }
        }
        return Optional.empty();
    }

    @Override
    public Invoice save(Invoice invoice) {
        if (failNextSave) {
            failNextSave = false;
            throw new IllegalStateException("Mô phỏng lỗi lưu Invoice");
        }
        store.put(invoice.getId(), invoice);
        mutationCount++;
        return invoice;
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
        store.putAll((Map<UUID, Invoice>) snapshot);
    }
}
