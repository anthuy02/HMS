package com.hms.domain.port;

import java.util.function.Supplier;

/**
 * Port điều phối ranh giới giao dịch lưu trữ (Hình 2b, BR-91, OPEN-46).
 */
public interface TransactionRunner {
    /**
     * Luôn mở một giao dịch độc lập mới (tương đương {@code Propagation.REQUIRES_NEW} ở Bước 6).
     * Khi được gọi lồng bên trong một giao dịch ngoài đang chạy, thay đổi đã commit trong giao dịch lồng
     * không bị rollback khi giao dịch ngoài rollback.
     */
    <T> T runInNewTx(Supplier<T> action);

    <T> T runInCurrentTx(Supplier<T> action);
}
