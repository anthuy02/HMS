package com.hms.application.fake;

/**
 * Giao diện nội bộ cho phép chụp và khôi phục trạng thái in-memory khi rollback giao dịch (P7P-F02).
 */
public interface Snapshotable {
    Object takeSnapshot();

    void restoreSnapshot(Object snapshot);
}
