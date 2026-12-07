package com.hms.application.fake;

import com.hms.domain.model.Voucher;
import com.hms.domain.port.VoucherRepository;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Fake VoucherRepository tra cứu so khớp chính xác theo mã voucher (OPEN-35).
 */
public final class InMemoryVoucherRepository implements VoucherRepository, Snapshotable {

    private final Map<String, Voucher> store = new LinkedHashMap<>();

    public void seed(Voucher voucher) {
        store.put(voucher.getCode(), voucher);
    }

    public void remove(String code) {
        store.remove(code);
    }

    @Override
    public Optional<Voucher> findByCode(String code) {
        return Optional.ofNullable(store.get(code));
    }

    @Override
    public Object takeSnapshot() {
        return new LinkedHashMap<>(store);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        store.clear();
        store.putAll((Map<String, Voucher>) snapshot);
    }
}
