package com.hms.domain.service;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.model.Invoice;
import com.hms.domain.model.InvoiceDraft;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReportCalculatorTest {

    private final ReportCalculator calculator = new ReportCalculator();

    private static final Instant ISSUED_AT =
        ZonedDateTime.of(2026, 10, 15, 12, 0, 0, 0, BusinessZone.ZONE).toInstant();

    private static Invoice invoiceWithTotal(long totalAmount) {
        InvoiceDraft draft = new InvoiceDraft(
            UUID.randomUUID(),
            BigDecimal.valueOf(totalAmount),
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
            BigDecimal.ZERO, BigDecimal.valueOf(totalAmount), BigDecimal.ZERO, BigDecimal.ZERO,
            BigDecimal.valueOf(totalAmount), BigDecimal.ZERO, BigDecimal.valueOf(totalAmount),
            BigDecimal.ZERO, BigDecimal.valueOf(totalAmount)
        );
        return Invoice.issueFrom(UUID.randomUUID(), draft, UUID.randomUUID(), ISSUED_AT);
    }

    private static void assertRateEquals(String expectedPlain, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expectedPlain).compareTo(actual));
        assertEquals(expectedPlain, actual.toPlainString());
    }

    @Test
    @DisplayName("BR-123: validateReportPeriod biên 1 ngày, 366/367 ngày, năm nhuận 29/02/2028, from > to, null")
    void validateReportPeriod_boundaries() {
        // from = to (1 ngày) -> hợp lệ
        assertDoesNotThrow(() -> calculator.validateReportPeriod(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 15)));

        // 366 ngày cả hai đầu (2026-01-01 đến 2027-01-01) -> hợp lệ; 367 ngày -> 400
        assertDoesNotThrow(() -> calculator.validateReportPeriod(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1)));
        InvalidConfigException ex367 = assertThrows(InvalidConfigException.class,
            () -> calculator.validateReportPeriod(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 2)));
        assertEquals(ErrorCode.INVALID_REPORT_PERIOD, ex367.getErrorCode());

        // Năm nhuận 2028 qua 29/02/2028: 2028-01-01 đến 2028-12-31 = 366 ngày -> hợp lệ; đến 2029-01-01 = 367 -> 400
        assertDoesNotThrow(() -> calculator.validateReportPeriod(LocalDate.of(2028, 1, 1), LocalDate.of(2028, 12, 31)));
        InvalidConfigException exLeap367 = assertThrows(InvalidConfigException.class,
            () -> calculator.validateReportPeriod(LocalDate.of(2028, 1, 1), LocalDate.of(2029, 1, 1)));
        assertEquals(ErrorCode.INVALID_REPORT_PERIOD, exLeap367.getErrorCode());

        // from sau to -> 400
        InvalidConfigException exAfter = assertThrows(InvalidConfigException.class,
            () -> calculator.validateReportPeriod(LocalDate.of(2026, 10, 16), LocalDate.of(2026, 10, 15)));
        assertEquals(ErrorCode.INVALID_REPORT_PERIOD, exAfter.getErrorCode());

        // null từng tham số -> 400
        InvalidConfigException exNullFrom = assertThrows(InvalidConfigException.class,
            () -> calculator.validateReportPeriod(null, LocalDate.of(2026, 10, 15)));
        assertEquals(ErrorCode.INVALID_REPORT_PERIOD, exNullFrom.getErrorCode());

        InvalidConfigException exNullTo = assertThrows(InvalidConfigException.class,
            () -> calculator.validateReportPeriod(LocalDate.of(2026, 10, 15), null));
        assertEquals(ErrorCode.INVALID_REPORT_PERIOD, exNullTo.getErrorCode());
    }

    @Test
    @DisplayName("BR-121 (P5-P03): calcCancellationRatePercent HALF_UP scale 1 (assert toPlainString), chia 0, cancelled > created và âm")
    void calcCancellationRatePercent_boundaries() {
        assertRateEquals("0.0", calculator.calcCancellationRatePercent(0, 0));
        assertRateEquals("33.3", calculator.calcCancellationRatePercent(1, 3));
        assertRateEquals("66.7", calculator.calcCancellationRatePercent(2, 3));
        assertRateEquals("6.3", calculator.calcCancellationRatePercent(1, 16));
        assertRateEquals("16.7", calculator.calcCancellationRatePercent(1, 6));
        assertRateEquals("0.0", calculator.calcCancellationRatePercent(0, 5));
        assertRateEquals("150.0", calculator.calcCancellationRatePercent(3, 2));

        InvalidConfigException exNegCancel = assertThrows(InvalidConfigException.class,
            () -> calculator.calcCancellationRatePercent(-1, 5));
        assertEquals(ErrorCode.INVALID_REPORT_PERIOD, exNegCancel.getErrorCode());

        InvalidConfigException exNegCreated = assertThrows(InvalidConfigException.class,
            () -> calculator.calcCancellationRatePercent(1, -5));
        assertEquals(ErrorCode.INVALID_REPORT_PERIOD, exNegCreated.getErrorCode());
    }

    @Test
    @DisplayName("BR-122: sumRevenue danh sách rỗng, ví dụ C (total 0) và tổng nhiều hóa đơn A + D")
    void sumRevenue_boundaries() {
        assertEquals(0, BigDecimal.ZERO.compareTo(calculator.sumRevenue(List.of())));
        assertEquals(0, BigDecimal.ZERO.compareTo(calculator.sumRevenue(List.of(invoiceWithTotal(0)))));

        Invoice invA = invoiceWithTotal(4_147_000);
        Invoice invD = invoiceWithTotal(1_425_929);
        assertEquals(0, BigDecimal.valueOf(5_572_929).compareTo(calculator.sumRevenue(List.of(invA, invD))));
    }
}
