package com.team12.hms.web.advice;

import com.hms.domain.exception.DomainException;
import com.hms.domain.exception.ErrorCode;
import com.team12.hms.application.service.AuthAppService.LoginDenied;
import com.team12.hms.domain.common.DomainExceptions.IllegalStateTransitionException;
import com.team12.hms.domain.common.DomainExceptions.RoomNotAvailableException;
import com.team12.hms.infrastructure.payment.PaymentGatewayTimeoutException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadableBody() {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY", "Nội dung yêu cầu thiếu hoặc sai định dạng.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_PARAMETER", "Tham số không đúng định dạng: " + ex.getName());
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Map<String, Object>> handleMissingRequestHeader(MissingRequestHeaderException ex) {
        if ("Idempotency-Key".equalsIgnoreCase(ex.getHeaderName())) {
            return error(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.MISSING_IDEMPOTENCY_KEY.name(),
                    ErrorCode.MISSING_IDEMPOTENCY_KEY.getDefaultMessage()
            );
        }
        return error(
                HttpStatus.BAD_REQUEST,
                "MISSING_REQUEST_HEADER",
                "Thiếu HTTP header bắt buộc: " + ex.getHeaderName()
        );
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException ex) {
        var status = ex.getStatusCode();
        HttpStatus standardStatus = HttpStatus.resolve(status.value());
        String reasonPhrase = standardStatus == null ? "HTTP error" : standardStatus.getReasonPhrase();
        String code = standardStatus == HttpStatus.NOT_FOUND ? "ENTITY_NOT_FOUND"
                : standardStatus == null ? "HTTP_" + status.value() : standardStatus.name();
        String message = status.is5xxServerError() || ex.getReason() == null ? reasonPhrase : ex.getReason();
        return ResponseEntity.status(status).headers(ex.getHeaders())
                .body(errorBody(status.value(), reasonPhrase, code, message));
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(errorBody(status.value(), status.getReasonPhrase(), code, message));
    }

    private static Map<String, Object> errorBody(int status, String reasonPhrase, String code, String message) {
        return Map.of("status", status, "error", reasonPhrase, "code", code,
                "message", message, "timestamp", Instant.now().toString());
    }

    @ExceptionHandler(LoginDenied.class)
    public ResponseEntity<Map<String, Object>> handleLoginDenied(LoginDenied ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                "status", 401,
                "error", "Unauthorized",
                "code", ex.code(),
                "message", ex.getMessage(),
                "timestamp", Instant.now().toString()
        ));
    }

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<Map<String, Object>> handleDomainException(DomainException ex) {
        HttpStatus status = HttpStatus.valueOf(ex.getErrorCode().getHttpStatus());
        return ResponseEntity.status(status).body(Map.of(
                "status", status.value(),
                "error", status.getReasonPhrase(),
                "code", ex.getErrorCode().name(),
                "message", ex.getMessage(),
                "timestamp", Instant.now().toString()
        ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(Map.of(
                "status", 422,
                "error", "Unprocessable Entity",
                "message", ex.getMessage(),
                "timestamp", Instant.now().toString()
        ));
    }

    @ExceptionHandler({IllegalStateTransitionException.class, RoomNotAvailableException.class})
    public ResponseEntity<Map<String, Object>> handleConflict(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "status", 409,
                "error", "Conflict",
                "message", ex.getMessage(),
                "timestamp", Instant.now().toString()
        ));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, Object>> handleConcurrentUpdate() {
        return handleConflict(new IllegalStateTransitionException("Dữ liệu vừa được cập nhật. Vui lòng tải lại và thử lại."));
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<Map<String, Object>> handleLockFailure() {
        return error(
                HttpStatus.CONFLICT,
                ErrorCode.CONCURRENT_CONFLICT.name(),
                ErrorCode.CONCURRENT_CONFLICT.getDefaultMessage()
        );
    }

    @ExceptionHandler(PaymentGatewayTimeoutException.class)
    public ResponseEntity<Map<String, Object>> handlePaymentGatewayTimeout(PaymentGatewayTimeoutException ex) {
        String message = ex.getMessage() != null
                ? ex.getMessage()
                : "Giao dịch qua cổng thanh toán bị timeout, cần đối soát trước khi thử lại.";
        return error(HttpStatus.GATEWAY_TIMEOUT, "PAYMENT_GATEWAY_TIMEOUT", message);
    }
}
