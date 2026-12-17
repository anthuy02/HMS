package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Giới hạn số request tạo đơn chạy đồng thời để chúng không thể làm cạn pool kết nối.
 *
 * <p>Mỗi request tạo đơn giữ tối đa 2 kết nối cùng lúc (giao dịch ngoài giữ khóa loại phòng cộng một giao dịch
 * REQUIRES_NEW của bước 2 hoặc bước thu cọc, vì hms-domain yêu cầu các bước đó commit độc lập, BR-91). Nếu số request
 * đồng thời {@code >= poolSize} thì mọi thread có thể giữ kết nối thứ nhất và cùng chờ kết nối thứ hai. Với tối đa
 * {@code poolSize / 2} request đồng thời, ít nhất một request luôn lấy đủ 2 kết nối nên không có hold-and-wait vòng
 * tròn. Request vượt giới hạn xếp hàng trước khi chạm CSDL (chưa giữ kết nối nào); hết thời gian chờ thì trả 409
 * để client retry an toàn với cùng Idempotency-Key.
 *
 * <p>Giới hạn: chỉ bảo vệ luồng tạo đơn. Hủy/đổi lịch/check-out cũng giữ 2 kết nối nhưng chưa được nối vào API ở PR
 * này; khi nối cần đi qua cùng cổng (hoặc tăng đồng bộ pool). Nếu PR #21 gộp lại cách bọc giao dịch của domain để mỗi
 * request chỉ giữ 1 kết nối thì cổng này có thể bỏ.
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

    /** Mỗi request tạo đơn cần tối đa 2 kết nối cùng lúc nên pool nhỏ hơn mức này không thể phục vụ ngay cả 1 request. */
    public static final int MIN_POOL_SIZE = 2;

    /**
     * Tạo cổng từ cấu hình, fail-fast khi cấu hình không an toàn thay vì để request đầu tiên treo đến hết timeout.
     *
     * @param overrideOrNull giá trị {@code hms.reservation.create-max-concurrency}; null = dùng mức an toàn theo pool
     * @throws IllegalStateException pool < 2, hoặc override < 1, hoặc override vượt {@link #safeConcurrency(int)}
     */
    public static ReservationCreateGate forPool(int poolSize, long waitMillis, Integer overrideOrNull) {
        if (poolSize < MIN_POOL_SIZE) {
            throw new IllegalStateException("spring.datasource.hikari.maximum-pool-size=" + poolSize
                    + " quá nhỏ: một request tạo đơn cần tối đa " + MIN_POOL_SIZE + " kết nối cùng lúc (BR-91)");
        }
        int safe = safeConcurrency(poolSize);
        if (overrideOrNull == null) {
            return new ReservationCreateGate(safe, waitMillis);
        }
        int override = overrideOrNull;
        if (override < 1 || override > safe) {
            throw new IllegalStateException("hms.reservation.create-max-concurrency=" + override
                    + " không hợp lệ: phải trong [1, " + safe + "] với pool " + poolSize
                    + " (mỗi request giữ tối đa 2 kết nối)");
        }
        return new ReservationCreateGate(override, waitMillis);
    }

    /** Số request tối đa an toàn cho pool {@code poolSize}: mỗi request tối đa 2 kết nối. */
    public static int safeConcurrency(int poolSize) {
        return Math.max(1, poolSize / 2);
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
