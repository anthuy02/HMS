package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.port.IdempotencyStore;
import com.hms.domain.port.PaymentTransactionRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Chặn sửa đơn đặt phòng khi đang có thao tác tiền dở dang (BR-91, OPEN-49).
 *
 * <p>// TODO(OPEN-49): Phản chiếu đúng điều kiện của
 * {@code com.hms.application.IdempotencyGuard#ensureNoOtherPendingPayment} (package-private trong hms-domain)
 * cho các thao tác tăng version đơn ở tầng ứng dụng (sửa khách, gán phòng, bỏ gán phòng).
 */
@Component
public class PendingPaymentGuard {

    private final PaymentTransactionRepository paymentTxRepo;
    private final IdempotencyStore idempotencyStore;

    public PendingPaymentGuard(PaymentTransactionRepository paymentTxRepo,
                               IdempotencyStore idempotencyStore) {
        this.paymentTxRepo = Objects.requireNonNull(paymentTxRepo, "PaymentTransactionRepository không được null");
        this.idempotencyStore = Objects.requireNonNull(idempotencyStore, "IdempotencyStore không được null");
    }

    /**
     * // TODO(OPEN-49): Phản chiếu {@code IdempotencyGuard#ensureNoOtherPendingPayment}.
     * Từ chối 409 nếu tồn tại giao dịch SUCCEEDED của đơn gắn với Idempotency-Key đang pending.
     */
    public void ensureNone(UUID reservationId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        List<PaymentTransaction> succeeded = paymentTxRepo.findSucceededByReservationId(reservationId);
        for (PaymentTransaction tx : succeeded) {
            if (idempotencyStore.isPending(tx.getIdempotencyKey())) {
                throw new ConflictException(
                        ErrorCode.INVALID_OPERATION_STATE,
                        "Đơn đang có giao dịch tiền chưa hoàn tất; hãy thử lại thao tác đó trước"
                );
            }
        }
    }
}
