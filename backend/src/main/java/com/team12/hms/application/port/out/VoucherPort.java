package com.team12.hms.application.port.out;

import com.hms.domain.model.Voucher;

import java.util.List;
import java.util.Optional;

public interface VoucherPort {
    List<Voucher> findAllOrdered();
    Optional<Voucher> findByCode(String code);
    boolean existsByCode(String code);
    Voucher create(Voucher voucher);
    Voucher update(Voucher voucher);
}
