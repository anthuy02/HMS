package com.hms.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Bản thảo hóa đơn chứa kết quả tính toán 11 bước của BR-50 (DTO thuần túy, 0 nhánh validate).
 */
public record InvoiceDraft(
    UUID reservationId,
    BigDecimal roomCharge,
    BigDecimal holidaySurcharge,
    BigDecimal earlyCheckInSurcharge,
    BigDecimal lateCheckOutSurcharge,
    BigDecimal extraAdultSurcharge,
    BigDecimal extraChildSurcharge,
    BigDecimal discount,
    BigDecimal serviceFeeBase,
    BigDecimal serviceFee,
    BigDecimal extraServicesTotal,
    BigDecimal taxableAmount,
    BigDecimal vatAmount,
    BigDecimal totalAmount,
    BigDecimal depositPaid,
    BigDecimal amountDue
) {}
