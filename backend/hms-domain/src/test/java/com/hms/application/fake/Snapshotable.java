package com.hms.application.fake;

/**
 * Giao diện nội bộ cho phép chụp và khôi phục trạng thái in-memory khi rollback giao dịch (P7P-F02).
 */
public interface Snapshotable {
    Object takeSnapshot();

    void restoreSnapshot(Object snapshot);

    /**
     * Bộ đếm số lần ghi dữ liệu của fake; dùng bởi InMemoryTransactionRunner để phân biệt
     * thay đổi của giao dịch lồng REQUIRES_NEW và giao dịch ngoài (P8P-F03, P8P-F08).
     */
    default long getMutationCount() {
        return 0L;
    }
}
