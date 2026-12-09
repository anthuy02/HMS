package com.hms.domain.port;

import com.hms.domain.model.PaymentTransaction;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port lưu trữ giao dịch thanh toán (Hình 2b, BR-26, BR-84, BR-91, OPEN-41, OPEN-49, OPEN-50).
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

    /**
     * Tìm giao dịch thanh toán theo {@code idempotencyKey} ở mọi trạng thái ({@code SUCCEEDED} hoặc {@code FAILED},
     * phục vụ kiểm khớp thao tác theo OPEN-50 và ghi đè theo OPEN-41).
     */
    Optional<PaymentTransaction> findByKey(String idempotencyKey);

    /**
     * Trả về mọi giao dịch thanh toán ở trạng thái {@code SUCCEEDED} gắn với đơn {@code reservationId}
     * (phục vụ kiểm thao tác tiền dở dang theo OPEN-49, bao hàm OPEN-44).
     */
    List<PaymentTransaction> findSucceededByReservationId(UUID reservationId);
}
