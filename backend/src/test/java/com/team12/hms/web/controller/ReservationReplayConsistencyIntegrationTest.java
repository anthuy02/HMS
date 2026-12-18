package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.infrastructure.payment.MockPaymentGatewayAdapter;
import com.team12.hms.infrastructure.persistence.adapter.JpaIdempotencyStoreAdapter;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.repository.IdempotencyRecordRepository;
import com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * BR-90: replay phải trả đúng nội dung lần đầu, kể cả {@code roomTypeName}. Tên được chốt nguyên tử cùng lúc đánh dấu
 * hoàn tất ({@code RoomNameFreezingIdempotencyStore}), nên không có khoảng hở "đã hoàn tất nhưng chưa chốt tên". Các ca
 * dưới đây dừng request #1 NGAY SAU {@code saveCompletedResponse} (trước khi giao dịch ngoài commit) bằng latch, không
 * dùng sleep.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_replay_consistency")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReservationReplayConsistencyIntegrationTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final java.util.concurrent.atomic.AtomicInteger SLOT = new java.util.concurrent.atomic.AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired RoomTypeRepository roomTypes;
    @Autowired RoomRepository rooms;
    @Autowired ReservationRepository reservations;
    @Autowired PaymentTransactionRepository payments;
    @Autowired IdempotencyRecordRepository idempotency;
    @SpyBean JpaIdempotencyStoreAdapter store;
    @SpyBean MockPaymentGatewayAdapter gateway;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private int waitingOnLock() {
        Integer n = jdbc.queryForObject(
                "select count(*) from pg_stat_activity where wait_event_type = 'Lock' and datname = current_database()",
                Integer.class);
        return n == null ? 0 : n;
    }

    private String receptionist;
    private String manager;
    private UUID typeId;
    private String typeName;

    @BeforeEach
    void setUp() throws Exception {
        Mockito.reset(store, gateway);
        receptionist = login("letan01");
        manager = login("quanly01");
        RoomTypeEntity t = new RoomTypeEntity();
        typeName = "REPLAY-" + UUID.randomUUID().toString().substring(0, 8);
        t.setRoomTypeName(typeName);
        t.setBaseNightlyRate(new BigDecimal("500000"));
        t.setMaxCapacity((short) 2);
        t = roomTypes.saveAndFlush(t);
        RoomEntity room = new RoomEntity();
        room.setRoomNumber("R" + System.nanoTime() % 1000000);
        room.setRoomType(t);
        rooms.saveAndFlush(room);
        typeId = t.getRoomTypeId();
    }

    private String login(String username) throws Exception {
        MvcResult r = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username", username, "password", "Hotel@2026")))).andReturn();
        return "Bearer " + json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
    }

    private Map<String, Object> body(LocalDate in) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roomTypeId", typeId.toString());
        m.put("bookingType", "NIGHTLY");
        m.put("guestName", "Nguyen Van A");
        m.put("guestPhone", "0901234567");
        m.put("adultCount", 1);
        m.put("checkInDate", in.toString());
        m.put("checkOutDate", in.plusDays(1).toString());
        return m;
    }

    private MvcResult create(String key, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", receptionist).header("Idempotency-Key", key)
                .content(json.writeValueAsString(body))).andReturn();
    }

    private static LocalDate slot() {
        return LocalDate.now(ZONE).plusDays(60L + 5L * SLOT.getAndIncrement());
    }

    /** Dừng request đầu tiên ngay sau saveCompletedResponse (giao dịch ngoài chưa commit). */
    private CountDownLatch[] pauseAfterCompletion() {
        CountDownLatch paused = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean armed = new AtomicBoolean(true);
        Mockito.doAnswer(inv -> {
            Object r = inv.callRealMethod();
            if (armed.compareAndSet(true, false)) {
                paused.countDown();
                release.await(20, TimeUnit.SECONDS);
            }
            return r;
        }).when(store).saveCompletedResponse(Mockito.anyString(), Mockito.anyInt(), Mockito.anyString());
        return new CountDownLatch[] {paused, release};
    }

    private String frozenNameInDb(String key) {
        String b64 = idempotency.findById(key).orElseThrow().getResponseBodyJson().contains("roomTypeNameB64")
                ? json.valueToTree(readBody(key)).get("roomTypeNameB64").asText() : null;
        return b64 == null ? null : new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
    }

    private Map<?, ?> readBody(String key) {
        try {
            return json.readValue(idempotency.findById(key).orElseThrow().getResponseBodyJson(), Map.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Kịch bản 1: request #2 cùng key đến khi #1 đã đánh dấu hoàn tất nhưng chưa thoát giao dịch ngoài. */
    @Test
    void secondRequestDuringTheCompletionWindowNeverSeesAPartialResponse() throws Exception {
        String key = UUID.randomUUID().toString();
        Map<String, Object> body = body(slot());
        CountDownLatch[] l = pauseAfterCompletion();
        CompletableFuture<MvcResult> first = CompletableFuture.supplyAsync(() -> {
            try { return create(key, body); } catch (Exception e) { throw new IllegalStateException(e); }
        });
        assertThat(l[0].await(15, TimeUnit.SECONDS)).isTrue();

        // #2: advisory lock còn do #1 giữ, bản ghi chưa commit => 409, không bao giờ là phản hồi thiếu tên.
        MvcResult second = create(key, body);
        assertThat(second.getResponse().getStatus()).isEqualTo(409);

        l[1].countDown();
        MvcResult firstDone = first.get(20, TimeUnit.SECONDS);
        assertThat(firstDone.getResponse().getStatus()).isEqualTo(201);
        JsonNode created = json.readTree(firstDone.getResponse().getContentAsByteArray());
        assertThat(created.get("roomTypeName").asText()).isEqualTo(typeName);

        MvcResult replay = create(key, body);
        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(json.readTree(replay.getResponse().getContentAsByteArray())).isEqualTo(created);
        assertThat(frozenNameInDb(key)).isEqualTo(typeName);
        Mockito.verify(gateway, Mockito.times(1)).charge(Mockito.anyString(), Mockito.any());
    }

    /** Kịch bản 2: lỗi ngay sau khi đánh dấu hoàn tất => rollback trọn gói, retry hoàn tất nhất quán và không thu cọc lần hai. */
    @Test
    void failureRightAfterCompletionRollsBackTogetherAndRetryIsConsistent() throws Exception {
        String key = UUID.randomUUID().toString();
        LocalDate in = slot();
        Map<String, Object> body = body(in);
        AtomicBoolean fail = new AtomicBoolean(true);
        Mockito.doAnswer(inv -> {
            Object r = inv.callRealMethod();
            if (fail.compareAndSet(true, false)) throw new IllegalStateException("boom after saveCompletedResponse");
            return r;
        }).when(store).saveCompletedResponse(Mockito.anyString(), Mockito.anyInt(), Mockito.anyString());

        assertThatThrownBy(() -> create(key, body)).hasRootCauseMessage("boom after saveCompletedResponse");

        // Không có trạng thái nửa vời: chưa hoàn tất, chưa có tên chốt, không có đơn; cọc SUCCEEDED còn nguyên.
        var record = idempotency.findById(key).orElseThrow();
        assertThat(record.getResponseStatus()).isNull();
        assertThat(record.getResponseBodyJson()).doesNotContain("roomTypeNameB64");
        assertThat(reservations.countOverlappingReservations(typeId, in, in.plusDays(1))).isZero();
        assertThat(payments.findByIdempotencyKey(key).orElseThrow().getStatus()).isEqualTo("SUCCEEDED");

        MvcResult retry = create(key, body);
        assertThat(retry.getResponse().getStatus()).isEqualTo(201);
        assertThat(json.readTree(retry.getResponse().getContentAsByteArray()).get("roomTypeName").asText()).isEqualTo(typeName);
        assertThat(frozenNameInDb(key)).isEqualTo(typeName);
        assertThat(reservations.countOverlappingReservations(typeId, in, in.plusDays(1))).isEqualTo(1);
        Mockito.verify(gateway, Mockito.times(1)).charge(Mockito.anyString(), Mockito.any());
    }

    /** Kịch bản 3: đổi tên loại phòng đúng lúc giữa chừng => #1, replay và response_body_json đều theo tên lúc tạo. */
    @Test
    void renameDuringTheWindowKeepsFirstResponseReplayAndStoredBodyConsistent() throws Exception {
        String key = UUID.randomUUID().toString();
        Map<String, Object> body = body(slot());
        CountDownLatch[] l = pauseAfterCompletion();
        CompletableFuture<MvcResult> first = CompletableFuture.supplyAsync(() -> {
            try { return create(key, body); } catch (Exception e) { throw new IllegalStateException(e); }
        });
        assertThat(l[0].await(15, TimeUnit.SECONDS)).isTrue();

        // PUT đổi tên phải chờ khóa loại phòng do #1 giữ (không đổi được tên giữa chừng).
        String renamed = typeName + "-RENAMED";
        CompletableFuture<Integer> rename = CompletableFuture.supplyAsync(() -> {
            try {
                return mvc.perform(put("/room-types/" + typeId).contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", manager)
                        .content(json.writeValueAsString(Map.of("name", renamed, "maxCapacity", 2,
                                "baseNightlyRate", 500000)))).andReturn().getResponse().getStatus();
            } catch (Exception e) { throw new IllegalStateException(e); }
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (waitingOnLock() < 1 && System.nanoTime() < deadline) Thread.onSpinWait();
        assertThat(waitingOnLock()).as("PUT đang chờ khóa loại phòng do request #1 giữ").isGreaterThanOrEqualTo(1);
        assertThat(rename.isDone()).isFalse();
        l[1].countDown();

        MvcResult firstDone = first.get(20, TimeUnit.SECONDS);
        assertThat(firstDone.getResponse().getStatus()).isEqualTo(201);
        assertThat(rename.get(20, TimeUnit.SECONDS)).isEqualTo(200);
        JsonNode created = json.readTree(firstDone.getResponse().getContentAsByteArray());
        assertThat(created.get("roomTypeName").asText()).isEqualTo(typeName);

        MvcResult replay = create(key, body);
        assertThat(json.readTree(replay.getResponse().getContentAsByteArray())).isEqualTo(created);
        assertThat(frozenNameInDb(key)).isEqualTo(typeName);
        assertThat(roomTypes.findById(typeId).orElseThrow().getRoomTypeName()).isEqualTo(renamed);
    }
}
