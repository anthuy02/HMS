package com.hms.domain.port;

/**
 * Kết quả trả về từ cổng thanh toán (Hình 2b, BR-26, BR-84).
 */
public record GatewayResult(boolean success, String transactionId, String errorCode) {
}
