package com.team12.hms.qa;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.PaymentGateway;
import com.team12.hms.domain.common.ClockProvider;
import com.team12.hms.infrastructure.domainport.JpaCleaningTaskRepositoryAdapter;
import com.team12.hms.infrastructure.domainport.JpaInvoiceRepositoryAdapter;
import com.team12.hms.infrastructure.domainport.JpaReservationRepositoryAdapter;
import com.team12.hms.infrastructure.domainport.JpaRoomRepositoryAdapter;
import com.team12.hms.infrastructure.persistence.adapter.CleaningTaskPersistenceAdapter;
import com.team12.hms.infrastructure.persistence.adapter.JpaIdempotencyStoreAdapter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hạ tầng tích hợp dùng chung cho mọi lớp QA-02:
 * một Spring context cố định, một container PostgreSQL 17, đồng hồ điều khiển được và bộ đếm gateway an toàn đa luồng.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_qa02",
        "spring.datasource.hikari.maximum-pool-size=20",
        "spring.datasource.hikari.connection-timeout=15000"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class Qa02IntegrationBase {

    protected static final ZoneId ZONE_VN = ZoneId.of("Asia/Ho_Chi_Minh");
    protected static final String SEED_PASSWORD = "Hotel@2026";
    protected static final Instant DEFAULT_NOW = LocalDate.of(2026, 8, 1)
            .atTime(LocalTime.of(9, 0))
            .atZone(ZONE_VN)
            .toInstant();

    private static final AtomicReference<JdbcTemplate> SHARED_JDBC = new AtomicReference<>();

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected JdbcTemplate jdbc;

    @MockBean protected ClockProvider clock;
    @MockBean protected PaymentGateway gateway;

    @SpyBean protected JpaReservationRepositoryAdapter reservationAdapter;
    @SpyBean protected JpaRoomRepositoryAdapter roomAdapter;
    @SpyBean protected JpaInvoiceRepositoryAdapter invoiceAdapter;
    @SpyBean protected JpaCleaningTaskRepositoryAdapter cleaningTaskAdapter;
    @SpyBean protected JpaIdempotencyStoreAdapter idempotencyStoreAdapter;
    /** Bean CleaningTaskPort mà ServiceHkAppService dùng để đọc và lưu nhiệm vụ dọn. */
    @SpyBean protected CleaningTaskPersistenceAdapter cleaningTaskPort;

    protected final AtomicReference<Instant> currentNow = new AtomicReference<>(DEFAULT_NOW);
    protected final ThreadLocal<Instant> threadClockOverride = new ThreadLocal<>();

    protected final ConcurrentHashMap<String, AtomicInteger> chargeCallsByTx = new ConcurrentHashMap<>();
    protected final ConcurrentHashMap<String, AtomicInteger> refundCallsByTx = new ConcurrentHashMap<>();
    protected final AtomicInteger totalChargeCalls = new AtomicInteger();
    protected final AtomicInteger totalRefundCalls = new AtomicInteger();
    protected volatile boolean gatewayFailCharge = false;
    protected volatile boolean gatewayFailRefund = false;

    @BeforeEach
    void qa02BaseSetUp() {
        SHARED_JDBC.set(jdbc);
        Mockito.reset(reservationAdapter, roomAdapter, invoiceAdapter, cleaningTaskAdapter, idempotencyStoreAdapter, cleaningTaskPort);
        resetClock(DEFAULT_NOW);
        resetGateway();
    }

    @AfterAll
    static void qa02AssertDbInvariantsAfterAll() {
        JdbcTemplate template = SHARED_JDBC.get();
        if (template != null) {
            DbInvariants.assertNone(template, "@AfterAll");
        }
    }

    protected void resetClock(Instant instant) {
        threadClockOverride.remove();
        currentNow.set(instant);
        when(clock.now()).thenAnswer(inv -> {
            Instant override = threadClockOverride.get();
            return override != null ? override : currentNow.get();
        });
        when(clock.today()).thenAnswer(inv -> {
            Instant override = threadClockOverride.get();
            Instant effective = override != null ? override : currentNow.get();
            return effective.atZone(ZONE_VN).toLocalDate();
        });
    }

    protected Instant setClock(LocalDate date, LocalTime time) {
        Instant instant = date.atTime(time).atZone(ZONE_VN).toInstant();
        currentNow.set(instant);
        return instant;
    }

    protected Instant setClock(Instant instant) {
        currentNow.set(instant);
        return instant;
    }

    protected Instant advanceClock(Duration duration) {
        return currentNow.updateAndGet(i -> i.plus(duration));
    }

    protected void resetGateway() {
        chargeCallsByTx.clear();
        refundCallsByTx.clear();
        totalChargeCalls.set(0);
        totalRefundCalls.set(0);
        gatewayFailCharge = false;
        gatewayFailRefund = false;

        Mockito.reset(gateway);
        when(gateway.charge(anyString(), any(BigDecimal.class))).thenAnswer(inv -> {
            String txId = inv.getArgument(0);
            totalChargeCalls.incrementAndGet();
            chargeCallsByTx.computeIfAbsent(txId, k -> new AtomicInteger()).incrementAndGet();
            if (gatewayFailCharge) {
                return new GatewayResult(false, txId, "DECLINED");
            }
            return new GatewayResult(true, txId, null);
        });
        when(gateway.refund(anyString(), any(BigDecimal.class))).thenAnswer(inv -> {
            String txId = inv.getArgument(0);
            totalRefundCalls.incrementAndGet();
            refundCallsByTx.computeIfAbsent(txId, k -> new AtomicInteger()).incrementAndGet();
            if (gatewayFailRefund) {
                return new GatewayResult(false, txId, "DECLINED");
            }
            return new GatewayResult(true, txId, null);
        });
    }

    protected int chargeCallsForKey(String idempotencyKey) {
        AtomicInteger c = chargeCallsByTx.get("TX-" + idempotencyKey);
        return c == null ? 0 : c.get();
    }

    protected int refundCallsForKey(String idempotencyKey) {
        AtomicInteger c = refundCallsByTx.get("TX-" + idempotencyKey);
        return c == null ? 0 : c.get();
    }

    protected String login(String username) throws Exception {
        return login(username, SEED_PASSWORD);
    }

    protected String login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + json.readTree(result.getResponse().getContentAsByteArray()).get("token").asText();
    }

    protected UUID userId(String username) {
        return jdbc.queryForObject("SELECT user_id FROM users WHERE username = ?", UUID.class, username);
    }

    protected UUID roomTypeIdByName(String name) {
        return jdbc.queryForObject("SELECT room_type_id FROM room_types WHERE room_type_name = ?", UUID.class, name);
    }

    protected UUID createRoomTypeSql(String prefix, long baseNightlyRate, int maxCapacity) {
        UUID id = UUID.randomUUID();
        String name = prefix + "_" + id.toString().substring(0, 8).toUpperCase();
        jdbc.update(
                "INSERT INTO room_types (room_type_id, room_type_name, base_nightly_rate, max_capacity) VALUES (?, ?, ?, ?)",
                id, name, baseNightlyRate, maxCapacity
        );
        return id;
    }

    protected UUID createRoomSql(UUID roomTypeId, String status) {
        UUID id = UUID.randomUUID();
        String roomNumber = "Q" + id.toString().replace("-", "").substring(0, 9).toUpperCase();
        jdbc.update(
                "INSERT INTO rooms (room_id, room_number, room_type_id, status) VALUES (?, ?, ?, ?)",
                id, roomNumber, roomTypeId, status
        );
        return id;
    }

    /**
     * Tạo đơn NIGHTLY trực tiếp bằng SQL kèm giao dịch DEPOSIT_CHARGE SUCCEEDED để giữ bất biến I5.
     */
    protected UUID createCheckedInReservationSql(
            UUID roomTypeId,
            UUID roomId,
            UUID createdByUserId,
            LocalDate checkInDate,
            LocalDate checkOutDate,
            Instant actualCheckInTime,
            long nightlyRate,
            long depositRequired,
            long depositPaid
    ) {
        UUID resId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO reservations (
                    reservation_id, booking_type, room_type_id, assigned_room_id, created_by_user_id,
                    status, guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                    actual_check_in_time, deposit_required, deposit_paid, snap_nightly_rate,
                    snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                ) VALUES (
                    ?, 'NIGHTLY', ?, ?, ?,
                    'CHECKED_IN', 'QA02 Guest', '0901234567', 1, ?, ?,
                    ?, ?, ?, ?, 30.00, 5.00, 10.00
                )
                """,
                resId, roomTypeId, roomId, createdByUserId,
                checkInDate, checkOutDate,
                java.sql.Timestamp.from(actualCheckInTime),
                depositRequired, depositPaid, nightlyRate
        );
        if (depositPaid > 0) {
            String depKey = UUID.randomUUID().toString();
            jdbc.update("""
                    INSERT INTO payment_transactions (
                        transaction_id, reservation_id, created_by_user_id, type, amount, status, idempotency_key
                    ) VALUES (?, ?, ?, 'DEPOSIT_CHARGE', ?, 'SUCCEEDED', ?)
                    """,
                    "TX-" + depKey, resId, createdByUserId, depositPaid, depKey
            );
        }
        return resId;
    }

    protected long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0L : value;
    }

    protected String extractErrorCode(MvcResult result) {
        try {
            byte[] bytes = result.getResponse().getContentAsByteArray();
            if (bytes.length == 0) {
                return "";
            }
            JsonNode root = json.readTree(bytes);
            return root.hasNonNull("code") ? root.get("code").asText() : "";
        } catch (Exception e) {
            return "";
        }
    }

    protected static String newKey() {
        return UUID.randomUUID().toString();
    }
}
