package com.team12.hms.infrastructure.domainport;

import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.PaymentGateway;

import java.math.BigDecimal;

/**
 * Cổng thanh toán giả lập (sandbox) luôn thành công, dùng khi chưa tích hợp cổng thật (BR-26, BR-84).
 * Được khai báo bằng {@code @ConditionalOnMissingBean} trong {@code DomainWiringConfig}.
 */
public class SimulatedPaymentGateway implements PaymentGateway {
    @Override
    public GatewayResult charge(String txId, BigDecimal amount) {
        return new GatewayResult(true, txId, null);
    }

    @Override
    public GatewayResult refund(String txId, BigDecimal amount) {
        return new GatewayResult(true, txId, null);
    }
}
