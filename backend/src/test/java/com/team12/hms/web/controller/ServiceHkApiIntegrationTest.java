package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.port.ServiceChargeRepository;
import com.team12.hms.infrastructure.persistence.adapter.CleaningTaskPersistenceAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_service_hk_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ServiceHkApiIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired ServiceChargeRepository serviceCharges;
    @SpyBean CleaningTaskPersistenceAdapter taskAdapter;

    private String receptionist;
    private UUID clerkId;
    private UUID standard;

    @BeforeEach
    void setUp() throws Exception {
        receptionist = login("letan01");
        clerkId = userId("letan01");
        standard = jdbc.queryForObject("select room_type_id from room_types where room_type_name = 'STANDARD'", UUID.class);
    }

    @Test
    void housekeeperListIsRestrictedAndContainsOnlyActiveHousekeepers() throws Exception {
        UUID inactive = UUID.randomUUID();
        jdbc.update("""
                insert into users (user_id, username, password_hash, role, active)
                select ?, ?, password_hash, 'HOUSEKEEPER', false from users where username = 'donphong01'
                """, inactive, "inactive_" + inactive.toString().substring(0, 8));
        mvc.perform(get("/cleaning-tasks/housekeepers")).andExpect(status().isUnauthorized());
        mvc.perform(get("/cleaning-tasks/housekeepers").header("Authorization", login("donphong01")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/cleaning-tasks/housekeepers").header("Authorization", login("admin01")))
                .andExpect(status().isForbidden());
        for (String token : List.of(receptionist, login("quanly01"))) {
            String response = mvc.perform(get("/cleaning-tasks/housekeepers").header("Authorization", token))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var users = json.readTree(response);
            assertThat(users.size()).isEqualTo(2);
            for (var user : users) {
                assertThat(user.size()).isEqualTo(3);
                assertThat(user.hasNonNull("displayName")).isTrue();
                assertThat(user.get("id").asText()).isNotEqualTo(inactive.toString());
                assertThat(user.get("username").asText()).isIn("donphong01", "donphong02");
            }
        }
    }

    @Test
    void storesCatalogPriceSnapshotsAndRecordsDamage() throws Exception {
        UUID reservation = reservation(room("OCCUPIED"), "CHECKED_IN");
        jdbc.update("insert into service_catalog_items (code, name, category, unit_price) values ('TESTMB', 'Minibar', 'MINIBAR', 15000)");

        mvc.perform(charge(reservation, receptionist, Map.of("itemCode", "TESTMB", "quantity", 2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.serviceType").value("MINIBAR"))
                .andExpect(jsonPath("$.unitPriceSnapshot").value(15000))
                .andExpect(jsonPath("$.lineTotal").value(30000));

        jdbc.update("update service_catalog_items set unit_price = 19000 where code = 'TESTMB'");
        mvc.perform(charge(reservation, receptionist, Map.of("itemCode", "TESTMB", "quantity", 1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPriceSnapshot").value(19000));
        mvc.perform(charge(reservation, receptionist, Map.of("itemCode", "LD01", "quantity", 99)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.serviceType").value("LAUNDRY"))
                .andExpect(jsonPath("$.lineTotal").value(2475000));
        mvc.perform(charge(reservation, login("quanly01"),
                        Map.of("serviceType", "DAMAGE", "amount", 50000000, "note", "  Vỡ ly  ")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(1))
                .andExpect(jsonPath("$.damageNote").value("Vỡ ly"));

        jdbc.update("update service_catalog_items set active = false where code = 'TESTMB'");
        mvc.perform(charge(reservation, receptionist, Map.of("itemCode", "TESTMB", "quantity", 1)))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_SERVICE_CHARGE"));

        var lines = serviceCharges.findByReservationId(reservation);
        assertThat(lines).hasSize(4);
        assertThat(lines.stream().filter(line -> "TESTMB".equals(line.getItemCode())))
                .allMatch(line -> clerkId.equals(line.getCreatedByUserId()))
                .extracting(line -> line.getUnitPriceSnapshot().intValueExact())
                .containsExactlyInAnyOrder(15000, 19000);
    }

    @Test
    void rejectsInvalidOrUnauthorizedChargesWithoutPersisting() throws Exception {
        UUID active = reservation(room("OCCUPIED"), "CHECKED_IN");
        UUID confirmed = reservation(room("RESERVED"), "CONFIRMED");
        UUID checkedOut = reservation(room("CLEANING"), "CHECKED_OUT");
        var minibarCharge = Map.<String, Object>of("itemCode", "MB01", "quantity", 1);
        for (UUID inactive : List.of(confirmed, checkedOut)) {
            mvc.perform(charge(inactive, receptionist, minibarCharge))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_OPERATION_STATE"));
            assertThat(serviceCharges.findByReservationId(inactive)).isEmpty();
        }
        mvc.perform(charge(active, login("donphong01"), minibarCharge)).andExpect(status().isForbidden());
        mvc.perform(charge(UUID.randomUUID(), receptionist, minibarCharge)).andExpect(status().isNotFound());

        for (var invalid : List.<Map<String, Object>>of(
                Map.of("itemCode", "MB01", "quantity", 0),
                Map.of("itemCode", "MB01", "quantity", 100),
                Map.of("itemCode", "MB01", "quantity", new BigDecimal("1.5")),
                Map.of("itemCode", "MB01", "quantity", 1, "serviceType", "LAUNDRY"),
                Map.of("itemCode", "MB01", "quantity", 1, "amount", 10),
                Map.of("serviceType", "DAMAGE", "amount", new BigDecimal("1.5"), "note", "Vỡ ly"),
                Map.of("serviceType", "DAMAGE", "amount", 50000001, "note", "Vỡ ly"),
                Map.of("serviceType", "DAMAGE", "amount", 1, "note", "   "))) {
            mvc.perform(charge(active, receptionist, invalid))
                    .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_SERVICE_CHARGE"));
        }
        assertThat(serviceCharges.findByReservationId(active)).isEmpty();
    }

    @Test
    void assignsAndReassignsOpenTaskAndOnlyNewOwnerMayFinish() throws Exception {
        UUID room = room("CLEANING");
        UUID task = task(room);
        UUID first = userId("donphong01");
        UUID second = userId("donphong02");
        String firstToken = login("donphong01");
        String secondToken = login("donphong02");
        String manager = login("quanly01");
        UUID inactive = jdbc.queryForObject("""
                insert into users (username, password_hash, role, active)
                select 'inactive_be11', password_hash, 'HOUSEKEEPER', false from users where user_id = ?
                returning user_id
                """, UUID.class, first);

        mvc.perform(assign(task, firstToken, first)).andExpect(status().isForbidden());
        mvc.perform(assign(task, receptionist, clerkId)).andExpect(status().isUnprocessableEntity());
        mvc.perform(assign(task, receptionist, inactive)).andExpect(status().isUnprocessableEntity());
        mvc.perform(assign(task, receptionist, first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.housekeeperId").value(first.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(update(task, secondToken, "IN_PROGRESS")).andExpect(status().isForbidden());
        mvc.perform(update(task, firstToken, "DONE")).andExpect(status().isConflict());
        mvc.perform(update(task, firstToken, "IN_PROGRESS")).andExpect(status().isOk());
        mvc.perform(assign(task, manager, second))
                .andExpect(status().isOk()).andExpect(jsonPath("$.housekeeperId").value(second.toString()))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(get("/cleaning-tasks").header("Authorization", firstToken))
                .andExpect(jsonPath("$[?(@.id == '" + task + "')]").isEmpty());
        mvc.perform(update(task, firstToken, "DONE")).andExpect(status().isForbidden());
        mvc.perform(update(task, secondToken, "DONE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.completedAt").isNotEmpty());
        mvc.perform(assign(task, manager, first)).andExpect(status().isConflict());
        assertThat(roomStatus(room)).isEqualTo("AVAILABLE");
    }

    @Test
    void invalidCleaningTaskTransitionReturns409WithIllegalStateTransitionCode() throws Exception {
        UUID room = room("CLEANING");
        UUID task = task(room);
        String housekeeperToken = login("donphong01");

        mvc.perform(update(task, housekeeperToken, "IN_PROGRESS")).andExpect(status().isOk());
        mvc.perform(update(task, housekeeperToken, "DONE")).andExpect(status().isOk());

        // BR-112: nhiệm vụ đã DONE không thể chuyển lại IN_PROGRESS -> 409 ILLEGAL_STATE_TRANSITION
        mvc.perform(update(task, housekeeperToken, "IN_PROGRESS"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_STATE_TRANSITION"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void concurrentClaimAndConcurrentCompletionEachAllowExactlyOneUpdate() throws Exception {
        UUID room = room("CLEANING");
        UUID task = task(room);
        String first = login("donphong01");
        String second = login("donphong02");

        int firstStatus = assertOneConcurrentUpdate(task, "IN_PROGRESS", first, second);
        assertThat(roomStatus(room)).isEqualTo("CLEANING");
        assertThat(taskAdapter.findById(task).orElseThrow().getHousekeeperId())
                .isEqualTo(userId(firstStatus == 200 ? "donphong01" : "donphong02"));

        String winner = firstStatus == 200 ? first : second;
        assertOneConcurrentUpdate(task, "DONE", winner, winner);
        assertThat(roomStatus(room)).isEqualTo("AVAILABLE");
        assertThat(taskAdapter.findById(task).orElseThrow().getCompletedAt()).isNotNull();
        assertThat(jdbc.queryForObject("select version from cleaning_tasks where task_id = ?", Long.class, task))
                .isEqualTo(2L);
    }

    private int assertOneConcurrentUpdate(UUID task, String target, String first, String second) throws Exception {
        var bothLoaded = new CountDownLatch(2);
        doAnswer(invocation -> {
            Object snapshot = invocation.callRealMethod();
            bothLoaded.countDown();
            assertThat(bothLoaded.await(10, TimeUnit.SECONDS)).isTrue();
            return snapshot;
        }).when(taskAdapter).findById(task);

        var executor = Executors.newFixedThreadPool(2);
        try {
            var a = executor.submit(() -> mvc.perform(update(task, first, target)).andReturn().getResponse().getStatus());
            var b = executor.submit(() -> mvc.perform(update(task, second, target)).andReturn().getResponse().getStatus());
            int firstStatus = a.get(20, TimeUnit.SECONDS);
            assertThat(List.of(firstStatus, b.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            return firstStatus;
        } finally {
            executor.shutdownNow();
        }
    }

    private MockHttpServletRequestBuilder charge(UUID reservation, String token, Map<String, Object> body)
            throws Exception {
        return request(post("/reservations/{id}/services", reservation), token, body);
    }

    private MockHttpServletRequestBuilder assign(UUID task, String token, UUID housekeeper) throws Exception {
        return request(patch("/cleaning-tasks/{id}/assignee", task), token, Map.of("housekeeperId", housekeeper));
    }

    private MockHttpServletRequestBuilder update(UUID task, String token, String state) throws Exception {
        return request(patch("/cleaning-tasks/{id}/status", task), token, Map.of("status", state));
    }

    private MockHttpServletRequestBuilder request(MockHttpServletRequestBuilder request, String token,
                                                   Map<String, Object> body) throws Exception {
        return request.header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
    }

    private String login(String username) throws Exception {
        String response = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", "Hotel@2026"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("token").asText();
    }

    private UUID room(String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into rooms (room_id, room_number, room_type_id, status) values (?, ?, ?, ?)",
                id, id.toString().substring(0, 8), standard, status);
        return id;
    }

    private UUID reservation(UUID room, String status) {
        return jdbc.queryForObject("""
                insert into reservations (booking_type, room_type_id, assigned_room_id, created_by_user_id,
                    status, guest_name, guest_phone, adult_count, check_in_date, check_out_date, actual_check_in_time,
                    actual_check_out_time, deposit_required, deposit_paid, snap_nightly_rate,
                    snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent)
                values ('NIGHTLY', ?, ?, ?, ?, 'Khách BE-11', '0901234567', 1, date '2026-12-01', date '2026-12-02',
                    case when ? <> 'CONFIRMED' then timestamptz '2026-12-01 14:00:00+07' end,
                    case when ? = 'CHECKED_OUT' then timestamptz '2026-12-02 12:00:00+07' end,
                    180000, 180000, 600000, 30, 5, 10)
                returning reservation_id
                """, UUID.class, standard, room, clerkId, status, status, status);
    }

    private UUID task(UUID room) {
        return jdbc.queryForObject("insert into cleaning_tasks (room_id, reservation_id) values (?, ?) returning task_id",
                UUID.class, room, reservation(room, "CHECKED_OUT"));
    }

    private UUID userId(String username) {
        return jdbc.queryForObject("select user_id from users where username = ?", UUID.class, username);
    }

    private String roomStatus(UUID room) {
        return jdbc.queryForObject("select status from rooms where room_id = ?", String.class, room);
    }
}
