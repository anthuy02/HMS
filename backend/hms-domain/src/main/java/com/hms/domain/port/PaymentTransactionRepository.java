package com.hms.domain.port;

import com.hms.domain.model.PaymentTransaction;

import java.util.Optional;

/**
 * Port lưu trữ giao dịch thanh toán (Hình 2b, BR-26, BR-84, BR-91, OPEN-41).
 */
public interface PaymentTransactionRepository {
    /**
     * Lưu hoặc ghi đè giao dịch thanh toán theo {@code transactionId} (upsert, OPEN-41).
     * Hợp đồng (OPEN-41): mỗi {@code idempotencyKey} có tối đa một dòng với {@code transactionId = "TX-" + idempotencyKey};
     * khi retry sau {@code FAILED}, gọi {@code save} với đối tượng {@code PaymentTransaction} mới cùng {@code transactionId}
     * để ghi đè dòng đó; từ chối nếu tồn tại dòng khác {@code transactionId} nhưng trùng {@code idempotencyKey}.
     */
    PaymentTransaction save(PaymentTransaction tx);

    Optional<PaymentTransaction> findSucceededByKey(String idempotencyKey);
}
