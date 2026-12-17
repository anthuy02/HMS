package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.infrastructure.domainport.JpaReferenceDataAdapters;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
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
 * Kịch bản review PR #19 (mục A) trên PostgreSQL thật, pool Hikari = 3 (tối thiểu được hỗ trợ), connection-timeout 3s:
 * request A tạo đơn giữ giao dịch ngoài (kết nối 1) và khóa loại phòng (kết nối 2); request B là
 * {@code PUT /room-types/{id}} (MANAGER) lấy kết nối 3 rồi chờ khóa loại phòng; A cần kết nối 3 cho bước 2/thu cọc.
 *
 * <p>Kết quả đo được với adapter PR #21: pool phụ của idempotency KHÔNG giúp được vì bước 2/thu cọc vẫn mở giao dịch
 * REQUIRES_NEW trên pool chính, nên A hết thời gian chờ kết nối (lỗi tạm thời, tự hết, không phải deadlock vĩnh viễn)
 * và B hoàn tất sau đó. Test này mô tả hành vi mong muốn (A tạo đơn thành công) nên đang tắt cho đến khi chốt hướng sửa
 * (đưa RoomAppService qua cổng giới hạn, bỏ giữ kết nối ở bước 2, hoặc tách pool); bật lại bằng cách bỏ @Disabled.
 */
@org.junit.jupiter.api.Disabled("Giới hạn đã biết (PR #19, mục A): PUT /room-types đồng thời có thể làm tạo đơn hết thời gian chờ"
        + " kết nối ở pool nhỏ. Cần chốt cách sửa cùng PR #21 trước khi bật.")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_roomtype_vs_create",
        "spring.datasource.hikari.maximum-pool-size=3",
        "spring.datasource.hikari.minimum-idle=3",
        "spring.datasource.hikari.connection-timeout=3000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RoomTypeUpdateVsCreatePool3IntegrationTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired RoomTypeRepository roomTypes;
    @Autowired RoomRepository rooms;
    @SpyBean JpaReferenceDataAdapters.Holidays holidays;

    private String login(String username) throws Exception {
        var r = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username", username, "password", "Hotel@2026")))).andReturn();
        return "Bearer " + json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
    }

    @Test
    void createSurvivesRoomTypeUpdateThatWaitsOnTheSameRoomTypeLock() throws Exception {
        String receptionist = login("letan01");
        String manager = login("quanly01");
        RoomTypeEntity t = new RoomTypeEntity();
        t.setRoomTypeName("CONTENDED-" + UUID.randomUUID().toString().substring(0, 8));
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
                release.await(15, TimeUnit.SECONDS);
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
                        .content(json.writeValueAsString(Map.of("name", t0(typeId), "maxCapacity", 2,
                                "baseNightlyRate", 500000)))).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                return -1;
            }
        });
        Thread.sleep(1000); // B đã lấy kết nối thứ 3 và đang chờ khóa loại phòng
        release.countDown();

        assertThat(create.get(30, TimeUnit.SECONDS)).as("tạo đơn không được hết thời gian chờ kết nối").isEqualTo(201);
        assertThat(update.get(30, TimeUnit.SECONDS)).isEqualTo(200);
    }

    private String t0(UUID id) {
        return roomTypes.findById(id).orElseThrow().getRoomTypeName();
    }
}
