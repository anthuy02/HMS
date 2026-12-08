package com.hms.domain.port;

import com.hms.domain.model.CleaningTask;

/**
 * Port lưu trữ nhiệm vụ dọn phòng tạo khi check-out (Hình 2b, BR-111).
 */
public interface CleaningTaskRepository {
    CleaningTask saveWithVersion(CleaningTask task);
}
