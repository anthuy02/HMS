package com.hms.application;

import com.hms.application.fake.InMemoryIdempotencyStore;
import com.hms.application.fake.InMemoryPaymentTransactionRepository;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdempotencyGuardTest {

    private static final UUID RES_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID RES_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ACTOR = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-04-01T10:00:00Z");

    private static PaymentTransaction tx(UUID resId, TransactionType type, long amount, TransactionStatus status) {
        return PaymentTransaction.create(
            "TX-K1", resId, null, ACTOR, type, BigDecimal.valueOf(amount), status, "K1", NOW
        );
    }

    @Test
    @DisplayName("P9P-F03: matchExistingTransactionForRetry phủ đủ 6 nhánh (rỗng, khớp SUCCEEDED/FAILED, sai đơn/loại/số tiền)")
    void matchExistingTransactionForRetry_coversAllSixCases() {
        // 1. Rỗng -> Optional.empty()
        assertTrue(IdempotencyGuard.matchExistingTransactionForRetry(
            Optional.empty(), RES_A, false, TransactionType.DEPOSIT_CHARGE, BigDecimal.valueOf(300_000)
        ).isEmpty());

        // 2a. Khớp SUCCEEDED với allowNullReservationId = true và resId == null
        PaymentTransaction createNullResTx = tx(null, TransactionType.DEPOSIT_CHARGE, 600_000, TransactionStatus.SUCCEEDED);
        Optional<PaymentTransaction> matchedNullRes = IdempotencyGuard.matchExistingTransactionForRetry(
            Optional.of(createNullResTx), RES_A, true, TransactionType.DEPOSIT_CHARGE, BigDecimal.valueOf(600_000)
        );
        assertSame(createNullResTx, matchedNullRes.orElseThrow());

        // 2b. Khớp SUCCEEDED với allowNullReservationId = true và resId == expected
        PaymentTransaction createSameResTx = tx(RES_A, TransactionType.DEPOSIT_CHARGE, 600_000, TransactionStatus.SUCCEEDED);
        Optional<PaymentTransaction> matchedSameRes = IdempotencyGuard.matchExistingTransactionForRetry(
            Optional.of(createSameResTx), RES_A, true, TransactionType.DEPOSIT_CHARGE, BigDecimal.valueOf(600_000)
        );
        assertSame(createSameResTx, matchedSameRes.orElseThrow());

        // 2c. Khớp SUCCEEDED với allowNullReservationId = false
        PaymentTransaction checkoutTx = tx(RES_A, TransactionType.CHECKOUT_CHARGE, 855_000, TransactionStatus.SUCCEEDED);
        Optional<PaymentTransaction> matchedCheckout = IdempotencyGuard.matchExistingTransactionForRetry(
            Optional.of(checkoutTx), RES_A, false, TransactionType.CHECKOUT_CHARGE, BigDecimal.valueOf(855_000)
        );
        assertSame(checkoutTx, matchedCheckout.orElseThrow());

        // 3. Khớp FAILED -> Optional.empty() (cho phép gọi lại gateway và ghi đè theo OPEN-41)
        PaymentTransaction failedTx = tx(RES_A, TransactionType.DEPOSIT_REFUND, 300_000, TransactionStatus.FAILED);
        assertTrue(IdempotencyGuard.matchExistingTransactionForRetry(
            Optional.of(failedTx), RES_A, false, TransactionType.DEPOSIT_REFUND, BigDecimal.valueOf(300_000)
        ).isEmpty());

        // 4a. Không khớp reservationId với allowNullReservationId = false -> 422
        ValidationException exWrongResFalse = assertThrows(ValidationException.class,
            () -> IdempotencyGuard.matchExistingTransactionForRetry(
                Optional.of(checkoutTx), RES_B, false, TransactionType.CHECKOUT_CHARGE, BigDecimal.valueOf(855_000)
            ));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exWrongResFalse.getErrorCode());

        // 4b. Không khớp reservationId với allowNullReservationId = true (resId != null && != expected) -> 422
        ValidationException exWrongResTrue = assertThrows(ValidationException.class,
            () -> IdempotencyGuard.matchExistingTransactionForRetry(
                Optional.of(createSameResTx), RES_B, true, TransactionType.DEPOSIT_CHARGE, BigDecimal.valueOf(600_000)
            ));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exWrongResTrue.getErrorCode());

        // 5. Không khớp type -> 422
        ValidationException exWrongType = assertThrows(ValidationException.class,
            () -> IdempotencyGuard.matchExistingTransactionForRetry(
                Optional.of(checkoutTx), RES_A, false, TransactionType.CHECKOUT_REFUND, BigDecimal.valueOf(855_000)
            ));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exWrongType.getErrorCode());

        // 6. Không khớp amount (kể cả trên dòng FAILED) -> 422
        ValidationException exWrongAmount = assertThrows(ValidationException.class,
            () -> IdempotencyGuard.matchExistingTransactionForRetry(
                Optional.of(failedTx), RES_A, false, TransactionType.DEPOSIT_REFUND, BigDecimal.valueOf(150_000)
            ));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exWrongAmount.getErrorCode());
    }

    @Test
    @DisplayName("P9P-F06: begin() cho create (allowNullReservationId=true) dùng lại key hết hạn gắn giao dịch của đơn khác -> 422")
    void begin_createReusingExpiredKeyFromDifferentReservationThrows422() {
        InMemoryIdempotencyStore store = new InMemoryIdempotencyStore();
        InMemoryPaymentTransactionRepository txRepo = new InMemoryPaymentTransactionRepository();
        // Giao dịch DEPOSIT_CHARGE của đơn RES_B gắn với key "K-OTHER-RES" (không còn bản ghi idempotency hiệu lực)
        txRepo.save(PaymentTransaction.create(
            "TX-K-OTHER-RES", RES_B, null, ACTOR,
            TransactionType.DEPOSIT_CHARGE, BigDecimal.valueOf(300_000),
            TransactionStatus.SUCCEEDED, "K-OTHER-RES", NOW
        ));

        IdempotencyGuard guard = new IdempotencyGuard(store, txRepo);
        IdempotencyGuard.OperationContext createCtx = new IdempotencyGuard.OperationContext(
            RES_A, true, Set.of(TransactionType.DEPOSIT_CHARGE)
        );

        ValidationException ex = assertThrows(ValidationException.class,
            () -> guard.begin("K-OTHER-RES", IdempotencyGuard.sha256Hex("CREATE|RES_A"), NOW.plusSeconds(90_000), createCtx));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, ex.getErrorCode());
    }

    @Test
    @DisplayName("P9-F02: matchExistingTransactionForRetry từ chối 422 khi allowNullReservationId=false gặp giao dịch có reservationId=null (SUCCEEDED và FAILED)")
    void matchExistingTransactionForRetry_nonCreateWithNullReservationRejected() {
        PaymentTransaction succeededNullRes = tx(null, TransactionType.DEPOSIT_CHARGE, 300_000, TransactionStatus.SUCCEEDED);
        ValidationException exSucceeded = assertThrows(ValidationException.class,
            () -> IdempotencyGuard.matchExistingTransactionForRetry(
                Optional.of(succeededNullRes), RES_A, false, TransactionType.DEPOSIT_CHARGE, BigDecimal.valueOf(300_000)
            ));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exSucceeded.getErrorCode());

        PaymentTransaction failedNullRes = tx(null, TransactionType.DEPOSIT_CHARGE, 300_000, TransactionStatus.FAILED);
        ValidationException exFailed = assertThrows(ValidationException.class,
            () -> IdempotencyGuard.matchExistingTransactionForRetry(
                Optional.of(failedNullRes), RES_A, false, TransactionType.DEPOSIT_CHARGE, BigDecimal.valueOf(300_000)
            ));
        assertEquals(ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH, exFailed.getErrorCode());
    }
}
