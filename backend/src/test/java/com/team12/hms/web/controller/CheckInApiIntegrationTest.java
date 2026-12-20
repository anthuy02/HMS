package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.common.ClockProvider;
import com.team12.hms.infrastructure.domainport.JpaRoomRepositoryAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_check_in_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CheckInApiIntegrationTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDate DAY = LocalDate.of(2027, 2, 2);
    private static final LocalTime HOURLY_START = LocalTime.of(22, 0);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockBean ClockProvider clock;
    @SpyBean JpaRoomRepositoryAdapter roomAdapter;

    private String receptionist;
    private UUID standard;
    private UUID clerkId;

    @BeforeEach
    void setUp() throws Exception {
        when(clock.getBusinessZone()).thenReturn(ZONE);
        at(DAY, LocalTime.of(14, 0));
        receptionist = login("letan01");
        standard = jdbc.queryForObject("select room_type_id from room_types where room_type_name = 'STANDARD'", UUID.class);
        clerkId = jdbc.queryForObject("select user_id from users where username = 'letan01'", UUID.class);
    }

    @Test
    void requiresReceptionAccessAndUuidKey() throws Exception {
        UUID reservation = UUID.randomUUID();
        mvc.perform(post("/reservations/{id}/check-in", reservation)).andExpect(status().isUnauthorized());
        mvc.perform(post("/reservations/{id}/check-in", reservation).header("Authorization", login("admin01")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/reservations/{id}/check-in", reservation).header("Authorization", receptionist))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        mvc.perform(checkIn(reservation, null, "not-a-uuid"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
    }

    @Test
    void usesPreassignedRoomAndReplaysOriginalResponse() throws Exception {
        UUID room = room(standard, "RESERVED");
        UUID reservation = booking(room, false);
        String key = key();

        String first = mvc.perform(checkIn(reservation, null, key)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CHECKED_IN"))
                .andExpect(jsonPath("$.roomId").value(room.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(roomStatus(room)).isEqualTo("OCCUPIED");
        assertThat(assignedRoom(reservation)).isEqualTo(room);
        assertThat(jdbc.queryForObject("select actual_check_in_time from reservations where reservation_id = ?",
                java.sql.Timestamp.class, reservation).toInstant()).isEqualTo(at(DAY, LocalTime.of(14, 0)));
        assertThat(version("rooms", "room_id", room)).isEqualTo(1);
        assertThat(version("reservations", "reservation_id", reservation)).isEqualTo(1);

        jdbc.update("update reservations set guest_name = 'Updated guest' where reservation_id = ?", reservation);
        String replay = mvc.perform(checkIn(reservation, null, key)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(replay)).isEqualTo(json.readTree(first));
        assertThat(version("rooms", "room_id", room)).isEqualTo(1);
        assertThat(version("reservations", "reservation_id", reservation)).isEqualTo(1);

        mvc.perform(checkIn(reservation, room, key)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
        mvc.perform(checkIn(reservation, room, key())).andExpect(status().isConflict());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void enforcesWindowAndChecksCurrentTimeOnRetry(boolean hourly) throws Exception {
        UUID reservation = booking(null, hourly);
        UUID room = room(standard, "AVAILABLE");
        String key = key();
        LocalTime start = hourly ? HOURLY_START : LocalTime.MIDNIGHT;

        if (hourly) {
            at(DAY, start.minusSeconds(1));
        } else {
            at(DAY.minusDays(1), LocalTime.of(23, 59, 59));
        }
        mvc.perform(checkIn(reservation, room, key)).andExpect(status().isConflict());
        assertThat(reservationStatus(reservation)).isEqualTo("CONFIRMED");
        assertThat(roomStatus(room)).isEqualTo("AVAILABLE");

        at(DAY, start);
        mvc.perform(checkIn(reservation, room, key)).andExpect(status().isOk());

        LocalDate deadlineDay = hourly ? DAY : DAY.plusDays(1);
        LocalTime deadlineTime = hourly ? HOURLY_START.plusHours(1) : LocalTime.NOON;
        at(deadlineDay, deadlineTime.minusSeconds(1));
        mvc.perform(checkIn(booking(null, hourly), room(standard, "AVAILABLE"), key())).andExpect(status().isOk());

        UUID lateReservation = booking(null, hourly);
        UUID lateRoom = room(standard, "AVAILABLE");
        at(deadlineDay, deadlineTime);
        mvc.perform(checkIn(lateReservation, lateRoom, key())).andExpect(status().isConflict());
        mvc.perform(checkIn(lateReservation, null, key())).andExpect(status().isConflict());
        assertThat(reservationStatus(lateReservation)).isEqualTo("CONFIRMED");
        assertThat(roomStatus(lateRoom)).isEqualTo("AVAILABLE");
    }

    @Test
    void rejectsWrongTypeUnavailableOrDifferentPreassignedRoom() throws Exception {
        UUID reservation = booking(null, false);
        UUID suite = jdbc.queryForObject("select room_type_id from room_types where room_type_name = 'SUITE'", UUID.class);
        UUID wrongType = room(suite, "AVAILABLE");
        UUID cleaning = room(standard, "CLEANING");
        UUID held = room(standard, "RESERVED");
        UUID heldBooking = booking(held, false);
        UUID other = room(standard, "AVAILABLE");

        mvc.perform(checkIn(reservation, null, key())).andExpect(status().isUnprocessableEntity());
        for (UUID unavailable : List.of(wrongType, cleaning, held)) {
            mvc.perform(checkIn(reservation, unavailable, key())).andExpect(status().isConflict());
        }
        mvc.perform(checkIn(heldBooking, other, key())).andExpect(status().isConflict());
        assertThat(assignedRoom(heldBooking)).isEqualTo(held);
        assertThat(reservationStatus(reservation)).isEqualTo("CONFIRMED");
        assertThat(roomStatus(held)).isEqualTo("RESERVED");
        assertThat(roomStatus(other)).isEqualTo("AVAILABLE");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void concurrentRequestsOnlyCommitOneCheckIn(boolean sameReservation) throws Exception {
        UUID firstReservation = booking(null, false);
        UUID secondReservation = sameReservation ? firstReservation : booking(null, false);
        UUID firstRoom = room(standard, "AVAILABLE");
        UUID secondRoom = sameReservation ? room(standard, "AVAILABLE") : firstRoom;
        Set<UUID> selectedRooms = sameReservation ? Set.of(firstRoom, secondRoom) : Set.of(firstRoom);
        CyclicBarrier barrier = new CyclicBarrier(2);
        if (!sameReservation) {
            // Hai đơn khác nhau tranh 1 phòng (BR-82): khóa lạc quan phòng tại thời điểm đọc phòng.
            doAnswer(invocation -> {
                Object room = invocation.callRealMethod();
                barrier.await(10, TimeUnit.SECONDS);
                return room;
            }).when(roomAdapter).findById(argThat(selectedRooms::contains));
        }

        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = workers.submit(() -> {
                if (sameReservation) barrier.await(10, TimeUnit.SECONDS);
                return responseStatus(firstReservation, firstRoom);
            });
            Future<Integer> second = workers.submit(() -> {
                if (sameReservation) barrier.await(10, TimeUnit.SECONDS);
                return responseStatus(secondReservation, secondRoom);
            });
            int firstStatus = first.get(20, TimeUnit.SECONDS);
            assertThat(List.of(firstStatus, second.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            boolean firstWon = firstStatus == 200;
            UUID winner = firstWon ? firstReservation : secondReservation;
            UUID winningRoom = firstWon ? firstRoom : secondRoom;
            assertThat(reservationStatus(winner)).isEqualTo("CHECKED_IN");
            assertThat(assignedRoom(winner)).isEqualTo(winningRoom);
            assertThat(roomStatus(winningRoom)).isEqualTo("OCCUPIED");
            if (sameReservation) {
                assertThat(roomStatus(firstWon ? secondRoom : firstRoom)).isEqualTo("AVAILABLE");
            } else {
                UUID loser = firstWon ? secondReservation : firstReservation;
                assertThat(reservationStatus(loser)).isEqualTo("CONFIRMED");
                assertThat(assignedRoom(loser)).isNull();
            }
        } finally {
            workers.shutdownNow();
        }
    }

    private int responseStatus(UUID reservation, UUID room) throws Exception {
        return mvc.perform(checkIn(reservation, room, key())).andReturn().getResponse().getStatus();
    }

    private MockHttpServletRequestBuilder checkIn(UUID reservation, UUID room, String key) throws Exception {
        var request = post("/reservations/{id}/check-in", reservation)
                .header("Authorization", receptionist).header("Idempotency-Key", key);
        if (room != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("roomId", room)));
        }
        return request;
    }

    private String login(String username) throws Exception {
        String response = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", "Hotel@2026"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("token").asText();
    }

    private Instant at(LocalDate date, LocalTime time) {
        Instant instant = date.atTime(time).atZone(ZONE).toInstant();
        when(clock.now()).thenReturn(instant);
        return instant;
    }

    private UUID booking(UUID assignedRoom, boolean hourly) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into reservations (reservation_id, booking_type, room_type_id, assigned_room_id,
                    created_by_user_id, status, guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                    hourly_start_time, hourly_duration_hours, deposit_required, deposit_paid, snap_nightly_rate,
                    snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent)
                values (?, ?, ?, ?, ?, 'CONFIRMED', 'Check-in guest', '0901234567', 1, ?, ?, ?, ?, 180000, 180000,
                    600000, 30, 5, 10)
                """, id, hourly ? "HOURLY" : "NIGHTLY", standard, assignedRoom, clerkId, DAY,
                hourly ? DAY : DAY.plusDays(1), hourly ? HOURLY_START : null, hourly ? 2 : null);
        return id;
    }

    private UUID room(UUID type, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into rooms (room_id, room_number, room_type_id, status) values (?, ?, ?, ?)",
                id, id.toString().substring(0, 8), type, status);
        return id;
    }

    private String roomStatus(UUID room) {
        return jdbc.queryForObject("select status from rooms where room_id = ?", String.class, room);
    }

    private String reservationStatus(UUID reservation) {
        return jdbc.queryForObject("select status from reservations where reservation_id = ?", String.class, reservation);
    }

    private UUID assignedRoom(UUID reservation) {
        return jdbc.queryForObject("select assigned_room_id from reservations where reservation_id = ?", UUID.class, reservation);
    }

    private long version(String table, String idColumn, UUID id) {
        return jdbc.queryForObject("select version from " + table + " where " + idColumn + " = ?", Long.class, id);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }
}
