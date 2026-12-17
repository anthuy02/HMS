package com.team12.hms.infrastructure.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.DomainException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.exception.PaymentGatewayException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.TransactionType;
import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyOutcome;
import com.team12.hms.infrastructure.payment.MockPaymentGatewayAdapter;
import com.team12.hms.infrastructure.payment.PaymentGatewayTimeoutException;
import com.team12.hms.infrastructure.persistence.adapter.IdempotencyAuxTransactionExecutor;
import com.team12.hms.infrastructure.persistence.adapter.JpaIdempotencyStoreAdapter;
import com.team12.hms.infrastructure.persistence.adapter.PaymentTransactionPersistenceAdapter;
import com.team12.hms.infrastructure.persistence.entity.IdempotencyRecordEntity;
import com.team12.hms.infrastructure.persistence.entity.PaymentTransactionEntity;
import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import com.team12.hms.infrastructure.persistence.repository.IdempotencyRecordRepository;
import com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import com.team12.hms.infrastructure.transaction.SpringTransactionRunner;
import com.team12.hms.web.advice.GlobalExceptionHandler;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentAndIdempotencyIntegrationTest extends AbstractPersistenceIntegrationTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    private JpaIdempotencyStoreAdapter idempotencyStore;

    @Autowired
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Autowired
    private PaymentTransactionPersistenceAdapter paymentTxAdapter;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private MockPaymentGatewayAdapter mockPaymentGatewayAdapter;

    @Autowired
    private SpringTransactionRunner txRunner;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private IdempotencyAuxTransactionExecutor auxTransactionExecutor;

    @Autowired
    private DataSource primaryDataSource;

    private final List<String> createdKeys = new CopyOnWriteArrayList<>();
    private final List<String> createdTxIds = new CopyOnWriteArrayList<>();
    private UUID actorUserId;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        this.actorUserId = receptionist.getUserId();
        this.mockPaymentGatewayAdapter.reset();
        this.mockMvc = MockMvcBuilders
                .standaloneSetup(new IdempotencyTestController())
                .setControllerAdvice(globalExceptionHandler)
                .build();
    }

    @AfterEach
    void cleanUp() {
        mockPaymentGatewayAdapter.reset();
        for (String txId : createdTxIds) {
            paymentTransactionRepository.findById(txId).ifPresent(paymentTransactionRepository::delete);
        }
        for (String key : createdKeys) {
            paymentTransactionRepository.findByIdempotencyKey(key)
                    .ifPresent(paymentTransactionRepository::delete);
            idempotencyRecordRepository.findById(key).ifPresent(idempotencyRecordRepository::delete);
        }
        createdTxIds.clear();
        createdKeys.clear();
    }

    @Test
    void missingOrBlankIdempotencyKey_throwsMissingKeyAndMapsToHttp400() throws Exception {
        Instant now = Instant.parse("2026-10-15T08:00:00Z");
        String hash = sha256Hex("create|100000");

        for (String invalidKey : new String[]{null, "", "   "}) {
            assertThatThrownBy(() -> txRunner.runInNewTx(() ->
                    idempotencyStore.checkAndLock(invalidKey, hash, now, now)))
                    .isInstanceOf(InvalidConfigException.class)
                    .satisfies(ex -> {
                        DomainException domainEx = (DomainException) ex;
                        assertThat(domainEx.getErrorCode()).isEqualTo(ErrorCode.MISSING_IDEMPOTENCY_KEY);

                        ResponseEntity<Map<String, Object>> response = globalExceptionHandler.handleDomainException(domainEx);
                        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                        assertThat(response.getBody())
                                .containsEntry("status", 400)
                                .containsEntry("code", ErrorCode.MISSING_IDEMPOTENCY_KEY.name());
                    });
        }

        // Verify both missing header (MissingRequestHeaderException) and blank header via MockMvc
        mockMvc.perform(post("/test/idempotency/payment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));

        mockMvc.perform(post("/test/idempotency/payment")
                        .header("Idempotency-Key", "   ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
    }

    @Test
    void duplicateKeyWithDifferentPayloadWithin24h_triggersConflict422() throws Exception {
        String key = newKey("idem-mismatch");
        Instant t0 = Instant.parse("2026-10-15T09:00:00Z");
        String hashA = sha256Hex("CREATE|STANDARD|2026-10-20|300000");
        String hashB = sha256Hex("CREATE|DELUXE|2026-10-20|500000");

        txRunner.runInNewTx(() -> {
            IdempotencyCheckResult first = idempotencyStore.checkAndLock(key, hashA, t0, t0);
            assertThat(first.outcome()).isEqualTo(IdempotencyOutcome.NEW_REQUEST);
            idempotencyStore.saveCompletedResponse(key, 201, "{\"status\":\"CONFIRMED\"}");
            return null;
        });

        Instant within24h = t0.plus(Duration.ofHours(2));
        IdempotencyCheckResult second = txRunner.runInNewTx(() ->
                idempotencyStore.checkAndLock(key, hashB, within24h, within24h));
        assertThat(second.outcome()).isEqualTo(IdempotencyOutcome.PAYLOAD_CONFLICT_422);

        ValidationException mismatchEx = new ValidationException(
                ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH,
                ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH.getDefaultMessage()
        );
        ResponseEntity<Map<String, Object>> mapped = globalExceptionHandler.handleDomainException(mismatchEx);
        assertThat(mapped.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(mapped.getBody())
                .containsEntry("status", 422)
                .containsEntry("code", "IDEMPOTENCY_PAYLOAD_MISMATCH");

        mockMvc.perform(post("/test/idempotency/payment")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":500000}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    }

    @Test
    void replaySameKeyAndPayloadWithin24h_returnsStoredResponseAndCallsGatewayOnce() throws Exception {
        String key = newKey("idem-replay");
        String txId = trackTxId("TX-" + key);
        Instant t0 = Instant.parse("2026-10-15T10:00:00Z");
        String requestHash = sha256Hex("CREATE|STANDARD|2026-10-25|360000");
        BigDecimal amount = new BigDecimal("360000");
        String expectedResponse = "{\"reservationId\":\"11111111-1111-1111-1111-111111111111\",\"amount\":360000,\"status\":\"CONFIRMED\"}";

        AtomicInteger gatewayCallCount = new AtomicInteger(0);

        String firstResponse = executeIdempotentDepositCharge(
                key, txId, requestHash, amount, t0, expectedResponse, gatewayCallCount);

        // Replay at 23h59m59s (still inside 24h TTL)
        Instant beforeExpiry = t0.plus(Duration.ofHours(24)).minusSeconds(1);
        String replayResponse = executeIdempotentDepositCharge(
                key, txId, requestHash, amount, beforeExpiry, "{\"shouldNotBeUsed\":true}", gatewayCallCount);

        assertThat(gatewayCallCount.get()).isEqualTo(1);
        JsonNode firstJson = OBJECT_MAPPER.readTree(firstResponse);
        JsonNode replayJson = OBJECT_MAPPER.readTree(replayResponse);
        assertThat(replayJson).isEqualTo(firstJson);
        assertThat(replayJson.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(replayJson.get("amount").asLong()).isEqualTo(360000L);

        PaymentTransaction storedTx = paymentTxAdapter.findSucceededByKey(key).orElseThrow();
        assertThat(storedTx.getTransactionId()).isEqualTo(txId);
        assertThat(storedTx.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);
        assertThat(storedTx.getAmount()).isEqualByComparingTo("360000");
    }

    @Test
    void expiredKeyAfter24h_allowsReExecutionAsNewTransaction() throws Exception {
        String key = newKey("idem-expired");
        Instant t0 = Instant.parse("2026-10-15T12:00:00Z");
        String hash1 = sha256Hex("STEP1|ZERO_DEPOSIT");
        String hash2 = sha256Hex("STEP2|NEW_CHARGE|450000");

        txRunner.runInNewTx(() -> {
            IdempotencyCheckResult initial = idempotencyStore.checkAndLock(key, hash1, t0, t0);
            assertThat(initial.outcome()).isEqualTo(IdempotencyOutcome.NEW_REQUEST);
            idempotencyStore.saveCompletedResponse(key, 200, "{\"attempt\":1}");
            return null;
        });

        // 23h59m59s -> still live (replay)
        Instant justBefore24h = t0.plus(Duration.ofHours(24)).minusSeconds(1);
        assertThat(idempotencyStore.hasLiveRecord(key, justBefore24h)).isTrue();
        IdempotencyCheckResult beforeExpiryResult = txRunner.runInNewTx(() ->
                idempotencyStore.checkAndLock(key, hash1, justBefore24h, justBefore24h));
        assertThat(beforeExpiryResult.outcome()).isEqualTo(IdempotencyOutcome.DUPLICATE_REPLAY);

        // Exactly +24h -> expired (BR-90: now >= createdAt + 24h) -> treated as NEW_REQUEST
        Instant at24h = t0.plus(Duration.ofHours(24));
        assertThat(idempotencyStore.hasLiveRecord(key, at24h)).isFalse();

        String txId = trackTxId("TX-" + key);
        AtomicInteger gatewayCallCount = new AtomicInteger(0);
        String secondResponse = "{\"attempt\":2,\"txId\":\"" + txId + "\"}";

        String actualResponse = executeIdempotentDepositCharge(
                key, txId, hash2, new BigDecimal("450000"), at24h, secondResponse, gatewayCallCount);

        assertThat(gatewayCallCount.get()).isEqualTo(1);
        assertThat(OBJECT_MAPPER.readTree(actualResponse).get("attempt").asInt()).isEqualTo(2);

        IdempotencyRecordEntity reloaded = idempotencyRecordRepository.findById(key).orElseThrow();
        assertThat(reloaded.getCreatedAt()).isEqualTo(at24h);
        assertThat(reloaded.getRequestHash().trim()).isEqualTo(hash2);
        assertThat(reloaded.getResponseStatus()).isEqualTo((short) 201);
        assertThat(OBJECT_MAPPER.readTree(reloaded.getResponseBodyJson()).get("attempt").asInt()).isEqualTo(2);
        assertThat(paymentTransactionRepository.findByIdempotencyKey(key))
                .isPresent()
                .get()
                .extracting(PaymentTransactionEntity::getStatus)
                .isEqualTo("SUCCEEDED");
    }

    @Test
    void concurrentRequestsWithSameKeyAndPayload_callGatewayOnceAndDoNotDuplicateTransactions() throws Exception {
        String key = newKey("idem-concurrent");
        String txId = trackTxId("TX-" + key);
        String requestHash = sha256Hex("CONCURRENT|STANDARD|720000");
        BigDecimal amount = new BigDecimal("720000");
        Instant now = Instant.parse("2026-10-15T14:00:00Z");

        int threadCount = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);

        AtomicInteger gatewayCalls = new AtomicInteger(0);
        AtomicInteger winnerCount = new AtomicInteger(0);
        AtomicInteger replayCount = new AtomicInteger(0);
        AtomicInteger inProgress409Count = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>(threadCount);
        for (int i = 0; i < threadCount; i++) {
            futures.add(executor.submit(() -> {
                readyLatch.countDown();
                startLatch.await();

                txRunner.runInNewTx(() -> {
                    IdempotencyCheckResult check = idempotencyStore.checkAndLock(key, requestHash, now, now);
                    switch (check.outcome()) {
                        case NEW_REQUEST -> {
                            winnerCount.incrementAndGet();
                            try {
                                GatewayResult result = mockPaymentGatewayAdapter.charge(txId, amount);
                                gatewayCalls.incrementAndGet();
                                if (!result.success()) {
                                    throw new PaymentGatewayException("Gateway failed");
                                }
                                PaymentTransaction tx = PaymentTransaction.create(
                                        txId, null, null, actorUserId,
                                        TransactionType.DEPOSIT_CHARGE, amount,
                                        TransactionStatus.SUCCEEDED, key, now
                                );
                                paymentTxAdapter.save(tx);
                                idempotencyStore.saveCompletedResponse(key, 201, "{\"txId\":\"" + txId + "\"}");
                            } catch (RuntimeException ex) {
                                idempotencyStore.markIncomplete(key);
                                throw ex;
                            }
                        }
                        case DUPLICATE_REPLAY -> {
                            replayCount.incrementAndGet();
                            assertThat(check.existingRecord().getResponseStatus()).isEqualTo(201);
                        }
                        case IN_PROGRESS_409 -> {
                            inProgress409Count.incrementAndGet();
                            ConflictException conflictEx = new ConflictException(
                                    ErrorCode.CONCURRENT_CONFLICT,
                                    "Yêu cầu cùng Idempotency-Key đang được xử lý"
                            );
                            assertThat(globalExceptionHandler.handleDomainException(conflictEx).getStatusCode())
                                    .isEqualTo(HttpStatus.CONFLICT);
                        }
                        default -> throw new AssertionError("Unexpected idempotency outcome: " + check.outcome());
                    }
                    return null;
                });
                return null;
            }));
        }

        assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();

        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        assertThat(winnerCount.get()).isEqualTo(1);
        assertThat(gatewayCalls.get()).isEqualTo(1);
        assertThat(winnerCount.get() + replayCount.get() + inProgress409Count.get()).isEqualTo(threadCount);

        List<PaymentTransactionEntity> matchingTxns = paymentTransactionRepository.findAll().stream()
                .filter(tx -> key.equals(tx.getIdempotencyKey()))
                .toList();
        assertThat(matchingTxns).hasSize(1);
        assertThat(matchingTxns.get(0).getTransactionId()).isEqualTo(txId);
        assertThat(matchingTxns.get(0).getStatus()).isEqualTo("SUCCEEDED");

        IdempotencyRecordEntity record = idempotencyRecordRepository.findById(key).orElseThrow();
        assertThat(record.getResponseStatus()).isEqualTo((short) 201);

        // Deterministic verification of IN_PROGRESS_409 -> HTTP 409 Conflict via MockMvc while holder holds outer tx lock
        String inFlightKey = newKey("idem-inflight");
        String inFlightBody = "{\"amount\":720000}";
        String inFlightHash = sha256Hex(inFlightBody);
        CountDownLatch holderLocked = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);
        ExecutorService singleHolder = Executors.newSingleThreadExecutor();
        Future<?> holderFuture = singleHolder.submit(() -> {
            txRunner.runInNewTx(() -> {
                IdempotencyCheckResult lockResult = idempotencyStore.checkAndLock(inFlightKey, inFlightHash, now, now);
                assertThat(lockResult.outcome()).isEqualTo(IdempotencyOutcome.NEW_REQUEST);
                holderLocked.countDown();
                try {
                    assertThat(releaseHolder.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                idempotencyStore.markIncomplete(inFlightKey);
                return null;
            });
            return null;
        });

        try {
            assertThat(holderLocked.await(10, TimeUnit.SECONDS)).isTrue();
            IdempotencyCheckResult concurrentCheck = txRunner.runInNewTx(() ->
                    idempotencyStore.checkAndLock(inFlightKey, inFlightHash, now, now));
            assertThat(concurrentCheck.outcome()).isEqualTo(IdempotencyOutcome.IN_PROGRESS_409);

            mockMvc.perform(post("/test/idempotency/payment")
                            .header("Idempotency-Key", inFlightKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(inFlightBody))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.code").value("CONCURRENT_CONFLICT"));
        } finally {
            releaseHolder.countDown();
            holderFuture.get(15, TimeUnit.SECONDS);
            singleHolder.shutdown();
            assertThat(singleHolder.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void gatewaySuccessAndFailure_persistTransactionStatusEvenWhenOuterTxRollsBack() {
        Instant now = Instant.parse("2026-10-15T16:00:00Z");

        // Part A: MockPaymentGatewayAdapter succeeds -> outer business tx fails & rolls back -> SUCCEEDED remains in DB (BR-91)
        String successKey = newKey("idem-outer-rb-ok");
        String successTxId = trackTxId("TX-" + successKey);
        String successHash = sha256Hex("OUTER_ROLLBACK_SUCCESS");
        mockPaymentGatewayAdapter.forceNextSuccess();

        assertThatThrownBy(() -> txRunner.runInNewTx(() -> {
            assertThat(idempotencyStore.checkAndLock(successKey, successHash, now, now).outcome())
                    .isEqualTo(IdempotencyOutcome.NEW_REQUEST);
            PaymentTransaction committedTx = txRunner.runInNewTx(() -> {
                GatewayResult result = mockPaymentGatewayAdapter.charge(successTxId, new BigDecimal("250000"));
                assertThat(result.success()).isTrue();
                PaymentTransaction tx = PaymentTransaction.create(
                        successTxId, null, null, actorUserId,
                        TransactionType.DEPOSIT_CHARGE, new BigDecimal("250000"),
                        TransactionStatus.SUCCEEDED, successKey, now
                );
                return paymentTxAdapter.save(tx);
            });
            assertThat(committedTx.getStatus()).isEqualTo(TransactionStatus.SUCCEEDED);

            // Simulate step 4 failure in outer transaction before saveCompletedResponse (e.g. room exhaustion)
            throw new IllegalStateException("Simulated outer business transaction rollback");
        })).isInstanceOf(IllegalStateException.class);
        idempotencyStore.markIncomplete(successKey);

        PaymentTransactionEntity persistedSuccess = paymentTransactionRepository.findById(successTxId).orElseThrow();
        assertThat(persistedSuccess.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(persistedSuccess.getAmount()).isEqualByComparingTo("250000");
        // Outer saveCompletedResponse rolled back, so idempotency record remains pending (responseStatus == null)
        assertThat(idempotencyRecordRepository.findById(successKey).orElseThrow().getResponseStatus()).isNull();

        // Part B: MockPaymentGatewayAdapter fails -> FAILED persisted in REQUIRES_NEW -> outer rolls back & maps to HTTP 502 (OPEN-38)
        String failKey = newKey("idem-outer-rb-fail");
        String failTxId = trackTxId("TX-" + failKey);
        String failHash = sha256Hex("OUTER_ROLLBACK_FAIL");
        mockPaymentGatewayAdapter.forceNextFailure(MockPaymentGatewayAdapter.ERROR_PAYMENT_DECLINED);

        assertThatThrownBy(() -> txRunner.runInNewTx(() -> {
            assertThat(idempotencyStore.checkAndLock(failKey, failHash, now, now).outcome())
                    .isEqualTo(IdempotencyOutcome.NEW_REQUEST);
            PaymentTransaction failedTx = txRunner.runInNewTx(() -> {
                GatewayResult result = mockPaymentGatewayAdapter.charge(failTxId, new BigDecimal("250000"));
                assertThat(result.success()).isFalse();
                assertThat(result.errorCode()).isEqualTo(MockPaymentGatewayAdapter.ERROR_PAYMENT_DECLINED);

                PaymentTransaction tx = PaymentTransaction.create(
                        failTxId, null, null, actorUserId,
                        TransactionType.DEPOSIT_CHARGE, new BigDecimal("250000"),
                        TransactionStatus.FAILED, failKey, now
                );
                return paymentTxAdapter.save(tx);
            });
            assertThat(failedTx.getStatus()).isEqualTo(TransactionStatus.FAILED);
            throw new PaymentGatewayException("Thu tiền cọc qua cổng thanh toán thất bại");
        })).isInstanceOf(PaymentGatewayException.class)
                .satisfies(ex -> {
                    ResponseEntity<Map<String, Object>> errorResp =
                            globalExceptionHandler.handleDomainException((DomainException) ex);
                    assertThat(errorResp.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(errorResp.getBody())
                            .containsEntry("status", 502)
                            .containsEntry("code", ErrorCode.PAYMENT_GATEWAY_FAILED.name());
                });
        idempotencyStore.markIncomplete(failKey);

        PaymentTransactionEntity persistedFailure = paymentTransactionRepository.findById(failTxId).orElseThrow();
        assertThat(persistedFailure.getStatus()).isEqualTo("FAILED");
        assertThat(persistedFailure.getAmount()).isEqualByComparingTo("250000");
    }

    @Test
    void multiInstanceIndependentAdapters_enforceAdvisoryXactLockAcrossInstances() throws Exception {
        String key = newKey("idem-multi-inst");
        String txId = trackTxId("TX-" + key);
        String requestHash = sha256Hex("MULTI_INSTANCE|360000");
        BigDecimal amount = new BigDecimal("360000");
        Instant now = Instant.parse("2026-10-15T17:00:00Z");

        JpaIdempotencyStoreAdapter instanceA =
                new JpaIdempotencyStoreAdapter(idempotencyRecordRepository, entityManager, transactionManager, auxTransactionExecutor);
        JpaIdempotencyStoreAdapter instanceB =
                new JpaIdempotencyStoreAdapter(idempotencyRecordRepository, entityManager, transactionManager, auxTransactionExecutor);
        assertThat(instanceA).isNotSameAs(instanceB);

        CountDownLatch aLocked = new CountDownLatch(1);
        CountDownLatch allowACommit = new CountDownLatch(1);
        AtomicInteger gatewayCalls = new AtomicInteger(0);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> futureA = executor.submit(() -> {
            txRunner.runInNewTx(() -> {
                IdempotencyCheckResult checkA = instanceA.checkAndLock(key, requestHash, now, now);
                assertThat(checkA.outcome()).isEqualTo(IdempotencyOutcome.NEW_REQUEST);
                aLocked.countDown();
                try {
                    assertThat(allowACommit.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                GatewayResult gw = mockPaymentGatewayAdapter.charge(txId, amount);
                gatewayCalls.incrementAndGet();
                assertThat(gw.success()).isTrue();
                paymentTxAdapter.save(PaymentTransaction.create(
                        txId, null, null, actorUserId,
                        TransactionType.DEPOSIT_CHARGE, amount,
                        TransactionStatus.SUCCEEDED, key, now));
                instanceA.saveCompletedResponse(key, 201, "{\"instance\":\"A\",\"txId\":\"" + txId + "\"}");
                return null;
            });
            return null;
        });

        try {
            assertThat(aLocked.await(10, TimeUnit.SECONDS)).isTrue();

            IdempotencyRecordEntity whileLocked = idempotencyRecordRepository.findById(key).orElseThrow();
            assertThat(whileLocked.getResponseStatus()).isNull();

            IdempotencyCheckResult checkB = txRunner.runInNewTx(() ->
                    instanceB.checkAndLock(key, requestHash, now, now));
            assertThat(checkB.outcome()).isEqualTo(IdempotencyOutcome.IN_PROGRESS_409);
            assertThat(checkB.outcome()).isNotEqualTo(IdempotencyOutcome.RESUME_INCOMPLETE);
        } finally {
            allowACommit.countDown();
            futureA.get(15, TimeUnit.SECONDS);
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(gatewayCalls.get()).isEqualTo(1);
        IdempotencyRecordEntity afterCommit = idempotencyRecordRepository.findById(key).orElseThrow();
        assertThat(afterCommit.getResponseStatus()).isEqualTo((short) 201);
        assertThat(OBJECT_MAPPER.readTree(afterCommit.getResponseBodyJson()).get("instance").asText())
                .isEqualTo("A");
        PaymentTransactionEntity persistedTx = paymentTransactionRepository.findByIdempotencyKey(key).orElseThrow();
        assertThat(persistedTx.getTransactionId()).isEqualTo(txId);
        assertThat(persistedTx.getStatus()).isEqualTo("SUCCEEDED");
    }

    @Test
    void pauseAfterSaveCompletedResponseThenCommit_holdsLockUntilCommitAndReplaysAfterward() throws Exception {
        String key = newKey("idem-pause-commit");
        String txId = trackTxId("TX-" + key);
        String requestHash = sha256Hex("PAUSE_COMMIT|420000");
        BigDecimal amount = new BigDecimal("420000");
        Instant now = Instant.parse("2026-10-15T17:30:00Z");
        String expectedBody = "{\"txId\":\"" + txId + "\",\"status\":\"CONFIRMED\"}";

        JpaIdempotencyStoreAdapter instance1 =
                new JpaIdempotencyStoreAdapter(idempotencyRecordRepository, entityManager, transactionManager, auxTransactionExecutor);
        JpaIdempotencyStoreAdapter instance2 =
                new JpaIdempotencyStoreAdapter(idempotencyRecordRepository, entityManager, transactionManager, auxTransactionExecutor);

        CountDownLatch afterSaveCompleted = new CountDownLatch(1);
        CountDownLatch allowTx1Commit = new CountDownLatch(1);
        AtomicInteger gatewayCalls = new AtomicInteger(0);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> tx1Future = executor.submit(() -> {
            txRunner.runInNewTx(() -> {
                IdempotencyCheckResult check1 = instance1.checkAndLock(key, requestHash, now, now);
                assertThat(check1.outcome()).isEqualTo(IdempotencyOutcome.NEW_REQUEST);

                GatewayResult gw = mockPaymentGatewayAdapter.charge(txId, amount);
                gatewayCalls.incrementAndGet();
                assertThat(gw.success()).isTrue();
                paymentTxAdapter.save(PaymentTransaction.create(
                        txId, null, null, actorUserId,
                        TransactionType.DEPOSIT_CHARGE, amount,
                        TransactionStatus.SUCCEEDED, key, now));
                instance1.saveCompletedResponse(key, 201, expectedBody);

                afterSaveCompleted.countDown();
                try {
                    assertThat(allowTx1Commit.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                return null;
            });
            return null;
        });

        try {
            assertThat(afterSaveCompleted.await(10, TimeUnit.SECONDS)).isTrue();

            IdempotencyCheckResult check2 = txRunner.runInNewTx(() ->
                    instance2.checkAndLock(key, requestHash, now, now));
            assertThat(check2.outcome()).isEqualTo(IdempotencyOutcome.IN_PROGRESS_409);
            assertThat(check2.outcome()).isNotEqualTo(IdempotencyOutcome.RESUME_INCOMPLETE);
        } finally {
            allowTx1Commit.countDown();
            tx1Future.get(15, TimeUnit.SECONDS);
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        IdempotencyCheckResult check3 = txRunner.runInNewTx(() ->
                instance2.checkAndLock(key, requestHash, now.plusSeconds(10), now.plusSeconds(10)));
        assertThat(check3.outcome()).isEqualTo(IdempotencyOutcome.DUPLICATE_REPLAY);
        assertThat(check3.existingRecord().getResponseStatus()).isEqualTo(201);
        assertThat(OBJECT_MAPPER.readTree(check3.existingRecord().getResponseBodyJson()))
                .isEqualTo(OBJECT_MAPPER.readTree(expectedBody));
        assertThat(gatewayCalls.get()).isEqualTo(1);
    }

    @Test
    void pauseAfterSaveCompletedResponseThenRollback_avoidsSelfDeadlockAndAllowsResumeIncomplete() throws Exception {
        String key = newKey("idem-pause-rollback");
        String requestHash = sha256Hex("PAUSE_ROLLBACK|500000");
        Instant tLocked = Instant.parse("2026-10-15T18:00:00Z");
        String step2DataJson = "{\"step\":2,\"lockedAmount\":500000}";

        JpaIdempotencyStoreAdapter instance1 =
                new JpaIdempotencyStoreAdapter(idempotencyRecordRepository, entityManager, transactionManager, auxTransactionExecutor);
        JpaIdempotencyStoreAdapter instance2 =
                new JpaIdempotencyStoreAdapter(idempotencyRecordRepository, entityManager, transactionManager, auxTransactionExecutor);

        CountDownLatch afterSaveCompleted = new CountDownLatch(1);
        CountDownLatch allowTx1Fail = new CountDownLatch(1);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> tx1Future = executor.submit(() -> {
            txRunner.runInNewTx(() -> {
                IdempotencyCheckResult check1 = instance1.checkAndLock(key, requestHash, tLocked, tLocked);
                assertThat(check1.outcome()).isEqualTo(IdempotencyOutcome.NEW_REQUEST);

                instance1.saveInProgressData(key, step2DataJson);
                instance1.saveCompletedResponse(key, 201, "{\"final\":true}");

                afterSaveCompleted.countDown();
                try {
                    assertThat(allowTx1Fail.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }

                try {
                    throw new IllegalStateException("Simulated failure after saveCompletedResponse");
                } catch (RuntimeException ex) {
                    // Called inside outer tx while holding row lock on idempotency_records -> must NOT deadlock or throw
                    instance1.markIncomplete(key);
                    throw ex;
                }
            });
            return null;
        });

        try {
            assertThat(afterSaveCompleted.await(10, TimeUnit.SECONDS)).isTrue();

            IdempotencyCheckResult check2 = txRunner.runInNewTx(() ->
                    instance2.checkAndLock(key, requestHash, tLocked.plusSeconds(1), tLocked.plusSeconds(1)));
            assertThat(check2.outcome()).isEqualTo(IdempotencyOutcome.IN_PROGRESS_409);
            assertThat(check2.outcome()).isNotEqualTo(IdempotencyOutcome.RESUME_INCOMPLETE);
        } finally {
            allowTx1Fail.countDown();
        }

        assertThatThrownBy(() -> tx1Future.get(15, TimeUnit.SECONDS))
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("Simulated failure after saveCompletedResponse");
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        Instant tRetry = tLocked.plusSeconds(5);
        IdempotencyCheckResult check3 = txRunner.runInNewTx(() ->
                instance2.checkAndLock(key, requestHash, tRetry, tRetry));
        assertThat(check3.outcome()).isEqualTo(IdempotencyOutcome.RESUME_INCOMPLETE);
        assertThat(check3.existingRecord().getLockedTimestamp()).isEqualTo(tLocked);
        assertThat(OBJECT_MAPPER.readTree(check3.existingRecord().getResponseBodyJson()))
                .isEqualTo(OBJECT_MAPPER.readTree(step2DataJson));

        IdempotencyRecordEntity persisted = idempotencyRecordRepository.findById(key).orElseThrow();
        assertThat(persisted.getResponseStatus()).isNull();
        assertThat(persisted.getLockedTimestamp()).isEqualTo(tLocked);
        assertThat(OBJECT_MAPPER.readTree(persisted.getResponseBodyJson()))
                .isEqualTo(OBJECT_MAPPER.readTree(step2DataJson));
    }

    @Test
    void smallPoolConcurrentDifferentKeys_doesNotStarveOrDeadlock() throws Exception {
        int maxMainPoolSize = 2;
        int threadCount = 8;
        Instant now = Instant.parse("2026-10-15T18:30:00Z");

        HikariDataSource primaryHikari = primaryDataSource.unwrap(HikariDataSource.class);
        HikariConfig smallConfig = new HikariConfig();
        smallConfig.setPoolName("test-small-main-pool");
        smallConfig.setMaximumPoolSize(maxMainPoolSize);
        smallConfig.setMinimumIdle(maxMainPoolSize);
        smallConfig.setConnectionTimeout(3000L);
        smallConfig.setAutoCommit(false);
        smallConfig.setJdbcUrl(primaryHikari.getJdbcUrl());
        smallConfig.setUsername(primaryHikari.getUsername());
        smallConfig.setPassword(primaryHikari.getPassword());
        if (primaryHikari.getDriverClassName() != null && !primaryHikari.getDriverClassName().isBlank()) {
            smallConfig.setDriverClassName(primaryHikari.getDriverClassName());
        }
        if (primaryHikari.getSchema() != null && !primaryHikari.getSchema().isBlank()) {
            smallConfig.setSchema(primaryHikari.getSchema());
        }
        if (primaryHikari.getConnectionInitSql() != null && !primaryHikari.getConnectionInitSql().isBlank()) {
            smallConfig.setConnectionInitSql(primaryHikari.getConnectionInitSql());
        }

        HikariDataSource smallMainPool = new HikariDataSource(smallConfig);
        LocalContainerEntityManagerFactoryBean emfBean = new LocalContainerEntityManagerFactoryBean();
        IdempotencyAuxTransactionExecutor smallAuxExecutor = new IdempotencyAuxTransactionExecutor(smallMainPool, 2);

        try {
            emfBean.setDataSource(smallMainPool);
            emfBean.setPackagesToScan(IdempotencyRecordEntity.class.getPackageName());
            emfBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            emfBean.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "none"));
            emfBean.afterPropertiesSet();

            EntityManagerFactory smallEmf = emfBean.getObject();
            assertThat(smallEmf).isNotNull();
            EntityManager smallEm = SharedEntityManagerCreator.createSharedEntityManager(smallEmf);
            JpaTransactionManager smallTxManager = new JpaTransactionManager(smallEmf);
            smallTxManager.afterPropertiesSet();

            IdempotencyRecordRepository smallRepo =
                    new JpaRepositoryFactory(smallEm).getRepository(IdempotencyRecordRepository.class);
            JpaIdempotencyStoreAdapter smallAdapter =
                    new JpaIdempotencyStoreAdapter(smallRepo, smallEm, smallTxManager, smallAuxExecutor);

            TransactionTemplate smallTxTemplate = new TransactionTemplate(smallTxManager);
            smallTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

            List<String> keys = new ArrayList<>(threadCount);
            for (int i = 0; i < threadCount; i++) {
                keys.add(newKey("idem-small-pool-" + i));
            }

            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch readyLatch = new CountDownLatch(threadCount);
            CountDownLatch startLatch = new CountDownLatch(1);
            CountDownLatch firstWaveAfterCheckLatch = new CountDownLatch(maxMainPoolSize);
            CountDownLatch releaseFirstWaveLatch = new CountDownLatch(1);
            AtomicInteger checkedInCount = new AtomicInteger(0);
            AtomicInteger completedCount = new AtomicInteger(0);

            try {
                List<Future<?>> futures = new ArrayList<>(threadCount);
                for (int i = 0; i < threadCount; i++) {
                    final String key = keys.get(i);
                    final String hash = sha256Hex("SMALL_POOL|" + i);
                    final String intermediateJson = "{\"step\":\"IN_PROGRESS\",\"index\":" + i + "}";
                    final String completedJson = "{\"status\":\"CONFIRMED\",\"index\":" + i + "}";

                    futures.add(executor.submit(() -> {
                        readyLatch.countDown();
                        startLatch.await();

                        smallTxTemplate.executeWithoutResult(status -> {
                            IdempotencyCheckResult check = smallAdapter.checkAndLock(key, hash, now, now);
                            assertThat(check.outcome()).isEqualTo(IdempotencyOutcome.NEW_REQUEST);
                            smallAdapter.saveInProgressData(key, intermediateJson);

                            int slot = checkedInCount.getAndIncrement();
                            if (slot < maxMainPoolSize) {
                                firstWaveAfterCheckLatch.countDown();
                                try {
                                    assertThat(releaseFirstWaveLatch.await(10, TimeUnit.SECONDS)).isTrue();
                                } catch (InterruptedException ex) {
                                    Thread.currentThread().interrupt();
                                    throw new IllegalStateException(ex);
                                }
                            }

                            smallAdapter.saveCompletedResponse(key, 201, completedJson);
                            completedCount.incrementAndGet();
                        });
                        return null;
                    }));
                }

                assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
                startLatch.countDown();

                // Đảm bảo tất cả connection của smallMainPool (2/2) đang bị giữ cùng lúc sau checkAndLock & saveInProgressData
                assertThat(firstWaveAfterCheckLatch.await(10, TimeUnit.SECONDS)).isTrue();
                releaseFirstWaveLatch.countDown();

                for (Future<?> future : futures) {
                    future.get(15, TimeUnit.SECONDS);
                }
            } finally {
                releaseFirstWaveLatch.countDown();
                executor.shutdown();
                assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            }

            assertThat(completedCount.get()).isEqualTo(threadCount);
            for (int i = 0; i < threadCount; i++) {
                String key = keys.get(i);
                IdempotencyRecordEntity persisted = idempotencyRecordRepository.findById(key).orElseThrow();
                assertThat(persisted.getResponseStatus()).isEqualTo((short) 201);
                assertThat(OBJECT_MAPPER.readTree(persisted.getResponseBodyJson()).get("index").asInt()).isEqualTo(i);
            }
        } finally {
            smallAuxExecutor.destroy();
            emfBean.destroy();
            smallMainPool.close();
        }
    }

    @Test
    void markIncompleteAfterSaveCompletedResponse_whenOuterTxCommits_restoresIntermediateBodyAndKeepsStatusNull()
            throws Exception {
        String key = newKey("idem-mark-incomplete-commit");
        String requestHash = sha256Hex("MARK_INCOMPLETE_COMMIT|200000");
        Instant now = Instant.parse("2026-10-15T19:00:00Z");
        String intermediateJson = "{\"step\":\"LOCKED\",\"amount\":200000}";
        String completedJson = "{\"status\":\"PAID\",\"receipt\":\"R-999\"}";

        txRunner.runInNewTx(() -> {
            IdempotencyCheckResult check = idempotencyStore.checkAndLock(key, requestHash, now, now);
            assertThat(check.outcome()).isEqualTo(IdempotencyOutcome.NEW_REQUEST);
            idempotencyStore.saveInProgressData(key, intermediateJson);
            return null;
        });

        // Hợp đồng cho phép commit: gọi saveCompletedResponse rồi markIncomplete và cố tình đi hết tx ngoài không ném exception
        txRunner.runInNewTx(() -> {
            IdempotencyCheckResult resume = idempotencyStore.checkAndLock(key, requestHash, now, now);
            assertThat(resume.outcome()).isEqualTo(IdempotencyOutcome.RESUME_INCOMPLETE);

            idempotencyStore.saveCompletedResponse(key, 200, completedJson);
            idempotencyStore.markIncomplete(key);
            return null;
        });

        IdempotencyRecordEntity persisted = idempotencyRecordRepository.findById(key).orElseThrow();
        assertThat(persisted.getResponseStatus()).isNull();
        assertThat(OBJECT_MAPPER.readTree(persisted.getResponseBodyJson()))
                .isEqualTo(OBJECT_MAPPER.readTree(intermediateJson));
        assertThat(idempotencyStore.isPending(key)).isTrue();
    }

    @Test
    void mockGatewayHeaderOverrideProtectionAndTimeoutExceptionMapping() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(MockPaymentGatewayAdapter.HEADER_MOCK_BEHAVIOR, "DECLINED");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            // Default adapter has allowHeaderOverride = false -> ignores X-Mock-Gateway-Behavior header
            MockPaymentGatewayAdapter defaultLockedAdapter = new MockPaymentGatewayAdapter();
            GatewayResult lockedResult = defaultLockedAdapter.charge("TX-LOCKED-HDR", new BigDecimal("100000"));
            assertThat(lockedResult.success()).isTrue();
            assertThat(lockedResult.errorCode()).isNull();

            // Test profile bean has app.payment.mock.allow-header-override=true -> header controls outcome
            GatewayResult overriddenResult = mockPaymentGatewayAdapter.charge("TX-TEST-HDR", new BigDecimal("100000"));
            assertThat(overriddenResult.success()).isFalse();
            assertThat(overriddenResult.errorCode()).isEqualTo(MockPaymentGatewayAdapter.ERROR_PAYMENT_DECLINED);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        // TIMEOUT_EXCEPTION throws PaymentGatewayTimeoutException (not generic IllegalStateException) and maps to HTTP 504
        mockPaymentGatewayAdapter.forceNextBehavior(MockPaymentGatewayAdapter.MockBehavior.TIMEOUT_EXCEPTION);
        assertThatThrownBy(() -> mockPaymentGatewayAdapter.charge("TX-TIMEOUT-EX", new BigDecimal("100000")))
                .isInstanceOf(PaymentGatewayTimeoutException.class)
                .isNotInstanceOf(IllegalStateException.class)
                .satisfies(ex -> {
                    PaymentGatewayTimeoutException timeoutEx = (PaymentGatewayTimeoutException) ex;
                    assertThat(timeoutEx.getTxId()).isEqualTo("TX-TIMEOUT-EX");
                    assertThat(timeoutEx.getOperation()).isEqualTo("charge");
                    assertThat(timeoutEx.getMessage()).contains("TX-TIMEOUT-EX").contains("đối soát");

                    ResponseEntity<Map<String, Object>> mapped =
                            globalExceptionHandler.handlePaymentGatewayTimeout(timeoutEx);
                    assertThat(mapped.getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
                    assertThat(mapped.getBody())
                            .containsEntry("status", 504)
                            .containsEntry("code", "PAYMENT_GATEWAY_TIMEOUT");
                });
    }

    private String executeIdempotentDepositCharge(
            String key,
            String txId,
            String requestHash,
            BigDecimal amount,
            Instant now,
            String responseJson,
            AtomicInteger gatewayCallCount) {
        try {
            return txRunner.runInNewTx(() -> {
                IdempotencyCheckResult check = idempotencyStore.checkAndLock(key, requestHash, now, now);
                if (check.outcome() == IdempotencyOutcome.DUPLICATE_REPLAY) {
                    assertThat(check.existingRecord().getResponseStatus()).isEqualTo(201);
                    return check.existingRecord().getResponseBodyJson();
                }
                assertThat(check.outcome()).isIn(IdempotencyOutcome.NEW_REQUEST, IdempotencyOutcome.RESUME_INCOMPLETE);

                GatewayResult result = mockPaymentGatewayAdapter.charge(txId, amount);
                gatewayCallCount.incrementAndGet();
                TransactionStatus txStatus = result.success() ? TransactionStatus.SUCCEEDED : TransactionStatus.FAILED;
                PaymentTransaction tx = PaymentTransaction.create(
                        txId, null, null, actorUserId,
                        TransactionType.DEPOSIT_CHARGE, amount,
                        txStatus, key, now
                );
                paymentTxAdapter.save(tx);
                if (!result.success()) {
                    throw new PaymentGatewayException("Gateway charge failed");
                }
                idempotencyStore.saveCompletedResponse(key, 201, responseJson);
                return responseJson;
            });
        } catch (RuntimeException ex) {
            idempotencyStore.markIncomplete(key);
            throw ex;
        }
    }

    private String newKey(String prefix) {
        String key = prefix + "-" + UUID.randomUUID();
        createdKeys.add(key);
        return key;
    }

    private String trackTxId(String txId) {
        createdTxIds.add(txId);
        return txId;
    }

    private static String sha256Hex(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @RestController
    class IdempotencyTestController {

        @PostMapping("/test/idempotency/payment")
        public ResponseEntity<Map<String, Object>> simulatePayment(
                @RequestHeader("Idempotency-Key") String idempotencyKey,
                @RequestBody String rawBody) {
            Instant now = Instant.parse("2026-10-15T15:00:00Z");
            String requestHash = sha256Hex(rawBody);
            IdempotencyCheckResult check = txRunner.runInCurrentTx(() ->
                    idempotencyStore.checkAndLock(idempotencyKey, requestHash, now, now));
            if (check.outcome() == IdempotencyOutcome.PAYLOAD_CONFLICT_422) {
                throw new ValidationException(
                        ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH,
                        ErrorCode.IDEMPOTENCY_PAYLOAD_MISMATCH.getDefaultMessage()
                );
            }
            if (check.outcome() == IdempotencyOutcome.IN_PROGRESS_409) {
                throw new ConflictException(
                        ErrorCode.CONCURRENT_CONFLICT,
                        ErrorCode.CONCURRENT_CONFLICT.getDefaultMessage()
                );
            }
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("ok", true));
        }
    }
}
