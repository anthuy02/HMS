package com.team12.hms.web.advice;

import com.hms.domain.exception.DomainException;
import com.hms.domain.exception.ErrorCode;
import com.team12.hms.application.service.AuthAppService.LoginDenied;
import com.team12.hms.domain.common.DomainExceptions.IllegalStateTransitionException;
import com.team12.hms.domain.common.DomainExceptions.RoomNotAvailableException;
import com.team12.hms.infrastructure.payment.PaymentGatewayTimeoutException;
import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PessimisticLockException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Set<String> DUPLICATE_UNIQUE_INDEXES = Set.of(
            "ux_room_number_ci",
            "ux_room_type_name_ci"
    );
    private static final Set<String> ROOM_OCCUPANCY_CONSTRAINTS = Set.of(
            "ex_res_room_no_overlap",
            "ux_res_one_checked_in_per_room"
    );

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
        Map<String, Object> body = new LinkedHashMap<>(Map.of(
                "status", status.value(),
                "error", status.getReasonPhrase(),
                "code", ex.getErrorCode().name(),
                "message", ex.getMessage(),
                "timestamp", Instant.now().toString()
        ));
        if (ex instanceof com.hms.domain.exception.RoomNotAvailableException unavailable
                && unavailable.isNoDepositAttempted()) {
            body.put("noDepositAttempted", true);
        }
        return ResponseEntity.status(status).body(body);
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
        ErrorCode errorCode = (ex instanceof RoomNotAvailableException)
                ? ErrorCode.ROOM_NOT_AVAILABLE
                : ErrorCode.ILLEGAL_STATE_TRANSITION;
        return error(HttpStatus.CONFLICT, errorCode.name(), ex.getMessage());
    }

    @ExceptionHandler({
            ConcurrencyFailureException.class,
            OptimisticLockException.class,
            PessimisticLockException.class,
            LockTimeoutException.class
    })
    public ResponseEntity<Map<String, Object>> handleConcurrentUpdate() {
        return error(HttpStatus.CONFLICT, ErrorCode.CONCURRENT_CONFLICT.name(),
                "Dữ liệu vừa được cập nhật. Vui lòng tải lại và thử lại.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        if (violatesConstraint(ex, ROOM_OCCUPANCY_CONSTRAINTS, Set.of("23505", "23P01"))) {
            return error(HttpStatus.CONFLICT, ErrorCode.CONCURRENT_CONFLICT.name(),
                    "Phòng đã được dùng cho một đơn đặt khác trong khoảng thời gian này.");
        }
        if (violatesConstraint(ex, DUPLICATE_UNIQUE_INDEXES, Set.of("23505"))) {
            return error(HttpStatus.CONFLICT, ErrorCode.DUPLICATE_ENTITY.name(),
                    "Dữ liệu bị trùng lặp.");
        }
        throw ex;
    }

    private static boolean violatesConstraint(Throwable ex, Set<String> names, Set<String> sqlStates) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof ConstraintViolationException cve) {
                String constraint = cve.getConstraintName();
                if (constraint != null && names.contains(constraint.toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
            if (current instanceof SQLException sqlEx && sqlEx.getSQLState() != null
                    && sqlStates.contains(sqlEx.getSQLState())) {
                String msg = sqlEx.getMessage();
                if (msg != null) {
                    String lower = msg.toLowerCase(Locale.ROOT);
                    for (String indexName : names) {
                        if (lower.contains("\"" + indexName + "\"")) {
                            return true;
                        }
                    }
                }
            }
            current = current.getCause();
        }
        return false;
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
