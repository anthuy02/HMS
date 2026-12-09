package com.hms.domain.model;

import java.math.BigDecimal;

/**
 * Chi tiết dòng dịch vụ trong hóa đơn (DTO thuần túy, 0 nhánh validate).
 */
public record InvoiceLineItem(
    String itemCode,
    String description,
    int quantity,
    BigDecimal unitPrice,
    BigDecimal lineTotal
) {}
