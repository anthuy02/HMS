package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Giới hạn số request tạo đơn chạy đồng thời để chúng không thể làm cạn pool kết nối.
 *
 * <p>Mỗi request tạo đơn giữ tối đa {@value #CONNECTIONS_PER_REQUEST} kết nối của pool chính cùng lúc: giao dịch ngoài
 * (giữ advisory lock idempotency của PR #21), giao dịch REQUIRES_NEW giữ khóa loại phòng, và thêm một giao dịch
 * REQUIRES_NEW của bước 2 hoặc bước thu cọc (BR-91). Việc ghi {@code idempotency_records} đi qua pool phụ của PR #21
 * nên không tính vào pool chính. Nếu số request đồng thời {@code >= poolSize / 3} thì mọi thread có thể giữ vài kết nối
 * rồi cùng chờ kết nối tiếp theo (hold-and-wait). Với tối đa {@code poolSize / 3} request đồng thời luôn có request lấy đủ
 * kết nối. Request vượt giới hạn xếp hàng trước khi chạm CSDL; chờ quá thời hạn thì trả 409 để client retry an toàn
 * với cùng Idempotency-Key.
 *
 * <p>Giới hạn: chỉ bảo vệ luồng tạo đơn; thao tác khác dùng chung pool (ví dụ cập nhật loại phòng) có thể chiếm
 * kết nối trong lúc chờ khóa loại phòng (xem báo cáo PR #19).
 */
public class ReservationCreateGate {
    private final Semaphore permits;
    private final long waitMillis;

    public ReservationCreateGate(int maxConcurrent, long waitMillis) {
        this.permits = new Semaphore(Math.max(1, maxConcurrent), true);
        this.waitMillis = waitMillis;
    }

    /** Dùng cho test đơn vị không có pool kết nối thật. */
    public static ReservationCreateGate unlimited() {
        return new ReservationCreateGate(Integer.MAX_VALUE / 2, 0);
    }

    /** Kết nối pool chính một request tạo đơn giữ cùng lúc: giao dịch ngoài (advisory lock) + khóa loại phòng + bước 2/thu cọc. */
    public static final int CONNECTIONS_PER_REQUEST = 3;

    /** Pool nhỏ hơn mức này không thể phục vụ ngay cả 1 request. */
    public static final int MIN_POOL_SIZE = CONNECTIONS_PER_REQUEST;

    /**
     * Tạo cổng từ cấu hình, fail-fast khi cấu hình không an toàn thay vì để request đầu tiên treo đến hết timeout.
     *
     * @param overrideOrNull giá trị {@code hms.reservation.create-max-concurrency}; null = dùng mức an toàn theo pool
     * @throws IllegalStateException pool < 2, hoặc override < 1, hoặc override vượt {@link #safeConcurrency(int)}
     */
    public static ReservationCreateGate forPool(int poolSize, long waitMillis, Integer overrideOrNull) {
        if (poolSize < MIN_POOL_SIZE) {
            throw new IllegalStateException("spring.datasource.hikari.maximum-pool-size=" + poolSize
                    + " quá nhỏ: một request tạo đơn cần tối đa " + CONNECTIONS_PER_REQUEST + " kết nối cùng lúc (BR-91)");
        }
        int safe = safeConcurrency(poolSize);
        if (overrideOrNull == null) {
            return new ReservationCreateGate(safe, waitMillis);
        }
        int override = overrideOrNull;
        if (override < 1 || override > safe) {
            throw new IllegalStateException("hms.reservation.create-max-concurrency=" + override
                    + " không hợp lệ: phải trong [1, " + safe + "] với pool " + poolSize
                    + " (mỗi request giữ tối đa " + CONNECTIONS_PER_REQUEST + " kết nối)");
        }
        return new ReservationCreateGate(override, waitMillis);
    }

    /** Số request tối đa an toàn cho pool {@code poolSize}: mỗi request tối đa {@value #CONNECTIONS_PER_REQUEST} kết nối. */
    public static int safeConcurrency(int poolSize) {
        return Math.max(1, poolSize / CONNECTIONS_PER_REQUEST);
    }

    public <T> T run(Supplier<T> action) {
        boolean acquired;
        try {
            acquired = permits.tryAcquire(waitMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConflictException(ErrorCode.CONCURRENT_CONFLICT, "Yêu cầu tạo đơn bị gián đoạn khi chờ xử lý");
        }
        if (!acquired) {
            throw new ConflictException(ErrorCode.CONCURRENT_CONFLICT,
                    "Hệ thống đang xử lý quá nhiều yêu cầu tạo đơn, vui lòng thử lại với cùng Idempotency-Key");
        }
        try {
            return action.get();
        } finally {
            permits.release();
        }
    }
}
