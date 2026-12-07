package com.hms.domain.port;

import java.util.function.Supplier;

/**
 * Port điều phối ranh giới giao dịch lưu trữ (Hình 2b, BR-91).
 */
public interface TransactionRunner {
    <T> T runInNewTx(Supplier<T> action);

    <T> T runInCurrentTx(Supplier<T> action);
}
