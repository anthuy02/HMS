package com.hms.domain.port;

import com.hms.domain.model.Voucher;

import java.util.Optional;

/**
 * Port tra cứu cấu hình mã giảm giá theo mã chính xác sau khi trim (Hình 2b, BR-40, OPEN-35).
 */
public interface VoucherRepository {
    Optional<Voucher> findByCode(String code);
}
