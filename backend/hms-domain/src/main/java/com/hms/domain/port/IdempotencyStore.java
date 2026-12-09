package com.hms.domain.port;

import java.time.Instant;

/**
 * Port quản lý khóa và kết quả Idempotency-Key (Hình 2b, BR-90, BR-91, OPEN-30).
 */
public interface IdempotencyStore {
    /**
     * Kiểm tra và khóa bản ghi theo {@code key} và {@code requestHash}.
     * Nếu bản ghi cũ đã hết hạn 24 giờ ({@code isExpired(now) == true}, OPEN-30), ghi đè bản ghi mới
     * ở trạng thái {@code IN_PROGRESS} và trả về {@code NEW_REQUEST}.
     */
    IdempotencyCheckResult checkAndLock(String key, String requestHash, Instant lockedTimestamp, Instant now);

    /**
     * Lưu dữ liệu tính toán bước (2) vào {@code response_body_json} trong khi bản ghi đang ở trạng thái
     * {@code IN_PROGRESS} ({@code response_status} vẫn là 0 / NULL ở CSDL v2, OPEN-45).
     * Hợp đồng (P8P-F05): chỉ hợp lệ khi bản ghi của {@code key} tồn tại và đang ở trạng thái {@code IN_PROGRESS};
     * gọi ở trạng thái khác sẽ ném {@link IllegalStateException}. Giữ nguyên {@code requestHash},
     * {@code responseStatus = 0}, {@code lockedTimestamp}, {@code createdAt} và trạng thái {@code IN_PROGRESS}.
     * Lời gọi luôn commit độc lập với giao dịch ngoài đang chạy (adapter Bước 6 cài bằng REQUIRES_NEW hoặc tự commit).
     */
    void saveInProgressData(String key, String dataJson);

    /**
     * Ghi nhận kết quả hoàn tất của thao tác và chuyển bản ghi từ {@code IN_PROGRESS} sang {@code COMPLETED}.
     */
    void saveCompletedResponse(String key, int httpStatus, String responseJson);

    /**
     * Đánh dấu lần thực thi hiện tại bị lỗi chưa hoàn tất, chuyển bản ghi từ {@code IN_PROGRESS} sang {@code INCOMPLETE}
     * (giữ nguyên {@code lockedTimestamp} và {@code createdAt} để retry nhận {@code RESUME_INCOMPLETE}).
     * Hợp đồng bắt buộc (P7P-F12): chỉ hợp lệ khi bản ghi của {@code key} đang ở trạng thái {@code IN_PROGRESS};
     * gọi ở trạng thái khác sẽ ném {@link IllegalStateException}.
     */
    void markIncomplete(String key);

    /**
     * Kiểm tra bản ghi idempotency của {@code key} có đang tồn tại và chưa hoàn tất ({@code IN_PROGRESS}
     * hoặc {@code INCOMPLETE}, tức {@code response_status IS NULL} ở CSDL v2, không xét hết hạn 24 giờ) hay không (OPEN-49, P9P-F07).
     * Hợp đồng: trả {@code false} nếu không có bản ghi hoặc bản ghi đã {@code COMPLETED}, để adapter Bước 6
     * được phép dọn bản ghi idempotency cũ mà không làm chặn vĩnh viễn các thao tác tiền của đơn.
     */
    boolean isPending(String key);

    /**
     * Kiểm tra {@code key} có bản ghi idempotency còn hiệu lực tại thời điểm {@code now} hay không
     * (tồn tại và {@code !record.isExpired(now)}, OPEN-30, OPEN-50, P9P-F01).
     */
    boolean hasLiveRecord(String key, Instant now);
}
