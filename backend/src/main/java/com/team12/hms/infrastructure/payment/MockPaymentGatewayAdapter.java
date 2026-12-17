package com.team12.hms.infrastructure.payment;

import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.PaymentGateway;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Mock adapter cho {@link PaymentGateway} phục vụ phát triển và kiểm thử tích hợp (BR-26, BR-84, BR-91).
 *
 * <p>Thứ tự ưu tiên điều khiển trạng thái trả về:
 * <ol>
 *   <li>Hàng đợi one-shot từ phương thức programmatic ({@code forceNextFailure}, {@code forceNextBehavior}, {@code forceNextSuccess}).</li>
 *   <li>HTTP header {@code X-Mock-Gateway-Behavior} trên request hiện tại (mặc định {@code false}; chỉ bật khi {@code app.payment.mock.allow-header-override=true} ở profile {@code dev}/{@code test}).</li>
 *   <li>Cấu hình mặc định qua property {@code app.payment.mock.*} hoặc {@code setDefaultBehavior(...)}.</li>
 * </ol>
 */
@Component
public class MockPaymentGatewayAdapter implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(MockPaymentGatewayAdapter.class);

    public static final String HEADER_MOCK_BEHAVIOR = "X-Mock-Gateway-Behavior";
    public static final String ERROR_PAYMENT_DECLINED = "PAYMENT_DECLINED";
    public static final String ERROR_GATEWAY_TIMEOUT = "GATEWAY_TIMEOUT";
    public static final String ERROR_GATEWAY_ERROR = "GATEWAY_ERROR";

    public enum MockBehavior {
        SUCCESS,
        DECLINED,
        TIMEOUT,
        GATEWAY_ERROR,
        TIMEOUT_EXCEPTION
    }

    private record OutcomeSpec(MockBehavior behavior, String errorCode) {
        GatewayResult toResult(String operation, String resolvedTxId) {
            return switch (behavior) {
                case SUCCESS -> new GatewayResult(true, resolvedTxId, null);
                case DECLINED -> new GatewayResult(false, resolvedTxId,
                        hasText(errorCode) ? errorCode : ERROR_PAYMENT_DECLINED);
                case TIMEOUT -> new GatewayResult(false, resolvedTxId,
                        hasText(errorCode) ? errorCode : ERROR_GATEWAY_TIMEOUT);
                case GATEWAY_ERROR -> new GatewayResult(false, resolvedTxId,
                        hasText(errorCode) ? errorCode : ERROR_GATEWAY_ERROR);
                case TIMEOUT_EXCEPTION -> {
                    String detail = hasText(errorCode) ? errorCode : null;
                    String resolvedErrorCode = detail != null ? detail : ERROR_GATEWAY_TIMEOUT;
                    log.warn("Mock payment gateway timeout exception: operation={}, txId={}, errorCode={}",
                            operation, resolvedTxId, resolvedErrorCode);
                    throw new PaymentGatewayTimeoutException(resolvedTxId, operation, resolvedErrorCode, detail);
                }
            };
        }
    }

    private final MockBehavior configuredBehavior;
    private final String configuredErrorCode;
    private final long delayMs;
    private final boolean allowHeaderOverride;

    private final Queue<OutcomeSpec> nextOutcomes = new ConcurrentLinkedQueue<>();
    private volatile MockBehavior defaultBehavior;
    private volatile String defaultErrorCode;

    public MockPaymentGatewayAdapter() {
        this("SUCCESS", "", 0L, false);
    }

    @Autowired
    public MockPaymentGatewayAdapter(
            @Value("${app.payment.mock.behavior:SUCCESS}") String configuredBehavior,
            @Value("${app.payment.mock.error-code:}") String configuredErrorCode,
            @Value("${app.payment.mock.delay-ms:0}") long delayMs,
            @Value("${app.payment.mock.allow-header-override:false}") boolean allowHeaderOverride) {
        OutcomeSpec parsed = parseSpec(configuredBehavior, configuredErrorCode);
        this.configuredBehavior = parsed.behavior();
        this.configuredErrorCode = parsed.errorCode();
        this.delayMs = Math.max(0L, delayMs);
        this.allowHeaderOverride = allowHeaderOverride;
        this.defaultBehavior = this.configuredBehavior;
        this.defaultErrorCode = this.configuredErrorCode;
    }

    @Override
    public GatewayResult charge(String txId, BigDecimal amount) {
        return execute("charge", txId);
    }

    @Override
    public GatewayResult refund(String txId, BigDecimal amount) {
        return execute("refund", txId);
    }

    /** Overload tiện ích cho test/caller nội bộ muốn chỉ định trực tiếp thành công hoặc thất bại. */
    public GatewayResult charge(String txId, BigDecimal amount, boolean shouldSucceed) {
        return shouldSucceed ? succeed(txId) : fail(txId, ERROR_PAYMENT_DECLINED);
    }

    /** Overload tiện ích cho test/caller nội bộ muốn chỉ định mã lỗi cụ thể. */
    public GatewayResult charge(String txId, BigDecimal amount, String errorCode) {
        return hasText(errorCode) ? fail(txId, errorCode) : succeed(txId);
    }

    /** Overload tiện ích cho test/caller nội bộ muốn chỉ định trực tiếp hoàn tiền thành công hoặc thất bại. */
    public GatewayResult refund(String txId, BigDecimal amount, boolean shouldSucceed) {
        return shouldSucceed ? succeed(txId) : fail(txId, ERROR_PAYMENT_DECLINED);
    }

    /** Overload tiện ích cho test/caller nội bộ muốn chỉ định mã lỗi hoàn tiền cụ thể. */
    public GatewayResult refund(String txId, BigDecimal amount, String errorCode) {
        return hasText(errorCode) ? fail(txId, errorCode) : succeed(txId);
    }

    public GatewayResult succeed(String txId) {
        return new GatewayResult(true, resolveTxId(txId), null);
    }

    public GatewayResult fail(String txId, String errorCode) {
        return new GatewayResult(false, resolveTxId(txId), hasText(errorCode) ? errorCode : ERROR_PAYMENT_DECLINED);
    }

    /** Ép lần gọi kế tiếp trả về thất bại với mã lỗi mặc định {@code PAYMENT_DECLINED}. */
    public void forceNextFailure() {
        forceNextFailure(ERROR_PAYMENT_DECLINED);
    }

    /** Ép lần gọi kế tiếp trả về thất bại với mã lỗi chỉ định (hỗ trợ {@code PAYMENT_DECLINED}, {@code GATEWAY_TIMEOUT}, {@code GATEWAY_ERROR}, ...). */
    public void forceNextFailure(String errorCode) {
        OutcomeSpec parsed = parseSpec(errorCode, errorCode);
        if (parsed.behavior() == MockBehavior.SUCCESS) {
            nextOutcomes.offer(new OutcomeSpec(MockBehavior.DECLINED, ERROR_PAYMENT_DECLINED));
        } else {
            nextOutcomes.offer(parsed);
        }
    }

    /** Ép lần gọi kế tiếp chạy theo {@link MockBehavior} chỉ định. */
    public void forceNextBehavior(MockBehavior behavior) {
        forceNextBehavior(behavior, null);
    }

    /** Ép lần gọi kế tiếp chạy theo {@link MockBehavior} và mã lỗi tùy chọn. */
    public void forceNextBehavior(MockBehavior behavior, String errorCode) {
        MockBehavior resolved = behavior != null ? behavior : MockBehavior.SUCCESS;
        nextOutcomes.offer(new OutcomeSpec(resolved, trimToNull(errorCode)));
    }

    /** Ép lần gọi kế tiếp thành công (hữu ích khi test retry sau thất bại). */
    public void forceNextSuccess() {
        nextOutcomes.offer(new OutcomeSpec(MockBehavior.SUCCESS, null));
    }

    public void setDefaultBehavior(MockBehavior behavior) {
        this.defaultBehavior = behavior != null ? behavior : MockBehavior.SUCCESS;
    }

    public void setDefaultBehavior(String behaviorSpec) {
        OutcomeSpec parsed = parseSpec(behaviorSpec, null);
        this.defaultBehavior = parsed.behavior();
        this.defaultErrorCode = parsed.errorCode();
    }

    public void setDefaultErrorCode(String errorCode) {
        this.defaultErrorCode = trimToNull(errorCode);
    }

    /** Đưa adapter về trạng thái cấu hình ban đầu và xóa toàn bộ override one-shot. */
    public void reset() {
        nextOutcomes.clear();
        this.defaultBehavior = this.configuredBehavior;
        this.defaultErrorCode = this.configuredErrorCode;
    }

    private GatewayResult execute(String operation, String txId) {
        simulateDelayIfConfigured();
        String resolvedTxId = resolveTxId(txId);

        OutcomeSpec next = nextOutcomes.poll();
        if (next != null) {
            return next.toResult(operation, resolvedTxId);
        }

        if (allowHeaderOverride) {
            Optional<OutcomeSpec> headerOutcome = resolveHeaderOutcome();
            if (headerOutcome.isPresent()) {
                return headerOutcome.get().toResult(operation, resolvedTxId);
            }
        } else {
            logIgnoredHeaderIfPresent(operation, resolvedTxId);
        }

        return new OutcomeSpec(defaultBehavior, defaultErrorCode).toResult(operation, resolvedTxId);
    }

    private void logIgnoredHeaderIfPresent(String operation, String resolvedTxId) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            String headerValue = servletAttrs.getRequest().getHeader(HEADER_MOCK_BEHAVIOR);
            if (hasText(headerValue)) {
                log.warn("Bỏ qua header {} vì app.payment.mock.allow-header-override=false (operation={}, txId={})",
                        HEADER_MOCK_BEHAVIOR, operation, resolvedTxId);
            }
        }
    }

    private Optional<OutcomeSpec> resolveHeaderOutcome() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            HttpServletRequest request = servletAttrs.getRequest();
            String headerValue = request.getHeader(HEADER_MOCK_BEHAVIOR);
            if (hasText(headerValue)) {
                return Optional.of(parseSpec(headerValue, null));
            }
        }
        return Optional.empty();
    }

    private void simulateDelayIfConfigured() {
        if (delayMs <= 0L) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static OutcomeSpec parseSpec(String rawBehavior, String fallbackErrorCode) {
        if (!hasText(rawBehavior)) {
            return new OutcomeSpec(MockBehavior.SUCCESS, trimToNull(fallbackErrorCode));
        }

        String trimmed = rawBehavior.trim();
        String explicitCode = trimToNull(fallbackErrorCode);
        String modeToken = trimmed;

        int colonIdx = trimmed.indexOf(':');
        if (colonIdx > 0) {
            modeToken = trimmed.substring(0, colonIdx).trim();
            String afterColon = trimToNull(trimmed.substring(colonIdx + 1));
            if (afterColon != null) {
                explicitCode = afterColon;
            }
        }

        String normalized = modeToken.toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "SUCCESS", "OK", "SUCCEEDED" -> new OutcomeSpec(MockBehavior.SUCCESS, null);
            case "DECLINED", "REJECT", "REJECTED", "FAIL", "FAILED", "FAILURE", "PAYMENT_DECLINED" ->
                    new OutcomeSpec(MockBehavior.DECLINED, explicitCode != null ? explicitCode : ERROR_PAYMENT_DECLINED);
            case "TIMEOUT", "GATEWAY_TIMEOUT" ->
                    new OutcomeSpec(MockBehavior.TIMEOUT, explicitCode != null ? explicitCode : ERROR_GATEWAY_TIMEOUT);
            case "GATEWAY_ERROR", "ERROR" ->
                    new OutcomeSpec(MockBehavior.GATEWAY_ERROR, explicitCode != null ? explicitCode : ERROR_GATEWAY_ERROR);
            case "EXCEPTION", "TIMEOUT_EXCEPTION", "GATEWAY_EXCEPTION" ->
                    new OutcomeSpec(MockBehavior.TIMEOUT_EXCEPTION, explicitCode);
            default -> new OutcomeSpec(MockBehavior.GATEWAY_ERROR, trimmed);
        };
    }

    private static String resolveTxId(String txId) {
        return hasText(txId) ? txId : "MOCK-TX-" + UUID.randomUUID();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
