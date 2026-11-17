package com.hms.domain.common;

import com.hms.domain.annotation.Requirement;
import java.time.Instant;

/**
 * Khoảng thời gian nửa mở [start, end).
 */
public record TimeInterval(Instant start, Instant end) {
    public TimeInterval {
        if (start.compareTo(end) >= 0) {
            throw new IllegalArgumentException("start phải trước end");
        }
    }

    @Requirement({"BR-60"})
    public boolean overlaps(TimeInterval other) {
        // BR-60: mốc mở [start, end)
        return this.start.isBefore(other.end) && other.start.isBefore(this.end);
    }
}
