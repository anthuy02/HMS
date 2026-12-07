package com.hms.domain.port;

import java.math.BigDecimal;

/**
 * Port cổng thanh toán thu và hoàn tiền (Hình 2b, BR-26, BR-84, BR-91).
 */
public interface PaymentGateway {
    GatewayResult charge(String txId, BigDecimal amount);

    GatewayResult refund(String txId, BigDecimal amount);
}
