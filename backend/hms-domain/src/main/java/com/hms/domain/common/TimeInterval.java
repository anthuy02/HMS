package com.hms.domain.common;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import java.time.Instant;

/**
 * Khoảng thời gian nửa mở [start, end).
 */
public record TimeInterval(Instant start, Instant end) {
    public TimeInterval {
        // BR-60: start == end bị từ chối (khoảng nửa mở rỗng)
        if (start.compareTo(end) >= 0) {
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Thời điểm bắt đầu phải trước thời điểm kết thúc");
        }
    }

    @Requirement({"BR-60"})
    public boolean overlaps(TimeInterval other) {
        // BR-60: mốc mở [start, end)
        return this.start.isBefore(other.end) && other.start.isBefore(this.end);
    }
}
