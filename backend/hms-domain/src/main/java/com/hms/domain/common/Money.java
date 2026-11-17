package com.hms.domain.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Lớp tiện ích xử lý tiền tệ trong hệ thống (VNĐ, scale 0).
 */
public final class Money {
    public static final BigDecimal ZERO = BigDecimal.ZERO;

    /**
     * BR-50: Helper làm tròn duy nhất - HALF_UP về 1 VNĐ (scale 0).
     *
     * HỢP ĐỒNG THIẾT KẾ:
     * - Hàm tính toán thuần 0 nhánh (không có nhánh null-check để tránh tạo nhánh chết cho JaCoCo).
     * - null KHÔNG phải là đầu vào hợp lệ của hàm này; truyền null sẽ ném {@link NullPointerException} theo đúng thiết kế.
     *
     * @param amount số tiền cần làm tròn (bắt buộc khác null)
     * @return số tiền đã làm tròn HALF_UP về scale 0
     * @throws NullPointerException nếu amount là null
     */
    public static BigDecimal round(BigDecimal amount) {
        return amount.setScale(0, RoundingMode.HALF_UP);
    }

    /**
     * Kiểm tra số tiền có phải là số nguyên VNĐ (scale sau khi bỏ số 0 đuôi <= 0).
     * Truyền null sẽ ném NullPointerException theo đúng thiết kế thuần khiết.
     */
    public static boolean isWholeVnd(BigDecimal amount) {
        return amount.stripTrailingZeros().scale() <= 0;
    }

    /**
     * Kiểm tra tỷ lệ phần trăm có tối đa maxDecimals chữ số thập phân.
     * Truyền null sẽ ném NullPointerException theo đúng thiết kế thuần khiết.
     */
    public static boolean hasAtMostDecimals(BigDecimal value, int maxDecimals) {
        return value.stripTrailingZeros().scale() <= maxDecimals;
    }

    private Money() {}
}
