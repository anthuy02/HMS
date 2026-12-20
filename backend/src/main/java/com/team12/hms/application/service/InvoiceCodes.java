package com.team12.hms.application.service;

import java.util.UUID;

/** Mã hiển thị ổn định cho hóa đơn khi CSDL không có cột invoice_number. */
public final class InvoiceCodes {
    private InvoiceCodes() {}

    public static String of(UUID invoiceId) {
        return "INV-" + invoiceId.toString().toUpperCase(java.util.Locale.ROOT);
    }
}
