package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.infrastructure.persistence.entity.SystemConfigEntity;
import com.team12.hms.infrastructure.persistence.repository.HolidayRepository;
import com.team12.hms.infrastructure.persistence.repository.SystemConfigRepository;
import com.team12.hms.infrastructure.persistence.repository.VoucherRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_pricing_concurrency_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PricingConfigConcurrencyIntegrationTest {

    private static final String PASSWORD = "Hotel@2026";
    private static final int ROUNDS = 50;
    private static final Set<String> SEED_HOLIDAYS = Set.of("01-01", "04-30", "05-01", "09-02");
    private static final Set<String> SEED_VOUCHERS = Set.of("SALE10", "OFF300K");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private SystemConfigRepository systemConfigRepository;
    @Autowired private HolidayRepository holidayRepository;
    @Autowired private VoucherRepository voucherRepository;
    @Autowired private TransactionTemplate txTemplate;

    private String adminToken;
    private String managerToken;

    @BeforeEach
    void setUp() throws Exception {
        adminToken = login("admin01");
        managerToken = login("quanly01");
    }

    @AfterEach
    void cleanUp() {
        txTemplate.executeWithoutResult(status -> {
            systemConfigRepository.updateSingleton(
                    SystemConfigEntity.SINGLETON_ID,
                    new BigDecimal("30.00"),
                    new BigDecimal("5.00"),
                    new BigDecimal("10.00"),
                    Instant.now()
            );
            holidayRepository.findAll().stream()
                    .filter(h -> !SEED_HOLIDAYS.contains(h.getMonthDay()))
                    .forEach(holidayRepository::delete);
            voucherRepository.findAll().stream()
                    .filter(v -> !SEED_VOUCHERS.contains(v.getCode()))
                    .forEach(voucherRepository::delete);
        });
    }

    private String login(String username) throws Exception {
        MvcResult r = mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
    }

    @Test
    @DisplayName("TS01-BR88-05: 50 vòng, 2 Admin đồng thời PUT cọc và VAT không mất cập nhật, không 500")
    void ts01_br88_05_concurrentPartialConfigUpdates() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 1; i <= ROUNDS; i++) {
                BigDecimal deposit = BigDecimal.valueOf(1000 + i * 100L + i, 2); // 11.01 .. 60.50
                BigDecimal vat = BigDecimal.valueOf(i * 30L + 5, 2);             // 0.35 .. 15.05
                CyclicBarrier barrier = new CyclicBarrier(2);

                Future<Integer> f1 = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mvc.perform(put("/config")
                                    .header("Authorization", adminToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"depositRatePercent\": " + deposit + "}"))
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> f2 = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mvc.perform(put("/config")
                                    .header("Authorization", adminToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"vatRatePercent\": " + vat + "}"))
                            .andReturn().getResponse().getStatus();
                });

                int s1 = f1.get(15, TimeUnit.SECONDS);
                int s2 = f2.get(15, TimeUnit.SECONDS);
                assertThat(s1).as("Round %d deposit status", i).isEqualTo(200);
                assertThat(s2).as("Round %d vat status", i).isEqualTo(200);

                SystemConfigEntity row = systemConfigRepository.findById(SystemConfigEntity.SINGLETON_ID).orElseThrow();
                assertThat(row.getDepositRatePercent()).as("Round %d deposit in DB", i).isEqualByComparingTo(deposit);
                assertThat(row.getVatRatePercent()).as("Round %d vat in DB", i).isEqualByComparingTo(vat);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("TS01-BR89-05: 50 vòng, 2 luồng đồng thời POST cùng ngày lễ -> mỗi vòng 1x 201 và 1x 409")
    void ts01_br89_05_concurrentDuplicateHolidayPost() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < ROUNDS; i++) {
                int month = i < 25 ? 3 : 6;
                int day = (i % 25) + 1;
                String monthDay = String.format("%02d-%02d", month, day);
                String payload = json.writeValueAsString(Map.of("monthDay", monthDay, "name", "Lễ đồng thời " + i));
                CyclicBarrier barrier = new CyclicBarrier(2);

                Future<Integer> f1 = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mvc.perform(post("/holidays")
                                    .header("Authorization", adminToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> f2 = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mvc.perform(post("/holidays")
                                    .header("Authorization", adminToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andReturn().getResponse().getStatus();
                });

                List<Integer> statuses = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
                assertThat(statuses).as("Round %d (%s)", i, monthDay).containsExactlyInAnyOrder(201, 409);
                assertThat(holidayRepository.existsById(monthDay)).isTrue();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("TS04-BR44-05: 50 vòng, 2 luồng đồng thời POST cùng mã voucher -> mỗi vòng 1x 201 và 1x 400")
    void ts04_br44_05_concurrentDuplicateVoucherPost() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 1; i <= ROUNDS; i++) {
                String code = String.format("CONC%02d", i);
                String payload = json.writeValueAsString(Map.of(
                        "code", code,
                        "type", "PERCENT",
                        "value", 10,
                        "minNights", 1,
                        "validFrom", "2026-01-01",
                        "validTo", "2026-12-31"
                ));
                CyclicBarrier barrier = new CyclicBarrier(2);

                Future<Integer> f1 = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mvc.perform(post("/vouchers")
                                    .header("Authorization", managerToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> f2 = pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mvc.perform(post("/vouchers")
                                    .header("Authorization", managerToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(payload))
                            .andReturn().getResponse().getStatus();
                });

                List<Integer> statuses = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
                assertThat(statuses).as("Round %d (%s)", i, code).containsExactlyInAnyOrder(201, 400);
                assertThat(voucherRepository.existsById(code)).isTrue();
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
