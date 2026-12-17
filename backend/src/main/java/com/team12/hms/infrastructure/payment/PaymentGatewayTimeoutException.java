package com.team12.hms.infrastructure.payment;

/**
 * Exception ném ra khi cổng thanh toán gặp timeout ở mức giao tiếp/kết nối.
 * Timeout chưa đủ căn cứ để kết luận giao dịch phía gateway đã thất bại,
 * nên cần giữ bản ghi để đối soát/tra cứu trạng thái trước khi thu lại.
 */
public class PaymentGatewayTimeoutException extends RuntimeException {

    private final String txId;
    private final String operation;
    private final String errorCode;

    public PaymentGatewayTimeoutException(String txId, String operation, String errorCode, String detail) {
        super(buildMessage(txId, operation, detail));
        this.txId = txId;
        this.operation = operation;
        this.errorCode = errorCode;
    }

    public String getTxId() {
        return txId;
    }

    public String getOperation() {
        return operation;
    }

    public String getErrorCode() {
        return errorCode;
    }

    private static String buildMessage(String txId, String operation, String detail) {
        String opLabel = (operation == null || operation.isBlank()) ? "unknown" : operation;
        String txLabel = (txId == null || txId.isBlank()) ? "N/A" : txId;
        String base = "Giao dịch qua cổng thanh toán bị timeout (operation=" + opLabel + ", txId=" + txLabel + ")";
        if (detail != null && !detail.isBlank()) {
            base += ": " + detail;
        }
        return base + ". Chưa đủ căn cứ kết luận phía gateway đã thất bại, cần đối soát và tra cứu lại trạng thái giao dịch trước khi thu lại.";
    }
}
