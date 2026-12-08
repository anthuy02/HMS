package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.TimeInterval;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure Domain Service kiểm tra tồn phòng theo từng thời điểm (BR-60, BR-61)
 * và điều kiện giảm nguồn cung khi bảo trì hoặc đổi loại phòng (BR-69).
 */
public class RoomAvailabilityChecker {

    /**
     * Tính số suất phòng còn lại của một loại phòng trên khoảng thời gian yêu cầu (BR-60, BR-61).
     * <p>
     * Kết quả có thể âm khi nhu cầu đã vượt nguồn cung khả dụng; bên gọi coi giá trị {@code <= 0} là hết phòng.
     */
    @Requirement({"BR-60", "BR-61"})
    public int countAvailable(int activeSupply, List<TimeInterval> existingOccupied, TimeInterval requested) {
        Objects.requireNonNull(existingOccupied, "Danh sách khoảng chiếm phòng không được null");
        Objects.requireNonNull(requested, "Khoảng thời gian yêu cầu không được null");

        List<TimeInterval> overlapping = new ArrayList<>();
        for (TimeInterval existing : existingOccupied) {
            if (existing.overlaps(requested)) {
                Instant clippedStart = existing.start().isAfter(requested.start()) ? existing.start() : requested.start();
                Instant clippedEnd = existing.end().isBefore(requested.end()) ? existing.end() : requested.end();
                overlapping.add(new TimeInterval(clippedStart, clippedEnd));
            }
        }
        int maxDemand = maxConcurrentDemand(overlapping);
        return activeSupply - maxDemand; // BR-61: số suất còn lại, âm khi nhu cầu đã vượt nguồn cung
    }

    @Requirement({"BR-60", "BR-61"})
    public boolean isAvailable(int activeSupply, List<TimeInterval> existingOccupied, TimeInterval requested) {
        return countAvailable(activeSupply, existingOccupied, requested) >= 1; // BR-61: mốc đóng (nhu cầu hiện có + 1 <= nguồn cung)
    }

    @Requirement({"BR-61", "BR-69"})
    public boolean canReduceSupply(int newSupply, List<TimeInterval> futureOccupied) {
        Objects.requireNonNull(futureOccupied, "Danh sách khoảng chiếm phòng tương lai không được null");
        int maxDemand = maxConcurrentDemand(futureOccupied);
        return maxDemand <= newSupply; // BR-69: mốc đóng (nguồn cung mới >= nhu cầu tại mọi thời điểm)
    }

    private int maxConcurrentDemand(List<TimeInterval> intervals) {
        int maxDemand = 0;
        for (TimeInterval candidate : intervals) {
            Instant point = candidate.start();
            int count = 0;
            for (TimeInterval other : intervals) {
                // BR-60, BR-61: Khoảng nửa mở [start, end) — mốc đầu đóng, mốc cuối mở
                if (!point.isBefore(other.start()) && point.isBefore(other.end())) {
                    count++;
                }
            }
            if (count > maxDemand) {
                maxDemand = count;
            }
        }
        return maxDemand;
    }
}
