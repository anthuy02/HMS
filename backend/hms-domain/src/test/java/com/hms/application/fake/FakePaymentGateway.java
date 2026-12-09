package com.hms.application.fake;

import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.PaymentGateway;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * Fake PaymentGateway hỗ trợ chèn lỗi theo lần gọi và đếm số lần charge / refund (BR-26, BR-84, BR-91).
 */
public final class FakePaymentGateway implements PaymentGateway {

    private int chargeCount = 0;
    private int refundCount = 0;
    private int totalCallCount = 0;
    private String nextChargeFailCode = null;
    private String nextRefundFailCode = null;
    private Runnable beforeNextCallHook = null;
    private final Map<Integer, String> failOnCallMap = new HashMap<>();

    public void setBeforeNextCallHook(Runnable hook) {
        this.beforeNextCallHook = hook;
    }

    public void failNextCharge(String errorCode) {
        this.nextChargeFailCode = errorCode;
    }

    public void failNextRefund(String errorCode) {
        this.nextRefundFailCode = errorCode;
    }

    public void failOnCall(int callNumber, String errorCode) {
        this.failOnCallMap.put(Integer.valueOf(callNumber), errorCode);
    }

    public void clearFaults() {
        this.nextChargeFailCode = null;
        this.nextRefundFailCode = null;
        this.beforeNextCallHook = null;
        this.failOnCallMap.clear();
    }

    public int getChargeCount() {
        return chargeCount;
    }

    public int getRefundCount() {
        return refundCount;
    }

    @Override
    public GatewayResult charge(String txId, BigDecimal amount) {
        runBeforeHookIfPresent();
        chargeCount++;
        totalCallCount++;
        String scheduledError = failOnCallMap.remove(Integer.valueOf(totalCallCount));
        if (scheduledError != null) {
            return new GatewayResult(false, txId, scheduledError);
        }
        if (nextChargeFailCode != null) {
            String err = nextChargeFailCode;
            nextChargeFailCode = null;
            return new GatewayResult(false, txId, err);
        }
        return new GatewayResult(true, txId, null);
    }

    @Override
    public GatewayResult refund(String txId, BigDecimal amount) {
        runBeforeHookIfPresent();
        refundCount++;
        totalCallCount++;
        String scheduledError = failOnCallMap.remove(Integer.valueOf(totalCallCount));
        if (scheduledError != null) {
            return new GatewayResult(false, txId, scheduledError);
        }
        if (nextRefundFailCode != null) {
            String err = nextRefundFailCode;
            nextRefundFailCode = null;
            return new GatewayResult(false, txId, err);
        }
        return new GatewayResult(true, txId, null);
    }

    private void runBeforeHookIfPresent() {
        if (beforeNextCallHook != null) {
            Runnable hook = beforeNextCallHook;
            beforeNextCallHook = null;
            hook.run();
        }
    }
}
