package com.team12.hms.infrastructure.persistence;

import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Giới hạn thời gian chờ khóa hàng của giao dịch hiện tại ({@code SET LOCAL lock_timeout}). Một thao tác chờ khóa
 * {@code room_types} vẫn giữ một kết nối pool chính; nếu chờ vô hạn, nhiều thao tác như vậy có thể làm cạn pool và khiến
 * chính request đang giữ khóa không lấy được kết nối cho bước kế tiếp. Đặt thời hạn nhỏ hơn
 * {@code connection-timeout} của Hikari để bên chờ nhả kết nối trước (và nhận 409 CONCURRENT_CONFLICT, client thử lại)
 * thay vì làm bên giữ khóa hết thời gian chờ kết nối (500).
 */
@Component
public class LockTimeoutSupport {
    private static final long MAX_DEFAULT_MS = 10_000;
    private static final long MIN_MS = 200;

    private final long timeoutMs;

    public LockTimeoutSupport(
            @Value("${spring.datasource.hikari.connection-timeout:30000}") long connectionTimeoutMs,
            @Value("${hms.db.lock-timeout-ms:#{null}}") Long overrideMs) {
        long derived = Math.min(MAX_DEFAULT_MS, connectionTimeoutMs / 2);
        long value = overrideMs != null ? overrideMs : derived;
        if (value < MIN_MS || value >= connectionTimeoutMs) {
            throw new IllegalStateException("hms.db.lock-timeout-ms=" + value + " không hợp lệ: phải trong ["
                    + MIN_MS + ", " + connectionTimeoutMs + ") (nhỏ hơn spring.datasource.hikari.connection-timeout)");
        }
        this.timeoutMs = value;
    }

    public long timeoutMs() {
        return timeoutMs;
    }

    /** Phải gọi trong giao dịch đang hoạt động, ngay trước câu lệnh khóa. */
    public void apply(EntityManager em) {
        em.createNativeQuery("select set_config('lock_timeout', :v, true)")
                .setParameter("v", timeoutMs + "ms")
                .getSingleResult();
    }
}
