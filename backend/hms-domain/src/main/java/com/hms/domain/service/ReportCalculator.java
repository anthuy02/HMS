package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.model.Invoice;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

/**
 * Pure Domain Service tính toán báo cáo và kiểm tra kỳ báo cáo theo BR-121, BR-122, BR-123.
 */
public class ReportCalculator {

    private static final long MAX_REPORT_PERIOD_DAYS = 366L;                            // BR-123
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);                  // BR-121
    private static final int CANCELLATION_RATE_SCALE = 1;                               // BR-121
    private static final RoundingMode CANCELLATION_RATE_ROUNDING = RoundingMode.HALF_UP; // BR-121

    @Requirement({"BR-123"})
    public void validateReportPeriod(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new InvalidConfigException(ErrorCode.INVALID_REPORT_PERIOD, "Tham số kỳ báo cáo from và to là bắt buộc");
        }
        if (from.isAfter(to)) { // BR-123: mốc đóng (from <= to)
            throw new InvalidConfigException(ErrorCode.INVALID_REPORT_PERIOD, "Ngày bắt đầu from không được sau ngày kết thúc to");
        }
        long daysInclusive = ChronoUnit.DAYS.between(from, to) + 1;
        if (daysInclusive > MAX_REPORT_PERIOD_DAYS) { // BR-123: mốc đóng (tối đa 366 ngày tính cả hai đầu)
            throw new InvalidConfigException(ErrorCode.INVALID_REPORT_PERIOD, "Kỳ báo cáo không được vượt quá 366 ngày");
        }
    }

    @Requirement({"BR-121"})
    public BigDecimal calcCancellationRatePercent(int cancelled, int created) {
        if (cancelled < 0 || created < 0) {
            throw new InvalidConfigException(ErrorCode.INVALID_REPORT_PERIOD, "Số lượng đơn hủy và lượt đặt không được âm");
        }
        if (created == 0) { // BR-121, P5-P03: lượt đặt bằng 0 thì tỷ lệ bằng 0.0 (scale 1), không chia cho 0
            return BigDecimal.ZERO.setScale(CANCELLATION_RATE_SCALE);
        }
        // BR-121: đơn hủy / lượt đặt * 100, HALF_UP 1 chữ số thập phân (không chặn cancelled > created)
        return BigDecimal.valueOf(cancelled)
            .multiply(HUNDRED)
            .divide(BigDecimal.valueOf(created), CANCELLATION_RATE_SCALE, CANCELLATION_RATE_ROUNDING);
    }

    @Requirement({"BR-122"})
    public BigDecimal sumRevenue(List<Invoice> invoices) {
        Objects.requireNonNull(invoices, "Danh sách hóa đơn không được null");
        BigDecimal total = BigDecimal.ZERO;
        for (Invoice invoice : invoices) {
            total = total.add(invoice.getTotalAmount());
        }
        return total;
    }
}
