package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.domain.common.ClockProvider;
import com.team12.hms.infrastructure.persistence.entity.HolidayEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.entity.ServiceCatalogItemEntity;
import com.team12.hms.infrastructure.persistence.entity.SystemConfigEntity;
import com.team12.hms.infrastructure.persistence.entity.VoucherEntity;
import com.team12.hms.infrastructure.persistence.repository.HolidayRepository;
import com.team12.hms.infrastructure.persistence.repository.IdempotencyRecordRepository;
import com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationHolidayNightRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import com.team12.hms.infrastructure.persistence.repository.ServiceCatalogItemRepository;
import com.team12.hms.infrastructure.persistence.repository.SystemConfigRepository;
import com.team12.hms.infrastructure.persistence.repository.VoucherRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_pricing_config_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PricingConfigApiIntegrationTest {

    // 2026-12-11 10:00:00 Asia/Ho_Chi_Minh = 2026-12-11T03:00:00Z
    private static final Instant NOW = Instant.parse("2026-12-11T03:00:00Z");
    private static final String PASSWORD = "Hotel@2026";

    private static final Set<String> SEED_HOLIDAYS = Set.of("01-01", "04-30", "05-01", "09-02");
    private static final Set<String> SEED_CATALOG_CODES = Set.of("MB01", "MB02", "MB03", "MB04", "MB05", "LD01");
    private static final Set<String> SEED_VOUCHER_CODES = Set.of("SALE10", "OFF300K");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private SystemConfigRepository systemConfigRepository;
    @Autowired private HolidayRepository holidayRepository;
    @Autowired private ServiceCatalogItemRepository serviceCatalogRepository;
    @Autowired private VoucherRepository voucherRepository;
    @Autowired private RoomTypeRepository roomTypeRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private ReservationHolidayNightRepository reservationHolidayNightRepository;
    @Autowired private PaymentTransactionRepository paymentTransactionRepository;
    @Autowired private IdempotencyRecordRepository idempotencyRecordRepository;
    @Autowired private TransactionTemplate txTemplate;
    @Autowired private com.team12.hms.application.port.out.HolidayPort holidayPort;
    @MockBean private ClockProvider clock;

    private final AtomicReference<Instant> currentInstant = new AtomicReference<>();

    private String adminToken;
    private String managerToken;
    private String receptionistToken;
    private String housekeeperToken;

    @BeforeEach
    void setUp() throws Exception {
        currentInstant.set(NOW);
        when(clock.now()).thenAnswer(call -> currentInstant.get());
        when(clock.today()).thenAnswer(call -> currentInstant.get().atZone(ClockProvider.ZONE_VN).toLocalDate());

        adminToken = login("admin01");
        managerToken = login("quanly01");
        receptionistToken = login("letan01");
        housekeeperToken = login("donphong01");
    }

    @AfterEach
    void restoreSeedState() {
        txTemplate.executeWithoutResult(status -> {
            reservationHolidayNightRepository.deleteAll();
            paymentTransactionRepository.deleteAll();
            idempotencyRecordRepository.deleteAll();
            reservationRepository.deleteAll();

            systemConfigRepository.updateSingleton(
                    SystemConfigEntity.SINGLETON_ID,
                    new BigDecimal("30.00"),
                    new BigDecimal("5.00"),
                    new BigDecimal("10.00"),
                    NOW
            );

            holidayRepository.findAll().stream()
                    .filter(h -> !SEED_HOLIDAYS.contains(h.getMonthDay()))
                    .forEach(holidayRepository::delete);
            ensureHoliday("01-01", "Tết Dương lịch");
            ensureHoliday("04-30", "Ngày Giải phóng miền Nam");
            ensureHoliday("05-01", "Quốc tế Lao động");
            ensureHoliday("09-02", "Quốc khánh");

            serviceCatalogRepository.findAll().stream()
                    .filter(i -> !SEED_CATALOG_CODES.contains(i.getCode()))
                    .forEach(serviceCatalogRepository::delete);
            ServiceCatalogItemEntity mb02 = serviceCatalogRepository.findById("MB02").orElseThrow();
            mb02.setName("Nước ngọt lon");
            mb02.setCategory("MINIBAR");
            mb02.setUnitPrice(new BigDecimal("25000"));
            mb02.setActive(true);
            serviceCatalogRepository.save(mb02);

            voucherRepository.findAll().stream()
                    .filter(v -> !SEED_VOUCHER_CODES.contains(v.getCode()))
                    .forEach(voucherRepository::delete);
            VoucherEntity sale10 = voucherRepository.findById("SALE10").orElseThrow();
            sale10.setType("PERCENT");
            sale10.setValue(new BigDecimal("10.00"));
            sale10.setMaxDiscount(new BigDecimal("200000"));
            sale10.setMinNights((short) 2);
            sale10.setValidFrom(LocalDate.of(2026, 1, 1));
            sale10.setValidTo(LocalDate.of(2026, 12, 31));
            voucherRepository.save(sale10);

            VoucherEntity off300k = voucherRepository.findById("OFF300K").orElseThrow();
            off300k.setType("FIXED");
            off300k.setValue(new BigDecimal("300000.00"));
            off300k.setMaxDiscount(null);
            off300k.setMinNights((short) 1);
            off300k.setValidFrom(LocalDate.of(2026, 1, 1));
            off300k.setValidTo(LocalDate.of(2026, 12, 31));
            voucherRepository.save(off300k);
        });
    }

    private void ensureHoliday(String monthDay, String name) {
        HolidayEntity entity = holidayRepository.findById(monthDay).orElseGet(() -> new HolidayEntity(monthDay, name));
        entity.setHolidayName(name);
        holidayRepository.save(entity);
    }

    private String login(String username) throws Exception {
        MvcResult r = mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + json.readTree(r.getResponse().getContentAsByteArray()).get("token").asText();
    }

    // =========================================================================
    // BR-88: System Config (/config)
    // =========================================================================

    @Test
    @DisplayName("TS01-BR88-01: Tỷ lệ cọc 0; 0.01; 100; 100.01; 30.125 và JSON lỗi / bỏ qua id, updatedAt")
    void ts01_br88_01_depositRateBoundaries() throws Exception {
        // 0 -> 422
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\": 0}"))
                .andExpect(status().isUnprocessableEntity());

        // 0.01 -> 200 (also verifies extra id/updatedAt fields are ignored)
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\": 99, \"updatedAt\": \"2020-01-01T00:00:00Z\", \"depositRatePercent\": 0.01}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.depositRatePercent").value(0.01))
                .andExpect(jsonPath("$.updatedAt").value(NOW.toString()));

        // 100 -> 200
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\": 100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depositRatePercent").value(100));

        // 100.01 -> 422
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\": 100.01}"))
                .andExpect(status().isUnprocessableEntity());

        // 30.125 (>2 decimals) -> 422
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\": 30.125}"))
                .andExpect(status().isUnprocessableEntity());

        // Malformed JSON & non-numeric -> 400
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\": \"abc\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("TS01-BR88-02: Phí dịch vụ 0; 20; 20.01; -0.01; 5.555 và VAT 0; 20; 20.01; 10.125")
    void ts01_br88_02_serviceFeeAndVatBoundaries() throws Exception {
        // Service fee
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceFeeRatePercent\": 0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceFeeRatePercent").value(0));

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceFeeRatePercent\": 20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceFeeRatePercent").value(20));

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceFeeRatePercent\": 20.01}"))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceFeeRatePercent\": -0.01}"))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceFeeRatePercent\": 5.555}"))
                .andExpect(status().isUnprocessableEntity());

        // VAT
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vatRatePercent\": 0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vatRatePercent").value(0));

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vatRatePercent\": 20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vatRatePercent").value(20));

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vatRatePercent\": 20.01}"))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vatRatePercent\": 10.125}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("TS01-BR88-03: PUT một phần {vatRatePercent: 8} giữ nguyên cọc, phí dịch vụ và cập nhật updatedAt")
    void ts01_br88_03_partialUpdateAndUpdatedAt() throws Exception {
        Instant t1 = NOW.plusSeconds(120);
        currentInstant.set(t1);

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vatRatePercent\": 8}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.depositRatePercent").value(30.0))
                .andExpect(jsonPath("$.serviceFeeRatePercent").value(5.0))
                .andExpect(jsonPath("$.vatRatePercent").value(8.0))
                .andExpect(jsonPath("$.updatedAt").value(t1.toString()));

        // Explicit null fields also keep existing values
        Instant t2 = t1.plusSeconds(60);
        currentInstant.set(t2);
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\": null, \"serviceFeeRatePercent\": null, \"vatRatePercent\": 10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depositRatePercent").value(30.0))
                .andExpect(jsonPath("$.serviceFeeRatePercent").value(5.0))
                .andExpect(jsonPath("$.vatRatePercent").value(10.0))
                .andExpect(jsonPath("$.updatedAt").value(t2.toString()));
    }

    @Test
    @DisplayName("TS01-BR88-04: Phân quyền /config và không đổi DB khi bị từ chối")
    void ts01_br88_04_authorizationAndImmutabilityOnFailure() throws Exception {
        SystemConfigEntity before = systemConfigRepository.findById(SystemConfigEntity.SINGLETON_ID).orElseThrow();

        mvc.perform(put("/config").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vatRatePercent\": 8}"))
                .andExpect(status().isForbidden());

        mvc.perform(put("/config").header("Authorization", receptionistToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vatRatePercent\": 8}"))
                .andExpect(status().isForbidden());

        mvc.perform(get("/config").header("Authorization", housekeeperToken))
                .andExpect(status().isForbidden());

        mvc.perform(put("/config").header("Authorization", housekeeperToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vatRatePercent\": 8}"))
                .andExpect(status().isForbidden());

        mvc.perform(get("/config").header("Authorization", managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        mvc.perform(get("/config").header("Authorization", receptionistToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));

        mvc.perform(get("/config"))
                .andExpect(status().isUnauthorized());

        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\": 0}"))
                .andExpect(status().isUnprocessableEntity());

        SystemConfigEntity after = systemConfigRepository.findById(SystemConfigEntity.SINGLETON_ID).orElseThrow();
        assertThat(after.getDepositRatePercent()).isEqualByComparingTo(before.getDepositRatePercent());
        assertThat(after.getServiceFeeRatePercent()).isEqualByComparingTo(before.getServiceFeeRatePercent());
        assertThat(after.getVatRatePercent()).isEqualByComparingTo(before.getVatRatePercent());
        assertThat(after.getUpdatedAt()).isEqualTo(before.getUpdatedAt());
    }

    // =========================================================================
    // BR-89: Holidays (/holidays)
    // =========================================================================

    @Test
    @DisplayName("TS01-BR89-01: Ngày không có thật 04-31, 02-29, trùng 04-30, thêm 11-20, phân quyền")
    void ts01_br89_01_datesDuplicatesAndRoles() throws Exception {
        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "04-31", "name", "Không có thật"))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "02-29", "name", "Năm nhuận"))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "04-30", "name", "Trùng seed"))))
                .andExpect(status().isConflict());

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "11-20", "name", "Nhà giáo Việt Nam"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.monthDay").value("11-20"))
                .andExpect(jsonPath("$.name").value("Nhà giáo Việt Nam"));

        // Roles
        mvc.perform(post("/holidays").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "12-25", "name", "Noel"))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/holidays").header("Authorization", managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].monthDay").value("01-01"))
                .andExpect(jsonPath("$[4].monthDay").value("11-20"));
        mvc.perform(get("/holidays").header("Authorization", receptionistToken))
                .andExpect(status().isOk());
        mvc.perform(get("/holidays").header("Authorization", housekeeperToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/holidays"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("TS01-BR89-02: Biên tháng/ngày 13-01, 00-10, 02-28, 12-31, 4-30, 30/04")
    void ts01_br89_02_monthDayBoundariesAndSyntax() throws Exception {
        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "13-01", "name", "Tháng 13"))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "00-10", "name", "Tháng 0"))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "02-28", "name", "Cuối tháng 2"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.monthDay").value("02-28"));

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "12-31", "name", "Giao thừa"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.monthDay").value("12-31"));

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "4-30", "name", "Sai cú pháp"))))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "30/04", "name", "Sai dấu gạch"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("TS01-BR89-03: Tên ngày lễ rỗng, toàn khoảng trắng, 100 ký tự, 101 ký tự")
    void ts01_br89_03_holidayNameBoundaries() throws Exception {
        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "07-01", "name", ""))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "07-02", "name", "   "))))
                .andExpect(status().isUnprocessableEntity());

        String name100 = "A".repeat(100);
        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "07-03", "name", name100))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(name100));

        String name101 = "A".repeat(101);
        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "07-04", "name", name101))))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("TS01-BR89-04: PUT đổi tên, PUT đổi trùng ngày, PUT 404, DELETE 204 và DELETE lặp 404")
    void ts01_br89_04_updateAndDeleteLifecycle() throws Exception {
        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "11-20", "name", "Ngày Nhà giáo"))))
                .andExpect(status().isCreated());

        // Rename 11-20 -> 200
        mvc.perform(put("/holidays/11-20").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "11-20", "name", "Ngày Nhà giáo VN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monthDay").value("11-20"))
                .andExpect(jsonPath("$.name").value("Ngày Nhà giáo VN"));

        // Change 11-20 to 01-01 (conflict) -> 409
        mvc.perform(put("/holidays/11-20").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "01-01", "name", "Trùng Tết"))))
                .andExpect(status().isConflict());

        // PUT non-existent 03-03 -> 404
        mvc.perform(put("/holidays/03-03").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "03-03", "name", "Không có"))))
                .andExpect(status().isNotFound());

        // DELETE 11-20 -> 204
        mvc.perform(delete("/holidays/11-20").header("Authorization", adminToken))
                .andExpect(status().isNoContent());

        // DELETE 11-20 again -> 404
        mvc.perform(delete("/holidays/11-20").header("Authorization", adminToken))
                .andExpect(status().isNotFound());
    }

    // =========================================================================
    // BR-110: Service Catalog (/service-catalog)
    // =========================================================================

    @Test
    @DisplayName("TS06-BR110-01: Biên đơn giá, mã 1/2/10/11 ký tự, mã có dấu '-', phân quyền")
    void ts06_br110_01_priceCodeBoundariesAndRoles() throws Exception {
        // Price boundaries: 0 -> 422, 1 -> 201, 5000000 -> 201, 5000001 -> 422
        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "PR00", "name", "Zero", "category", "MINIBAR", "unitPrice", 0))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "PR01", "name", "One", "category", "MINIBAR", "unitPrice", 1))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.unitPrice").value(1));

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "PR5M", "name", "FiveM", "category", "LAUNDRY", "unitPrice", 5_000_000))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPrice").value(5_000_000));

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "PR5M1", "name", "Over5M", "category", "LAUNDRY", "unitPrice", 5_000_001))))
                .andExpect(status().isUnprocessableEntity());

        // Code length: 1 -> 422, 2 -> 201, 10 -> 201, 11 -> 422, with '-' -> 422
        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "A", "name", "Len1", "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "A1", "name", "Len2", "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isCreated());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "A123456789", "name", "Len10", "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isCreated());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "A1234567890", "name", "Len11", "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "MB-99", "name", "Dash", "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isUnprocessableEntity());

        // Manager POST -> 403; Housekeeper GET -> 403; Manager & Receptionist GET -> 200
        mvc.perform(post("/service-catalog").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "MG01", "name", "Mgr", "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/service-catalog").header("Authorization", housekeeperToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/service-catalog").header("Authorization", managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").isNotEmpty())
                .andExpect(jsonPath("$[0].active").isBoolean());
        mvc.perform(get("/service-catalog").header("Authorization", receptionistToken))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("TS06-BR110-02: Trùng mã không phân biệt hoa thường mb01 và MB01 trả 409")
    void ts06_br110_02_duplicateCodeCaseInsensitive() throws Exception {
        long countBefore = serviceCatalogRepository.count();

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "mb01", "name", "Dup lower", "category", "MINIBAR", "unitPrice", 15000))))
                .andExpect(status().isConflict());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "MB01", "name", "Dup upper", "category", "MINIBAR", "unitPrice", 15000))))
                .andExpect(status().isConflict());

        assertThat(serviceCatalogRepository.count()).isEqualTo(countBefore);
    }

    @Test
    @DisplayName("TS06-BR110-04: Biên tên 0/1/100/101 ký tự và category DAMAGE -> 422")
    void ts06_br110_04_nameBoundariesAndInvalidCategory() throws Exception {
        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "NM00", "name", "", "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "NM01", "name", "X", "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isCreated());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "NM100", "name", "X".repeat(100), "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isCreated());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "NM101", "name", "X".repeat(101), "category", "MINIBAR", "unitPrice", 10000))))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/service-catalog").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("code", "DM01", "name", "Hư hao", "category", "DAMAGE", "unitPrice", 10000))))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("TS06-BR110-05: Vô hiệu hóa MB02, GET vẫn thấy active=false, đổi category -> 422, PUT XX99 -> 404")
    void ts06_br110_05_deactivateCategoryGuardAndNotFound() throws Exception {
        mvc.perform(put("/service-catalog/MB02").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Nước ngọt lon", "unitPrice", 25000, "active", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MB02"))
                .andExpect(jsonPath("$.active").value(false));

        MvcResult listResult = mvc.perform(get("/service-catalog").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode list = json.readTree(listResult.getResponse().getContentAsByteArray());
        boolean foundInactiveMb02 = false;
        for (JsonNode item : list) {
            if ("MB02".equals(item.get("code").asText())) {
                foundInactiveMb02 = !item.get("active").asBoolean();
            }
        }
        assertThat(foundInactiveMb02).isTrue();

        // Changing category MINIBAR -> LAUNDRY -> 422
        mvc.perform(put("/service-catalog/MB02").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Nước ngọt lon", "category", "LAUNDRY", "unitPrice", 25000, "active", false))))
                .andExpect(status().isUnprocessableEntity());

        // Non-existent -> 404
        mvc.perform(put("/service-catalog/XX99").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Missing", "unitPrice", 10000, "active", true))))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("TS06-BR110-06: PUT chỉ gửi active giữ nguyên name và unitPrice của MB01")
    void ts06_br110_06_toggleActiveOnlyPreservesNameAndPrice() throws Exception {
        ServiceCatalogItemEntity before = serviceCatalogRepository.findById("MB01").orElseThrow();
        String expectedName = before.getName();
        BigDecimal expectedPrice = before.getUnitPrice().setScale(0);

        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("active", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MB01"))
                .andExpect(jsonPath("$.name").value(expectedName))
                .andExpect(jsonPath("$.unitPrice").value(expectedPrice.intValue()))
                .andExpect(jsonPath("$.active").value(false));

        MvcResult listResult = mvc.perform(get("/service-catalog").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode mb01 = findCatalogItem(json.readTree(listResult.getResponse().getContentAsByteArray()), "MB01");
        assertThat(mb01).isNotNull();
        assertThat(mb01.get("name").asText()).isEqualTo(expectedName);
        assertThat(mb01.get("unitPrice").decimalValue()).isEqualByComparingTo(expectedPrice);
        assertThat(mb01.get("active").asBoolean()).isFalse();

        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("active", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(expectedName))
                .andExpect(jsonPath("$.unitPrice").value(expectedPrice.intValue()))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    @DisplayName("TS06-BR110-07: Đổi giá MB01 rồi PUT chỉ gửi active=false không làm mất giá mới")
    void ts06_br110_07_priceChangeThenToggleActiveKeepsNewPrice() throws Exception {
        int newPrice = 77000;
        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("unitPrice", newPrice))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unitPrice").value(newPrice));

        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("active", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unitPrice").value(newPrice))
                .andExpect(jsonPath("$.active").value(false));

        MvcResult listResult = mvc.perform(get("/service-catalog").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode mb01 = findCatalogItem(json.readTree(listResult.getResponse().getContentAsByteArray()), "MB01");
        assertThat(mb01).isNotNull();
        assertThat(mb01.get("unitPrice").asInt()).isEqualTo(newPrice);
        assertThat(mb01.get("active").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("TS06-BR110-08: Biên PUT từng phần ({}, name rỗng, unitPrice 0/5000001/5000000, mã không tồn tại)")
    void ts06_br110_08_partialUpdateBoundaries() throws Exception {
        ServiceCatalogItemEntity before = serviceCatalogRepository.findById("MB01").orElseThrow();
        String expectedName = before.getName();
        int expectedPrice = before.getUnitPrice().intValue();
        boolean expectedActive = before.isActive();

        // {} -> 200, unchanged
        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(expectedName))
                .andExpect(jsonPath("$.unitPrice").value(expectedPrice))
                .andExpect(jsonPath("$.active").value(expectedActive));

        // {"name": ""} -> 422
        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", ""))))
                .andExpect(status().isUnprocessableEntity());

        // {"unitPrice": 0} -> 422
        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("unitPrice", 0))))
                .andExpect(status().isUnprocessableEntity());

        // {"unitPrice": 5000001} -> 422
        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("unitPrice", 5_000_001))))
                .andExpect(status().isUnprocessableEntity());

        // {"unitPrice": 5000000} -> 200
        mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("unitPrice", 5_000_000))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unitPrice").value(5_000_000))
                .andExpect(jsonPath("$.name").value(expectedName));

        // Non-existent code with {"active": false} -> 404
        mvc.perform(put("/service-catalog/NOPE99").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("active", false))))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("TS06-BR110-09: Quản lý gửi PUT {active:false} bị từ chối 403 và không đổi dữ liệu (BR-79)")
    void ts06_br110_09_managerCannotToggleActive() throws Exception {
        ServiceCatalogItemEntity before = serviceCatalogRepository.findById("MB01").orElseThrow();

        mvc.perform(put("/service-catalog/MB01").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("active", false))))
                .andExpect(status().isForbidden());

        ServiceCatalogItemEntity after = serviceCatalogRepository.findById("MB01").orElseThrow();
        assertThat(after.isActive()).isEqualTo(before.isActive());
        assertThat(after.getUnitPrice()).isEqualByComparingTo(before.getUnitPrice());
        assertThat(after.getName()).isEqualTo(before.getName());
    }

    @Test
    @DisplayName("TS06-BR110-10: Hai luồng PUT đồng thời ({unitPrice:88000} và {active:false}) không mất cập nhật")
    void ts06_br110_10_concurrentPriceAndActiveUpdatesSerializeCleanly() throws Exception {
        int updatedPrice = 88000;
        var executor = Executors.newFixedThreadPool(2);
        try {
            var ready = new CountDownLatch(2);
            var start = new CountDownLatch(1);
            Future<MvcResult> priceTask = executor.submit(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("unitPrice", updatedPrice))))
                        .andExpect(status().isOk())
                        .andReturn();
            });
            Future<MvcResult> activeTask = executor.submit(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(put("/service-catalog/MB01").header("Authorization", adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("active", false))))
                        .andExpect(status().isOk())
                        .andReturn();
            });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            priceTask.get(20, TimeUnit.SECONDS);
            activeTask.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        ServiceCatalogItemEntity finalState = serviceCatalogRepository.findById("MB01").orElseThrow();
        assertThat(finalState.getUnitPrice()).isEqualByComparingTo(BigDecimal.valueOf(updatedPrice));
        assertThat(finalState.isActive()).isFalse();
    }

    private static JsonNode findCatalogItem(JsonNode list, String code) {
        for (JsonNode item : list) {
            if (code.equals(item.get("code").asText())) {
                return item;
            }
        }
        return null;
    }

    // =========================================================================
    // BR-44 + OPEN-35 + BR-79: Vouchers (/vouchers)
    // =========================================================================

    @Test
    @DisplayName("TS04-BR44-01: Biên giá trị PERCENT và FIXED (OPEN-35 -> 400)")
    void ts04_br44_01_voucherValueBoundaries() throws Exception {
        // PERCENT 0 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("PCT0", "PERCENT", 0, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // PERCENT 100 -> 201
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("PCT100", "PERCENT", 100, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("PCT100"))
                .andExpect(jsonPath("$.value").value(100));

        // PERCENT 100.01 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("PCT101", "PERCENT", 100.01, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // PERCENT 10.125 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("PCT3D", "PERCENT", 10.125, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // FIXED 0 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("FIX0", "FIXED", 0, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // FIXED -1 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("FIXNEG", "FIXED", -1, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // FIXED 300000.5 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("FIXDEC", "FIXED", 300000.5, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("TS04-BR44-02: maxDiscount trống/0/-1, minNights 0, validFrom > validTo, mã trùng, chữ thường")
    void ts04_br44_02_maxDiscountMinNightsPeriodAndDuplicate() throws Exception {
        // maxDiscount null -> 201
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("NOCAP", "PERCENT", 15, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.maxDiscount").doesNotExist());

        // maxDiscount 0 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("CAP0", "PERCENT", 15, 0, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // maxDiscount -1 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("CAPNEG", "PERCENT", 15, -1, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // minNights 0 -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("MIN0", "PERCENT", 15, null, 0, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // validFrom > validTo -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("BADDATE", "PERCENT", 15, null, 1, "2026-12-31", "2026-01-01")))
                .andExpect(status().isBadRequest());

        // Duplicate code -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("SALE10", "PERCENT", 15, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // Lowercase code -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("sale20", "PERCENT", 15, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("TS04-BR44-03: FIXED có maxDiscount, validFrom=validTo, mã 30/31 ký tự, trim ' SALE20 ', mã rỗng")
    void ts04_br44_03_fixedMaxDiscountCodeLengthAndTrim() throws Exception {
        // FIXED with maxDiscount -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("FIXCAP", "FIXED", 100000, 50000, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // validFrom == validTo -> 201
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("ONEDAY", "FIXED", 100000, null, 1, "2026-06-01", "2026-06-01")))
                .andExpect(status().isCreated());

        // 30 chars -> 201
        String code30 = "V".repeat(30);
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody(code30, "PERCENT", 10, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(code30));

        // 31 chars -> 400
        String code31 = "V".repeat(31);
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody(code31, "PERCENT", 10, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // " SALE20 " -> 201 with trimmed code = SALE20
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody(" SALE20 ", "PERCENT", 20, 300000, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("SALE20"));

        // "" -> 400
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("", "PERCENT", 10, null, 1, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("TS04-BR44-04: PUT SALE10 đổi value 15; value 0 -> 400 không đổi DB; body code khác -> 400; NOPE -> 404")
    void ts04_br44_04_updateVoucherAndGetByCode() throws Exception {
        // PUT SALE10 value 15 -> 200
        mvc.perform(put("/vouchers/SALE10").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody(null, "PERCENT", 15, 200000, 2, "2026-01-01", "2026-12-31")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SALE10"))
                .andExpect(jsonPath("$.value").value(15));

        // PUT SALE10 value 0 -> 400 and row unchanged
        mvc.perform(put("/vouchers/SALE10").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody(null, "PERCENT", 0, 200000, 2, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());
        assertThat(voucherRepository.findById("SALE10").orElseThrow().getValue())
                .isEqualByComparingTo("15.00");

        // Body code mismatch -> 400
        mvc.perform(put("/vouchers/SALE10").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("OTHER", "PERCENT", 15, 200000, 2, "2026-01-01", "2026-12-31")))
                .andExpect(status().isBadRequest());

        // PUT NOPE -> 404
        mvc.perform(put("/vouchers/NOPE").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody(null, "PERCENT", 15, 200000, 2, "2026-01-01", "2026-12-31")))
                .andExpect(status().isNotFound());

        // GET by code 200 / 404
        mvc.perform(get("/vouchers/SALE10").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(15));
        mvc.perform(get("/vouchers/NOPE").header("Authorization", adminToken))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("TS04-BR44-06: Giá trị voucher ở biên và vượt giới hạn lưu trữ CSDL trả 400 INVALID_CONFIG")
    void ts04_br44_06_storageOverflowReturns400() throws Exception {
        // POST FIXED value = 99.999.999 -> 201
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"FIXMAXOK\",\"type\":\"FIXED\",\"value\":99999999,\"minNights\":1,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("FIXMAXOK"));
        assertThat(voucherRepository.existsById("FIXMAXOK")).isTrue();

        // POST FIXED value = 100.000.000 -> 400, không có dòng voucher mã đó
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"FIXOVER\",\"type\":\"FIXED\",\"value\":100000000,\"minNights\":1,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONFIG"));
        assertThat(voucherRepository.existsById("FIXOVER")).isFalse();

        // POST PERCENT value = 10, maxDiscount = 999.999.999.999.999 -> 201
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"CAPMAXOK\",\"type\":\"PERCENT\",\"value\":10,\"maxDiscount\":999999999999999,\"minNights\":1,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("CAPMAXOK"));
        assertThat(voucherRepository.existsById("CAPMAXOK")).isTrue();

        // POST PERCENT value = 10, maxDiscount = 1.000.000.000.000.000 -> 400, không có dòng voucher mã đó
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"CAPOVER\",\"type\":\"PERCENT\",\"value\":10,\"maxDiscount\":1000000000000000,\"minNights\":1,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONFIG"));
        assertThat(voucherRepository.existsById("CAPOVER")).isFalse();

        // PUT OFF300K (seed, FIXED 300.000) với value = 100.000.000 -> 400, giữ value = 300.000
        mvc.perform(put("/vouchers/OFF300K").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"FIXED\",\"value\":100000000,\"minNights\":1,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONFIG"));
        assertThat(voucherRepository.findById("OFF300K").orElseThrow().getValue())
                .isEqualByComparingTo("300000.00");

        // PUT SALE10 (seed, PERCENT) với maxDiscount = 1.000.000.000.000.000 -> 400, giữ max_discount = 200.000
        mvc.perform(put("/vouchers/SALE10").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PERCENT\",\"value\":10,\"maxDiscount\":1000000000000000,\"minNights\":2,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONFIG"));
        assertThat(voucherRepository.findById("SALE10").orElseThrow().getMaxDiscount())
                .isEqualByComparingTo("200000");
    }

    @Test
    @DisplayName("TS04-BR79-01: Phân quyền /vouchers cho Admin, Lễ tân, Dọn phòng")
    void ts04_br79_01_voucherAuthorizationMatrix() throws Exception {
        String body = voucherBody("AUTH01", "PERCENT", 10, null, 1, "2026-01-01", "2026-12-31");

        mvc.perform(post("/vouchers").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mvc.perform(post("/vouchers").header("Authorization", receptionistToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mvc.perform(get("/vouchers").header("Authorization", housekeeperToken))
                .andExpect(status().isForbidden());

        mvc.perform(get("/vouchers").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("OFF300K"))
                .andExpect(jsonPath("$[1].code").value("SALE10"));

        mvc.perform(get("/vouchers").header("Authorization", receptionistToken))
                .andExpect(status().isOk());

        mvc.perform(get("/vouchers"))
                .andExpect(status().isUnauthorized());
    }

    // =========================================================================
    // BR-55: Snapshot isolation when config, holiday, voucher change
    // =========================================================================

    @Test
    @DisplayName("TS04-BR44-07: minNights có phần lẻ bị từ chối 400, không bị cắt thành số nguyên (review PR #25)")
    void ts04_br44_07_fractionalMinNightsRejected() throws Exception {
        // POST minNights = 1.9 -> 400, không tạo dòng (trước đây Jackson cắt thành 1)
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"FRAC19\",\"type\":\"PERCENT\",\"value\":10,\"minNights\":1.9,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONFIG"));
        assertThat(voucherRepository.existsById("FRAC19")).isFalse();

        // POST minNights = 0.5 -> 400 (không bị cắt thành 0 rồi mới bị từ chối vì lý do khác)
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"FRAC05\",\"type\":\"PERCENT\",\"value\":10,\"minNights\":0.5,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isBadRequest());
        assertThat(voucherRepository.existsById("FRAC05")).isFalse();

        // POST minNights = 2 -> 201, lưu đúng 2
        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WHOLE2\",\"type\":\"PERCENT\",\"value\":10,\"minNights\":2,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.minNights").value(2));
        assertThat(voucherRepository.findById("WHOLE2").orElseThrow().getMinNights()).isEqualTo((short) 2);

        // PUT SALE10 (seed minNights = 2) với minNights = 2.9 -> 400, dòng giữ minNights = 2
        mvc.perform(put("/vouchers/SALE10").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PERCENT\",\"value\":10,\"maxDiscount\":200000,\"minNights\":2.9,\"validFrom\":\"2026-01-01\",\"validTo\":\"2026-12-31\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONFIG"));
        assertThat(voucherRepository.findById("SALE10").orElseThrow().getMinNights()).isEqualTo((short) 2);
    }

    @Test
    @DisplayName("TS01-BR89-06: Ngày lễ bị xóa giữa bước kiểm tồn tại và UPDATE trả 404, không 500 (review PR #25)")
    void ts01_br89_06_holidayDeletedBeforeUpdateReturnsNotFound() {
        // Mô phỏng nhánh tranh chấp: adapter nhận yêu cầu cập nhật một ngày lễ không còn trong DB
        // (lượt xóa đã commit sau bước existsByMonthDay của service), nên UPDATE ảnh hưởng 0 dòng.
        assertThat(holidayRepository.existsById("03-03")).isFalse();
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() ->
                txTemplate.executeWithoutResult(status ->
                        holidayPort.update("03-03", com.hms.domain.model.Holiday.of(3, 4, "Ngày lễ đã bị xóa"))));
        assertThat(thrown).isInstanceOf(com.hms.domain.exception.EntityNotFoundException.class);
        assertThat(((com.hms.domain.exception.DomainException) thrown).getErrorCode().getHttpStatus()).isEqualTo(404);
        assertThat(holidayRepository.existsById("03-04")).isFalse();
    }

    @Test
    @DisplayName("TS01-BR55-01 & TS01-BR55-02: Đổi cọc/ngày lễ/voucher không ảnh hưởng đơn cũ, chỉ áp cho đơn mới")
    void ts01_br55_01_and_02_snapshotIsolation() throws Exception {
        UUID standardId = roomTypeRepository.findAll().stream()
                .filter(rt -> "STANDARD".equals(rt.getRoomTypeName()))
                .map(RoomTypeEntity::getRoomTypeId)
                .findFirst()
                .orElseThrow();

        // Setup test holiday 12-20 and voucher SNAP20
        mvc.perform(post("/holidays").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("monthDay", "12-20", "name", "Ngày lễ test BR-55"))))
                .andExpect(status().isCreated());

        mvc.perform(post("/vouchers").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody("SNAP20", "PERCENT", 10, 500000, 1, "2026-12-01", "2026-12-31")))
                .andExpect(status().isCreated());

        // Reservation 1A: NIGHTLY with holiday night 12-20 (BR-40: voucher cannot apply on holiday stay)
        UUID resHolidayId = createNightlyReservation(standardId, "2026-12-20", "2026-12-22", null);
        // Reservation 1B: NIGHTLY with voucher SNAP20 (non-holiday dates)
        UUID resVoucherId = createNightlyReservation(standardId, "2026-12-23", "2026-12-25", "SNAP20");

        ReservationEntity resHolidayBefore = reservationRepository.findById(resHolidayId).orElseThrow();
        List<String> resHolidaysBefore = reservationHolidayNightRepository.findByReservationId(resHolidayId).stream()
                .map(com.team12.hms.infrastructure.persistence.entity.ReservationHolidayNightEntity::getMonthDay)
                .toList();
        assertThat(resHolidayBefore.getSnapDepositRatePercent()).isEqualByComparingTo("30.00");
        assertThat(resHolidayBefore.getSnapServiceFeeRatePercent()).isEqualByComparingTo("5.00");
        assertThat(resHolidayBefore.getSnapVatRatePercent()).isEqualByComparingTo("10.00");
        assertThat(resHolidaysBefore).containsExactly("12-20");

        ReservationEntity resVoucherBefore = reservationRepository.findById(resVoucherId).orElseThrow();
        assertThat(resVoucherBefore.getSnapDepositRatePercent()).isEqualByComparingTo("30.00");
        assertThat(resVoucherBefore.getSnapServiceFeeRatePercent()).isEqualByComparingTo("5.00");
        assertThat(resVoucherBefore.getSnapVatRatePercent()).isEqualByComparingTo("10.00");
        assertThat(resVoucherBefore.getSnapVoucherCode()).isEqualTo("SNAP20");
        assertThat(resVoucherBefore.getSnapVoucherValue()).isEqualByComparingTo("10.00");

        // Mutate config (deposit 30 -> 40), delete holiday 12-20, mutate voucher SNAP20 (10 -> 25)
        mvc.perform(put("/config").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositRatePercent\": 40}"))
                .andExpect(status().isOk());

        mvc.perform(delete("/holidays/12-20").header("Authorization", adminToken))
                .andExpect(status().isNoContent());

        mvc.perform(put("/vouchers/SNAP20").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voucherBody(null, "PERCENT", 25, 500000, 1, "2026-12-01", "2026-12-31")))
                .andExpect(status().isOk());

        // TS01-BR55-01: Old reservation snapshots & holiday nights are UNCHANGED
        ReservationEntity resHolidayAfter = reservationRepository.findById(resHolidayId).orElseThrow();
        List<String> resHolidaysAfter = reservationHolidayNightRepository.findByReservationId(resHolidayId).stream()
                .map(com.team12.hms.infrastructure.persistence.entity.ReservationHolidayNightEntity::getMonthDay)
                .toList();
        assertThat(resHolidayAfter.getSnapDepositRatePercent()).isEqualByComparingTo(resHolidayBefore.getSnapDepositRatePercent());
        assertThat(resHolidayAfter.getSnapServiceFeeRatePercent()).isEqualByComparingTo(resHolidayBefore.getSnapServiceFeeRatePercent());
        assertThat(resHolidayAfter.getSnapVatRatePercent()).isEqualByComparingTo(resHolidayBefore.getSnapVatRatePercent());
        assertThat(resHolidayAfter.getDepositRequired()).isEqualByComparingTo(resHolidayBefore.getDepositRequired());
        assertThat(resHolidaysAfter).containsExactlyElementsOf(resHolidaysBefore);

        ReservationEntity resVoucherAfter = reservationRepository.findById(resVoucherId).orElseThrow();
        assertThat(resVoucherAfter.getSnapDepositRatePercent()).isEqualByComparingTo(resVoucherBefore.getSnapDepositRatePercent());
        assertThat(resVoucherAfter.getSnapServiceFeeRatePercent()).isEqualByComparingTo(resVoucherBefore.getSnapServiceFeeRatePercent());
        assertThat(resVoucherAfter.getSnapVatRatePercent()).isEqualByComparingTo(resVoucherBefore.getSnapVatRatePercent());
        assertThat(resVoucherAfter.getSnapVoucherCode()).isEqualTo(resVoucherBefore.getSnapVoucherCode());
        assertThat(resVoucherAfter.getSnapVoucherType()).isEqualTo(resVoucherBefore.getSnapVoucherType());
        assertThat(resVoucherAfter.getSnapVoucherValue()).isEqualByComparingTo(resVoucherBefore.getSnapVoucherValue());
        assertThat(resVoucherAfter.getSnapVoucherMaxDiscount()).isEqualByComparingTo(resVoucherBefore.getSnapVoucherMaxDiscount());
        assertThat(resVoucherAfter.getDepositRequired()).isEqualByComparingTo(resVoucherBefore.getDepositRequired());

        // TS01-BR55-02: New reservation uses deposit 40%, no deleted holiday 12-20
        // STANDARD base rate = 600,000 * 2 non-holiday nights = 1,200,000; 40% deposit = 480,000
        UUID res2Id = createNightlyReservation(standardId, "2026-12-20", "2026-12-22", null);
        ReservationEntity res2 = reservationRepository.findById(res2Id).orElseThrow();
        List<String> res2Holidays = reservationHolidayNightRepository.findByReservationId(res2Id).stream()
                .map(com.team12.hms.infrastructure.persistence.entity.ReservationHolidayNightEntity::getMonthDay)
                .toList();
        assertThat(res2.getSnapDepositRatePercent()).isEqualByComparingTo("40.00");
        assertThat(res2.getDepositRequired()).isEqualByComparingTo("480000");
        assertThat(res2Holidays).isEmpty();
    }

    private UUID createNightlyReservation(UUID roomTypeId, String checkIn, String checkOut, String voucherCode) throws Exception {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("bookingType", "NIGHTLY");
        req.put("roomTypeId", roomTypeId.toString());
        req.put("checkInDate", checkIn);
        req.put("checkOutDate", checkOut);
        req.put("guestName", "Nguyen Van Binh");
        req.put("guestPhone", "0901234567");
        req.put("adultCount", 1);
        req.put("child6to11Count", 0);
        req.put("childUnder6Count", 0);
        if (voucherCode != null) {
            req.put("voucherCode", voucherCode);
        }

        MvcResult result = mvc.perform(post("/reservations")
                        .header("Authorization", receptionistToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(json.readTree(result.getResponse().getContentAsByteArray()).get("id").asText());
    }

    private String voucherBody(String code, String type, Object value, Object maxDiscount,
                               Integer minNights, String validFrom, String validTo) throws Exception {
        Map<String, Object> map = new LinkedHashMap<>();
        if (code != null) {
            map.put("code", code);
        }
        map.put("type", type);
        map.put("value", value);
        if (maxDiscount != null) {
            map.put("maxDiscount", maxDiscount);
        }
        map.put("minNights", minNights);
        map.put("validFrom", validFrom);
        map.put("validTo", validTo);
        return json.writeValueAsString(map);
    }
}
