package com.team12.hms.infrastructure.domainport;

import com.hms.domain.port.TransactionRunner;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Ranh giới giao dịch của luồng tạo đơn trên {@link TransactionRunner} của PR #21.
 *
 * <p>Adapter idempotency của PR #21 đòi {@code checkAndLock} chạy trong một giao dịch ngoài (advisory lock gắn với giao
 * dịch đó). Domain lại mở thêm một giao dịch {@code REQUIRES_NEW} để giữ khóa loại phòng, nên mỗi request sẽ giữ thêm
 * một kết nối pool chính. Ở đây lần {@code runInNewTx} ĐẦU TIÊN của domain (giao dịch giữ khóa loại phòng, kiểm tồn,
 * lưu đơn và đánh dấu hoàn tất) tham gia luôn giao dịch ngoài; các giao dịch lồng sau đó (bước 2 và thu cọc, BR-91)
 * vẫn là {@code REQUIRES_NEW} và commit độc lập. Kết quả: tối đa {@value #CONNECTIONS_PER_REQUEST} kết nối pool chính
 * mỗi request (trước là 3).
 *
 * <p>Không implement {@link TransactionRunner} để không trở thành ứng viên autowire cho các service khác.
 */
@Component
public class ReservationTxRunner {
    public static final int CONNECTIONS_PER_REQUEST = 2;

    private final TransactionRunner delegate;
    private final ThreadLocal<Boolean> joinNextNewTx = ThreadLocal.withInitial(() -> false);

    public ReservationTxRunner(TransactionRunner delegate) {
        this.delegate = delegate;
    }

    /** Mở giao dịch ngoài cho cả luồng tạo đơn (từ checkAndLock đến khi đơn và phản hồi hoàn tất được commit). */
    public <T> T runCreate(Supplier<T> action) {
        return delegate.runInCurrentTx(() -> {
            boolean previous = joinNextNewTx.get();
            joinNextNewTx.set(true);
            try {
                return action.get();
            } finally {
                joinNextNewTx.set(previous);
            }
        });
    }

    /** Runner đưa cho {@code ReservationService}. */
    public TransactionRunner forDomain() {
        return new TransactionRunner() {
            @Override
            public <T> T runInNewTx(Supplier<T> action) {
                if (joinNextNewTx.get()) {
                    joinNextNewTx.set(false);
                    return delegate.runInCurrentTx(action);
                }
                return delegate.runInNewTx(action);
            }

            @Override
            public <T> T runInCurrentTx(Supplier<T> action) {
                return delegate.runInCurrentTx(action);
            }
        };
    }
}
