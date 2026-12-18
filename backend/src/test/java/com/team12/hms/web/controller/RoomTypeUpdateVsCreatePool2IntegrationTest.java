package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.infrastructure.domainport.JpaReferenceDataAdapters;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Kịch bản review PR #19 (mục A) trên PostgreSQL thật với pool Hikari = 2 (nhỏ nhất được hỗ trợ), connection-timeout 3s.
 * Request A tạo đơn giữ giao dịch ngoài (kết nối 1: advisory lock + khóa loại phòng). Request B là
 * {@code PUT /room-types/{id}} (MANAGER) lấy kết nối 2 rồi chờ khóa loại phòng. A cần kết nối 2 cho bước 2/thu cọc.
 *
 * <p>Trước khi sửa: B giữ kết nối 2 vô thời hạn nên A hết thời gian chờ kết nối (500). Sau khi sửa: B chờ khóa tối đa
 * {@code lock_timeout} (= connection-timeout / 2) rồi nhả kết nối và nhận 409 CONCURRENT_CONFLICT; A lấy được kết nối
 * và tạo đơn thành công. Đồng bộ bằng latch và đọc {@code pg_stat_activity}, không dùng sleep.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_roomtype_vs_create",
        "spring.datasource.hikari.maximum-pool-size=2",
        "spring.datasource.hikari.minimum-idle=2",
        "spring.datasource.hikari.connection-timeout=3000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RoomTypeUpdateVsCreatePool2IntegrationTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired RoomTypeRepository roomTypes;
    @Autowired RoomRepository rooms;
    @Autowired DataSource dataSource;
    @SpyBean JpaReferenceDataAdapters.Holidays holidays;

    private String login(String username) throws Exception {
        var r = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username", username, "password", "Hotel@2026")))).andReturn();
        return "Bearer " + json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
    }

    /** Số phiên đang chờ một khóa (đọc qua kết nối riêng ngoài pool để không tranh kết nối của pool nhỏ). */
    private int sessionsWaitingOnLock() throws Exception {
        HikariDataSource hikari = dataSource.unwrap(HikariDataSource.class);
        try (Connection c = DriverManager.getConnection(hikari.getJdbcUrl(), hikari.getUsername(), hikari.getPassword());
             ResultSet rs = c.createStatement().executeQuery(
                     "select count(*) from pg_stat_activity where wait_event_type = 'Lock' and datname = current_database()")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void roomTypeUpdateWaitingOnTheLockDoesNotStarveTheCreateThatHoldsIt() throws Exception {
        String receptionist = login("letan01");
        String manager = login("quanly01");
        RoomTypeEntity t = new RoomTypeEntity();
        String name = "CONTENDED-" + UUID.randomUUID().toString().substring(0, 8);
        t.setRoomTypeName(name);
        t.setBaseNightlyRate(new BigDecimal("500000"));
        t.setMaxCapacity((short) 2);
        t = roomTypes.saveAndFlush(t);
        RoomEntity room = new RoomEntity();
        room.setRoomNumber("C" + System.nanoTime() % 100000);
        room.setRoomType(t);
        rooms.saveAndFlush(room);
        UUID typeId = t.getRoomTypeId();

        CountDownLatch holdingLock = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean armed = new AtomicBoolean(true);
        org.mockito.Mockito.doAnswer(inv -> {
            if (armed.compareAndSet(true, false)) {
                holdingLock.countDown();
                release.await(20, TimeUnit.SECONDS);
            }
            return inv.callRealMethod();
        }).when(holidays).findAll();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roomTypeId", typeId.toString());
        body.put("bookingType", "NIGHTLY");
        body.put("guestName", "Nguyen Van A");
        body.put("guestPhone", "0901234567");
        body.put("adultCount", 1);
        LocalDate in = LocalDate.now(ZONE).plusDays(45);
        body.put("checkInDate", in.toString());
        body.put("checkOutDate", in.plusDays(1).toString());

        CompletableFuture<Integer> create = CompletableFuture.supplyAsync(() -> {
            try {
                return mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", receptionist).header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(json.writeValueAsString(body))).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                return -1;
            }
        });
        assertThat(holdingLock.await(10, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Integer> update = CompletableFuture.supplyAsync(() -> {
            try {
                return mvc.perform(put("/room-types/" + typeId).contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", manager)
                        .content(json.writeValueAsString(Map.of("name", name, "maxCapacity", 2,
                                "baseNightlyRate", 500000)))).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                return -1;
            }
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (sessionsWaitingOnLock() < 1 && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(sessionsWaitingOnLock()).as("B đã giữ kết nối thứ 2 và đang chờ khóa loại phòng").isGreaterThanOrEqualTo(1);
        release.countDown();

        assertThat(create.get(30, TimeUnit.SECONDS)).as("tạo đơn không được hết thời gian chờ kết nối").isEqualTo(201);
        assertThat(update.get(30, TimeUnit.SECONDS)).as("B bỏ chờ khóa => 409 CONCURRENT_CONFLICT").isEqualTo(409);

        // Sau khi A xong, cập nhật loại phòng chạy bình thường.
        assertThat(mvc.perform(put("/room-types/" + typeId).contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", manager)
                .content(json.writeValueAsString(Map.of("name", name, "maxCapacity", 2, "baseNightlyRate", 500000))))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
    }
}
