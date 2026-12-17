package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Một request tạo đơn giữ nhiều kết nối cùng lúc: giao dịch ngoài (advisory lock idempotency) cộng giao dịch REQUIRES_NEW giữ khóa loại phòng cộng giao dịch của
 * bước 2 hoặc bước thu cọc. Nếu số request đồng thời bằng hoặc vượt kích thước pool thì mọi thread có thể giữ kết nối
 * thứ nhất và cùng chờ kết nối thứ hai (hold-and-wait). Lớp này chạy trên PostgreSQL thật với pool rất nhỏ và
 * connection-timeout ngắn để bắt lỗi đó; các lớp con chọn kích thước pool.
 *
 * <p>Mỗi request nhắm vào một loại phòng RIÊNG (mỗi loại 1 phòng, tạo trong setUp) để không bị tuần tự hóa bởi
 * row lock của cùng một loại phòng.
 */
abstract class SmallPoolReservationIntegrationBase {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final java.util.concurrent.atomic.AtomicInteger SEQ = new java.util.concurrent.atomic.AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired RoomTypeRepository roomTypes;
    @Autowired RoomRepository rooms;
    @Autowired ReservationRepository reservations;
    @Autowired PaymentTransactionRepository payments;

    private String receptionist;
    private final List<UUID> extraTypes = new ArrayList<>();

    /** Kích thước pool Hikari của lớp con. */
    abstract int poolSize();

    @BeforeEach
    void setUp() throws Exception {
        MvcResult r = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", "letan01", "password", "Hotel@2026"))))
                .andExpect(status().isOk()).andReturn();
        receptionist = "Bearer " + json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
        if (extraTypes.isEmpty()) {
            for (int i = 0; i < poolSize() + 3; i++) {
                RoomTypeEntity t = new RoomTypeEntity();
                int n = SEQ.incrementAndGet();
                t.setRoomTypeName("POOL" + poolSize() + "-" + n);
                t.setBaseNightlyRate(new BigDecimal("500000"));
                t.setMaxCapacity((short) 2);
                t = roomTypes.saveAndFlush(t);
                RoomEntity room = new RoomEntity();
                room.setRoomNumber("P" + n);
                room.setRoomType(t);
                rooms.saveAndFlush(room);
                extraTypes.add(t.getRoomTypeId());
            }
        }
    }

    private int createOn(UUID type, LocalDate in) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roomTypeId", type.toString());
        m.put("bookingType", "NIGHTLY");
        m.put("guestName", "Nguyen Van A");
        m.put("guestPhone", "0901234567");
        m.put("adultCount", 1);
        m.put("checkInDate", in.toString());
        m.put("checkOutDate", in.plusDays(1).toString());
        return mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", receptionist)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(json.writeValueAsString(m)))
                .andReturn().getResponse().getStatus();
    }

    /** Một request duy nhất chạy được trên pool nhỏ nhất được hỗ trợ (3 kết nối). */
    @Test
    void singleCreateNeedsAtMostThreeConnections() throws Exception {
        assertThat(createOn(extraTypes.get(0), LocalDate.now(ZONE).plusDays(40))).isEqualTo(201);
        assertThat(reservations.findAll().stream()
                .filter(r -> r.getRoomType().getRoomTypeId().equals(extraTypes.get(0))).count()).isEqualTo(1);
    }

    /** Nhiều hơn poolSize request đồng thời vào các loại phòng khác nhau: tất cả phải hoàn tất, không timeout. */
    @Test
    void moreConcurrentCreatesThanPoolSizeOnDifferentRoomTypesAllComplete() throws Exception {
        int threads = poolSize() + 3;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                UUID type = extraTypes.get(i);
                LocalDate in = LocalDate.now(ZONE).plusDays(60);
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return createOn(type, in);
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) statuses.add(f.get(90, TimeUnit.SECONDS));
            assertThat(statuses).as("poolSize=%d, %d request vào %d loại phòng khác nhau", poolSize(), threads, threads)
                    .containsOnly(201);
        } finally {
            pool.shutdownNow();
        }
        for (int i = 0; i < threads; i++) {
            UUID type = extraTypes.get(i);
            assertThat(reservations.findAll().stream()
                    .filter(r -> r.getRoomType().getRoomTypeId().equals(type)).count()).isEqualTo(1);
        }
    }
}
