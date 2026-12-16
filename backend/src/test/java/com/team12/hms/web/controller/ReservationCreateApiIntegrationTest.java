package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.PaymentGateway;
import com.team12.hms.infrastructure.persistence.entity.PaymentTransactionEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.repository.IdempotencyRecordRepository;
import com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationHolidayNightRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-05 trên PostgreSQL thật (Testcontainers): POST /reservations đi qua Security, domain service, JPA, khóa bi quan
 * {@code SELECT ... FOR UPDATE} trên loại phòng, idempotency và thanh toán cọc. Dữ liệu seed: SUITE có 1 phòng
 * (301), STANDARD có 3 phòng. Mỗi ca dùng một dải ngày riêng vì cả lớp dùng chung một container.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_reservation_create_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ReservationCreateApiIntegrationTest.GatewayConfig.class)
class ReservationCreateApiIntegrationTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String PASSWORD = "Hotel@2026";
    /** Mỗi ca nhận một dải ngày riêng cách nhau 10 ngày, bắt đầu sau hôm nay 30 ngày. */
    private static final AtomicInteger SLOT = new AtomicInteger();

    /** Cổng thanh toán có thể bật lỗi, thay cho bản giả lập luôn thành công. */
    static class ToggleGateway implements PaymentGateway {
        volatile boolean failing;
        final AtomicInteger charges = new AtomicInteger();

        @Override public GatewayResult charge(String txId, BigDecimal amount) {
            charges.incrementAndGet();
            return failing ? new GatewayResult(false, null, "DECLINED") : new GatewayResult(true, txId, null);
        }

        @Override public GatewayResult refund(String txId, BigDecimal amount) {
            return new GatewayResult(!failing, txId, failing ? "DECLINED" : null);
        }
    }

    @TestConfiguration
    static class GatewayConfig {
        @Bean @Primary
        ToggleGateway toggleGateway() { return new ToggleGateway(); }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ToggleGateway gateway;
    @Autowired ReservationRepository reservations;
    @Autowired PaymentTransactionRepository payments;
    @Autowired IdempotencyRecordRepository idempotency;
    @Autowired ReservationHolidayNightRepository holidayNights;
    @Autowired RoomTypeRepository roomTypes;

    private String receptionist;
    private UUID suite;
    private UUID standard;

    @BeforeEach
    void setUp() throws Exception {
        gateway.failing = false;
        gateway.charges.set(0);
        receptionist = login("letan01");
        suite = typeId("SUITE");
        standard = typeId("STANDARD");
    }

    private UUID typeId(String name) {
        return roomTypes.findAll().stream().filter(t -> name.equals(t.getRoomTypeName()))
                .map(RoomTypeEntity::getRoomTypeId).findFirst().orElseThrow();
    }

    private String login(String username) throws Exception {
        MvcResult r = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
    }

    private LocalDate nextSlot() {
        return LocalDate.now(ZONE).plusDays(30L + 10L * SLOT.getAndIncrement());
    }

    private Map<String, Object> nightly(UUID type, LocalDate in, int nights) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roomTypeId", type.toString());
        m.put("bookingType", "NIGHTLY");
        m.put("guestName", "Nguyen Van A");
        m.put("guestPhone", "0901234567");
        m.put("adultCount", 1);
        m.put("checkInDate", in.toString());
        m.put("checkOutDate", in.plusDays(nights).toString());
        return m;
    }

    private MockHttpServletRequestBuilder create(String token, String key, Object body) throws Exception {
        MockHttpServletRequestBuilder b = post("/reservations").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
        if (token != null) b.header("Authorization", token);
        if (key != null) b.header("Idempotency-Key", key);
        return b;
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    // ------------------------------------------------------------------ luồng chính

    @Test
    void createsConfirmedReservationWithSnapshotDepositAndPaymentRecord() throws Exception {
        LocalDate in = nextSlot();
        String key = key();
        MvcResult res = mvc.perform(create(receptionist, key, nightly(standard, in, 3)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.totalPrice").value(1800000))
                .andExpect(jsonPath("$.depositRequired").value(540000))
                .andExpect(jsonPath("$.depositPaid").value(540000))
                .andReturn();
        UUID id = UUID.fromString(json.readTree(res.getResponse().getContentAsByteArray()).get("id").asText());

        ReservationEntity e = reservations.findById(id).orElseThrow();
        assertThat(e.getStatus()).isEqualTo("CONFIRMED");
        assertThat(e.getBookingType()).isEqualTo("NIGHTLY");
        assertThat(e.getDepositRequired()).isEqualByComparingTo("540000");
        assertThat(e.getDepositPaid()).isEqualByComparingTo(e.getDepositRequired());
        assertThat(e.getSnapNightlyRate()).isEqualByComparingTo("600000");
        assertThat(e.getSnapDepositRatePercent()).isEqualByComparingTo("30");
        assertThat(e.getSnapServiceFeeRatePercent()).isEqualByComparingTo("5");
        assertThat(e.getSnapVatRatePercent()).isEqualByComparingTo("10");
        assertThat(e.getCheckInDate()).isEqualTo(in);
        assertThat(e.getCheckOutDate()).isEqualTo(in.plusDays(3));

        PaymentTransactionEntity tx = payments.findByIdempotencyKey(key).orElseThrow();
        assertThat(tx.getTransactionId()).isEqualTo("TX-" + key);
        assertThat(tx.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(tx.getType()).isEqualTo("DEPOSIT_CHARGE");
        assertThat(tx.getReservationId()).isEqualTo(id);
        assertThat(tx.getAmount()).isEqualByComparingTo("540000");

        var record = idempotency.findById(key).orElseThrow();
        assertThat(record.getResponseStatus()).isEqualTo((short) 201);
        assertThat(record.getRequestHash()).matches("[0-9a-f]{64}");
    }

    @Test
    void snapshotsHolidayNights() throws Exception {
        // chọn đêm 30/04 -> 01/05 của năm kế tiếp để có 2 đêm lễ (04-30 và 05-01)
        LocalDate in = LocalDate.of(LocalDate.now(ZONE).getYear() + 1, 4, 30);
        MvcResult res = mvc.perform(create(receptionist, key(), nightly(typeId("DELUXE"), in, 2)))
                .andExpect(status().isCreated()).andReturn();
        UUID id = UUID.fromString(json.readTree(res.getResponse().getContentAsByteArray()).get("id").asText());
        assertThat(holidayNights.findByReservationId(id)).extracting("monthDay").containsExactlyInAnyOrder("04-30", "05-01");
    }

    @Test
    void hourlyReservationIsStoredWithItsTimeWindow() throws Exception {
        LocalDate day = nextSlot();
        Map<String, Object> body = nightly(standard, day, 0);
        body.put("bookingType", "HOURLY");
        body.remove("checkOutDate");
        body.put("hourlyStartTime", "08:00");
        body.put("hourlyDurationHours", 4);
        MvcResult res = mvc.perform(create(receptionist, key(), body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.depositRequired").value(72000)) // 600.000 x 40% x 30%
                .andReturn();
        UUID id = UUID.fromString(json.readTree(res.getResponse().getContentAsByteArray()).get("id").asText());
        ReservationEntity e = reservations.findById(id).orElseThrow();
        assertThat(e.getBookingType()).isEqualTo("HOURLY");
        assertThat(e.getHourlyStartTime()).hasToString("08:00");
        assertThat(e.getHourlyDurationHours()).isEqualTo((short) 4);
        assertThat(e.getCheckOutDate()).isEqualTo(day);
    }

    // ------------------------------------------------------------------ thứ tự 401 -> 403 -> 400 -> 422

    @Test
    void requestOrderingAcrossTheFullStack() throws Exception {
        LocalDate in = nextSlot();
        mvc.perform(create(null, null, "junk")).andExpect(status().isUnauthorized());
        mvc.perform(create("Bearer " + UUID.randomUUID(), key(), nightly(standard, in, 1))).andExpect(status().isUnauthorized());
        for (String forbidden : new String[] {"admin01", "donphong01"}) {
            mvc.perform(create(login(forbidden), null, "junk")).andExpect(status().isForbidden());
        }
        mvc.perform(create(receptionist, null, nightly(standard, in, 1))).andExpect(status().isBadRequest());
        Map<String, Object> badPhone = nightly(standard, in, 1);
        badPhone.put("guestPhone", "12345");
        mvc.perform(create(receptionist, key(), badPhone)).andExpect(status().isUnprocessableEntity());
        mvc.perform(create(login("quanly01"), key(), nightly(standard, in, 1))).andExpect(status().isCreated());
        assertThat(reservations.countOverlappingReservations(standard, in, in.plusDays(1))).isEqualTo(1);
    }

    // ------------------------------------------------------------------ idempotency

    @Test
    void replayReturnsTheOriginalResponseAndNeverChargesTwice() throws Exception {
        LocalDate in = nextSlot();
        String key = key();
        Map<String, Object> body = nightly(suite, in, 1);
        MvcResult first = mvc.perform(create(receptionist, key, body)).andExpect(status().isCreated()).andReturn();
        MvcResult again = mvc.perform(create(receptionist, key, body)).andExpect(status().isCreated()).andReturn();
        JsonNode a = json.readTree(first.getResponse().getContentAsByteArray());
        JsonNode b = json.readTree(again.getResponse().getContentAsByteArray());
        assertThat(b.get("id")).isEqualTo(a.get("id"));
        assertThat(b.get("depositPaid")).isEqualTo(a.get("depositPaid"));
        assertThat(gateway.charges.get()).isEqualTo(1);
        assertThat(reservations.countOverlappingReservations(suite, in, in.plusDays(1))).isEqualTo(1);

        Map<String, Object> different = nightly(suite, in, 2);
        mvc.perform(create(receptionist, key, different)).andExpect(status().isUnprocessableEntity());
        assertThat(gateway.charges.get()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ gateway lỗi

    @Test
    void gatewayFailureLeavesNoConfirmedReservation() throws Exception {
        LocalDate in = nextSlot();
        String key = key();
        gateway.failing = true;
        mvc.perform(create(receptionist, key, nightly(suite, in, 1)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("PAYMENT_GATEWAY_FAILED"));
        assertThat(reservations.countOverlappingReservations(suite, in, in.plusDays(1))).isZero();
        PaymentTransactionEntity tx = payments.findByIdempotencyKey(key).orElseThrow();
        assertThat(tx.getStatus()).isEqualTo("FAILED");
        assertThat(tx.getReservationId()).isNull();

        gateway.failing = false; // cùng key, cổng đã hồi phục: tạo đơn một lần
        mvc.perform(create(receptionist, key, nightly(suite, in, 1))).andExpect(status().isCreated());
        assertThat(reservations.countOverlappingReservations(suite, in, in.plusDays(1))).isEqualTo(1);
        assertThat(payments.findByIdempotencyKey(key).orElseThrow().getStatus()).isEqualTo("SUCCEEDED");
    }

    // ------------------------------------------------------------------ tồn phòng nối tiếp & đa luồng

    @Test
    void backToBackSuiteStaysAndHourlyGapFitButOverlapIsRejected() throws Exception {
        LocalDate d = nextSlot();
        mvc.perform(create(receptionist, key(), nightly(suite, d, 1))).andExpect(status().isCreated());
        mvc.perform(create(receptionist, key(), nightly(suite, d.plusDays(2), 1))).andExpect(status().isCreated());
        mvc.perform(create(receptionist, key(), nightly(suite, d.plusDays(1), 1))).andExpect(status().isCreated());
        mvc.perform(create(receptionist, key(), nightly(suite, d, 2))).andExpect(status().isConflict());

        // thuê giờ 12:00-14:00 ở ngày trống: lần đầu vừa khít, lần hai cùng khung bị từ chối
        Map<String, Object> hourly = nightly(suite, d.plusDays(5), 0);
        hourly.put("bookingType", "HOURLY");
        hourly.remove("checkOutDate");
        hourly.put("hourlyStartTime", "12:00");
        hourly.put("hourlyDurationHours", 2);
        mvc.perform(create(receptionist, key(), hourly)).andExpect(status().isCreated());
        mvc.perform(create(receptionist, key(), hourly)).andExpect(status().isConflict());
    }

    @Test
    void nPlusOneRequestsForTheLastSuiteYieldExactlyOneCreatedAndOneConflict() throws Exception {
        for (int round = 0; round < 5; round++) {
            LocalDate in = nextSlot();
            List<Integer> statuses = race(2, i -> create(receptionist, key(), nightly(suite, in, 1)));
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
            assertThat(reservations.countOverlappingReservations(suite, in, in.plusDays(1))).isEqualTo(1);
        }
    }

    @Test
    void nPlusOneRequestsForTheLastThreeStandardRoomsYieldThreeCreatedAndOneConflict() throws Exception {
        LocalDate in = nextSlot();
        gateway.charges.set(0);
        List<Integer> statuses = race(4, i -> create(receptionist, key(), nightly(standard, in, 1)));
        assertThat(statuses.stream().filter(s -> s == 201)).hasSize(3);
        assertThat(statuses.stream().filter(s -> s == 409)).hasSize(1);
        assertThat(reservations.countOverlappingReservations(standard, in, in.plusDays(1))).isEqualTo(3);
        assertThat(gateway.charges.get()).isEqualTo(3); // yêu cầu thua không bị thu cọc
    }

    @Test
    void sameKeyRacedTwiceCreatesOneReservation() throws Exception {
        LocalDate in = nextSlot();
        String key = key();
        Map<String, Object> body = nightly(suite, in, 1);
        List<Integer> statuses = race(2, i -> create(receptionist, key, body));
        assertThat(statuses).allMatch(s -> s == 201 || s == 409);
        assertThat(statuses).contains(201);
        assertThat(reservations.countOverlappingReservations(suite, in, in.plusDays(1))).isEqualTo(1);
        assertThat(gateway.charges.get()).isEqualTo(1);
    }


    // ------------------------------------------------------------------ Idempotency an toàn đa instance (review PR #19)

    private static final String H1 = "a".repeat(64);
    private static final String H2 = "b".repeat(64);

    @Autowired org.springframework.transaction.PlatformTransactionManager txManager;

    @Test
    void inFlightKeyOfOneInstanceIsSeenByAnotherInstanceThroughTheDatabase() {
        var instanceA = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        var instanceB = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        String key = "multi-" + UUID.randomUUID();
        java.time.Instant now = java.time.Instant.now();

        assertThat(instanceA.checkAndLock(key, H1, now, now).outcome())
                .isEqualTo(com.hms.domain.port.IdempotencyOutcome.NEW_REQUEST);
        // Instance B không chia sẻ bộ nhớ với A nhưng vẫn phải thấy lease còn hạn: không được thu cọc lần hai.
        assertThat(instanceB.checkAndLock(key, H1, now, now).outcome())
                .isEqualTo(com.hms.domain.port.IdempotencyOutcome.IN_PROGRESS_409);
        assertThat(instanceB.checkAndLock(key, H2, now, now).outcome())
                .isEqualTo(com.hms.domain.port.IdempotencyOutcome.PAYLOAD_CONFLICT_422);

        // A nhả lease (lỗi giữa chừng): B được tiếp tục.
        instanceA.markIncomplete(key);
        assertThat(instanceB.checkAndLock(key, H1, now, now).outcome())
                .isEqualTo(com.hms.domain.port.IdempotencyOutcome.RESUME_INCOMPLETE);
    }

    @Test
    void expiredLeaseOfACrashedInstanceLetsAnotherInstanceResume() {
        var instanceA = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        var instanceB = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        String key = "crash-" + UUID.randomUUID();
        java.time.Instant now = java.time.Instant.now();

        instanceA.checkAndLock(key, H1, now, now);                    // A chết, không bao giờ nhả lease
        java.time.Instant later = now.plus(java.time.Duration.ofMinutes(3));
        assertThat(instanceB.checkAndLock(key, H1, now, later).outcome())
                .isEqualTo(com.hms.domain.port.IdempotencyOutcome.RESUME_INCOMPLETE);
    }

    // ------------------------------------------------------------------ CORS (review PR #19)

    @Test
    void corsAllowsConfiguredFrontendOriginAndRejectsOthers() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/reservations")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Idempotency-Key,Authorization"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/reservations")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ review lần 2

    @Test
    void leaseOfAnOldProcessCannotReleaseOrCompleteTheLeaseOfANewerOne() {
        var a = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        var b = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        var c = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        String key = "abc-" + UUID.randomUUID();
        java.time.Instant t0 = java.time.Instant.now();
        java.time.Instant t3 = t0.plus(java.time.Duration.ofMinutes(3));

        // A nhận key rồi xử lý quá 2 phút; B nhận lại sau khi lease của A hết hạn.
        assertThat(a.checkAndLock(key, H1, t0, t0).outcome()).isEqualTo(com.hms.domain.port.IdempotencyOutcome.NEW_REQUEST);
        assertThat(b.checkAndLock(key, H1, t0, t3).outcome()).isEqualTo(com.hms.domain.port.IdempotencyOutcome.RESUME_INCOMPLETE);

        // A lỗi và nhả lease: không được ảnh hưởng lease của B.
        a.markIncomplete(key);
        assertThat(c.checkAndLock(key, H1, t0, t3).outcome()).isEqualTo(com.hms.domain.port.IdempotencyOutcome.IN_PROGRESS_409);

        // A không được ghi dữ liệu hay hoàn tất khi đã mất lease.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> a.saveInProgressData(key, "{}"))
                .isInstanceOf(com.hms.domain.exception.ConflictException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> a.saveCompletedResponse(key, 201, "{}"))
                .isInstanceOf(com.hms.domain.exception.ConflictException.class);
        assertThat(idempotency.findById(key).orElseThrow().getResponseStatus()).isNull();
        assertThat(c.checkAndLock(key, H1, t0, t3).outcome()).isEqualTo(com.hms.domain.port.IdempotencyOutcome.IN_PROGRESS_409);

        // B vẫn là chủ lease: nhả được, rồi retry mới tiếp tục được.
        b.markIncomplete(key);
        assertThat(c.checkAndLock(key, H1, t0, t3).outcome()).isEqualTo(com.hms.domain.port.IdempotencyOutcome.RESUME_INCOMPLETE);
    }

    @Test
    void replayReturnsTheWholeFirstResponseEvenIfTheRoomTypeWasRenamedMeanwhile() throws Exception {
        LocalDate in = nextSlot();
        String key = key();
        Map<String, Object> body = nightly(typeId("DELUXE"), in, 1);
        MvcResult first = mvc.perform(create(receptionist, key, body)).andExpect(status().isCreated()).andReturn();

        RoomTypeEntity deluxe = roomTypes.findById(typeId("DELUXE")).orElseThrow();
        String original = deluxe.getRoomTypeName();
        try {
            deluxe.setRoomTypeName("DELUXE-RENAMED");
            roomTypes.saveAndFlush(deluxe);
            MvcResult replay = mvc.perform(create(receptionist, key, body)).andExpect(status().isCreated()).andReturn();
            assertThat(json.readTree(replay.getResponse().getContentAsByteArray()))
                    .isEqualTo(json.readTree(first.getResponse().getContentAsByteArray()));
            assertThat(json.readTree(replay.getResponse().getContentAsByteArray()).get("roomTypeName").asText())
                    .isEqualTo("DELUXE");
            assertThat(gateway.charges.get()).isEqualTo(1);
        } finally {
            deluxe.setRoomTypeName(original);
            roomTypes.saveAndFlush(deluxe);
        }
    }

    @Test
    void reservationCodeIsTheSameInPostGetByIdAndList() throws Exception {
        MvcResult res = mvc.perform(create(receptionist, key(), nightly(standard, nextSlot(), 1)))
                .andExpect(status().isCreated()).andReturn();
        var created = json.readTree(res.getResponse().getContentAsByteArray());
        String code = created.get("reservationCode").asText();
        String id = created.get("id").asText();
        assertThat(code).startsWith("RES-");

        var detail = json.readTree(mvc.perform(get("/reservations/" + id).header("Authorization", receptionist))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(detail.get("reservationCode").asText()).isEqualTo(code);

        var list = json.readTree(mvc.perform(get("/reservations").header("Authorization", receptionist))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        boolean found = false;
        for (var item : list) {
            assertThat(item.get("reservationCode").isNull()).isFalse();
            if (id.equals(item.get("id").asText())) {
                assertThat(item.get("reservationCode").asText()).isEqualTo(code);
                found = true;
            }
        }
        assertThat(found).isTrue();
    }

    @Test
    void keyThatIsNotAUuidIsRejectedWith400() throws Exception {
        mvc.perform(create(receptionist, "key-123", nightly(standard, nextSlot(), 1)))
                .andExpect(status().isBadRequest());
        assertThat(idempotency.findById("key-123")).isEmpty();
    }

    @Test
    void commitFailureAfterSaveCompletedResponseReleasesTheLeaseSoRetryIsNotBlocked() {
        var store = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        String key = UUID.randomUUID().toString();
        java.time.Instant now = java.time.Instant.now();
        var tx = new org.springframework.transaction.support.TransactionTemplate(txManager);

        assertThat(store.checkAndLock(key, H1, now, now).outcome()).isEqualTo(com.hms.domain.port.IdempotencyOutcome.NEW_REQUEST);
        // Giao dịch ngoài: saveCompletedResponse chạy xong rồi COMMIT thất bại (beforeCommit ném lỗi).
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            store.saveCompletedResponse(key, 201, "{}");
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void beforeCommit(boolean readOnly) { throw new IllegalStateException("commit failed"); }
                    });
        })).isInstanceOf(RuntimeException.class);
        assertThat(idempotency.findById(key).orElseThrow().getResponseStatus()).isNull();

        store.markIncomplete(key);   // ReservationService gọi sau khi giao dịch ngoài lỗi
        assertThat(store.checkAndLock(key, H1, now, now).outcome())
                .isEqualTo(com.hms.domain.port.IdempotencyOutcome.RESUME_INCOMPLETE);
    }

    @Test
    void successfulCommitDropsOwnershipSoALateMarkIncompleteDoesNothing() {
        var store = new com.team12.hms.infrastructure.domainport.JpaIdempotencyStoreAdapter(idempotency, roomTypes, txManager);
        String key = UUID.randomUUID().toString();
        java.time.Instant now = java.time.Instant.now();
        store.checkAndLock(key, H1, now, now);
        new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> store.saveCompletedResponse(key, 201, "{}"));
        store.markIncomplete(key);
        assertThat(idempotency.findById(key).orElseThrow().getResponseStatus()).isEqualTo((short) 201);
        assertThat(store.checkAndLock(key, H1, now, now).outcome())
                .isEqualTo(com.hms.domain.port.IdempotencyOutcome.DUPLICATE_REPLAY);
    }
    @FunctionalInterface
    private interface RequestFactory {
        MockHttpServletRequestBuilder build(int index) throws Exception;
    }

    /** Bắn {@code threads} request cùng lúc qua {@link CyclicBarrier} và trả về mã HTTP của từng request. */
    private List<Integer> race(int threads, RequestFactory factory) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int index = i;
                MockHttpServletRequestBuilder request = factory.build(index);
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mvc.perform(request).andReturn().getResponse().getStatus();
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) statuses.add(f.get(60, TimeUnit.SECONDS));
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }
}
