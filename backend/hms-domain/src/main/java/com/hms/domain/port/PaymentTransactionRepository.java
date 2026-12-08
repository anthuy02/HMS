package com.hms.domain.port;

import com.hms.domain.model.PaymentTransaction;

import java.util.Optional;
import java.util.UUID;

/**
 * Port lưu trữ giao dịch thanh toán (Hình 2b, BR-26, BR-84, BR-91, OPEN-41, OPEN-44).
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
     * Tìm giao dịch check-out ({@code CHECKOUT_CHARGE} hoặc {@code CHECKOUT_REFUND}) ở trạng thái
     * {@code SUCCEEDED} và chưa gắn hóa đơn ({@code invoiceId == null}) của đơn {@code reservationId} (OPEN-44).
     *
     * @return giao dịch khớp nếu có; {@code Optional.empty()} nếu không có.
     */
    Optional<PaymentTransaction> findSucceededCheckoutWithoutInvoice(UUID reservationId);
}
